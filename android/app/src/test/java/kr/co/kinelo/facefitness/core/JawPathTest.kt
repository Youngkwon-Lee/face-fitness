package kr.co.kinelo.facefitness.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class JawPathTest {
    @Test fun distinguishesStraightCurvesAndDiagonalWithoutClinicalLabels() {
        assertEquals(JawShape.STRAIGHT, classifyJawPath(path { sin(it * PI * 6) * 0.007 }))
        assertEquals(JawShape.C_CURVE, classifyJawPath(path { 0.12 * sin(it * PI) }))
        assertEquals(JawShape.C_CURVE, classifyJawPath(path { -0.12 * sin(it * PI) }))
        assertEquals(JawShape.DIAGONAL, classifyJawPath(path { 0.12 * it }))
        assertEquals(JawShape.S_CURVE, classifyJawPath(path { 0.14 * sin(it * PI * 2) }))
        assertEquals(JawShape.S_CURVE, classifyJawPath(path { -0.14 * sin(it * PI * 2) + 0.12 * it }))
        assertEquals(JawShape.OTHER, classifyJawPath(path { 0.14 * sin(it * PI * 4) }))
        val singleSpike = (0..8).map { i ->
            val x = when (i) {
                1 -> 0.10
                5, 6, 7 -> -0.10
                else -> 0.0
            }
            JawPoint(x, 1.35 + 0.30 * i / 8)
        }
        assertEquals(JawShape.OTHER, classifyJawPath(singleSpike))
    }

    @Test fun sparseTinyAndReversedPathsHaveNoLabel() {
        assertNull(classifyJawPath(path { 0.0 }.take(4)))
        assertNull(classifyJawPath(path { 0.0 }.map { it.copy(y = it.y * 0.1) }))
        assertNull(classifyJawPath(path { 0.0 }.reversed()))
        assertNull(classifyJawPath(path { 0.0 }.filterIndexed { i, _ -> i <= 4 || i == 12 }))
    }

    @Test fun cameraTranslationScaleAndRollDoNotCreateSidewaysChinMovement() {
        val expected = requireNotNull(frame(0.12, 1.45, 0.08))
        val observed = requireNotNull(frame(0.12, 1.45, 0.08, roll = 0.22, span = 94.0, centerX = 350.0, centerY = 270.0))
        assertEquals(expected.chin.x, observed.chin.x, 0.00001)
        assertEquals(expected.chin.y, observed.chin.y, 0.00001)
        assertEquals(expected.opening, observed.opening, 0.00001)
        val projected = observed.imagePoint(observed.chin)
        assertEquals(350 + 94 * (0.12 * cos(0.22) - 1.45 * sin(0.22)), projected.x, 0.0001)
        assertEquals(270 + 94 * (0.12 * sin(0.22) + 1.45 * cos(0.22)), projected.y, 0.0001)
    }

    @Test fun mirrorTraceOnlyMovesInProjectedYEvenWhenFaceIsRolled() {
        val frame = requireNotNull(frame(0.12, 1.45, 0.08, roll = 0.22, span = 94.0))
        val points = path { 0.14 * sin(it * PI * 2) }
        val raw = points.map(frame::imagePoint)
        val raised = frame.raisedImageTrace(points)
        assertEquals(raw.size, raised.size)
        for ((original, displayed) in raw.zip(raised)) {
            assertEquals(original.x, displayed.x, 0.0)
            assertEquals(94 * cos(0.22) * 0.40, original.y - displayed.y, 0.0001)
        }
        assertEquals(JawShape.S_CURVE, classifyJawPath(points))
        assertEquals(emptyList<JawPoint>(), frame.raisedImageTrace(emptyList()))
    }

    @Test fun completesAPathWhenMouthClosesWithoutAddingClosingMotion() {
        val tracker = JawPathTracker()
        neutral(tracker)
        for (i in 1..10) {
            val t = i / 10.0
            val result = tracker.observe(requireNotNull(frame(0.13 * sin(PI * t), 1.35 + 0.27 * t, 0.07 + 0.15 * t)), 0.2 + i * 0.1, 1)
            assertNotNull(result)
            assertNull(result?.shape)
        }
        val returning = tracker.observe(requireNotNull(frame(0.20, 1.53, 0.10)), 1.3, 1)
        assertNull(returning?.shape)
        val result = requireNotNull(tracker.observe(requireNotNull(frame(0.0, 1.35, 0.01)), 1.4, 1))
        assertEquals(JawShape.C_CURVE, result.shape)
        assertTrue(result.points.last().y > 1.58)
        assertEquals(result, tracker.observe(requireNotNull(frame(0.0, 1.35, 0.01)), 1.5, 1))
    }

    @Test fun completesAnSOpeningButDoesNotReturnItForAnotherTrack() {
        val tracker = JawPathTracker()
        neutral(tracker)
        for (i in 1..12) {
            val t = i / 12.0
            val open = requireNotNull(frame(0.14 * sin(2 * PI * t), 1.35 + 0.30 * t, 0.08 + 0.15 * t))
            assertNull(tracker.observe(open, 0.2 + i * 0.1, 1)?.shape)
            assertTrue(tracker.isOpening)
        }
        val closed = requireNotNull(frame(0.0, 1.35, 0.01))
        assertEquals(JawShape.S_CURVE, tracker.observe(closed, 1.5, 1)?.shape)
        assertFalse(tracker.isOpening)
        assertNull(tracker.observe(closed, 1.6, 2))
    }

    @Test fun faceChangeLongGapAndPoseShiftInvalidateOpenPath() {
        val tracker = JawPathTracker()
        neutral(tracker)
        val opened = requireNotNull(frame(0.01, 1.46, 0.11))
        assertNotNull(tracker.observe(opened, 0.3, 1))
        assertNull(tracker.observe(opened, 0.4, 2))
        tracker.reset()
        neutral(tracker)
        assertNotNull(tracker.observe(opened, 0.3, 1))
        assertNull(tracker.observe(opened, 0.9, 1))
        tracker.reset()
        neutral(tracker)
        assertNotNull(tracker.observe(opened, 0.3, 1))
        assertNull(tracker.observe(requireNotNull(frame(0.04, 1.49, 0.13, noseX = 0.07)), 0.4, 1))
    }

    @Test fun outOfFrameInvalidAndLargeHeadTurnAreRejected() {
        assertNull(frame(0.0, 1.35, 0.01, noseX = 0.19))
        assertNull(frame(0.0, 1.35, 0.01, roll = 0.55))
        assertNull(frame(Double.NaN, 1.35, 0.01))
        assertNull(frame(0.0, 1.35, 0.01, centerY = 700.0))
        assertNull(JawFrame.from(FloatArray(12), 480, 640))
    }

    private fun path(x: (Double) -> Double) = (0..12).map {
        val fraction = it / 12.0
        JawPoint(x(fraction), 1.35 + 0.30 * fraction)
    }

    private fun neutral(tracker: JawPathTracker) {
        val closed = requireNotNull(frame(0.0, 1.35, 0.01))
        repeat(3) { assertNull(tracker.observe(closed, it * 0.1, 1)) }
    }

    private fun frame(
        chinX: Double,
        chinY: Double,
        opening: Double,
        roll: Double = 0.0,
        span: Double = 100.0,
        centerX: Double = 230.0,
        centerY: Double = 230.0,
        noseX: Double = 0.0,
    ): JawFrame? {
        val points = FloatArray(478 * 2)
        val width = 480
        val height = 740
        fun landmark(index: Int, x: Double, y: Double) {
            points[index * 2] = ((centerX + span * (x * cos(roll) - y * sin(roll))) / width).toFloat()
            points[index * 2 + 1] = ((centerY + span * (x * sin(roll) + y * cos(roll))) / height).toFloat()
        }
        landmark(33, -0.72, 0.0)
        landmark(133, -0.28, 0.0)
        landmark(362, 0.28, 0.0)
        landmark(263, 0.72, 0.0)
        landmark(168, noseX, 0.2)
        landmark(152, chinX, chinY)
        landmark(13, 0.0, 0.82)
        landmark(14, 0.0, 0.82 + opening)
        return JawFrame.from(points, width, height)
    }
}
