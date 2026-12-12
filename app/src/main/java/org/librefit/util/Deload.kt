/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.util

import org.librefit.db.entity.Set
import org.librefit.enums.userPreferences.UnitSystem
import org.librefit.models.Weight
import kotlin.math.floor

/**
 * Deload helper. An exercise is stalled when its last [STALLED_SESSIONS] sessions each hold at
 * least one set marked as [Set.failed], all at the same load. The user is then offered to take
 * [DELOAD_FACTOR] of the load, rounded down to the plate step, and to go back to the bottom of the
 * rep range, if the exercise has one.
 *
 * Since the load is part of the rule, a deload ends the streak on its own: the sessions after it
 * are lifted at another load. Skipping the deload and failing again at the same load keeps the
 * exercise stalled, so it is offered again.
 */
object Deload {

    const val STALLED_SESSIONS = 3

    const val DELOAD_FACTOR = 0.9

    /** A session fails when the user marked at least one of its sets as missed reps */
    fun isSessionFailed(sets: List<Set>): Boolean = sets.any { it.failed }

    /** The heaviest load among the trained sets of a session */
    fun sessionLoad(sets: List<Set>): Weight =
        sets.filter { it.completed }.maxOfOrNull { it.load } ?: Weight.zero()

    /**
     * Whether the exercise is stalled.
     *
     * @param sessions The previous sessions of the exercise, the latest first.
     * @param tracksLoad Whether the exercise carries a load. Without one, only the failures count.
     */
    fun isStalled(sessions: List<List<Set>>, tracksLoad: Boolean): Boolean {
        val latest = sessions.take(STALLED_SESSIONS)
        if (latest.size < STALLED_SESSIONS) return false
        if (!latest.all { isSessionFailed(it) }) return false
        if (!tracksLoad) return true
        return latest.map { sessionLoad(it) }.distinct().size == 1
    }

    /**
     * [DELOAD_FACTOR] of [load], rounded down to the plate step of [unitSystem], i.e. 1.25 kg or
     * 2.5 lb. Refer to [Weight.Companion.incrementStep].
     */
    fun deloadedLoad(load: Weight, unitSystem: UnitSystem): Weight {
        val step = Weight.incrementStep(unitSystem)
        val value = load.valueIn(unitSystem) * DELOAD_FACTOR
        // The tolerance keeps e.g. 89.99999999 kg from being floored a whole step down
        val rounded = floor(value / step + 1e-9) * step
        return Weight.auto(rounded.coerceAtLeast(0.0), unitSystem)
    }
}
