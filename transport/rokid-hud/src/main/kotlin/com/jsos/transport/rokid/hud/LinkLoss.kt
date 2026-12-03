package com.jsos.transport.rokid.hud

import com.jsos.core.protocol.LinkState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/**
 * True once the phone link has been down for [graceMs]. A short gap - a reconnect - keeps Core's
 * last picture on the glasses; a longer one must not look live, so the HUD drops the picture and
 * shows the link state instead. Back to false as soon as the link is ready again, and Core sends
 * its picture anew to a peer that comes back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<LinkState>.lostAfter(graceMs: Long = LINK_LOSS_GRACE_MS): Flow<Boolean> =
    map { it is LinkState.Ready }
        .distinctUntilChanged()
        .transformLatest { ready ->
            if (ready) {
                emit(false)
            } else {
                delay(graceMs)
                emit(true)
            }
        }

/** Own value, not from 2.x (which never marked a dropped phone link); tune with a device proof. */
const val LINK_LOSS_GRACE_MS = 5_000L
