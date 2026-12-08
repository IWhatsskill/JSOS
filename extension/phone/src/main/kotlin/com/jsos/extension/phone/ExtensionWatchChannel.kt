package com.jsos.extension.phone

import kotlinx.coroutines.flow.StateFlow

/** An installed phone extension may expose a session-bound conversation to the paired watch. */
interface ExtensionWatchChannel {
    val id: String
    val label: String
    val state: StateFlow<ExtensionWatchState>
    fun send(expectedContext: String, text: String): Boolean
    fun stop(expectedContext: String): Boolean
}

data class ExtensionWatchState(
    val context: String,
    val sessionName: String,
    val connected: Boolean,
    val busy: Boolean,
    val canSend: Boolean,
    val canStop: Boolean,
    val messages: List<ExtensionHudEntry>,
)

