package io.github.potato573.aura

import io.github.potato573.aura.model.TiltMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TiltMathTest {

    @Test fun oneLayerAlwaysShowsFully() {
        assertEquals(1f, TiltMath.weights(40f, 1, 30f)[0], 0f)
        assertEquals(0, TiltMath.weights(0f, 0, 30f).size)
    }

    @Test fun threeLayersFollowTheAngle() {
        val left = TiltMath.weights(-30f, 3, 30f)
        val mid = TiltMath.weights(0f, 3, 30f)
        val right = TiltMath.weights(30f, 3, 30f)
        assertEquals(1f, left[0], 1e-4f)
        assertEquals(1f, mid[1], 1e-4f)
        assertEquals(1f, right[2], 1e-4f)
    }

    @Test fun weightsAlwaysSumToOneAndBlendTwoNeighbours() {
        var a = -50f
        while (a <= 50f) {
            val w = TiltMath.weights(a, 3, 30f)
            assertEquals(1f, w.sum(), 1e-4f)
            assertTrue(w.count { it > 0.0001f } <= 2)
            a += 2.5f
        }
        val half = TiltMath.weights(-15f, 3, 30f)
        assertEquals(0.5f, half[0], 1e-4f)
        assertEquals(0.5f, half[1], 1e-4f)
    }

    @Test fun anglePastTheRangeStaysOnTheLastLayer() {
        val w = TiltMath.weights(80f, 2, 20f)
        assertEquals(1f, w[1], 0f)
    }

    @Test fun integrateTurnsRateIntoDegreesAndDecaysToZero() {
        // pi rad/s for 0.1 s is 18 degrees.
        assertEquals(18f, TiltMath.integrate(0f, Math.PI.toFloat(), 0.1f), 0.2f)
        var a = 40f
        repeat(6000) { a = TiltMath.integrate(a, 0f, 0.01f) }
        assertTrue(Math.abs(a) < 0.1f)
    }

    @Test fun integrateIgnoresGapsAndClamps() {
        assertEquals(10f, TiltMath.integrate(10f, 5f, 0f), 0f)
        assertEquals(10f, TiltMath.integrate(10f, 5f, 2f), 0f)
        assertEquals(TiltMath.ANGLE_LIMIT, TiltMath.integrate(89f, 50f, 0.4f), 0f)
    }

    @Test fun gravityLean() {
        assertEquals(0f, TiltMath.leanFromGravity(0f), 0.01f)
        assertEquals(30f, TiltMath.leanFromGravity(4.905f), 0.1f)
        assertEquals(90f, TiltMath.leanFromGravity(50f), 0.01f)
    }

    @Test fun easeMovesTowardsTargetWithoutOvershoot() {
        var v = 0f
        repeat(60) { v = TiltMath.ease(v, 10f, 0.016f) }
        assertTrue(v in 9.9f..10f)
    }
}

class TiltSlatMathTest {
    @org.junit.Test fun positionSpansFirstToLastPicture() {
        org.junit.Assert.assertEquals(0f, TiltMath.position(-30f, 4, 30f), 0.001f)
        org.junit.Assert.assertEquals(3f, TiltMath.position(30f, 4, 30f), 0.001f)
        org.junit.Assert.assertEquals(1.5f, TiltMath.position(0f, 4, 30f), 0.001f)
        org.junit.Assert.assertEquals(0f, TiltMath.position(10f, 1, 30f), 0f)
    }

    @org.junit.Test fun slatsStartLeftToRightAndAllFinishTogether() {
        org.junit.Assert.assertEquals(0f, TiltMath.slatProgress(0f, 0, 10), 0f)
        org.junit.Assert.assertEquals(1f, TiltMath.slatProgress(1f, 9, 10), 0f)
        val early = TiltMath.slatProgress(0.3f, 0, 10)
        val late = TiltMath.slatProgress(0.3f, 9, 10)
        org.junit.Assert.assertTrue(early > late)
    }
}
