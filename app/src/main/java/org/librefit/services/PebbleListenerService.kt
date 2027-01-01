/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.services

import io.rebble.pebblekit2.client.BasePebbleListenerService
import io.rebble.pebblekit2.common.model.PebbleDictionary
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.ReceiveResult
import io.rebble.pebblekit2.common.model.WatchIdentifier
import org.koin.android.ext.android.inject
import org.librefit.enums.PebbleCommand
import org.librefit.helpers.PebbleSync
import java.util.UUID

/**
 * Receives what the `librefit-companion` watchapp sends back while it is open on the watch.
 *
 * The Pebble phone app binds to this service when the watchapp is opened, and keeps it bound for as
 * long as the user stays in it, which also keeps the app awake to answer (refer to
 * [PebbleSync]). It is declared in the manifest with the
 * `io.rebble.pebblekit2.RECEIVE_DATA_FROM_WATCH` intent filter, which is how the Pebble app finds
 * it.
 *
 * The watch only sends commands: the state of the workout goes the other way, from [PebbleSync] to
 * the watch.
 */
class PebbleListenerService : BasePebbleListenerService() {

    private val pebbleSync: PebbleSync by inject()

    /**
     * The watchapp has just been opened on the watch, which knows nothing of the workout yet: it is
     * sent the state it is at, or that no workout is running.
     */
    override fun onAppOpened(watchappUUID: UUID, watch: WatchIdentifier) {
        if (watchappUUID == pebbleSync.watchappUuid) {
            pebbleSync.resend()
        }
    }

    /**
     * A message of the watchapp: the command it asks for and the number of the status it was
     * showing when its button was pressed, refer to [PebbleSync.onWatchCommand].
     *
     * A message that is not for this watchapp, or that carries no command of ours, is not
     * acknowledged, so that the watch is told it did not get through.
     */
    override suspend fun onMessageReceived(
        watchappUUID: UUID,
        data: PebbleDictionary,
        watch: WatchIdentifier
    ): ReceiveResult {
        if (watchappUUID != pebbleSync.watchappUuid) return ReceiveResult.Nack

        val command = (data[PebbleSync.KEY_COMMAND] as? PebbleDictionaryItem.UInt8)
            ?.let { PebbleCommand.fromCode(it.value.toInt()) }
        val statusSequence = (data[PebbleSync.KEY_SEQUENCE] as? PebbleDictionaryItem.UInt32)
            ?.value
            ?.toInt()
        if (command == null || statusSequence == null) return ReceiveResult.Nack

        pebbleSync.onWatchCommand(command, statusSequence)

        return ReceiveResult.Ack
    }
}
