/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2025-2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.ui.models.mappers

import org.librefit.db.entity.Exercise
import org.librefit.models.RepRange
import org.librefit.ui.models.UiExercise

fun Exercise.toUi(): UiExercise {
    return UiExercise(
        id = this.id,
        idExerciseDC = this.idExerciseDC,
        notes = this.notes,
        setMode = this.setMode,
        restTime = this.restTime,
        weightIncrement = this.weightIncrement,
        repRange = RepRange(min = repRangeMin, max = repRangeMax, step = repRangeStep),
        position = this.position,
        supersetGroupId = this.supersetGroupId,
        workoutId = this.workoutId
    )
}

fun UiExercise.toEntity(): Exercise {
    return Exercise(
        id = this.id,
        idExerciseDC = this.idExerciseDC,
        notes = this.notes,
        setMode = this.setMode,
        restTime = this.restTime,
        weightIncrement = this.weightIncrement,
        repRangeMin = this.repRange.min,
        repRangeMax = this.repRange.max,
        repRangeStep = this.repRange.step,
        position = this.position,
        supersetGroupId = this.supersetGroupId,
        workoutId = this.workoutId
    )
}
