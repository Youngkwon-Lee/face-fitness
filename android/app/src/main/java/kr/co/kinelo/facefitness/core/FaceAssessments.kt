package kr.co.kinelo.facefitness.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal enum class FaceMeasureMode { BROWS, MOUTH, REST }
internal enum class CapturePhase { READY, CALIBRATING, RECORDING, COMPLETE, RETRY }

internal data class FacePair(val left: JawPoint, val right: JawPoint)

/** Measurements in eye spans, with +x toward screen right and +y down along the roll-corrected axes. */
internal class FaceMeasureFrame private constructor(
    val brows: FacePair,
    val corners: FacePair,
    val chin: JawPoint,
    val restEligible: Boolean,
    private val eyeMid: JawPoint,
    private val across: JawPoint,
    private val span: Double,
    private val nose: JawPoint,
    private val eyeBalance: Double,
) {
    /** Inverse projection into the upright, mirrored analysis image, in pixels. */
    fun imagePoint(point: JawPoint): JawPoint = JawPoint(
        eyeMid.x + span * (across.x * point.x - across.y * point.y),
        eyeMid.y + span * (across.y * point.x + across.x * point.y),
    )

    // Stable landmarks help distinguish changes in viewing angle from local expression movement.
    internal fun hasSimilarPose(other: FaceMeasureFrame): Boolean =
        abs(nose.x - other.nose.x) <= 0.055 && abs(nose.y - other.nose.y) <= 0.055 &&
            abs(eyeBalance - other.eyeBalance) <= 0.085

    companion object {
        /** [points] contains interleaved MediaPipe x/y values normalized by the input dimensions. */
        fun from(points: FloatArray, width: Int, height: Int): FaceMeasureFrame? {
            if (width <= 0 || height <= 0 || points.size < (362 + 1) * 2 || points.size % 2 != 0) return null
            fun at(index: Int): JawPoint? {
                val x = points[index * 2].toDouble()
                val y = points[index * 2 + 1].toDouble()
                if (x !in 0.0..1.0 || y !in 0.0..1.0) return null
                return JawPoint(x * width, y * height)
            }
            fun brow(a: Int, b: Int, c: Int): JawPoint? {
                return mean(listOf(at(a) ?: return null, at(b) ?: return null, at(c) ?: return null))
            }

            val outerA = at(33) ?: return null
            val innerA = at(133) ?: return null
            val innerB = at(362) ?: return null
            val outerB = at(263) ?: return null
            val eyeA = mid(outerA, innerA)
            val eyeB = mid(outerB, innerB)
            val eyes = screenPair(eyeA, eyeB)
            val span = distance(eyes.left, eyes.right)
            if (span < 0.12 * minOf(width, height)) return null
            val across = JawPoint((eyes.right.x - eyes.left.x) / span, (eyes.right.y - eyes.left.y) / span)
            if (abs(across.y) > 0.38) return null
            val eyeMid = mid(eyes.left, eyes.right)
            fun project(point: JawPoint): JawPoint {
                val x = (point.x - eyeMid.x) / span
                val y = (point.y - eyeMid.y) / span
                return JawPoint(x * across.x + y * across.y, -x * across.y + y * across.x)
            }

            val widthA = distance(outerA, innerA)
            val widthB = distance(outerB, innerB)
            if (minOf(widthA, widthB) < 0.14 * span) return null
            val eyeBalance = (if (eyeA.x <= eyeB.x) widthA - widthB else widthB - widthA) / (widthA + widthB)
            val nose = project(at(168) ?: return null) // nose bridge, relatively unaffected by expression
            if (abs(nose.x) > 0.15 || nose.y !in -0.40..0.45 || abs(eyeBalance) > 0.25) return null

            fun project(pair: FacePair) = FacePair(project(pair.left), project(pair.right))
            val brows = project(screenPair(brow(105, 66, 107) ?: return null, brow(334, 296, 336) ?: return null))
            val corners = project(screenPair(at(61) ?: return null, at(291) ?: return null))
            val chin = project(at(152) ?: return null)
            val measured = listOf(brows.left, brows.right, corners.left, corners.right, chin)
            if (measured.any { abs(it.x) > 4 || abs(it.y) > 4 } ||
                brows.right.x - brows.left.x < 0.25 || corners.right.x - corners.left.x < 0.15 ||
                maxOf(brows.left.y, brows.right.y) > 0.12 || minOf(corners.left.y, corners.right.y) < 0.25 ||
                chin.y !in 0.75..2.6 || chin.y <= maxOf(corners.left.y, corners.right.y)
            ) return null

            // The lip gap is a 2-D proxy for opening when inner-lip landmarks are usable. No blend shapes are available.
            val mouthY = mid(corners.left, corners.right).y
            val upperLip = at(13)?.let { project(it) }
            val lowerLip = at(14)?.let { project(it) }
            val lipGap = if (upperLip != null && lowerLip != null &&
                listOf(upperLip, lowerLip).all { abs(it.x) < 0.55 && abs(it.y - mouthY) < 0.45 }
            ) lowerLip.y - upperLip.y else null
            val restEligible = abs(across.y) <= 0.125 * across.x && abs(nose.x) <= 0.075 &&
                abs(eyeBalance) <= 0.15 && (lipGap == null || lipGap <= 0.065)
            return FaceMeasureFrame(brows, corners, chin, restEligible, eyeMid, across, span, nose, eyeBalance)
        }
    }
}

