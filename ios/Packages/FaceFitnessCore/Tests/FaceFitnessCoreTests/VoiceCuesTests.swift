import FaceFitnessCore
import Foundation
import XCTest

final class VoiceCuesTests: XCTestCase {
    private var repo: URL { URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../../../..").standardized }

    func testKeyMatchesGeneratorAndAndroid() {
        XCTAssertEqual(VoiceCues.key("3회"), "cfe5ecf17362a926")
    }

    func testEverySpokenCueHasARecording() {
        let dir = repo.appendingPathComponent("ios/FaceFitness/Resources/Voice")
        let missing = VoiceCues.all().filter { !FileManager.default.fileExists(atPath: dir.appendingPathComponent(VoiceCues.key($0) + ".m4a").path) }
        XCTAssertEqual(missing, [], "Run voice/generate_cues.py")
    }

    func testEverySpokenCueIsInTheGeneratorInput() throws {
        let listed = Set(try String(contentsOf: repo.appendingPathComponent("voice/cues.txt"), encoding: .utf8).split(separator: "\n").map(String.init))
        XCTAssertEqual(VoiceCues.all().filter { !listed.contains($0) }, [])
    }
}
