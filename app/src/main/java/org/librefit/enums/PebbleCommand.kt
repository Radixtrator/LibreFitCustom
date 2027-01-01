/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.enums

/**
 * The actions the Pebble watchapp asks the phone to perform while a workout is running, sent in the
 * `COMMAND` key of an AppMessage. The numbers are the ones of the `COMMAND` values of the
 * `librefit-companion` watchapp (refer to `pebble/librefit-companion/src/c/main.c`): they must not
 * be changed on one side only.
 *
 * @property code The value of the `COMMAND` key that carries this action
 */
enum class PebbleCommand(val code: Int) {
    /** Marks the set shown on the watch as completed, starting its rest like the app does */
    COMPLETE_SET(1),

    /** Takes the last completed set back, as unticking it in the app does */
    UNDO_SET(2),

    /** Adds ten seconds to the running rest timer */
    REST_PLUS_TEN_SECONDS(3),

    /** Takes ten seconds off the running rest timer */
    REST_MINUS_TEN_SECONDS(4),

    /** Ends the rest timer straight away */
    END_REST(5);

    companion object {
        /** The command whose [code] is [code], or `null` when the watch sent one it does not know */
        fun fromCode(code: Int): PebbleCommand? = entries.find { it.code == code }
    }
}
