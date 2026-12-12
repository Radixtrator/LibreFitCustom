/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.ui.models

import kotlinx.collections.immutable.toImmutableList
import org.librefit.db.entity.Set
import org.librefit.db.relations.ExerciseWithSets
import org.librefit.enums.SetMode
import org.librefit.util.RepProgression
import org.librefit.util.WeightProgression

/**
 * Fills the sets of an exercise about to be trained with what was done in its [previous] session,
 * set by set, so a workout starts where the last one left off:
 *
 * - The load is the one lifted last time, raised by [WeightProgression] when every set of that
 *   session was completed without being marked as failed. Doubling the planned repetitions of an
 *   AMRAP set doubles the raise, refer to [WeightProgression.incrementMultiplier].
 * - The repetitions and the duration are the ones performed last time. An AMRAP set is planned for
 *   its target instead, and a set that was failed last time keeps the repetitions it is planned
 *   for, since what was reached then is not a plan to repeat.
 * - A set that was AMRAP last time stays AMRAP, with the same target, so the flag is remembered
 *   for the exercise even when it was set during the workout rather than in the routine.
 *
 * - With an active [org.librefit.models.RepRange] every set is planned for the repetitions chosen
 *   by [RepProgression.nextPlan] instead, and the load goes up only when the top of the range was
 *   completed last time.
 *
 * A set is left as it is when the previous session has no completed set at its position (apart
 * from the repetitions of a rep range), when the exercise was trained with another [SetMode] back
 * then, or when [shouldPrefill] rejects it.
 */
fun UiExerciseWithSets.prefilledFrom(
    previous: ExerciseWithSets?,
    shouldPrefill: (UiSet) -> Boolean = { true }
): UiExerciseWithSets {
    if (previous == null || previous.exercise.setMode != exercise.setMode) return this

    val repPlan = RepProgression.nextPlan(exercise.repRange, previous.sets)
    // With a rep range the load goes up only when the top of the range has been completed
    val sessionSuccessful = repPlan?.raiseLoad ?: WeightProgression.isSessionSuccessful(previous.sets)
    val incrementMultiplier = WeightProgression.incrementMultiplier(previous.sets)

    return copy(
        sets = sets.mapIndexed { index, set ->
            if (!shouldPrefill(set)) return@mapIndexed set

            val previousSet = previous.sets.getOrNull(index)
            if (previousSet == null || !previousSet.completed) {
                // A set with nothing to carry over still follows the rep range
                return@mapIndexed if (repPlan != null && exercise.setMode != SetMode.DURATION) {
                    set.withPlannedReps(repPlan.reps)
                } else set
            }

            val load = WeightProgression.suggestedLoad(
                previousLoad = previousSet.load,
                increment = exercise.weightIncrement,
                sessionSuccessful = sessionSuccessful,
                incrementMultiplier = incrementMultiplier,
                decreasing = exercise.setMode == SetMode.ASSISTED_BODYWEIGHT
            ) ?: previousSet.load

            when (exercise.setMode) {
                SetMode.LOAD, SetMode.BODYWEIGHT_WITH_LOAD, SetMode.ASSISTED_BODYWEIGHT -> {
                    val planned = set.withAmrapFrom(previousSet)
                    if (repPlan != null) {
                        planned.withPlannedReps(repPlan.reps).copy(load = load)
                    } else {
                        planned.copy(load = load, reps = repsToPlan(planned, previousSet))
                    }
                }

                SetMode.BODYWEIGHT -> if (repPlan != null) {
                    set.withAmrapFrom(previousSet).withPlannedReps(repPlan.reps)
                } else {
                    set.copy(reps = repsToPlan(set, previousSet))
                }

                SetMode.DURATION -> set.copy(elapsedTime = previousSet.elapsedTime)
            }
        }.toImmutableList()
    )
}

/**
 * Keeps the AMRAP flag of [previousSet] on the set. A target already planned for the set wins over
 * the one of the previous session.
 */
private fun UiSet.withAmrapFrom(previousSet: Set): UiSet {
    if (!previousSet.isAmrap) return this
    return copy(
        isAmrap = true,
        targetReps = if (isAmrap && targetReps > 0) targetReps else previousSet.targetReps
    )
}

/**
 * Plans the set for [reps], the target of an AMRAP set included, refer to [RepProgression].
 */
private fun UiSet.withPlannedReps(reps: Int): UiSet =
    if (isAmrap) copy(reps = reps, targetReps = reps) else copy(reps = reps)

private fun repsToPlan(set: UiSet, previousSet: Set): Int = when {
    set.isAmrap -> if (set.targetReps > 0) set.targetReps else set.reps
    previousSet.failed -> set.reps
    else -> previousSet.reps
}
