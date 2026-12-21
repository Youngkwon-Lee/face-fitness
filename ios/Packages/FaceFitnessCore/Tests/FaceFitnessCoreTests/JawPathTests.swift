import Foundation
import XCTest
@testable import FaceFitnessCore

final class JawPathTests: XCTestCase {
    private func path(_ x: (Double) -> Double) -> [JawPoint] {
        (0...12).map { let t = Double($0)/12; return JawPoint(x: x(t), y: 1.35+0.30*t) }
    }

    func testStraightBothCurvesDiagonalAndAmbiguousAreSeparated() {
        XCTAssertEqual(JawPathTracker.classify(path { sin($0 * .pi * 6) * 0.007 }), .straight)
        XCTAssertEqual(JawPathTracker.classify(path { 0.12 * sin($0 * .pi) }), .cCurve)
        XCTAssertEqual(JawPathTracker.classify(path { -0.12 * sin($0 * .pi) }), .cCurve)
        XCTAssertEqual(JawPathTracker.classify(path { 0.12 * $0 }), .diagonal)
        XCTAssertEqual(JawPathTracker.classify(path { 0.14 * sin($0 * .pi * 2) }), .other)
    }

    func testSparseTinyAndReversedPathsAreNotClassified() {
        let points = path { _ in 0 }
        XCTAssertNil(JawPathTracker.classify(Array(points.prefix(4))))
        XCTAssertNil(JawPathTracker.classify(points.map { JawPoint(x: $0.x, y: $0.y*0.1) }))
        XCTAssertNil(JawPathTracker.classify(Array(points.reversed())))
        XCTAssertNil(JawPathTracker.classify(Array(points.prefix(5)) + [points[12]]))
    }

    func testClosedBaselineThenCapturesOnlyTheOpeningLeg() {
        var tracker = JawPathTracker()
        let id = UUID(), closed = JawPoint(x: 0, y: 1.35)
        for i in 0...2 { XCTAssertNil(tracker.observe(closed, opening: 0.02, time: Double(i)*0.1, anchor: id)) }
        for i in 1...10 {
            let f = Double(i)/10
            let open = JawPoint(x: 0.13*sin(.pi*f), y: 1.35+0.27*f)
            let trace = tracker.observe(open, opening: 0.15+0.2*f, time: 0.2+f, anchor: id)
            XCTAssertNotNil(trace)
            XCTAssertNil(trace?.shape)
        }
        let closing = tracker.observe(JawPoint(x: 0.23, y: 1.48), opening: 0.14, time: 1.3, anchor: id)
        XCTAssertNil(closing?.shape)
        let result = tracker.observe(closed, opening: 0.02, time: 1.4, anchor: id)
        XCTAssertEqual(result?.shape, .cCurve)
        XCTAssertGreaterThan(result?.points.last?.y ?? 0, 1.58)
        XCTAssertEqual(result, tracker.observe(closed, opening: 0.02, time: 1.5, anchor: id))
    }

    func testReportsMaximumAndAtWidestOpeningAsSoonAsMouthCloses() {
        let id = UUID(), x = 0.24, closed = JawPoint(x: x, y: 1.35)
        for sign in [-1.0, 1.0] {
            var tracker = JawPathTracker()
            for i in 0...2 { _ = tracker.observe(closed, opening: 0.02, time: Double(i)*0.1, anchor: id) }
            for i in 1...12 {
                let t = Double(i)/12
                let pos = JawPoint(x: x+sign*(0.15*sin(.pi*t)+0.035*t), y: 1.35+0.40*t)
                _ = tracker.observe(pos, opening: 0.14+0.18*t, time: 0.2+Double(i)*0.1, anchor: id)
                XCTAssertNil(tracker.feedback)
            }
            XCTAssertTrue(tracker.isOpening)
            _ = tracker.observe(closed, opening: 0.02, time: 1.5, anchor: id)
            XCTAssertFalse(tracker.isOpening)
            guard case let .measured(result) = tracker.feedback else { return XCTFail("Expected an immediate measurement") }
            XCTAssertEqual(result.shape, .cCurve)
            XCTAssertEqual(result.maximum, 0.167, accuracy: 0.016)
            XCTAssertEqual(result.atWidestOpening, 0.04, accuracy: 0.02)
            tracker.interrupt()
            XCTAssertEqual(tracker.feedback, .measured(result))
            tracker.reset()
            XCTAssertNil(tracker.feedback)
        }
    }

    func testClosedHeadMotionDoesNotProduceResultAndInterruptedOpeningShowsNoNumber() {
        let id = UUID(), closed = JawPoint(x: 0.0, y: 1.35)
        var tracker = JawPathTracker()
        for i in 0...12 {
            let t = Double(i)*0.1
            let point = JawPoint(x: 0.02*sin(t), y: 1.35)
            XCTAssertNil(tracker.observe(point, opening: 0.02, time: t, anchor: id))
            XCTAssertNil(tracker.feedback)
        }
        _ = tracker.observe(JawPoint(x: 0.04, y: 1.50), opening: 0.20, time: 1.3, anchor: id)
        _ = tracker.observe(closed, opening: 0.02, time: 1.4, anchor: id)
        XCTAssertEqual(tracker.feedback, .insufficient)
        tracker.reset()
        for i in 0...2 { _ = tracker.observe(closed, opening: 0.02, time: Double(i)*0.1, anchor: id) }
        _ = tracker.observe(JawPoint(x: 0.04, y: 1.50), opening: 0.20, time: 0.3, anchor: id)
        tracker.interrupt()
        XCTAssertEqual(tracker.feedback, .insufficient)
        XCTAssertFalse(tracker.isOpening)
    }

    func testResetsForNewFaceLongGapAndInvalidSample() {
        let id = UUID(), closed = JawPoint(x: 0, y: 1.35), opened = JawPoint(x: 0.03, y: 1.55)
        for mode in 0...2 {
            var tracker = JawPathTracker()
            for i in 0...2 { _ = tracker.observe(closed, opening: 0.02, time: Double(i)*0.1, anchor: id) }
            XCTAssertNotNil(tracker.observe(opened, opening: 0.24, time: 0.31, anchor: id))
            switch mode {
            case 0: XCTAssertNil(tracker.observe(opened, opening: 0.25, time: 0.41, anchor: UUID()))
            case 1: XCTAssertNil(tracker.observe(opened, opening: 0.25, time: 0.81, anchor: id))
            default: XCTAssertNil(tracker.observe(opened, opening: .nan, time: 0.41, anchor: id))
            }
            XCTAssertNil(tracker.observe(closed, opening: 0.01, time: 1, anchor: id))
        }
    }
}
