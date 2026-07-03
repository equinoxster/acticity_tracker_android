package fi.okko.training_calculator.workout

import org.junit.Assert.assertEquals
import org.junit.Test

class HiitTimerTest {

    @Test
    fun `one exact second elapses as one tick`() {
        assertEquals(1, HiitTimer.elapsedWholeSeconds(fromMillis = 0L, toMillis = 1000L))
    }

    @Test
    fun `sub-second interval produces no tick`() {
        assertEquals(0, HiitTimer.elapsedWholeSeconds(fromMillis = 0L, toMillis = 999L))
    }

    @Test
    fun `late delay resumption catches up whole seconds only`() {
        // delay(1000) overslept to 3.2s: three ticks now, 200ms carried by the anchor.
        assertEquals(3, HiitTimer.elapsedWholeSeconds(fromMillis = 0L, toMillis = 3200L))
    }

    @Test
    fun `long process freeze catches up the full gap`() {
        val fiveMinutes = 5L * 60L * 1000L
        assertEquals(300, HiitTimer.elapsedWholeSeconds(fromMillis = 0L, toMillis = fiveMinutes))
    }

    @Test
    fun `backwards clock reading is clamped to zero`() {
        assertEquals(0, HiitTimer.elapsedWholeSeconds(fromMillis = 2000L, toMillis = 1000L))
    }
}
