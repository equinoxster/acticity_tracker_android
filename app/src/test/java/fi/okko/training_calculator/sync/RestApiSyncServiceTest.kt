package fi.okko.training_calculator.sync

import fi.okko.training_calculator.data.Laterality
import fi.okko.training_calculator.data.MoveItem
import fi.okko.training_calculator.data.MoveSide
import fi.okko.training_calculator.data.MovementGroup
import fi.okko.training_calculator.data.MovementHeight
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.WorkoutEntryItem
import org.json.JSONObject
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

    @Test
    fun opt_string_or_default_returns_fallback_for_json_null_value() {
        val json = JSONObject("""{"name": null}""")

        assertEquals("fallback", RestApiSyncService.optStringOrDefault(json, "name", "fallback"))
        assertEquals("", RestApiSyncService.optStringOrDefault(json, "name"))
    }

    @Test
    fun opt_string_or_default_returns_fallback_for_absent_key() {
        val json = JSONObject("{}")

        assertEquals("BOTH", RestApiSyncService.optStringOrDefault(json, "side", "BOTH"))
        assertEquals("", RestApiSyncService.optStringOrDefault(json, "side"))
    }

    @Test
    fun opt_string_or_default_returns_present_value() {
        val json = JSONObject("""{"name": "Squat"}""")

        assertEquals("Squat", RestApiSyncService.optStringOrDefault(json, "name", "fallback"))
    }

    @Test
    fun move_json_includes_all_synced_fields() {
        val move = MoveItem(
            id = 3L,
            name = "Pistol Squat",
            isEnabled = false,
            isUsed = true,
            weightNote = "bodyweight",
            movementHeight = MovementHeight.LOWER,
            movementGroup = MovementGroup.LEGS,
            laterality = Laterality.UNILATERAL,
            trackingMode = TrackingMode.TIME
        )

        val json = RestApiSyncService.moveJson(move)

        assertEquals("Pistol Squat", json.getString("name"))
        assertEquals("LOWER", json.getString("movement_height"))
        assertEquals("LEGS", json.getString("movement_group"))
        assertEquals("bodyweight", json.getString("weight_note"))
        assertEquals(false, json.getBoolean("is_enabled"))
        assertEquals("UNILATERAL", json.getString("laterality"))
        assertEquals("TIME", json.getString("tracking_mode"))
    }
}
