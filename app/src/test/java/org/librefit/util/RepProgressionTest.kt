/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.librefit.db.entity.Set
import org.librefit.models.RepRange

class RepProgressionTest {

    private val range = RepRange(min = 8, max = 12, step = 2)

    private fun done(reps: Int, failed: Boolean = false) =
        Set(reps = reps, completed = true, failed = failed)

    private fun session(reps: Int) = List(3) { done(reps) }

    @Test
    fun `an inactive range plans nothing`() {
        assertThat(RepProgression.nextPlan(RepRange.NONE, session(5))).isNull()
        assertThat(RepProgression.nextPlan(RepRange(min = 8, max = 8), session(8))).isNull()
    }

    @Test
    fun `a successful session climbs by the step without raising the load`() {
        assertThat(RepProgression.nextPlan(range, session(8)))
            .isEqualTo(RepProgression.Plan(reps = 10, raiseLoad = false))
        assertThat(RepProgression.nextPlan(range, session(10)))
            .isEqualTo(RepProgression.Plan(reps = 12, raiseLoad = false))
    }

    @Test
    fun `a successful session at the top starts over at the bottom with more load`() {
        assertThat(RepProgression.nextPlan(range, session(12)))
            .isEqualTo(RepProgression.Plan(reps = 8, raiseLoad = true))
    }

    @Test
    fun `the step does not overshoot the top`() {
        assertThat(RepProgression.nextPlan(RepRange(min = 8, max = 12, step = 3), session(11)))
            .isEqualTo(RepProgression.Plan(reps = 12, raiseLoad = false))
    }

    @Test
    fun `a failed session repeats the same reps`() {
        val sets = listOf(done(10), done(10), done(7, failed = true))

        assertThat(RepProgression.nextPlan(range, sets))
            .isEqualTo(RepProgression.Plan(reps = 10, raiseLoad = false))
    }

    @Test
    fun `an unchecked set repeats the same reps`() {
        val sets = listOf(done(12), done(12), Set(reps = 12))

        assertThat(RepProgression.nextPlan(range, sets))
            .isEqualTo(RepProgression.Plan(reps = 12, raiseLoad = false))
    }

    @Test
    fun `an AMRAP set counts for its target`() {
        val sets = listOf(done(10), done(10), Set(reps = 15, completed = true, isAmrap = true, targetReps = 10))

        assertThat(RepProgression.nextPlan(range, sets))
            .isEqualTo(RepProgression.Plan(reps = 12, raiseLoad = false))
    }

    @Test
    fun `reps outside of the range are brought into it`() {
        assertThat(RepProgression.nextPlan(range, session(5)))
            .isEqualTo(RepProgression.Plan(reps = 10, raiseLoad = false))
    }

    @Test
    fun `a session with no usable set plans nothing`() {
        assertThat(RepProgression.nextPlan(range, emptyList())).isNull()
        assertThat(RepProgression.nextPlan(range, listOf(done(6, failed = true)))).isNull()
    }
}
