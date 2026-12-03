package com.jsos.transport.rokid

import android.content.Context
import android.util.Base64
import androidx.core.content.edit

/** Pairing identifiers in app-private preferences, as JSOS 2.x kept them; nothing here is a secret. */
class PrefsGlassesStore(
    context: Context,
) : GlassesStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override var savedGlasses: SavedGlasses?
        get() {
            val uuid = prefs.getString(KEY_SOCKET, null) ?: return null
            val mac = prefs.getString(KEY_MAC, null) ?: return null
            return SavedGlasses(uuid, mac)
        }
        set(value) =
            prefs.edit {
                if (value == null) {
                    remove(KEY_SOCKET)
                    remove(KEY_MAC)
                } else {
                    putString(KEY_SOCKET, value.socketUuid)
                    putString(KEY_MAC, value.macAddress)
                }
            }

    override var snPayload: ByteArray?
        get() = prefs.getString(KEY_SN, null)?.let { runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull() }
        set(value) =
            prefs.edit {
                if (value == null) remove(KEY_SN) else putString(KEY_SN, Base64.encodeToString(value, Base64.NO_WRAP))
            }

    override var preferredCarrier: CarrierKind?
        get() = prefs.getString(KEY_CARRIER, null)?.let { name -> CarrierKind.entries.firstOrNull { it.name == name } }
        set(value) = prefs.edit { if (value == null) remove(KEY_CARRIER) else putString(KEY_CARRIER, value.name) }

    override var glassBrightness: Int
        get() =
            prefs
                .getInt(KEY_BRIGHTNESS, GlassesDisplay.DEFAULT_BRIGHTNESS)
                .coerceIn(GlassesDisplay.MIN_BRIGHTNESS, GlassesDisplay.MAX_BRIGHTNESS)
        set(value) =
            prefs.edit {
                putInt(KEY_BRIGHTNESS, value.coerceIn(GlassesDisplay.MIN_BRIGHTNESS, GlassesDisplay.MAX_BRIGHTNESS))
            }

    private companion object {
        const val PREFS = "jsos_glasses"
        const val KEY_SOCKET = "socket_uuid"
        const val KEY_MAC = "mac_address"
        const val KEY_SN = "sn_payload"
        const val KEY_CARRIER = "carrier"
        const val KEY_BRIGHTNESS = "glass_brightness"
    }
}
