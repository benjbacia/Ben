/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core

import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs CoreTests under JUnit so `./gradlew :ben-core:test` reports them. */
class CoreJUnitTest {
    @Test
    fun allCoreTestsPass() {
        val failures = CoreTests.runAll()
        assertTrue("Failures:\n" + failures.joinToString("\n"), failures.isEmpty())
    }
}
