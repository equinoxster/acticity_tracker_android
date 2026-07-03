package fi.okko.training_calculator.sync

import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.WorkoutEntryItem
import org.junit.Assert.assertEquals
import org.junit.Test

class RestApiSyncServiceTest {

    @Test
    fun workout_entry_json_includes_all_synced_fields_including_side() {
        val entry = WorkoutEntryItem(
            entryId = 7L,
            moveIdx = 2,
            setNo = 3,
            moveId = 42L,
            moveName = "Bulgarian Split Squat",
            reps = 8,
            weight = 24.5,
            performedAtMillis = 1717000050000L,
            side = MoveSide.LEFT,
            durationSeconds = 0,
            trackingMode = TrackingMode.WEIGHT
        )

        val json = RestApiSyncService.workoutEntryJson(entry)

        assertEquals("Bulgarian Split Squat", json.getString("move_name"))
        assertEquals(2, json.getInt("move_idx"))
        assertEquals(3, json.getInt("set_no"))
        assertEquals(8, json.getInt("reps"))
        assertEquals(24.5, json.getDouble("weight"), 0.0)
        assertEquals(1717000050000L, json.getLong("performed_at"))
        assertEquals("LEFT", json.getString("side"))
        assertEquals(0, json.getInt("duration_seconds"))
    }

    @Test
    fun workout_entry_json_serializes_time_tracked_bilateral_entry() {
        val entry = WorkoutEntryItem(
            entryId = 1L,
            moveIdx = 1,
            setNo = 1,
            moveId = 5L,
            moveName = "Plank",
            reps = 0,
            weight = 0.0,
            performedAtMillis = 1717000000000L,
            side = MoveSide.BOTH,
            durationSeconds = 45,
            trackingMode = TrackingMode.TIME
        )

        val json = RestApiSyncService.workoutEntryJson(entry)

        assertEquals("BOTH", json.getString("side"))
        assertEquals(45, json.getInt("duration_seconds"))
        assertEquals(0, json.getInt("reps"))
        assertEquals(0.0, json.getDouble("weight"), 0.0)
    }
}
