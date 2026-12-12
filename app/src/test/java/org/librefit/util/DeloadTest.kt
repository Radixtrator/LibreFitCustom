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
import org.librefit.enums.userPreferences.UnitSystem
import org.librefit.models.Weight

class DeloadTest {

    private fun session(load: Double, failed: Boolean) = listOf(
        Set(load = Weight.pounds(load), reps = 5, completed = true),
        Set(load = Weight.pounds(load), reps = 3, completed = true, failed = failed)
    )

    @Test
    fun `three failed sessions at the same load are stalled`() {
        val sessions = List(3) { session(185.0, failed = true) }

        assertThat(Deload.isStalled(sessions, tracksLoad = true)).isTrue()
    }

    @Test
    fun `fewer than three failed sessions are not stalled`() {
        val sessions = List(2) { session(185.0, failed = true) }

        assertThat(Deload.isStalled(sessions, tracksLoad = true)).isFalse()
    }

    @Test
    fun `a clean session in between breaks the streak`() {
        val sessions = listOf(
            session(185.0, failed = true),
            session(185.0, failed = false),
            session(185.0, failed = true)
        )

        assertThat(Deload.isStalled(sessions, tracksLoad = true)).isFalse()
    }

    @Test
    fun `an unchecked set is not a failure`() {
        val unchecked = listOf(Set(load = Weight.pounds(185.0), reps = 5))
        val sessions = listOf(unchecked, session(185.0, true), session(185.0, true))

        assertThat(Deload.isStalled(sessions, tracksLoad = true)).isFalse()
    }

    @Test
    fun `failures across a deload are not stalled`() {
        val sessions = listOf(
            session(165.0, failed = true),
            session(185.0, failed = true),
            session(185.0, failed = true)
        )

        assertThat(Deload.isStalled(sessions, tracksLoad = true)).isFalse()
    }

    @Test
    fun `skipping the deload and failing again stays stalled`() {
        val sessions = List(4) { session(185.0, failed = true) }

        assertThat(Deload.isStalled(sessions, tracksLoad = true)).isTrue()
    }

    @Test
    fun `without a load only the failures count`() {
        val sessions = listOf(session(0.0, true), session(10.0, true), session(20.0, true))

        assertThat(Deload.isStalled(sessions, tracksLoad = false)).isTrue()
    }

    @Test
    fun `the deloaded load is rounded down to the plate step in pounds`() {
        val result = Deload.deloadedLoad(Weight.pounds(185.0), UnitSystem.IMPERIAL)

        assertThat(result.valueIn(UnitSystem.IMPERIAL)).isWithin(0.01).of(165.0)
    }

    @Test
    fun `the deloaded load is rounded down to the plate step in kilograms`() {
        assertThat(Deload.deloadedLoad(Weight.kilograms(100.0), UnitSystem.METRIC).inKilograms)
            .isWithin(0.001).of(90.0)
        assertThat(Deload.deloadedLoad(Weight.kilograms(82.5), UnitSystem.METRIC).inKilograms)
            .isWithin(0.001).of(73.75)
    }
}
