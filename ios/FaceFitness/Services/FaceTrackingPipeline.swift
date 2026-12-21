import ARKit
import FaceFitnessCore
import SceneKit
import SwiftUI

struct FaceObservation: Sendable {
    let anchorID: UUID
    let timestamp: TimeInterval
    let brow: Double
    let eyes: Double
    let smile: Double
    let lips: Double
    let mouthShape: Double

    func signal(for movement: String) -> Double {
        switch movement {
        case "brow": brow
        case "eyes": eyes
        case "smile": smile
        case "lips": lips
        default: mouthShape
        }
    }
}

/// Face geometry and blend shapes live only in memory. No identity matching,
/// frame outputs, files, network, or diagnostic logging of face data.
final class FaceTrackingPipeline: NSObject, ARSessionDelegate, ARSCNViewDelegate, @unchecked Sendable {
    let session = ARSession()
    private let lock = NSLock()
    private var request: Int?
    private var startedAt: TimeInterval = 0
    private var lastDelivered: TimeInterval = 0
    private let sample: @Sendable (Int, FaceObservation?) -> Void
    private let interrupted: @Sendable (Int) -> Void
    @MainActor private weak var preview: ARSCNView?
    // Render thread only: display-time exaggeration of the face mesh.
    private var exaggerator = MotionExaggerator()
    private var meshElements: (triangles: SCNGeometryElement, points: SCNGeometryElement, count: Int)?
    private lazy var meshMaterials: [SCNMaterial] = {
        let lines = SCNMaterial()
        lines.fillMode = .lines
        lines.diffuse.contents = UIColor.systemMint.withAlphaComponent(0.9)
        let dots = SCNMaterial()
        dots.diffuse.contents = UIColor.systemMint
        for material in [lines, dots] {
            material.lightingModel = .constant
            material.isDoubleSided = true
            material.writesToDepthBuffer = false
            material.readsFromDepthBuffer = false
        }
        return [lines, dots]
    }()

