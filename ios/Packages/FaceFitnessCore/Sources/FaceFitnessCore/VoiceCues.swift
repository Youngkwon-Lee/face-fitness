import CryptoKit
import Foundation

/// Every sentence the app speaks. Recorded cues ship in the app bundle as
/// Voice/<key>.m4a (Supertonic 3, voice F1; see voice/generate_cues.py);
/// anything else falls back to the system speech synthesizer.
public enum VoiceCues {
    public static let soundCheck = "얼굴을 편안하게 움직여 보세요. 음성 안내가 켜져 있습니다."
    public static let maxRecordedCount = 50

    public static func brief(_ movement: Movement) -> String { movement.title + ". " + movement.instructions[1] }
    public static func full(_ movement: Movement) -> String { movement.title + ". " + movement.instructions.joined(separator: " ") }
    public static func count(_ n: Int) -> String { "\(n)회" }

    /// First 16 hex characters of SHA-256 over the UTF-8 text, shared with Android and the generator.
    public static func key(_ text: String) -> String {
        SHA256.hash(data: Data(text.utf8)).prefix(8).map { String(format: "%02x", $0) }.joined()
    }

    public static func all() -> [String] {
        var seen = Set<String>()
        let movements = Catalog.routines.flatMap(\.movements).filter { seen.insert($0.id).inserted }
        return [soundCheck] + movements.flatMap { [brief($0), full($0)] } + (1...maxRecordedCount).map(count)
    }
}
