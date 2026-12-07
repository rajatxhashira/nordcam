package com.nordcam

import com.nordcam.camera.BurstPlanner
import org.junit.Assert.*
import org.junit.Test

class BurstPlannerTest {
    private fun plan(night: Boolean) = BurstPlanner.plan(10_000_000, 200, 100_000, 1_000_000_000, 50, 6400, night)

    @Test fun exactlyOneReference() = assertEquals(1, plan(false).count { it.isReference })
    @Test fun shortFramesAreShorter() {
        val p = plan(false); assertTrue(p[0].exposureNs < p[2].exposureNs)
    }
    @Test fun longFrameIsBrighter() {
        val p = plan(false); assertTrue(p[4].exposureNs.toDouble() * p[4].iso > p[2].exposureNs.toDouble() * p[2].iso)
    }
    @Test fun withinSensorLimits() {
        for (n in listOf(true, false)) plan(n).forEach {
            assertTrue(it.exposureNs in 100_000..1_000_000_000); assertTrue(it.iso in 50..6400)
        }
    }
    @Test fun nightUsesEightFrames() = assertEquals(8, plan(true).size)
}
