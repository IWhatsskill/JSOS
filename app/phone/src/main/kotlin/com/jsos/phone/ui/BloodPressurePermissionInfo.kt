package com.jsos.phone.ui

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/** Android Health Connect opens this explanation from its permission UI. */
class BloodPressurePermissionInfo : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(com.jsos.phone.R.string.pressure_permission_title)
        setContentView(TextView(this).apply {
            val edge = (24 * resources.displayMetrics.density).toInt()
            setPadding(edge, edge, edge, edge)
            textSize = 18f
            setText(com.jsos.phone.R.string.pressure_permission_info)
        })
    }
}
