package fi.okko.training_calculator.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MoveUuidTest {

    /** Pinned cross-language vector shared with the Go backend and webapp. */
    @Test
    fun derives_the_pinned_vector() {
        assertEquals("9d59e1dc-1e4a-3090-8a56-42ef279b760d", MoveUuid.derive("Barbell squat"))
        assertEquals("9d59e1dc-1e4a-3090-8a56-42ef279b760d", MoveUuid.derive("  BARBELL SQUAT  "))
    }
}
