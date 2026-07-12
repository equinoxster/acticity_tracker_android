package fi.okko.training_calculator.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RunRecordsTest {

    @Test
    fun best_window_is_the_fastest_consecutive_stretch() {
        val splits = listOf(300, 290, 310, 280, 285) // 5 km run
        assertEquals(280, RunRecords.bestWindowSeconds(splits, 1))
        assertEquals(875, RunRecords.bestWindowSeconds(splits, 3)) // 310+280+285
        assertEquals(1465, RunRecords.bestWindowSeconds(splits, 5))
        assertNull(RunRecords.bestWindowSeconds(splits, 10))
    }

    @Test
    fun parses_split_seconds_and_tolerates_garbage() {
        assertEquals(listOf(331, 340), RunRecords.parseSplitSeconds("""[{"km":1,"seconds":331},{"km":2,"seconds":340}]"""))
        assertEquals(emptyList<Int>(), RunRecords.parseSplitSeconds("not json"))
    }
}
