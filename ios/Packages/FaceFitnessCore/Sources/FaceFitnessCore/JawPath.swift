import Foundation

public struct JawPoint: Equatable, Sendable {
    public let x: Double
    public let y: Double
    public init(x: Double, y: Double) { self.x = x; self.y = y }
}

public enum JawShape: Equatable, Sendable { case straight, cCurve, diagonal, other }

public struct JawTrace: Equatable, Sendable {
    public let points: [JawPoint]
    public let shape: JawShape?
}

public struct JawDeviation: Equatable, Sendable {
    public let shape: JawShape
    /// Horizontal deviation from the resting chin, in fractions of eye-to-eye distance.
    public let maximum: Double
    public let atWidestOpening: Double
}

public enum JawFeedback: Equatable, Sendable {
    case measured(JawDeviation)
    case insufficient
}

/// Tracks the opening leg in face-local eye spans (positive Y down), not screen pixels.
/// Values are transient and classifications describe geometry, not clinical measurements.
public struct JawPathTracker {
    private var neutral: JawPoint?
    private var relaxedFrames = 0
    private var anchorID: UUID?
    private var lastTime: Double?
    private var began: Double?
    private var path: [JawPoint] = []
    private var completed: JawTrace?
    public private(set) var feedback: JawFeedback?
    public var isOpening: Bool { began != nil }

    public init() {}
    public mutating func reset() { self = Self() }

    /// Drop incomplete coordinates, but keep the last result visible while tracking recovers.
    public mutating func interrupt() {
        let prior: JawFeedback? = isOpening ? .insufficient : feedback
        reset()
        feedback = prior
    }

    public mutating func observe(_ point: JawPoint, opening: Double, time: Double, anchor: UUID) -> JawTrace? {
        guard time.isFinite, point.x.isFinite, point.y.isFinite, opening.isFinite, (0...1).contains(opening) else {
            interrupt(); return nil
        }
        if anchorID != anchor || lastTime.map({ time - $0 > 0.4 }) == true { interrupt() }
        else if let lastTime, time <= lastTime { return trace }
        anchorID = anchor
        lastTime = time
        if opening <= 0.065 {
            if began != nil {
                if let start = path.first, let end = path.last, let shape = Self.classify(path) {
                    let maxDrift = path.map { abs($0.x - start.x) }.max() ?? 0
                    completed = JawTrace(points: path, shape: shape)
                    feedback = .measured(JawDeviation(shape: shape, maximum: maxDrift, atWidestOpening: abs(end.x - start.x)))
                } else {
                    completed = nil
                    feedback = .insufficient
                }
                began = nil
                path.removeAll(keepingCapacity: true)
                neutral = nil
                relaxedFrames = 0
            }
            if let prior = neutral, abs(prior.x - point.x) <= 0.045, abs(prior.y - point.y) <= 0.045 {
                if relaxedFrames < 3 {
                    relaxedFrames += 1
                    neutral = mix(prior, point, weight: 0.45)
                }
            } else {
                if neutral != nil { completed = nil }
                neutral = point; relaxedFrames = 1
            }
            return completed
        }
        guard let neutral, relaxedFrames >= 3 else { return completed }
        if began == nil {
            guard opening >= 0.13 else { return completed }
            began = time
            completed = nil
            path = [neutral]
        }
        guard let began, time - began <= 6, let last = path.last else { interrupt(); return nil }
        let next = mix(last, point, weight: 0.8)
        if path.count < 100, next.y - last.y >= 0.006 { path.append(next) }
        return trace
    }

    private var trace: JawTrace? { began == nil ? completed : JawTrace(points: path, shape: nil) }
    private func mix(_ a: JawPoint, _ b: JawPoint, weight: Double) -> JawPoint {
        JawPoint(x: a.x + (b.x - a.x) * weight, y: a.y + (b.y - a.y) * weight)
    }

    static func classify(_ points: [JawPoint]) -> JawShape? {
        guard points.count >= 5, points.allSatisfy({ $0.x.isFinite && $0.y.isFinite }),
              let first = points.first, let last = points.last else { return nil }
        let depth = last.y - first.y
        guard depth >= 0.12, zip(points, points.dropFirst()).allSatisfy({ a, b in b.y > a.y && (b.y-a.y)/depth <= 0.42 }) else { return nil }
        let drift = last.x - first.x
        let residuals: [Double] = (1...7).compactMap { i in
            let fraction = Double(i) / 8
            let y = first.y + depth * fraction
            guard let index = points.firstIndex(where: { $0.y >= y }), index > 0 else { return nil }
            let a = points[index-1], b = points[index]
            return a.x + (b.x-a.x) * (y-a.y)/(b.y-a.y) - first.x - fraction * drift
        }
        guard let high = residuals.max(), let low = residuals.min() else { return nil }
        let positive = max(0, high), negative = max(0, -low)
        let tolerance = max(0.028, depth * 0.13)
        if max(positive, negative) < tolerance {
            if points.allSatisfy({ abs($0.x-first.x) <= max(0.032, depth * 0.14) }) { return .straight }
            return abs(drift) >= tolerance ? .diagonal : .other
        }
        let sign: Double = positive > negative ? 1 : -1
        return min(positive, negative) < tolerance * 0.7 && residuals.dropFirst().dropLast().filter { $0 * sign >= tolerance * 0.8 }.count >= 2
            ? .cCurve : .other
    }
}