/** Eye spans. Positive means the user's left is higher, or the chin is toward the user's left. */
internal data class RestReading(val brows: Double, val corners: Double, val chin: Double)

internal fun FaceMeasureFrame.restReading(): RestReading? = if (restEligible) {
    RestReading(brows.right.y - brows.left.y, corners.right.y - corners.left.y, -chin.x)
} else null

/** Three independent, uninterrupted two-second stillness measurements. Timestamps are in seconds. */
internal class RestCapture {
    private val completed = mutableListOf<RestReading>()
    val readings: List<RestReading> get() = completed.toList()
    var progress: Double = 0.0
        private set
    var phase: CapturePhase = CapturePhase.READY
        private set

    private val frames = mutableListOf<RestReading>()
    private var anchor: FaceMeasureFrame? = null
    private var stable = true
    private var id: Int? = null
    private var first: Double? = null
    private var last: Double? = null

    fun start() {
        if (phase == CapturePhase.RECORDING || completed.size == REST_REPEATS) return
        resetWindow()
        progress = 0.0
        phase = CapturePhase.RECORDING
    }

    fun observe(frame: FaceMeasureFrame?, time: Double, trackId: Int?) {
        if (phase != CapturePhase.RECORDING) return
        val reading = frame?.restReading()
        if (frame == null || reading == null || trackId == null || !time.isFinite()) {
            cancel()
            return
        }
        last?.let {
            if (time <= it) return
            if (trackId != id || time - it > MAX_GAP) {
                cancel()
                return
            }
        }
        val baseline = anchor
        if (baseline == null) {
            anchor = frame
            first = time
            id = trackId
        } else if (stable) {
            // Compare both sides individually so symmetrical movements can't masquerade as stillness.
            stable = frame.hasSimilarPose(baseline) &&
                pairDistance(frame.brows, baseline.brows) <= 0.05 &&
                pairDistance(frame.corners, baseline.corners) <= 0.05 && distance(frame.chin, baseline.chin) <= 0.05
        }
        last = time
        frames += reading
        val age = time - (first ?: time)
        progress = (age / REST_SECONDS).coerceAtMost(1.0)
        if (age < REST_SECONDS) return
        val variation = frames.summarize(::range)
        if (!stable || frames.size < 20 || maxOf(variation.brows, variation.corners, variation.chin) > 0.035) {
            cancel()
            return
        }
        completed += frames.summarize(::median)
        resetWindow()
        phase = CapturePhase.COMPLETE
    }

