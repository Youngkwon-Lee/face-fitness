package kr.co.kinelo.facefitness.core

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceAssessmentsTest {
    @Test fun sortsByMirroredImagePositionAndPreservesSignedRestReadings() {
        for (mirrored in listOf(false, true)) {
            val frame = requireNotNull(mesh(roll = 0.10, mirrored = mirrored).frame())
            assertTrue(frame.imagePoint(frame.brows.left).x < frame.imagePoint(frame.brows.right).x)
            assertTrue(frame.imagePoint(frame.corners.left).x < frame.imagePoint(frame.corners.right).x)
            val reading = requireNotNull(frame.restReading())
            val sign = if (mirrored) -1 else 1
            close(sign * 0.05, reading.brows)
            close(sign * -0.03, reading.corners)
            close(sign * 0.02, reading.chin)
        }
    }

    @Test fun projectsAveragedBrowAndChinBackToPixelsAcrossImageSizesAndMildRoll() {
        for (input in listOf(mesh(), mesh(width = 1000, height = 780, roll = -0.10, span = 179.0))) {
            val frame = requireNotNull(input.frame())
            close(-0.48, frame.brows.left.x)
            close(-0.31, frame.brows.left.y)
            assertPoint(input.pixel(-0.48, -0.31), frame.imagePoint(frame.brows.left))
            assertPoint(input.pixel(-0.02, 1.52), frame.imagePoint(frame.chin))
        }
    }

    @Test fun rejectsMalformedAndStronglyOffAxisInputButAppliesStricterRestEligibility() {
        val good = mesh()
        assertNull(FaceMeasureFrame.from(good.points, 0, good.height))
        assertNull(FaceMeasureFrame.from(FloatArray(20), 640, 480))
        assertNull(FaceMeasureFrame.from(good.points + 0.5f, good.width, good.height))
        for (invalid in listOf(Float.NaN, Float.POSITIVE_INFINITY, -0.01f, 1.01f)) {
            val points = good.points.copyOf().apply { this[336 * 2] = invalid }
            assertNull(good.copy(points = points).frame())
        }
        assertNull(mesh(span = 30.0).frame())
        assertNull(mesh(roll = 0.50).frame())
        assertNull(mesh(noseX = 0.19).frame())
        assertNull(mesh(eyeWidthA = 0.19).frame())
        assertNull(mesh(cornerHalfSpan = 0.02).frame())
        for (validMotionPose in listOf(mesh(roll = 0.20), mesh(noseX = 0.10), mesh(eyeWidthA = 0.29), mesh(lipGap = 0.10))) {
            val frame = requireNotNull(validMotionPose.frame())
            assertFalse(frame.restEligible)
            assertNull(frame.restReading())
        }
        assertTrue(requireNotNull(good.frame()).restEligible)
    }

    @Test fun restUsesTwoSecondsAndMediansAndKeepsEachOfThreeRepeats() {
        val capture = RestCapture()
        assertEquals(CapturePhase.READY, capture.phase)
        repeat(3) { attempt ->
            capture.start()
            val stableFrame = requireNotNull(mesh(browLift = attempt * 0.004).frame())
            val outlier = requireNotNull(mesh(browLift = attempt * 0.004 + 0.02).frame())
            for (i in 0..19) capture.observe(if (i == 10) outlier else stableFrame, i / 10.0, attempt)
            assertEquals(CapturePhase.RECORDING, capture.phase)
            close(0.95, capture.progress)
            assertEquals(attempt, capture.readings.size)
            capture.observe(stableFrame, 2.0, attempt)
            assertEquals(CapturePhase.COMPLETE, capture.phase)
            close(1.0, capture.progress)
            close(0.05 + attempt * 0.004, capture.readings.last().brows)
            if (attempt < 2) {
                assertNull(capture.spread)
                capture.prepareNext()
                assertEquals(CapturePhase.READY, capture.phase)
                close(0.0, capture.progress)
            }
        }
        val spread = requireNotNull(capture.spread)
        close(0.008, spread.brows)
        close(0.0, spread.corners)
        close(0.0, spread.chin)
        capture.prepareNext()
        capture.start()
        assertEquals(CapturePhase.COMPLETE, capture.phase)
        assertEquals(3, capture.readings.size)
    }

    @Test fun restRejectsSparseSymmetricallyMovingAndDriftingWindows() {
        val neutral = faceMeasureFixture(mode = FaceMeasureMode.REST)
        val sparse = RestCapture().apply { start() }
        for (i in 0..8) {
            sparse.observe(neutral, i / 4.0, 1)
            repeat(5) { sparse.observe(neutral, i / 4.0, 1) }
        }
        assertRestRetry(sparse)
        val original = requireNotNull(mesh().frame())
        for (moved in listOf(mesh(browLift = 0.04), mesh(bothBrowLift = 0.08), mesh(noseX = 0.07))) {
            val shifted = requireNotNull(moved.frame())
            val capture = RestCapture().apply { start() }
            for (i in 0..20) capture.observe(if (i < 10) original else shifted, i / 10.0, 1)
            assertRestRetry(capture)
        }
    }

    @Test fun restTrackingInterruptionsAndCancelPreserveCompletedRepetitions() {
        val neutral = faceMeasureFixture(mode = FaceMeasureMode.REST)
        val offRest = requireNotNull(mesh(roll = 0.20).frame())
        val capture = RestCapture().apply { start() }
        for (i in 0..20) capture.observe(neutral, i / 10.0, 1)
        val completed = capture.readings
        assertEquals(1, completed.size)

        val faults: List<(RestCapture) -> Unit> = listOf(
            { it.observe(null, 0.2, null) },
            { it.observe(neutral, 0.2, null) },
            { it.observe(neutral, 0.2, 2) },
            { it.observe(neutral, 0.6, 1) },
            { it.observe(neutral, Double.NaN, 1) },
            { it.observe(offRest, 0.2, 1) },
            { it.cancel() },
        )
        for (fault in faults) {
            capture.start()
            capture.observe(neutral, 0.0, 1)
            capture.observe(neutral, 0.1, 1)
            fault(capture)
            assertEquals(CapturePhase.RETRY, capture.phase)
            close(0.0, capture.progress)
            assertEquals(completed, capture.readings)
        }
    }

    @Test fun motionFixturesProduceIndependentXYPathsForBothRegions() {
        for (mode in listOf(FaceMeasureMode.BROWS, FaceMeasureMode.MOUTH)) {
            val capture = calibrated(mode)
            val neutralFrame = faceMeasureFixture(mode = mode)
            val zero = JawPoint(0.0, 0.0)
            assertEquals(listOf(FacePair(zero, zero)), capture.samples)
            for (i in 1..20) capture.observe(faceMeasureFixture(i, 20, mode), (5 + i) / 10.0, 1)
            capture.finish()
            assertEquals(CapturePhase.COMPLETE, capture.phase)
            val result = requireNotNull(capture.result)
            assertEquals(21, result.samples.size)
            assertEquals(capture.samples, result.samples)
            val expected = if (mode == FaceMeasureMode.BROWS) {
                assertEquals(neutralFrame.corners, faceMeasureFixture(10, mode = mode).corners)
                FacePair(JawPoint(-0.022, -0.12), JawPoint(0.015, -0.078))
            } else {
                assertEquals(neutralFrame.brows, faceMeasureFixture(10, mode = mode).brows)
                FacePair(JawPoint(-0.085, -0.10), JawPoint(0.060, -0.07))
            }
            assertPoint(expected.left, result.samples[10].left)
            assertPoint(expected.right, result.samples[10].right)
            close(hypot(expected.left.x, expected.left.y), result.leftPeak)
            close(hypot(expected.right.x, expected.right.y), result.rightPeak)
            assertPoint(zero, result.samples.last().left)
            assertPoint(zero, result.samples.last().right)
        }
        val restStart = faceMeasureFixture(mode = FaceMeasureMode.REST).restReading()
        assertEquals(restStart, faceMeasureFixture(10, mode = FaceMeasureMode.REST).restReading())
        assertTrue(faceMeasureFixture(1, total = 1).brows.left.y < faceMeasureFixture().brows.left.y)
    }

    @Test fun motionCalibrationRestartsForMovementTrackChangeAndMissingSamples() {
        val capture = MotionCapture(FaceMeasureMode.BROWS).apply { start() }
        val neutral = faceMeasureFixture()
        val moved = faceMeasureFixture(10)
        for (i in 0..9) capture.observe(if (i % 2 == 0) neutral else moved, i / 10.0, 1)
        assertEquals(CapturePhase.CALIBRATING, capture.phase)
        assertNull(capture.neutral)
        capture.observe(null, 1.0, null)
        for (i in 11..15) capture.observe(neutral, i / 10.0, 1)
        assertEquals(CapturePhase.CALIBRATING, capture.phase)
        capture.observe(neutral, 1.6, 2)
        for (i in 17..20) capture.observe(neutral, i / 10.0, 2)
        assertEquals(CapturePhase.CALIBRATING, capture.phase)
        capture.observe(neutral, 2.2, 2)
        assertEquals(CapturePhase.RECORDING, capture.phase)
        assertPoint(neutral.brows.left, requireNotNull(capture.neutral).left)
    }

    @Test fun motionRequiresTravelAndEnoughSamplesAndDiscardsInterruptedPaths() {
        val neutral = faceMeasureFixture()
        val moved = faceMeasureFixture(10)
        val motionless = calibrated()
        for (i in 6..14) motionless.observe(neutral, i / 10.0, 1)
        motionless.finish()
        assertMotionRetry(motionless)
        val short = calibrated()
        short.observe(moved, 0.6, 1)
        short.finish()
        assertMotionRetry(short)

        for ((frame, time, id) in listOf(
            Triple(null, 0.7, null), Triple(moved, 0.7, 2), Triple(moved, 1.1, 1),
            Triple(moved, Double.POSITIVE_INFINITY, 1), Triple(requireNotNull(mesh(noseX = 0.07).frame()), 0.7, 1),
        )) {
            val capture = calibrated()
            capture.observe(moved, 0.6, 1)
            capture.observe(frame, time, id)
            assertMotionRetry(capture)
        }
    }

    @Test fun motionIgnoresStaleSamplesStopsAtTheTimeOrSampleCapAndCanReset() {
        val moved = faceMeasureFixture(10)
        val timed = calibrated()
        timed.observe(moved, 0.5, 1)
        timed.observe(moved, 0.4, 1)
        assertEquals(1, timed.samples.size)
        for (i in 6..54) timed.observe(moved, i / 10.0, 1)
        assertEquals(CapturePhase.RECORDING, timed.phase)
        timed.observe(moved, 5.5, 1)
        assertEquals(CapturePhase.COMPLETE, timed.phase)
        val sampled = calibrated()
        for (i in 1..79) sampled.observe(moved, 0.5 + i / 50.0, 1)
        assertEquals(80, sampled.samples.size)
        assertEquals(CapturePhase.COMPLETE, sampled.phase)
        sampled.cancel()
        assertEquals(CapturePhase.READY, sampled.phase)
        assertTrue(sampled.samples.isEmpty())
        assertNull(sampled.neutral)
        assertNull(sampled.result)
    }

    private fun calibrated(mode: FaceMeasureMode = FaceMeasureMode.BROWS): MotionCapture =
        MotionCapture(mode).apply {
            start()
            assertEquals(CapturePhase.CALIBRATING, phase)
            for (i in 0..4) observe(faceMeasureFixture(mode = mode), i / 10.0, 1)
            assertEquals(CapturePhase.CALIBRATING, phase)
            observe(faceMeasureFixture(mode = mode), 0.5, 1)
            assertEquals(CapturePhase.RECORDING, phase)
        }

    private fun assertRestRetry(capture: RestCapture) {
        assertEquals(CapturePhase.RETRY, capture.phase)
        close(0.0, capture.progress)
        assertTrue(capture.readings.isEmpty())
    }

    private fun assertMotionRetry(capture: MotionCapture) {
        assertEquals(CapturePhase.RETRY, capture.phase)
        assertNull(capture.result)
        assertNull(capture.neutral)
        assertTrue(capture.samples.isEmpty())
    }

    private fun close(expected: Double, actual: Double) = assertEquals(expected, actual, 0.0001)
    private fun assertPoint(expected: JawPoint, actual: JawPoint) {
        close(expected.x, actual.x)
        close(expected.y, actual.y)
    }

    private data class Mesh(
        val width: Int, val height: Int, val points: FloatArray, val roll: Double, val span: Double, val mirrored: Boolean,
    ) {
        fun pixel(x: Double, y: Double): JawPoint {
            val px = if (mirrored) -x else x
            return JawPoint(width * 0.51 + span * (px * cos(roll) - y * sin(roll)),
                height * 0.34 + span * (px * sin(roll) + y * cos(roll)))
        }

        fun put(index: Int, x: Double, y: Double) {
            val p = pixel(x, y)
            points[index * 2] = (p.x / width).toFloat()
            points[index * 2 + 1] = (p.y / height).toFloat()
        }

        fun frame() = FaceMeasureFrame.from(points, width, height)
    }

    private fun mesh(
        width: Int = 640, height: Int = 480, roll: Double = 0.0, span: Double = 114.0, mirrored: Boolean = false,
        browLift: Double = 0.0, bothBrowLift: Double = 0.0, noseX: Double = 0.0, eyeWidthA: Double = 0.42,
        lipGap: Double = 0.01, cornerHalfSpan: Double = 0.35,
    ): Mesh = Mesh(width, height, FloatArray(468 * 2), roll, span, mirrored).apply {
        put(33, -0.5 - eyeWidthA / 2, 0.0); put(133, -0.5 + eyeWidthA / 2, 0.0)
        put(362, 0.29, 0.0); put(263, 0.71, 0.0)
        put(168, noseX, 0.12)
        put(105, -0.60, -0.28 - browLift - bothBrowLift)
        put(66, -0.48, -0.35 - browLift - bothBrowLift)
        put(107, -0.36, -0.30 - browLift - bothBrowLift)
        put(334, 0.36, -0.25 - bothBrowLift)
        put(296, 0.48, -0.29 - bothBrowLift)
        put(336, 0.60, -0.24 - bothBrowLift)
        put(61, -cornerHalfSpan, 0.92); put(291, cornerHalfSpan, 0.89)
        put(13, 0.0, 0.89); put(14, 0.0, 0.89 + lipGap)
        put(152, -0.02, 1.52)
    }
}