    init(sample: @escaping @Sendable (Int, FaceObservation?) -> Void, interrupted: @escaping @Sendable (Int) -> Void) {
        self.sample = sample
        self.interrupted = interrupted
        super.init()
        session.delegate = self
        session.delegateQueue = DispatchQueue(label: "kr.co.kinelo.facefitness.tracking")
    }
    @MainActor func start(request: Int) {
        lock.lock()
        self.request = request
        startedAt = ProcessInfo.processInfo.systemUptime
        lastDelivered = 0
        lock.unlock()
        // Attach the renderer before running, so it receives the first face
        // anchor's creation event as well as later geometry updates.
        if preview != nil { runSession() }
    }
    @MainActor func attach(_ view: ARSCNView) {
        preview = view
        lock.lock(); let pending = request != nil; lock.unlock()
        if pending { runSession() }
    }
    @MainActor func detach(_ view: ARSCNView) {
        guard preview === view else { return }
        preview = nil
        view.delegate = nil
        session.pause()
    }
    @MainActor private func runSession() {
        let configuration = ARFaceTrackingConfiguration()
        configuration.maximumNumberOfTrackedFaces = 1
        configuration.isLightEstimationEnabled = false
        session.run(configuration, options: [.resetTracking, .removeExistingAnchors])
    }
    func stop() {
        lock.lock(); request = nil; lock.unlock()
        session.pause()
    }
    func session(_ session: ARSession, didUpdate frame: ARFrame) {
        lock.lock()
        guard let request, frame.timestamp >= startedAt, frame.timestamp - lastDelivered >= 0.075 else { lock.unlock(); return }
        lastDelivered = frame.timestamp
        lock.unlock()
        guard let anchor = frame.anchors.compactMap({ $0 as? ARFaceAnchor }).first, anchor.isTracked else {
            sample(request, nil); return
        }
        let shapes = anchor.blendShapes
        func value(_ key: ARFaceAnchor.BlendShapeLocation) -> Double { shapes[key]?.doubleValue ?? 0 }
        let smile = (value(.mouthSmileLeft) + value(.mouthSmileRight)) / 2
        sample(request, FaceObservation(anchorID: anchor.identifier, timestamp: frame.timestamp,
            brow: max(value(.browInnerUp), (value(.browOuterUpLeft) + value(.browOuterUpRight)) / 2),
            eyes: (value(.eyeBlinkLeft) + value(.eyeBlinkRight)) / 2,
            smile: smile, lips: value(.mouthPucker),
            mouthShape: max(value(.jawOpen), value(.mouthPucker), value(.mouthFunnel), smile)))
    }
    func sessionWasInterrupted(_ session: ARSession) { fail() }
    func session(_ session: ARSession, didFailWithError error: Error) { fail() }
    private func fail() {
        lock.lock(); let current = request; lock.unlock()
        if let current { interrupted(current) }
    }
    func renderer(_ renderer: SCNSceneRenderer, nodeFor anchor: ARAnchor) -> SCNNode? {
        guard let face = anchor as? ARFaceAnchor else { return nil }
        exaggerator.reset()
        let node = SCNNode(geometry: meshGeometry(face))
        node.renderingOrder = 100
        return node
    }
    func renderer(_ renderer: SCNSceneRenderer, didUpdate node: SCNNode, for anchor: ARAnchor) {
        guard let face = anchor as? ARFaceAnchor else { return }
        node.geometry = meshGeometry(face)
        node.isHidden = !face.isTracked
    }
    /// Wireframe plus a dot on every vertex. Vertices are face-local (head pose removed), so the
    /// exaggeration enlarges expression changes only; the mesh still follows the head 1:1.
    private func meshGeometry(_ face: ARFaceAnchor) -> SCNGeometry {
        let source = face.geometry.vertices
        let flat = source.flatMap { [$0.x, $0.y, $0.z] }
        let shown = exaggerator.apply(flat, track: face.identifier)
        let vertices = stride(from: 0, to: shown.count, by: 3).map { SCNVector3(shown[$0], shown[$0 + 1], shown[$0 + 2]) }
        if meshElements?.count != vertices.count {
            let triangles = SCNGeometryElement(indices: face.geometry.triangleIndices, primitiveType: .triangles)
            let points = SCNGeometryElement(indices: (0..<vertices.count).map { Int16($0) }, primitiveType: .point)
            points.pointSize = 4
            points.minimumPointScreenSpaceRadius = 1.6
            points.maximumPointScreenSpaceRadius = 2.6
            meshElements = (triangles, points, vertices.count)
        }
        guard let elements = meshElements else { return SCNGeometry() }
        let geometry = SCNGeometry(sources: [SCNGeometrySource(vertices: vertices)], elements: [elements.triangles, elements.points])
        geometry.materials = meshMaterials
        return geometry
    }
}

struct FaceMeshPreview: UIViewRepresentable {
    let pipeline: FaceTrackingPipeline
    func makeCoordinator() -> FaceTrackingPipeline { pipeline }
    func makeUIView(context: Context) -> ARSCNView {
        let view = ARSCNView(frame: .zero, options: [SCNView.Option.preferredRenderingAPI.rawValue: SCNRenderingAPI.metal.rawValue])
        view.scene = SCNScene()
        view.rendersContinuously = true
        view.session = pipeline.session
        view.session.delegate = pipeline
        view.delegate = pipeline
        view.preferredFramesPerSecond = 30
        view.automaticallyUpdatesLighting = false
        view.accessibilityLabel = "전면 카메라와 얼굴 메쉬"
        pipeline.attach(view)
        return view
    }
    func updateUIView(_ view: ARSCNView, context: Context) {}
    static func dismantleUIView(_ view: ARSCNView, coordinator: FaceTrackingPipeline) {
        coordinator.detach(view)
    }
}
