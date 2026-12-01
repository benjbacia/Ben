/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.state

import com.benbrowser.core.model.BenState

/** Carries out effects in the browser. The Android layer implements this. */
fun interface BenEffectHandler {
    fun handle(effect: BenEffect)
}

/**
 * Holds Ben's state. Actions are reduced one at a time under a lock; listeners
 * and effects run after the state is committed, outside the lock, so an effect
 * may dispatch further actions (as happens when closing a tab in Fenix sends
 * TabsRemoved back through the middleware).
 */
class BenStore(
    initial: BenState = BenState(),
    private val reducer: BenReducer = BenReducer(),
    @Volatile var effectHandler: BenEffectHandler = BenEffectHandler { },
) {
    private val lock = Any()
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(BenState) -> Unit>()
    private val queue = ArrayDeque<BenAction>()
    private var draining = false

    @Volatile
    var state: BenState = initial
        private set

    /** Adds a listener and calls it right away with the current state. Returns a function that removes it. */
    fun observe(listener: (BenState) -> Unit): () -> Unit {
        listeners.add(listener)
        listener(state)
        return { listeners.remove(listener) }
    }

    fun dispatch(action: BenAction) {
        synchronized(lock) {
            queue.addLast(action)
            if (draining) return // re-entrant dispatch from an effect: handled by the running loop
            draining = true
        }
        try {
            while (true) {
                val next = synchronized(lock) {
                    queue.removeFirstOrNull() ?: run { draining = false; null }
                } ?: break
                val reduction = synchronized(lock) {
                    val r = reducer.reduce(state, next)
                    state = r.state
                    r
                }
                listeners.forEach { it(reduction.state) }
                reduction.effects.forEach { effectHandler.handle(it) }
            }
        } catch (t: Throwable) {
            synchronized(lock) { draining = false; queue.clear() }
            throw t
        }
    }
}
