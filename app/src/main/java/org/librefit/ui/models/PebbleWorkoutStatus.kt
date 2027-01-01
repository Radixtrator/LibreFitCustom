/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.ui.models

import org.librefit.enums.SetMode
import org.librefit.enums.userPreferences.UnitSystem
import kotlin.math.abs

/**
 * The set a workout is at, i.e. the first one not completed yet walking the exercises and their sets
 * in the order they are shown.
 *
 * @property exercise The exercise the set belongs to
 * @property setIndex The index of the set within [exercise]
 * @property set The set itself
 */
data class CurrentSet(
    val exercise: UiExerciseWithSets,
    val setIndex: Int,
    val set: UiSet
)

/**
 * Returns the set the workout is at, i.e. the first one not completed yet, or `null` when every set
 * has been completed (or there is no exercise at all).
 *
 * A workout is trained top to bottom, one set after the other, so this is the set the user is about
 * to do. The order is the one of the list, which the screen keeps normalized and sorted by position.
 */
fun List<UiExerciseWithSets>.currentSet(): CurrentSet? {
    forEach { exerciseWithSets ->
        val setIndex = exerciseWithSets.sets.indexOfFirst { !it.completed }
        if (setIndex != -1) {
            return CurrentSet(exerciseWithSets, setIndex, exerciseWithSets.sets[setIndex])
        }
    }
    return null
}

/**
 * The id of the last set completed, in workout order, or `null` when no set has been completed yet.
 * It is the set taking back undoes, refer to [org.librefit.enums.PebbleCommand.UNDO_SET].
 */
fun List<UiExerciseWithSets>.lastCompletedSetId(): Long? =
    flatMap { it.sets }.lastOrNull { it.completed }?.id

/**
 * What the Pebble watchapp shows of a workout: the exercise being trained, the load and repetitions
 * of its current set, and the rest timer.
 *
 * @property active Whether a workout is running
 * @property finished Whether every set of the workout has been completed
 * @property exerciseName The name of the exercise of [currentSet]
 * @property weightText The load of the set formatted for the user, e.g. `60 kg` or `135 lb`, empty
 *   when the exercise has no load to show (bodyweight) or there is no set left
 * @property reps The repetitions planned for the set, or its time in seconds when [isDuration]
 * @property isDuration Whether the set is timed, so [reps] is a time in seconds
 * @property setNumber The 1-based number of the set within its exercise, `0` when there is no set
 * @property totalSets How many sets the current exercise has
 * @property restSeconds The rest left, in seconds, `0` when no rest is running
 * @property restTotal The length the running rest started with, in seconds, for a progress bar
 * @property currentSetId The id of the set the status is about, `null` when there is none
 * @property sequence A number that grows with every status sent, which the watch echoes back with
 *   its commands so that one sent from a screen showing an older status is not applied
 */
data class PebbleWorkoutStatus(
    val active: Boolean = false,
    val finished: Boolean = false,
    val exerciseName: String = "",
    val weightText: String = "",
    val reps: Int = 0,
    val isDuration: Boolean = false,
    val setNumber: Int = 0,
    val totalSets: Int = 0,
    val restSeconds: Int = 0,
    val restTotal: Int = 0,
    val currentSetId: Long? = null,
    val sequence: Int = 0
) {
    /**
     * The value of the `ACTIVE` key, as the watchapp reads it: `0` when no workout is running,
     * `1` while one is, and `2` once every set of it is done.
     */
    val stateCode: Int
        get() = when {
            !active -> STATE_IDLE
            finished -> STATE_FINISHED
            else -> STATE_RUNNING
        }

    companion object {
        /** The status of a phone with no workout running */
        val idle = PebbleWorkoutStatus()

        /** The value of the `ACTIVE` key of a phone with no workout running */
        const val STATE_IDLE = 0
        /** The value of the `ACTIVE` key of a running workout */
        const val STATE_RUNNING = 1
        /** The value of the `ACTIVE` key of a workout whose sets are all completed */
        const val STATE_FINISHED = 2
    }
}

/**
 * How far the end of the rest the watch counts down may drift, in milliseconds, before the rest is
 * sent again: the watch counts the seconds it was given, and the phone rounding the rest to whole
 * seconds moves its end by less than a second. Ten seconds added or taken off the rest, or a rest
 * that starts or ends, moves it much further than this.
 */
