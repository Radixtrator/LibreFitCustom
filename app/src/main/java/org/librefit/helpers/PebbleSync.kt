/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.helpers

import android.content.Context
import io.rebble.pebblekit2.client.DefaultPebbleSender
import io.rebble.pebblekit2.common.model.PebbleDictionary
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.librefit.enums.PebbleCommand
import org.librefit.ui.models.PebbleWorkoutStatus
import org.librefit.ui.models.needsSending
import java.util.UUID

/**
 * Keeps the `librefit-companion` watchapp in step with the workout being trained, and hands it the
 * commands the watch sends back.
 *
 * It talks to the watch through the Pebble phone app, with PebbleKit Android 2 (bound services
 * rather than broadcasts: the Pebble app binds to [org.librefit.services.PebbleListenerService]
 * while the watchapp runs, which keeps the app awake for as long as the watch is showing a
 * workout).
 *
 * ## What is sent
 * A [PebbleWorkoutStatus] only when the watch has to change, refer to
 * [org.librefit.ui.models.needsSending]: the watch counts the rest down on its own, so the rest
 * ticking on the phone is no reason to send anything. Every status carries a sequence number, which
 * the watch echoes back with its commands: a command from a watch that is still showing an older
 * status is dropped and the current one is sent instead, so that a set completed on the watch never
 * lands on a set that has already been ticked off on the phone.
 *
 * @param context The Android context used to reach the Pebble app
 * @param applicationScope The scope the messages are sent in, outliving every screen
 */