    /** Discard the in-flight window without touching previously completed repeats. */
    fun cancel() {
        if (phase != CapturePhase.RECORDING) return
        resetWindow()
        progress = 0.0
        phase = CapturePhase.RETRY
    }

    fun prepareNext() {
        if (phase != CapturePhase.COMPLETE || completed.size == REST_REPEATS) return
        progress = 0.0
        phase = CapturePhase.READY
    }

    val spread: RestReading?
        get() = if (completed.size == REST_REPEATS) completed.summarize(::range) else null

    private fun resetWindow() {
        frames.clear()
        anchor = null
        stable = true
        id = null
        first = null
        last = null
    }
}

/** Movement from neutral in eye spans, measured independently for each side. */
internal data class MotionResult(val samples: List<FacePair>) {
    val leftPeak: Double = samples.maxOfOrNull { hypot(it.left.x, it.left.y) } ?: 0.0
    val rightPeak: Double = samples.maxOfOrNull { hypot(it.right.x, it.right.y) } ?: 0.0
}

/** Regional-path capture for brows or mouth corners. Use [RestCapture] for [FaceMeasureMode.REST]. */
internal class MotionCapture(val mode: FaceMeasureMode) {
    var phase: CapturePhase = CapturePhase.READY
        private set
    var neutral: FacePair? = null
        private set
    var result: MotionResult? = null
        private set
    private val path = mutableListOf<FacePair>()
    val samples: List<FacePair> get() = path.toList()

    private val neutralFrames = mutableListOf<FacePair>()
    private var anchor: FaceMeasureFrame? = null
    private var neutralSince: Double? = null
    private var last: Double? = null
    private var id: Int? = null
    private var started = 0.0

    fun start() {
        clear()
        phase = if (mode == FaceMeasureMode.REST) CapturePhase.RETRY else CapturePhase.CALIBRATING
    }

    fun observe(frame: FaceMeasureFrame?, time: Double, trackId: Int?) {
        if (phase != CapturePhase.CALIBRATING && phase != CapturePhase.RECORDING) return
        if (frame == null || trackId == null || !time.isFinite()) {
            interrupt()
            return
        }
        val points = when (mode) {
            FaceMeasureMode.BROWS -> frame.brows
            FaceMeasureMode.MOUTH -> frame.corners
            FaceMeasureMode.REST -> return
        }
        last?.let {
            if (time <= it) return
            if (trackId != id || time - it > MAX_GAP) {
                interrupt()
                if (phase == CapturePhase.RETRY) return
            }
        }
        id = trackId
        last = time
        if (phase == CapturePhase.CALIBRATING) {
            val firstPair = neutralFrames.firstOrNull()
            val firstFrame = anchor
            if (firstPair != null && firstFrame != null &&
                (pairDistance(firstPair, points) > 0.025 || !frame.hasSimilarPose(firstFrame))
            ) {
                neutralFrames.clear()
                neutralSince = null
            }
            if (neutralSince == null) {
                neutralSince = time
                anchor = frame
            }
            neutralFrames += points
            if (neutralFrames.size >= 6 && time - (neutralSince ?: time) >= 0.50) {
                neutral = FacePair(mean(neutralFrames.map { it.left }), mean(neutralFrames.map { it.right }))
                val zero = JawPoint(0.0, 0.0)
                path += FacePair(zero, zero)
                phase = CapturePhase.RECORDING
                started = time
                neutralFrames.clear()
                neutralSince = null
            }
            return
        }
        val currentNeutral = neutral ?: return
        val baseline = anchor ?: return
        if (!frame.hasSimilarPose(baseline)) {
            interrupt()
            return
        }
        path += FacePair(delta(points.left, currentNeutral.left), delta(points.right, currentNeutral.right))
        if (time - started >= 5.0 || path.size >= 80) finish()
    }

