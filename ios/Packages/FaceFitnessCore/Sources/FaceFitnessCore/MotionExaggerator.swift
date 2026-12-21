/// Display only: makes small facial movements easy to see on the mirror.
///
/// Input is face-local geometry (head pose already removed), as interleaved coordinates.
/// Each value's offset from a slowly adapting resting shape is multiplied by `gain`.
/// Never used for counting, measurement or anything that is stored.
public struct MotionExaggerator: Sendable {
    public static let meshGain: Float = 2.5
    public let gain: Float
    public let adapt: Float
    private var rest: [Float]?
    private var track: AnyHashable?

    public init(gain: Float = MotionExaggerator.meshGain, adapt: Float = 0.04) {
        self.gain = gain
        self.adapt = adapt
    }

    public mutating func reset() {
        rest = nil
        track = nil
    }

    /// Returns the exaggerated values. The first frame of a new track is returned unchanged.
    public mutating func apply(_ values: [Float], track id: AnyHashable) -> [Float] {
        guard var base = rest, base.count == values.count, track == id else {
            rest = values
            track = id
            return values
        }
        var shown = values
        for i in values.indices {
            let resting = base[i]
            let offset = values[i] - resting
            base[i] = resting + adapt * offset
            shown[i] = resting + gain * offset
        }
        rest = base
        return shown
    }
}
