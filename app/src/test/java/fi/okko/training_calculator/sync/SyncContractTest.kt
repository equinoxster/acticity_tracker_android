package fi.okko.training_calculator.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncContractTest {

    private fun fullDataset() = SyncDataset(
        moves = listOf(
            SyncMoveDto(
                uuid = "9d59e1dc-1e4a-3090-8a56-42ef279b760d",
                name = "Squat", movementHeight = "LOWER", movementGroup = "LEGS",
                weightNote = "barbell", isEnabled = true, laterality = "BILATERAL",
                trackingMode = "WEIGHT", updatedAt = 101, youtubeUrl = "https://youtu.be/CayG6UYqL8g"
            )
        ),
        workoutTemplates = listOf(
            SyncTemplateDto(
                name = "Leg day", createdAt = 50, updatedAt = 102,
                entries = listOf(
                    SyncTemplateEntryDto(
                        moveName = "Squat", moveIdx = 1, setNo = 1,
                        reps = 5, weight = 100.0, durationSeconds = 0
                    )
                )
            )
        ),
        hiitTemplates = listOf(
            SyncHiitTemplateDto(
                name = "Sprints", warmupSeconds = 60, cooldownSeconds = 30,
                createdAt = 51, updatedAt = 103,
                rounds = listOf(
                    SyncHiitRoundDto(roundIndex = 1, moveName = "Sprint", activitySeconds = 30, restSeconds = 15)
                )
            )
        ),
        workouts = listOf(
            SyncWorkoutDto(
                startedAt = 1000, endedAt = 2000, durationSeconds = 1, updatedAt = 104,
                entries = listOf(
                    SyncWorkoutEntryDto(
                        moveName = "Squat",
                        moveUuid = "9d59e1dc-1e4a-3090-8a56-42ef279b760d", moveIdx = 1, setNo = 1, reps = 5,
                        weight = 100.0, performedAt = 1500, side = "BOTH", durationSeconds = 0
                    )
                )
            )
        ),
        hiitWorkouts = listOf(
            SyncHiitWorkoutDto(
                startedAt = 3000, endedAt = 4000, durationSeconds = 1,
                warmupSeconds = 60, cooldownSeconds = 30, roundCount = 1,
                totalActivitySeconds = 30, totalRestSeconds = 15,
                templateName = "Sprints", updatedAt = 105,
                phases = listOf(
                    SyncHiitPhaseDto(phaseIndex = 1, phaseType = "WARMUP", roundIndex = null, moveName = null, durationSeconds = 60),
                    SyncHiitPhaseDto(phaseIndex = 2, phaseType = "WORK", roundIndex = 1, moveName = "Sprint", durationSeconds = 30)
                )
            )
        ),
        regimeTemplates = listOf(
            SyncRegimeTemplateDto(
                name = "Block", totalLoops = 4, loopGapDays = 2, createdAt = 52, updatedAt = 106,
                slots = listOf(
                    SyncRegimeSlotDto(slotIndex = 0, kind = "STRENGTH", templateName = "Leg day", gapDays = 1)
                )
            )
        ),
        activeRegime = SyncActiveRegimeDto(
            name = "Block", totalLoops = 4, loopGapDays = 2, startedAt = 5000,
            currentLoop = 1, currentSlotIndex = 1, currentSlotDueAt = 6000,
            status = "ACTIVE", updatedAt = 107,
            slots = listOf(
                SyncRegimeSlotDto(slotIndex = 0, kind = "STRENGTH", templateName = "Leg day", gapDays = 1)
            ),
            log = listOf(
                SyncRegimeLogDto(
                    loopNo = 1, slotIndex = 0, fulfilledKind = "STRENGTH",
                    workoutStartedAt = 1000, hiitWorkoutStartedAt = null,
                    fulfilledTemplateName = "Leg day", label = "Leg day", completedAt = 2000
                )
            )
        ),
        runWorkouts = listOf(
            SyncRunWorkoutDto(
                startedAt = 1720002000000,
                endedAt = 1720003800000,
                activityType = "running",
                routeTag = "lake loop",
                distanceM = 5210.4,
                durationS = 1712,
                avgPaceSPerKm = 328.6,
                maxSpeedMps = 4.9,
                splits = listOf(SyncRunSplitDto(km = 1, seconds = 331)),
                points = listOf(
                    SyncRunPointDto(lat = 60.1699, lon = 24.9384, t = 1720002000000),
                    SyncRunPointDto(lat = 60.171, lon = 24.94, t = 1720002060000)
                ),
                updatedAt = 1720000000002
            ),
            SyncRunWorkoutDto(
                startedAt = 1720005000000,
                endedAt = 1720005600000,
                activityType = "walking",
                routeTag = "",
                distanceM = 900.0,
                durationS = 600,
                avgPaceSPerKm = null,
                maxSpeedMps = 2.1,
                splits = emptyList(),
                points = emptyList(),
                updatedAt = 1720000000003
            )
        ),
        bodyWeights = listOf(
            SyncBodyWeightDto(date = "2026-07-10", grams = 84600, updatedAt = 1720000000001)
        ),
        profile = SyncProfileDto(heightCm = 178, updatedAt = 1720000000004),
        bloodPressures = listOf(
            SyncBloodPressureDto(
                date = "2026-07-10", slot = "morning",
                systolic = 128, diastolic = 82, pulse = 65, updatedAt = 1720000000005
            ),
            SyncBloodPressureDto(
                date = "2026-07-10", slot = "evening",
                systolic = 125, diastolic = 80, pulse = null, updatedAt = 1720000000006
            )
        ),
        runRecords = listOf(
            SyncRunRecordDto(distanceKm = 5, seconds = 1591, runStartedAt = 1720005000000, updatedAt = 1720000000009)
        ),
        bodyGirths = listOf(
            SyncBodyGirthDto(date = "2026-07-10", kind = "waist", mm = 940, updatedAt = 1720000000007),
            SyncBodyGirthDto(date = "2026-07-10", kind = "chest", mm = 1010, updatedAt = 1720000000008)
        ),
        tombstones = listOf(
            SyncTombstoneDto(entity = "workout", key = "999", deletedAt = 108)
        )
    )

    @Test
    fun full_dataset_round_trips_through_json() {
        val original = fullDataset()
        val parsed = parseSyncDataset(JSONObject(original.toJson().toString()))
        assertEquals(original, parsed)
    }

    @Test
    fun v1_payload_parses_with_defaults() {
        val v1 = """
            {
              "moves":[{"name":"Push Up","movement_height":"UPPER","movement_group":"PUSH",
                        "weight_note":"BW","is_enabled":true,"laterality":"UNILATERAL"}],
              "workout_templates":[],
              "hiit_templates":[],
              "workouts":[{"started_at":1,"ended_at":2,"duration_seconds":1,
                           "entries":[{"move_name":"Push Up","move_idx":1,"set_no":1,
                                       "reps":10,"weight":0.0,"performed_at":1,"side":"BOTH"}]}],
              "hiit_workouts":[]
            }
        """.trimIndent()
        val parsed = parseSyncDataset(JSONObject(v1))
        assertEquals(1, parsed.moves.size)
        assertEquals(0L, parsed.moves[0].updatedAt)
        assertEquals("", parsed.moves[0].trackingMode)
        assertEquals(0, parsed.workouts[0].entries[0].durationSeconds)
        assertNull(parsed.activeRegime)
        assertTrue(parsed.regimeTemplates.isEmpty())
        assertTrue(parsed.tombstones.isEmpty())
    }

    @Test
    fun active_regime_serializes_as_json_null_when_absent() {
        val json = fullDataset().copy(activeRegime = null).toJson()
        assertTrue(json.isNull("active_regime"))
        assertNull(parseSyncDataset(JSONObject(json.toString())).activeRegime)
    }

    @Test
    fun lww_replace_requires_strictly_newer() {
        assertTrue(lwwShouldReplace(localUpdatedAt = null, incomingUpdatedAt = 0))
        assertTrue(lwwShouldReplace(localUpdatedAt = 100, incomingUpdatedAt = 101))
        assertFalse(lwwShouldReplace(localUpdatedAt = 100, incomingUpdatedAt = 100))
        assertFalse(lwwShouldReplace(localUpdatedAt = 100, incomingUpdatedAt = 99))
    }

    @Test
    fun tombstone_wins_only_when_strictly_newer() {
        assertTrue(tombstoneWins(deletedAt = 101, itemUpdatedAt = 100))
        assertFalse(tombstoneWins(deletedAt = 100, itemUpdatedAt = 100))
        assertFalse(tombstoneWins(deletedAt = 99, itemUpdatedAt = 100))
    }

    @Test
    fun null_phase_fields_are_omitted_not_null() {
        val json = fullDataset().toJson().toString()
        assertFalse(json.contains("\"round_index\":null"))
        assertFalse(json.contains("\"move_name\":null"))
    }

    @Test
    fun missing_run_workouts_array_parses_to_empty_list() {
        val parsed = parseSyncDataset(JSONObject("{}"))
        assertEquals(emptyList<SyncRunWorkoutDto>(), parsed.runWorkouts)
    }

    @Test
    fun missing_body_weights_array_parses_to_empty_list() {
        val parsed = parseSyncDataset(JSONObject("{}"))
        assertEquals(emptyList<SyncBodyWeightDto>(), parsed.bodyWeights)
    }

}
