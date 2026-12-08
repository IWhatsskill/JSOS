package com.jsos.phone.ui

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import com.jsos.design.localization.UiResources
import com.jsos.phone.R
import com.jsos.phone.data.HudDisplayStore

/** Android Health Connect opens this explanation from its permission UI. */
class BloodPressurePermissionInfo : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val strings = UiResources(this, HudDisplayStore(this).uiLanguage)
        title = strings.text(R.string.pressure_permission_title)
        setContentView(TextView(this).apply {
            val edge = (24 * resources.displayMetrics.density).toInt()
            setPadding(edge, edge, edge, edge)
            textSize = 18f
            text = strings.text(R.string.pressure_permission_info)
        })
    }
}
