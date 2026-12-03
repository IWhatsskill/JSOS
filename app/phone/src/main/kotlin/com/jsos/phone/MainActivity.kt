package com.jsos.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.jsos.design.phone.CoreAppearance
import com.jsos.phone.core.CoreService
import com.jsos.phone.data.migration.SettingsImportActivity

class MainActivity : ComponentActivity() {
    private var coreReady = false

    // Denied is fine: the service runs either way, Android only hides its notification.
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as JsosApplication
        if (app.shouldOfferSettingsMigration()) {
            startActivity(Intent(this, SettingsImportActivity::class.java))
            finish()
            return
        }
        val runtime = app.core
        coreReady = true
        setContent {
            CoreAppearance(window = window) {
                JsosCoreApp(runtime)
            }
        }
        if (savedInstanceState == null) askForNotifications()
    }

    override fun onResume() {
        super.onResume()
        // Every return to the front: starts Core's service, or adds the microphone once it is granted.
        if (coreReady) CoreService.start(this)
    }

    /** The Core notification shows the link state; Android 13+ hides it until this is granted. */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) return
        notifications.launch(permission)
    }
}