class PebbleSync(
    private val context: Context,
    private val applicationScope: CoroutineScope
) {

    companion object {
        /** The UUID of the `librefit-companion` watchapp, as in its package.json */
        const val WATCHAPP_UUID = "3ad28777-2aad-4f8c-aaec-62e90583f92a"

        // The message keys of package.json, read by the watchapp (pebble/librefit-companion)
        const val KEY_EXERCISE_NAME = 0u
        const val KEY_WEIGHT = 1u
        const val KEY_REPS = 2u
        const val KEY_SET_NUMBER = 3u
        const val KEY_TOTAL_SETS = 4u
        const val KEY_REST_SECONDS = 5u
        const val KEY_ACTIVE = 6u
        const val KEY_REST_TOTAL = 7u
        const val KEY_IS_DURATION = 8u
        const val KEY_COMMAND = 9u
        const val KEY_SEQUENCE = 10u
    }

    /** The UUID of the watchapp, also read by [org.librefit.services.PebbleListenerService] */
    val watchappUuid: UUID = UUID.fromString(WATCHAPP_UUID)

    /** Sends one message at a time, so that two binds to the Pebble app do not overlap */
    private val sendMutex = Mutex()

    /** Whether the user turned the companion watchapp on, refer to the settings */
    private var enabled = false

    /** The status the workout is at, whether it has been sent or not */
    private var latestStatus = PebbleWorkoutStatus.idle

    /** The status last sent, and when, to tell what has to be sent again */
    private var lastSentStatus: PebbleWorkoutStatus? = null
    private var lastSentAtMillis = 0L

    /** The number of the last status sent, which the watch echoes back with its commands */
    private var sequence = 0

    /** Where the commands of the watch go, set by the workout screen while it is open */
    private var commandListener: ((PebbleCommand) -> Unit)? = null

    /**
     * Turns the syncing on or off. Turning it off forgets what the watch was sent, so that turning
     * it back on sends the workout state again to a watch that may have gone stale in between.
     */
    fun setEnabled(enabled: Boolean) {
        synchronized(this) {
            if (this.enabled == enabled) return
            this.enabled = enabled
            if (!enabled) lastSentStatus = null
        }
    }

    /**
     * Sets the handler of the commands the watch sends, or clears it with `null` when the workout
     * screen is gone and there is nothing left to apply them to.
     */
    fun setCommandListener(listener: ((PebbleCommand) -> Unit)?) {
        synchronized(this) { commandListener = listener }
    }

    /**
     * Tells the watch what the workout is at, sending it only when the watch has to change.
     * It does nothing while syncing is turned off.
     */
    fun publish(status: PebbleWorkoutStatus) {
        val now = System.currentTimeMillis()
        val statusToSend = synchronized(this) {
            latestStatus = status
            if (!enabled) return
            if (!status.needsSending(lastSentStatus, lastSentAtMillis, now)) return
            prepareToSend(status, now)
        }
        send(statusToSend)
    }

    /**
     * Sends the state of the workout again, whatever the watch already has. The Pebble app calls
     * this through [org.librefit.services.PebbleListenerService] when the watchapp is opened on the
     * watch, which knows nothing of what was sent before that.
     */
    fun resend() {
        val now = System.currentTimeMillis()
        val statusToSend = synchronized(this) {
            if (!enabled) return
            prepareToSend(latestStatus, now)
        }
        send(statusToSend)
    }

    /** Tells the watch that no workout is running any more, and stops applying its commands */
    fun clear() {
        synchronized(this) { commandListener = null }
        publish(PebbleWorkoutStatus.idle)
    }

    /**
     * Brings the watchapp up on the watch, so that the workout is shown without the user picking it
     * in the launcher. It does nothing while syncing is turned off or when the Pebble app is not
     * there to do it.
     */
    fun openWatchApp() {
        if (!isEnabled()) return
        applicationScope.launch {
            sendMutex.withLock {
                runCatching {
                    DefaultPebbleSender(context).use { sender ->
                        sender.startAppOnTheWatch(watchappUuid, null)
                    }
                }
            }
        }
    }

    /**
     * Applies a command the watch sent while it was showing the status numbered [statusSequence].
     *
     * A command that does not belong to the last status sent came from a watch showing something
     * older than the phone, e.g. because the user ticked a set on the phone just before pressing a
     * button on the watch: it is dropped, and the watch is sent the current state instead.
     */
    fun onWatchCommand(command: PebbleCommand, statusSequence: Int) {
        val listener = synchronized(this) {
            if (enabled && statusSequence == sequence) commandListener else null
        }
        if (listener == null) {
            resend()
            return
        }
        listener(command)
    }

    private fun isEnabled(): Boolean = synchronized(this) { enabled }

    /** Numbers the status about to be sent and remembers it, refer to [onWatchCommand] */
    private fun prepareToSend(status: PebbleWorkoutStatus, now: Long): PebbleWorkoutStatus {
        sequence += 1
        val statusToSend = status.copy(sequence = sequence)
        lastSentStatus = statusToSend
        lastSentAtMillis = now
        return statusToSend
    }

    /**
     * Sends [status] to the watch in the background. Failures are ignored on purpose: the Pebble app
     * is missing, or the watch is out of reach, whenever the user is away from it, and the next
     * status is sent anyway.
     */
    private fun send(status: PebbleWorkoutStatus) {
        applicationScope.launch {
            sendMutex.withLock {
                runCatching {
                    DefaultPebbleSender(context).use { sender ->
                        sender.sendDataToPebble(watchappUuid, status.toDictionary())
                    }
                }
            }
        }
    }

    /** The status as an AppMessage dictionary, read by the watchapp (pebble/librefit-companion) */
    private fun PebbleWorkoutStatus.toDictionary(): PebbleDictionary = mapOf(
        KEY_EXERCISE_NAME to PebbleDictionaryItem.Text(exerciseName),
        KEY_WEIGHT to PebbleDictionaryItem.Text(weightText),
        KEY_REPS to PebbleDictionaryItem.Int32(reps),
        KEY_SET_NUMBER to PebbleDictionaryItem.Int32(setNumber),
        KEY_TOTAL_SETS to PebbleDictionaryItem.Int32(totalSets),
        KEY_REST_SECONDS to PebbleDictionaryItem.Int32(restSeconds),
        KEY_ACTIVE to PebbleDictionaryItem.Int32(stateCode),
        KEY_REST_TOTAL to PebbleDictionaryItem.Int32(restTotal),
        KEY_IS_DURATION to PebbleDictionaryItem.Int32(if (isDuration) 1 else 0),
        KEY_SEQUENCE to PebbleDictionaryItem.UInt32(sequence.toUInt())
    )
}
