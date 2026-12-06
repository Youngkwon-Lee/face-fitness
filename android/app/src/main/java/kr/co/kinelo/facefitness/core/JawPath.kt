package kr.co.kinelo.facefitness.core

import kotlin.math.abs
import kotlin.math.hypot

internal data class JawPoint(val x: Double, val y: Double)

/** Approximate 2-D face coordinates in eye spans, independent of image aspect ratio and roll. */
internal class JawFrame private constructor(
    private val eyeMid: JawPoint,
    private val across: JawPoint,
    private val span: Double,
    val nose: JawPoint,
    val chin: JawPoint,
    val opening: Double,
    val eyeBalance: Double,
) {
    fun imagePoint(point: JawPoint): JawPoint = JawPoint(
        eyeMid.x + span * (across.x * point.x - across.y * point.y),
        eyeMid.y + span * (across.y * point.x + across.x * point.y),
    )

    /** Preview only: move the projected trace up without moving its screen X or the chin marker. */
    fun raisedImageTrace(points: List<JawPoint>): List<JawPoint> {
        val anchor = points.firstOrNull() ?: return emptyList()
        val rise = imagePoint(anchor.copy(y = anchor.y - MIRROR_RISE_EYE_SPANS)).y - imagePoint(anchor).y
        return points.map { point ->
            val pixel = imagePoint(point)
            if (rise.isFinite() && rise < 0.0) pixel.copy(y = pixel.y + rise) else pixel
        }
    }

    companion object {
        private const val MIRROR_RISE_EYE_SPANS = 0.40

        fun from(points: FloatArray, width: Int, height: Int): JawFrame? {
            if (width <= 0 || height <= 0 || points.size < (362 + 1) * 2) return null
            fun at(index: Int): JawPoint? {
                val x = points[index * 2].toDouble()
                val y = points[index * 2 + 1].toDouble()
                if (!x.isFinite() || !y.isFinite() || x !in 0.0..1.0 || y !in 0.0..1.0) return null
                return JawPoint(x * width, y * height)
            }
            fun mid(a: JawPoint, b: JawPoint) = JawPoint((a.x + b.x) / 2, (a.y + b.y) / 2)
            fun distance(a: JawPoint, b: JawPoint) = hypot(a.x - b.x, a.y - b.y)
            val eyeA1 = at(33) ?: return null
            val eyeA2 = at(133) ?: return null
            val eyeB1 = at(362) ?: return null
            val eyeB2 = at(263) ?: return null
            val eyeA = mid(eyeA1, eyeA2)
            val eyeB = mid(eyeB1, eyeB2)
            val left = if (eyeA.x < eyeB.x) eyeA else eyeB
            val right = if (eyeA.x < eyeB.x) eyeB else eyeA
            val span = distance(left, right)
            if (span < 0.12 * minOf(width, height)) return null
            val across = JawPoint((right.x - left.x) / span, (right.y - left.y) / span)
            if (abs(across.y) > 0.38) return null
            val eyeMid = mid(left, right)
            fun project(point: JawPoint): JawPoint {
                val x = (point.x - eyeMid.x) / span
                val y = (point.y - eyeMid.y) / span
                return JawPoint(x * across.x + y * across.y, -x * across.y + y * across.x)
            }
            val nose = project(at(168) ?: return null) // nose bridge, relatively stable while the jaw moves
            val chin = project(at(152) ?: return null)
            val upperLip = project(at(13) ?: return null)
            val lowerLip = project(at(14) ?: return null)
            val aWidth = distance(eyeA1, eyeA2)
            val bWidth = distance(eyeB1, eyeB2)
            if (minOf(aWidth, bWidth) < 0.14 * span || abs(nose.x) > 0.15 || chin.y !in 0.75..2.6) return null
            val eyeBalance = (if (eyeA.x < eyeB.x) aWidth - bWidth else bWidth - aWidth) / (aWidth + bWidth)
            if (abs(eyeBalance) > 0.25) return null
            return JawFrame(eyeMid, across, span, nose, chin, (lowerLip.y - upperLip.y).coerceAtLeast(0.0), eyeBalance)
        }
    }
}

internal enum class JawShape { STRAIGHT, C_CURVE, S_CURVE, DIAGONAL, OTHER }
internal data class JawTrace(val points: List<JawPoint>, val shape: JawShape? = null)

/** Tracks the opening leg only. Throws away the trace when face tracking is interrupted. */
internal class JawPathTracker {
    private data class Neutral(val chin: JawPoint, val nose: JawPoint, val eyeBalance: Double)
    private var neutral: Neutral? = null
    private var neutralFrames = 0
    private var trackId: Int? = null
    private var lastTime: Double? = null
    private var startedAt = 0.0
    private var opening = false
    private val path = mutableListOf<JawPoint>()
    private var completed: JawTrace? = null
    val isOpening: Boolean get() = opening

