/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.persist

import android.os.StrictMode

/**
 * Runs a small, unavoidable disk access (reading Ben's settings file, its
 * preferences) without tripping StrictMode. Firefox's debug builds turn
 * StrictMode violations on the main thread into crashes; Firefox itself wraps
 * its own startup reads the same way.
 */
inline fun <T> allowDisk(block: () -> T): T {
    val old = StrictMode.getThreadPolicy()
    StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX)
    try {
        return block()
    } finally {
        StrictMode.setThreadPolicy(old)
    }
}