const val PEBBLE_REST_RESYNC_TOLERANCE_MILLIS = 1_500L

/**
 * Whether [this] status has to be sent to the watch, given that [previous] was sent at
 * [previousSentAtMillis] and the watch counts the rest down on its own: the rest seconds alone are
 * no reason to send, but a rest that started, ended or changed length is.
 *
 * The sequence number is not compared, as it is given to the status when it is sent.
 *
 * @param previous The status last sent, or `null` when none was
 * @param previousSentAtMillis When [previous] was sent, in epoch milliseconds
 * @param nowMillis The epoch milliseconds at which [this] has just been built
 * @param toleranceMillis How far the end of the rest may move without a new message, refer to
 *   [PEBBLE_REST_RESYNC_TOLERANCE_MILLIS]
 */
fun PebbleWorkoutStatus.needsSending(
    previous: PebbleWorkoutStatus?,
    previousSentAtMillis: Long,
    nowMillis: Long,
    toleranceMillis: Long = PEBBLE_REST_RESYNC_TOLERANCE_MILLIS
): Boolean {
    if (previous == null) return true

    val isWorkoutShownTheSame = active == previous.active &&
            finished == previous.finished &&
            exerciseName == previous.exerciseName &&
            weightText == previous.weightText &&
            reps == previous.reps &&
            isDuration == previous.isDuration &&
            setNumber == previous.setNumber &&
            totalSets == previous.totalSets &&
            restTotal == previous.restTotal &&
            currentSetId == previous.currentSetId
    if (!isWorkoutShownTheSame) return true

    // A rest starting or ending is always worth a message
    if (restSeconds == 0 || previous.restSeconds == 0) return restSeconds != previous.restSeconds

    val previousRestEnd = previousSentAtMillis + previous.restSeconds * 1000L
    val restEnd = nowMillis + restSeconds * 1000L

    return abs(restEnd - previousRestEnd) > toleranceMillis
}

/**
 * Returns what the Pebble watchapp shows of this workout, refer to [PebbleWorkoutStatus].
 *
 * The rest timer runs on its own on the watch, counted down from [restSeconds] the way the phone
 * sends it when it starts or changes: it is not sent again every second.
 *
 * @param unitSystem The unit the load is formatted in, as the user chose in the settings
 * @param restSeconds The rest left when the status is built
 * @param restTotal The length the running rest started with
 * @param sequence The number of the status in the sequence of those sent
 */
fun List<UiExerciseWithSets>.pebbleStatus(
    unitSystem: UnitSystem,
    restSeconds: Int = 0,
    restTotal: Int = 0,
    sequence: Int = 0
): PebbleWorkoutStatus {
    if (isEmpty()) {
        return PebbleWorkoutStatus(
            restSeconds = restSeconds,
            restTotal = restTotal,
            sequence = sequence
        )
    }

    val current = currentSet()

    // Every set is done: the watch shows the workout as finished, rest included if one is running
    if (current == null) {
        return PebbleWorkoutStatus(
            active = true,
            finished = true,
            restSeconds = restSeconds,
            restTotal = restTotal,
            sequence = sequence
        )
    }

    val mode = current.exercise.exercise.setMode
    val isDuration = mode == SetMode.DURATION

    return PebbleWorkoutStatus(
        active = true,
        finished = false,
        exerciseName = current.exercise.exerciseDC.name,
        weightText = if (mode.hasLoad) {
            "${current.set.load.toInputText(unitSystem)} ${unitSuffix(unitSystem)}"
        } else {
            ""
        },
        reps = if (isDuration) current.set.elapsedTime else current.set.reps,
        isDuration = isDuration,
        setNumber = current.setIndex + 1,
        totalSets = current.exercise.sets.size,
        restSeconds = restSeconds,
        restTotal = restTotal,
        currentSetId = current.set.id,
        sequence = sequence
    )
}

/**
 * The suffix the load is sent to the watch with in [unitSystem]. It is spelled out in English, like
 * the rest of the watchapp, rather than taken from the translated string resources of the app:
 * the watch shows one language.
 */
private fun unitSuffix(unitSystem: UnitSystem): String = when (unitSystem) {
    UnitSystem.METRIC -> "kg"
    UnitSystem.IMPERIAL -> "lb"
}
