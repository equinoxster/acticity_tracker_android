package fi.okko.training_calculator.hiit

import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.HiitTemplateRound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HiitSessionEngineTest {

    private fun phase(
        type: HiitPhaseType,
        duration: Int,
        round: Int? = null,
        moveName: String? = null,
        moveId: Long? = null
    ) = HiitPhasePlan(type, round, moveId, moveName, duration)

    private fun engine(phases: List<HiitPhasePlan>) =
        HiitSessionEngine(
            workoutId = 7L,
            templateId = 3L,
            templateName = "Intervals",
            startedAtMillis = 1000L,
            phases = phases
        )

    private val twoRoundPlan = listOf(
        phase(HiitPhaseType.WARMUP, 10, moveName = "Warmup"),
        phase(HiitPhaseType.WORK, 20, round = 1, moveName = "Burpees", moveId = 1L),
        phase(HiitPhaseType.REST, 10, round = 1, moveName = "Burpees", moveId = 1L),
        phase(HiitPhaseType.WORK, 20, round = 2, moveName = "Squats", moveId = 2L),
        phase(HiitPhaseType.COOLDOWN, 10, moveName = "Cooldown")
    )

    @Test
    fun initial_state_reflects_first_phase_and_totals() {
        val state = engine(twoRoundPlan).state()
        assertEquals(HiitSessionStatus.RUNNING, state.status)
        assertEquals(7L, state.workoutId)
        assertEquals(HiitPhaseType.WARMUP, state.phaseType)
        assertEquals(10, state.phaseRemainingSeconds)
        assertEquals(70, state.totalRemainingSeconds)
        assertEquals("Burpees", state.nextMoveName)
        assertEquals(HiitPhaseType.WORK, state.nextPhaseType)
        assertEquals("Burpees", state.nextPhaseMoveName)
        assertEquals(20, state.nextPhaseDurationSeconds)
        assertEquals(2, state.roundCount)
        assertNull(state.roundIndex)
    }

    @Test
    fun tick_counts_down_without_cues_above_three_seconds() {
        val e = engine(twoRoundPlan)
        val cues = e.tick()
        assertTrue(cues.isEmpty())
        assertEquals(9, e.state().phaseRemainingSeconds)
        assertEquals(69, e.state().totalRemainingSeconds)
    }

    @Test
    fun countdown_ticks_fire_at_three_two_one() {
        val e = engine(listOf(phase(HiitPhaseType.WORK, 5, round = 1, moveName = "Burpees")))
        assertTrue(e.tick().isEmpty())                                    // 5 -> 4
        assertEquals(listOf(HiitCueEvent.CountdownTick), e.tick())        // 4 -> 3
        assertEquals(listOf(HiitCueEvent.CountdownTick), e.tick())        // 3 -> 2
        assertEquals(listOf(HiitCueEvent.CountdownTick), e.tick())        // 2 -> 1
    }

    @Test
    fun phase_boundary_fires_distinct_phase_change_cue_and_loads_next_phase() {
        val e = engine(
            listOf(
                phase(HiitPhaseType.WORK, 1, round = 1, moveName = "Burpees"),
                phase(HiitPhaseType.REST, 10, round = 1, moveName = "Burpees")
            )
        )
        val cues = e.tick()                                               // 1 -> 0: boundary
        assertEquals(listOf(HiitCueEvent.PhaseChange), cues)
        assertEquals(HiitPhaseType.REST, e.state().phaseType)
        assertEquals(10, e.state().phaseRemainingSeconds)
        assertFalse(e.isFinished)
    }

    @Test
    fun final_boundary_fires_finished_cue_and_further_ticks_are_noops() {
        val e = engine(listOf(phase(HiitPhaseType.WORK, 2, round = 1, moveName = "Burpees")))
        e.tick()                                                          // 2 -> 1 (tick cue)
        assertEquals(listOf(HiitCueEvent.Finished), e.tick())             // 1 -> 0: session over
        assertTrue(e.isFinished)
        assertEquals(0, e.state().totalRemainingSeconds)
        assertTrue(e.tick().isEmpty())
        assertTrue(e.isFinished)
    }

    @Test
    fun total_remaining_decrements_continuously_across_phase_boundaries() {
        val e = engine(
            listOf(
                phase(HiitPhaseType.WORK, 2, round = 1, moveName = "A"),
                phase(HiitPhaseType.WORK, 3, round = 2, moveName = "B")
            )
        )
        e.tick()
        e.tick()                                                          // crosses boundary
        assertEquals(3, e.state().totalRemainingSeconds)
        assertEquals(3, e.state().phaseRemainingSeconds)
    }

    @Test
    fun elapsed_phase_plans_truncate_current_phase_to_elapsed_seconds() {
        val e = engine(twoRoundPlan)
        repeat(13) { e.tick() }   // warmup(10) done, 3s into first work phase
        val elapsed = e.elapsedPhasePlans()
        assertEquals(2, elapsed.size)
        assertEquals(10, elapsed[0].durationSeconds)
        assertEquals(HiitPhaseType.WORK, elapsed[1].phaseType)
        assertEquals(3, elapsed[1].durationSeconds)
    }

    @Test
    fun elapsed_phase_plans_drop_current_phase_when_nothing_elapsed() {
        val e = engine(twoRoundPlan)
        repeat(10) { e.tick() }   // exactly at warmup -> work boundary
        val elapsed = e.elapsedPhasePlans()
        assertEquals(1, elapsed.size)
        assertEquals(HiitPhaseType.WARMUP, elapsed[0].phaseType)
    }

    @Test
    fun elapsed_phase_plans_return_full_plan_when_finished() {
        val e = engine(listOf(phase(HiitPhaseType.WORK, 1, round = 1, moveName = "A")))
        e.tick()
        assertEquals(1, e.elapsedPhasePlans().size)
        assertEquals(1, e.elapsedPhasePlans()[0].durationSeconds)
    }

    @Test
    fun fast_forward_lands_in_the_correct_phase() {
        val e = engine(twoRoundPlan)
        e.fastForward(15)         // warmup(10) + 5s of work #1
        val state = e.state()
        assertEquals(HiitPhaseType.WORK, state.phaseType)
        assertEquals(15, state.phaseRemainingSeconds)
        assertEquals(55, state.totalRemainingSeconds)
    }

    @Test
    fun fast_forward_past_the_end_finishes_and_stops() {
        val e = engine(twoRoundPlan)
        e.fastForward(1000)
        assertTrue(e.isFinished)
        assertEquals(0, e.state().totalRemainingSeconds)
    }

    @Test
    fun next_move_preview_prefers_future_work_then_cooldown() {
        val e = engine(twoRoundPlan)
        repeat(30) { e.tick() }   // warmup + work#1 done, at start of rest
        assertEquals("Squats", e.state().nextMoveName)
        repeat(30) { e.tick() }   // in cooldown now
        assertNull(e.state().nextMoveName)
    }

    @Test
    fun state_with_terminal_status_carries_ids_for_bookkeeping() {
        val e = engine(twoRoundPlan)
        val state = e.state(HiitSessionStatus.FINISHED)
        assertEquals(HiitSessionStatus.FINISHED, state.status)
        assertEquals(7L, state.workoutId)
    }

    @Test
    fun build_hiit_phase_plans_skips_zero_duration_warmup_cooldown_and_rest() {
        val rounds = listOf(
            HiitTemplateRound(roundIndex = 1, moveId = 1L, moveName = "Burpees", activitySeconds = 30, restSeconds = 15),
            HiitTemplateRound(roundIndex = 2, moveId = 2L, moveName = "Squats", activitySeconds = 30, restSeconds = 0)
        )
        val phases = buildHiitPhasePlans(warmupSeconds = 0, rounds = rounds, cooldownSeconds = 0)
        assertEquals(3, phases.size)
        assertEquals(HiitPhaseType.WORK, phases[0].phaseType)
        assertEquals(HiitPhaseType.REST, phases[1].phaseType)
        assertEquals(HiitPhaseType.WORK, phases[2].phaseType)
    }

    @Test
    fun build_hiit_phase_plans_includes_warmup_rests_and_cooldown() {
        val rounds = listOf(
            HiitTemplateRound(roundIndex = 1, moveId = 1L, moveName = "Burpees", activitySeconds = 30, restSeconds = 15)
        )
        val phases = buildHiitPhasePlans(warmupSeconds = 60, rounds = rounds, cooldownSeconds = 45)
        assertEquals(
            listOf(HiitPhaseType.WARMUP, HiitPhaseType.WORK, HiitPhaseType.REST, HiitPhaseType.COOLDOWN),
            phases.map { it.phaseType }
        )
        assertEquals("Warmup", phases.first().moveName)
        assertEquals("Cooldown", phases.last().moveName)
    }
}
