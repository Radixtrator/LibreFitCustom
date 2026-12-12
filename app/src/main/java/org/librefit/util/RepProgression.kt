/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.util

import org.librefit.db.entity.Set
import org.librefit.models.RepRange

/**
 * Double progression helper. With a [RepRange] configured on an exercise, the repetitions climb by
 * [RepRange.step] after every successful session, refer to [WeightProgression.isSessionSuccessful],
 * and once a session at [RepRange.max] succeeds the next one starts over at [RepRange.min] with the
 * load raised by the weight increment of the exercise. A session that is not successful is
 * repeated with the same repetitions and load.
 *
 * For example a range of 8 to 12 with a step of 2 plans 8, 10, 12, then 8 again with more weight.
 */
object RepProgression {

    /**
     * What the next session of an exercise is planned for.
     *
     * @property reps The repetitions to plan for every set.
     * @property raiseLoad Whether the load goes up by the weight increment of the exercise.
     */
    data class Plan(val reps: Int, val raiseLoad: Boolean)

    /**
     * The repetitions a session was planned for, i.e. the fewest repetitions among its sets that
     * were completed without being marked as failed. An AMRAP set counts for its target, since
     * going past it is not what the session was planned for. Failed sets are left out, as they
     * fell short of the plan. Returns `null` when no set tells the plan.
     */
    fun plannedReps(sets: List<Set>): Int? {
        return sets
            .filter { it.completed && !it.failed }
            .map { if (it.isAmrap && it.targetReps > 0) it.targetReps else it.reps }
            .filter { it > 0 }
            .minOrNull()
    }

    /**
     * Returns the plan of the session following [previousSets], or `null` when [range] is not
     * active or the previous session does not tell which repetitions it was planned for.
     */
    fun nextPlan(range: RepRange, previousSets: List<Set>): Plan? {
        if (!range.isActive) return null

        val previous = plannedReps(previousSets)?.coerceIn(range.min, range.max) ?: return null

        if (!WeightProgression.isSessionSuccessful(previousSets)) {
            return Plan(reps = previous, raiseLoad = false)
        }

        if (previous >= range.max) return Plan(reps = range.min, raiseLoad = true)

        val step = range.step.coerceAtLeast(1)
        return Plan(reps = (previous + step).coerceAtMost(range.max), raiseLoad = false)
    }
}
