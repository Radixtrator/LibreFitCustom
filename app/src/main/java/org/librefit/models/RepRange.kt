/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.models

import androidx.compose.runtime.Immutable

/**
 * A repetition range an exercise climbs through, as in a double progression scheme: every
 * successful session adds [step] repetitions, and once [max] is reached the next session starts
 * over at [min] with a heavier load. Refer to [org.librefit.util.RepProgression].
 *
 * @property min The repetitions the range starts from. Zero disables the range.
 * @property max The repetitions that, once completed, bring the load up and the range back to [min].
 * @property step The repetitions added after every successful session.
 */
@Immutable
data class RepRange(
    val min: Int = 0,
    val max: Int = 0,
    val step: Int = DEFAULT_STEP
) {
    /**
     * Whether the range drives the planned repetitions. A range that does not span at least one
     * repetition has nothing to climb through, so the exercise keeps its fixed repetitions.
     */
    val isActive: Boolean
        get() = min > 0 && max > min

    companion object {
        const val DEFAULT_STEP = 1
        const val MAX_REPS = 100
        val NONE = RepRange()
    }
}