    fun finish() {
        if (phase != CapturePhase.RECORDING) return
        val candidate = MotionResult(path.toList())
        if (path.size >= 7 && maxOf(candidate.leftPeak, candidate.rightPeak) >= 0.015) {
            result = candidate
            phase = CapturePhase.COMPLETE
            clearCalibration()
        } else interrupt()
    }

    fun cancel() {
        clear()
        phase = CapturePhase.READY
    }

    private fun interrupt() {
        if (phase == CapturePhase.RECORDING) {
            clear()
            phase = CapturePhase.RETRY
        } else clearCalibration()
    }

    private fun clearCalibration() {
        neutralFrames.clear()
        neutralSince = null
        last = null
        anchor = null
        id = null
    }

    private fun clear() {
        clearCalibration()
        path.clear()
        neutral = null
        result = null
    }
}

/** Synthetic 640 x 480 image landmarks. Step zero is neutral; motion steps trace one raise/return. */
internal fun faceMeasureFixture(step: Int = 0, total: Int = 20, mode: FaceMeasureMode = FaceMeasureMode.BROWS): FaceMeasureFrame {
    val wave = when {
        step <= 0 || mode == FaceMeasureMode.REST -> 0.0
        total <= 1 -> 1.0
        step >= total -> 0.0
        else -> sin(PI * step / total)
    }
    val browWave = if (mode == FaceMeasureMode.BROWS) wave else 0.0
    val mouthWave = if (mode == FaceMeasureMode.MOUTH) wave else 0.0
    val width = 640
    val height = 480
    val mesh = FloatArray(468 * 2)
    fun put(index: Int, x: Double, y: Double) {
        mesh[index * 2] = ((320.0 + 126.0 * x) / width).toFloat()
        mesh[index * 2 + 1] = ((178.0 + 126.0 * y) / height).toFloat()
    }
    put(33, -0.71, 0.0); put(133, -0.29, 0.0)
    put(362, 0.29, 0.0); put(263, 0.71, 0.0)
    put(168, 0.0, 0.12)
    listOf(105, 66, 107).forEachIndexed { i, index -> put(index, -0.47 + (i - 1) * 0.10 - 0.022 * browWave, -0.32 - 0.12 * browWave) }
    listOf(334, 296, 336).forEachIndexed { i, index -> put(index, 0.47 + (i - 1) * 0.10 + 0.015 * browWave, -0.29 - 0.078 * browWave) }
    put(61, -0.35 - 0.085 * mouthWave, 0.89 - 0.10 * mouthWave)
    put(291, 0.35 + 0.060 * mouthWave, 0.88 - 0.07 * mouthWave)
    put(13, 0.0, 0.89); put(14, 0.0, 0.90)
    put(152, -0.022, 1.53)
    return checkNotNull(FaceMeasureFrame.from(mesh, width, height))
}

private const val MAX_GAP = 0.40
private const val REST_SECONDS = 2.0
private const val REST_REPEATS = 3

private fun screenPair(a: JawPoint, b: JawPoint) = if (a.x <= b.x) FacePair(a, b) else FacePair(b, a)
private fun mid(a: JawPoint, b: JawPoint) = JawPoint((a.x + b.x) / 2, (a.y + b.y) / 2)
private fun delta(a: JawPoint, b: JawPoint) = JawPoint(a.x - b.x, a.y - b.y)
private fun distance(a: JawPoint, b: JawPoint) = hypot(a.x - b.x, a.y - b.y)
private fun pairDistance(a: FacePair, b: FacePair) = maxOf(distance(a.left, b.left), distance(a.right, b.right))
private fun mean(points: List<JawPoint>) = JawPoint(points.sumOf { it.x } / points.size, points.sumOf { it.y } / points.size)
private fun range(values: List<Double>) = values.max() - values.min()
private fun median(values: List<Double>): Double {
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2 else sorted[middle]
}
private fun List<RestReading>.summarize(stat: (List<Double>) -> Double) =
    RestReading(stat(map { it.brows }), stat(map { it.corners }), stat(map { it.chin }))
