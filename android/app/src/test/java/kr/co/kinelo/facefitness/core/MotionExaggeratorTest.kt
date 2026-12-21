package kr.co.kinelo.facefitness.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MotionExaggeratorTest {
    // Three landmarks: left eye, right eye, chin (x, y interleaved).
    private val rest = floatArrayOf(0.40f, 0.40f, 0.60f, 0.40f, 0.50f, 0.70f)

    @Test fun firstFrameIsDrawnAsIs() {
        assertArrayEquals(rest, MotionExaggerator().apply(rest, 1), 1e-6f)
    }

    @Test fun headTranslationFollowsTheFaceWithoutAmplification() {
        val exaggerator = MotionExaggerator()
        exaggerator.apply(rest, 1)
        val moved = FloatArray(rest.size) { rest[it] + if (it % 2 == 0) 0.05f else -0.03f }
        assertArrayEquals(moved, exaggerator.apply(moved, 1), 1e-5f)
    }

    @Test fun expressionChangeIsDrawnLarger() {
        val exaggerator = MotionExaggerator()
        exaggerator.apply(rest, 1)
        // Chin drops 0.03 (mouth opening); the centroid moves by 0.01.
        val open = rest.copyOf().also { it[5] += 0.03f }
        val shown = exaggerator.apply(open, 1)
        val centroidY = (open[1] + open[3] + open[5]) / 3
        val chinOffsetShown = shown[5] - (centroidY + (rest[5] - (rest[1] + rest[3] + rest[5]) / 3))
        val chinOffsetReal = open[5] - centroidY - (rest[5] - (rest[1] + rest[3] + rest[5]) / 3)
        assertEquals(MotionExaggerator.MESH_GAIN * chinOffsetReal, chinOffsetShown, 1e-5f)
        // Real chin drop 0.03 is drawn as 0.01 (centroid) + 2.5 x 0.02 (relative) = 0.06.
        assertEquals(0.06f, shown[5] - rest[5], 1e-5f)
    }

    @Test fun newFaceRestartsFromItsOwnShape() {
        val exaggerator = MotionExaggerator()
        exaggerator.apply(rest, 1)
        val other = rest.copyOf().also { it[5] += 0.05f }
        assertArrayEquals(other, exaggerator.apply(other, 2), 1e-6f)
    }

    @Test fun jawSidewaysDriftIsWidenedFromTheStart() {
        val shown = exaggerateSideways(listOf(JawPoint(0.02, 1.5), JawPoint(0.05, 1.7), JawPoint(0.00, 1.9)))
        assertEquals(listOf(0.02, 0.11, -0.04), shown.map { Math.round(it.x * 1000) / 1000.0 })
        assertEquals(listOf(1.5, 1.7, 1.9), shown.map { it.y })
        assertEquals(emptyList<JawPoint>(), exaggerateSideways(emptyList()))
    }
}
