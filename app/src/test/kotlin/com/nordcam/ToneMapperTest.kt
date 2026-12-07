package com.nordcam

import com.nordcam.processing.ToneMapper
import org.junit.Assert.*
import org.junit.Test

class ToneMapperTest {
    @Test fun monotonic() {
        var prev = -1f; var x = 0f
        while (x <= 4f) { val y = ToneMapper.curve(x); assertTrue("x=$x", y >= prev); prev = y; x += 0.01f }
    }
    @Test fun boundsAndBlackPoint() {
        val p = ToneMapper.Params()
        assertEquals(p.blackPoint, ToneMapper.curve(0f, p), 1e-6f)
        assertTrue(ToneMapper.curve(4f, p) < 1f)
    }
    @Test fun shadowLiftRaisesDarks() {
        val flat = ToneMapper.Params(shadowLift = 0f, contrast = 0f)
        val lift = ToneMapper.Params(shadowLift = 0.3f, contrast = 0f)
        assertTrue(ToneMapper.curve(0.1f, lift) > ToneMapper.curve(0.1f, flat))
    }
    @Test fun srgbRoundTrip() {
        for (v in listOf(0.01f, 0.2f, 0.5f, 0.9f))
            assertEquals(v, ToneMapper.linearToSrgb(ToneMapper.srgbToLinear(v)), 1e-4f)
    }
}
