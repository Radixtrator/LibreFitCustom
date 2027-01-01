/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.ui.models

import kotlinx.collections.immutable.toImmutableList
import org.librefit.enums.SetMode
import org.librefit.enums.userPreferences.UnitSystem
import org.librefit.models.Weight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PebbleWorkoutStatusTest {

    private fun exercise(
        id: Long,
        name: String = "Exercise $id",
        mode: SetMode = SetMode.LOAD,
        sets: List<UiSet>
    ) = UiExerciseWithSets(
        exercise = UiExercise(id = id, setMode = mode),
        sets = sets.toImmutableList(),
        exerciseDC = UiExerciseDC(name = name)
    )

    private fun set(
        id: Long,
        loadInKilograms: Double = 0.0,
        reps: Int = 0,
        completed: Boolean = false,
        elapsedTime: Int = 0
    ) = UiSet(
        id = id,
        load = Weight.kilograms(loadInKilograms),
        reps = reps,
        completed = completed,
        elapsedTime = elapsedTime
    )

    @Test
    fun `the current set is the first one not completed`() {
        val exercises = listOf(
            exercise(1, sets = listOf(set(11, completed = true), set(12), set(13)))
        )

        assertEquals(12L, exercises.currentSet()?.set?.id)
        assertEquals(1, exercises.currentSet()?.setIndex)
    }

    @Test
    fun `the current set moves on to the next exercise once the first is done`() {
        val exercises = listOf(
            exercise(1, sets = listOf(set(11, completed = true))),
            exercise(2, sets = listOf(set(21)))
        )

        assertEquals(2L, exercises.currentSet()?.exercise?.exercise?.id)
        assertEquals(21L, exercises.currentSet()?.set?.id)
    }

    @Test
    fun `there is no current set once every set is completed`() {
        val exercises = listOf(exercise(1, sets = listOf(set(11, completed = true))))

        assertNull(exercises.currentSet())
    }

    @Test
    fun `the last completed set is the last one of the workout order`() {
        val exercises = listOf(
            exercise(1, sets = listOf(set(11, completed = true), set(12, completed = true))),
            exercise(2, sets = listOf(set(21, completed = true), set(22)))
        )

        assertEquals(21L, exercises.lastCompletedSetId())
    }

    @Test
    fun `there is no completed set to take back before any set is done`() {
        val exercises = listOf(exercise(1, sets = listOf(set(11), set(12))))

        assertNull(exercises.lastCompletedSetId())
    }

    @Test
    fun `the status shows the exercise, its load and reps and which set it is`() {
        val exercises = listOf(
            exercise(
                1,
                name = "Bench Press",
                sets = listOf(
                    set(11, loadInKilograms = 60.0, reps = 8, completed = true),
                    set(12, loadInKilograms = 62.5, reps = 6),
                    set(13, loadInKilograms = 62.5, reps = 6)
                )
            )
        )

        val status = exercises.pebbleStatus(
            unitSystem = UnitSystem.METRIC,
            restSeconds = 75,
            restTotal = 90
        )

        assertEquals("Bench Press", status.exerciseName)
        assertEquals("62.5 kg", status.weightText)
        assertEquals(6, status.reps)
        assertFalse(status.isDuration)
        assertEquals(2, status.setNumber)
        assertEquals(3, status.totalSets)
        assertEquals(75, status.restSeconds)
        assertEquals(90, status.restTotal)
        assertEquals(12L, status.currentSetId)
        assertEquals(PebbleWorkoutStatus.STATE_RUNNING, status.stateCode)
    }

    @Test
    fun `the load is shown in pounds when the user chose them`() {
        val exercises = listOf(
            exercise(
                1,
                sets = listOf(
                    set(11, loadInKilograms = Weight.pounds(135.0).inKilograms, reps = 5)
                )
            )
        )

        val status = exercises.pebbleStatus(unitSystem = UnitSystem.IMPERIAL)

        assertEquals("135 lb", status.weightText)
    }

    @Test
    fun `a bodyweight exercise has no load to show`() {
        val exercises = listOf(
            exercise(1, mode = SetMode.BODYWEIGHT, sets = listOf(set(11, reps = 10)))
        )

        val status = exercises.pebbleStatus(unitSystem = UnitSystem.METRIC)

        assertEquals("", status.weightText)
        assertEquals(10, status.reps)
    }

    @Test
    fun `a timed set carries its seconds instead of repetitions`() {
        val exercises = listOf(
            exercise(1, mode = SetMode.DURATION, sets = listOf(set(11, elapsedTime = 45)))
        )

        val status = exercises.pebbleStatus(unitSystem = UnitSystem.METRIC)

        assertTrue(status.isDuration)
        assertEquals(45, status.reps)
    }

    @Test
    fun `a workout whose sets are all completed is finished`() {
        val exercises = listOf(exercise(1, sets = listOf(set(11, completed = true))))

        val status = exercises.pebbleStatus(unitSystem = UnitSystem.METRIC, restSeconds = 30)

        assertTrue(status.active)
        assertTrue(status.finished)
        assertEquals(PebbleWorkoutStatus.STATE_FINISHED, status.stateCode)
        assertNull(status.currentSetId)
        assertEquals(30, status.restSeconds)
    }

    @Test
    fun `a workout without exercises has nothing to show`() {
        val status = emptyList<UiExerciseWithSets>().pebbleStatus(unitSystem = UnitSystem.METRIC)

        assertFalse(status.active)
        assertEquals(PebbleWorkoutStatus.STATE_IDLE, status.stateCode)
        assertEquals("", status.exerciseName)
    }

    @Test
    fun `the first status is always sent`() {
        val status = PebbleWorkoutStatus.idle

        assertTrue(
            status.needsSending(previous = null, previousSentAtMillis = 0L, nowMillis = 1_000L)
        )
    }

    @Test
    fun `the rest ticking down is no reason to send anything`() {
        // The watch counts the rest down on its own, one second less is the same rest
        val sent = PebbleWorkoutStatus(active = true, restSeconds = 90, restTotal = 90)
        val nextSecond = sent.copy(restSeconds = 89)

        assertFalse(
            nextSecond.needsSending(
                previous = sent,
                previousSentAtMillis = 0L,
                nowMillis = 1_000L
            )
        )
    }

    @Test
    fun `a rest that starts is sent`() {
        val resting = PebbleWorkoutStatus(active = true, restSeconds = 90, restTotal = 90)
        val onRest = PebbleWorkoutStatus.idle

        assertTrue(resting.needsSending(onRest, previousSentAtMillis = 0L, nowMillis = 1_000L))
    }

    @Test
    fun `a rest that ends is sent`() {
        val resting = PebbleWorkoutStatus(active = true, restSeconds = 30, restTotal = 90)
        val over = resting.copy(restSeconds = 0, restTotal = 0)

        assertTrue(over.needsSending(resting, previousSentAtMillis = 0L, nowMillis = 1_000L))
    }

    @Test
    fun `a rest of a different length is sent`() {
        // Ten seconds added to a rest that had 80 left
        val sent = PebbleWorkoutStatus(active = true, restSeconds = 80, restTotal = 90)
        val lengthened = sent.copy(restSeconds = 90, restTotal = 100)

        assertTrue(lengthened.needsSending(sent, previousSentAtMillis = 0L, nowMillis = 1_000L))
    }

    @Test
    fun `another set or exercise is sent`() {
        val sent = PebbleWorkoutStatus(
            active = true,
            exerciseName = "Bench Press",
            weightText = "60 kg",
            reps = 8,
            setNumber = 1,
            totalSets = 3,
            currentSetId = 11L
        )

        assertTrue(sent.copy(setNumber = 2, currentSetId = 12L).needsSending(sent, 0L, 1_000L))
        assertTrue(sent.copy(weightText = "62.5 kg").needsSending(sent, 0L, 1_000L))
        assertTrue(sent.copy(reps = 7).needsSending(sent, 0L, 1_000L))
        assertTrue(sent.copy(finished = true).needsSending(sent, 0L, 1_000L))
    }
}