    fun reset() {
        neutral = null
        neutralFrames = 0
        trackId = null
        lastTime = null
        opening = false
        path.clear()
        completed = null
    }

    fun observe(frame: JawFrame, timestamp: Double, id: Int): JawTrace? {
        if (!timestamp.isFinite()) {
            reset()
            return null
        }
        val previous = lastTime
        if (trackId != id || (previous != null && timestamp - previous > 0.40)) reset()
        else if (previous != null && timestamp <= previous) return currentTrace()
        lastTime = timestamp
        trackId = id

        val baseline = neutral
        if (baseline != null && (abs(frame.nose.x - baseline.nose.x) > 0.055 ||
                abs(frame.nose.y - baseline.nose.y) > 0.055 || abs(frame.eyeBalance - baseline.eyeBalance) > 0.085)) {
            reset()
            return null
        }
        if (frame.opening <= CLOSED) {
            if (opening) {
                completed = path.takeIf { it.size >= 2 && (it.last().y - it.first().y) >= MIN_TRAVEL }
                    ?.toList()?.let { JawTrace(it, classifyJawPath(it)) }
                opening = false
                path.clear()
                neutral = null
                neutralFrames = 0
            }
            val old = neutral
            if (old == null || abs(frame.chin.x - old.chin.x) > 0.045 || abs(frame.chin.y - old.chin.y) > 0.045) {
                neutral = Neutral(frame.chin, frame.nose, frame.eyeBalance)
                neutralFrames = 1
                if (old != null) completed = null
            } else if (neutralFrames < 3) {
                neutral = Neutral(mix(old.chin, frame.chin, 0.45), mix(old.nose, frame.nose, 0.45),
                    old.eyeBalance * 0.55 + frame.eyeBalance * 0.45)
                neutralFrames++
            }
            return completed
        }
        if (baseline == null || neutralFrames < 3) return completed
        if (!opening) {
            if (frame.opening < OPEN) return completed
            opening = true
            startedAt = timestamp
            completed = null
            path.add(baseline.chin)
        }
        if (timestamp - startedAt > 6.0) {
            reset()
            return null
        }
        val last = path.last()
        val next = mix(last, frame.chin, 0.8)
        if (path.size < 100 && next.y - last.y >= 0.006) path.add(next)
        return currentTrace()
    }

    private fun currentTrace() = if (opening) JawTrace(path.toList()) else completed

    companion object {
        private const val CLOSED = 0.035
        private const val OPEN = 0.067
        private const val MIN_TRAVEL = 0.12
        private fun mix(a: JawPoint, b: JawPoint, weight: Double) =
            JawPoint(a.x + (b.x - a.x) * weight, a.y + (b.y - a.y) * weight)
    }
}

/** Describes geometry only; thresholds are UX heuristics, not clinical measures. */
internal fun classifyJawPath(points: List<JawPoint>): JawShape? {
    if (points.size < 5 || points.any { !it.x.isFinite() || !it.y.isFinite() }) return null
    val start = points.first()
    val end = points.last()
    val depth = end.y - start.y
    if (depth < 0.12 || points.zipWithNext().any { (a, b) -> b.y <= a.y || (b.y - a.y) / depth > 0.42 }) return null
    val drift = end.x - start.x
    val residuals = (1..7).map { n ->
        val fraction = n / 8.0
        val depthAt = start.y + depth * fraction
        val i = points.indexOfFirst { it.y >= depthAt }
        val a = points[i - 1]
        val b = points[i]
        val x = a.x + (b.x - a.x) * (depthAt - a.y) / (b.y - a.y)
        x - start.x - drift * fraction
    }
    val positive = maxOf(0.0, residuals.max())
    val negative = maxOf(0.0, -residuals.min())
    val tolerance = maxOf(0.028, depth * 0.13)
    if (maxOf(positive, negative) < tolerance) {
        return if (points.all { abs(it.x - start.x) <= maxOf(0.032, depth * 0.14) }) JawShape.STRAIGHT
        else if (abs(drift) >= tolerance) JawShape.DIAGONAL
        else JawShape.OTHER
    }
    if (positive >= tolerance && negative >= tolerance) {
        // Ignore weak fluctuations. A stable S has two sustained lobes and only one side change.
        val lobes = residuals.filter { abs(it) >= tolerance * 0.75 }.map { if (it > 0) 1 else -1 }
        val crossings = lobes.zipWithNext().count { (a, b) -> a != b }
        return if (lobes.count { it == 1 } >= 2 && lobes.count { it == -1 } >= 2 && crossings == 1) {
            JawShape.S_CURVE
        } else JawShape.OTHER
    }
    val direction = if (positive > negative) 1 else -1
    val tendency = residuals.map { it * direction }
    return if (minOf(positive, negative) < tolerance * 0.7 && tendency.drop(1).dropLast(1).count { it >= tolerance * 0.80 } >= 2) {
        JawShape.C_CURVE
    } else JawShape.OTHER
}
