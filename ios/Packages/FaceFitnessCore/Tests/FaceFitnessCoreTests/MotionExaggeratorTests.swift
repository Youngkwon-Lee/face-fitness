import XCTest
@testable import FaceFitnessCore

final class MotionExaggeratorTests: XCTestCase {
    // Two vertices (x, y, z): brow and chin, in face-local metres.
    private let rest: [Float] = [0, 0.04, 0.06, 0, -0.08, 0.05]

    func testFirstFrameIsShownAsIs() {
        var exaggerator = MotionExaggerator()
        XCTAssertEqual(exaggerator.apply(rest, track: 1), rest)
    }

    func testMovementFromRestIsShownLarger() {
        var exaggerator = MotionExaggerator()
        _ = exaggerator.apply(rest, track: 1)
        var open = rest
        open[4] -= 0.01 // chin drops 1 cm
        let shown = exaggerator.apply(open, track: 1)
        XCTAssertEqual(shown[4] - rest[4], -0.025, accuracy: 1e-6)
        XCTAssertEqual(shown[1], rest[1], accuracy: 1e-6, "Unmoved vertices stay put")
    }

    func testHeldExpressionSlowlyBecomesTheNewRest() {
        var exaggerator = MotionExaggerator()
        _ = exaggerator.apply(rest, track: 1)
        var open = rest
        open[4] -= 0.01
        var shown = open
        for _ in 0..<200 { shown = exaggerator.apply(open, track: 1) }
        XCTAssertEqual(shown[4], open[4], accuracy: 1e-4)
    }

    func testNewFaceRestartsFromItsOwnShape() {
        var exaggerator = MotionExaggerator()
        _ = exaggerator.apply(rest, track: 1)
        var other = rest
        other[4] -= 0.02
        XCTAssertEqual(exaggerator.apply(other, track: 2), other)
    }
}
