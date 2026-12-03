package com.jsos.phone.core

import android.os.Handler
import android.os.Looper
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.jsos.phone.JsosApplication
import com.jsos.transport.wear.WearMessaging

/** Google Play Services delivers only from the same signed paired app. The empty hint starts the
 * normal link; no audio, UI, commands or third-party broadcasts run from this listener. */
class WatchWakeService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WearMessaging.WAKE_PATH || event.data.isNotEmpty()) return
        val app = application as JsosApplication
        Handler(Looper.getMainLooper()).post {
            if (!app.shouldOfferSettingsMigration()) app.core
        }
    }
}
