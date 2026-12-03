package com.jsos.transport.rokid

import android.content.Context
import com.jsos.core.protocol.LinkCarrier

/** The real carriers for the app; [hudPackage] is the installed JSOS HUD (debug builds carry a suffix). */
class AndroidCarrierFactory(
    private val context: Context,
    private val credentials: RokidCredentials,
    private val store: GlassesStore,
    private val hudPackage: String,
    private val hudActivity: String,
    private val onKey: (GlassesKey) -> Unit = {},
    private val log: (String) -> Unit = {},
) : CarrierFactory {
    override fun direct(
        pairing: DirectPairing,
        attempt: Int,
    ): LinkCarrier = CxrMCarrier(context, credentials, store, pairing, attempt, onKey, log)

    override fun hiRokid(token: String): LinkCarrier =
        HiRokidCarrier(context, token, hudPackage, hudActivity, onKey, log)
}
