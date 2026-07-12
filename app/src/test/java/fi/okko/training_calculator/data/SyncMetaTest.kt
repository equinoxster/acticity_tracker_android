package fi.okko.training_calculator.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncMetaTest {

    @Test
    fun name_key_lowercases_and_trims() {
        assertEquals("push up", SyncMeta.nameKey(" Push Up "))
        assertEquals("burpees", SyncMeta.nameKey("BURPEES"))
    }

    @Test
    fun started_at_key_is_decimal_string() {
        assertEquals("1720000000000", SyncMeta.startedAtKey(1720000000000L))
        assertEquals("0", SyncMeta.startedAtKey(0L))
    }

    @Test
    fun entity_constants_match_wire_contract() {
        assertEquals("move", SyncMeta.MOVE)
        assertEquals("workout_template", SyncMeta.WORKOUT_TEMPLATE)
        assertEquals("hiit_template", SyncMeta.HIIT_TEMPLATE)
        assertEquals("workout", SyncMeta.WORKOUT)
        assertEquals("hiit_workout", SyncMeta.HIIT_WORKOUT)
        assertEquals("regime_template", SyncMeta.REGIME_TEMPLATE)
        assertEquals("active_regime", SyncMeta.ACTIVE_REGIME)
        assertEquals("active", SyncMeta.ACTIVE_REGIME_KEY)
        assertEquals("body_weight", SyncMeta.BODY_WEIGHT)
        assertEquals("run_workout", SyncMeta.RUN_WORKOUT)
    }
}
