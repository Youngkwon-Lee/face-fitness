package kr.co.kinelo.facefitness.core

/**
 * Display only: makes small facial movements easy to see on the mirror.
 *
 * The landmark centroid is followed 1:1 so the mesh stays on the face when the head moves. Each
 * landmark's offset from a slowly adapting resting shape is multiplied by [gain]. Never used for
 * counting, measurement or anything that is stored.
 */
internal class MotionExaggerator(private val gain: Float = MESH_GAIN, private val adapt: Float = 0.04f) {
    private var rest: FloatArray? = null
    private var track = Int.MIN_VALUE

    fun reset() {
        rest = null
        track = Int.MIN_VALUE
    }

    /** [points] are interleaved x/y pairs. Returns a new array; the input is not changed. */
    fun apply(points: FloatArray, trackId: Int): FloatArray {
        val count = points.size / 2
        if (count == 0) return points.copyOf()
        var cx = 0f
        var cy = 0f
        for (i in 0 until count) {
            cx += points[i * 2]
            cy += points[i * 2 + 1]
        }
        cx /= count
        cy /= count
        fun center(index: Int) = if (index % 2 == 0) cx else cy
        val base = rest
        if (base == null || base.size != points.size || trackId != track) {
            rest = FloatArray(points.size) { points[it] - center(it) }
            track = trackId
            return points.copyOf()
        }
        return FloatArray(points.size) { i ->
            val resting = base[i]
            val offset = points[i] - center(i) - resting
            base[i] = resting + adapt * offset
            center(i) + resting + gain * offset
        }
    }

    companion object {
        const val MESH_GAIN = 2.5f
    }
}

/** Display only: widen sideways deviation from the first point so a small drift is visible. */
internal fun exaggerateSideways(points: List<JawPoint>, gain: Double = JAW_SIDEWAYS_GAIN): List<JawPoint> {
    val start = points.firstOrNull() ?: return emptyList()
    return points.map { it.copy(x = start.x + gain * (it.x - start.x)) }
}

internal const val JAW_SIDEWAYS_GAIN = 3.0
