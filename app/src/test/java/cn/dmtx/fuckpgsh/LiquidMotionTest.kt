package cn.dmtx.fuckpgsh

import org.junit.Assert.*
import org.junit.Test

class LiquidMotionTest {
    @Test fun followsFingerAndReversesAtCommonRefreshRates() {
        for (hz in listOf(60,90,120)) {
            val motion = Spring()
            val dt = 1f/hz
            motion.target = 2f
            repeat(hz/10) { motion.step(dt,68f,.94f) }
            assertEquals(2f,motion.value,.03f)
            motion.target = 0f
            repeat(hz/10) { motion.step(dt,68f,.94f) }
            assertEquals(0f,motion.value,.03f)
        }
    }

    @Test fun releaseSettlesAfterAStalledFrame() {
        val motion = Spring().apply { target=1f; value=.6f; velocity=9f }
        motion.step(.045f,24f,.78f)
        repeat(60) { motion.step(1f/60f,24f,.78f) }
        assertEquals(1f,motion.value,0f)
        assertEquals(0f,motion.velocity,0f)
    }
}
