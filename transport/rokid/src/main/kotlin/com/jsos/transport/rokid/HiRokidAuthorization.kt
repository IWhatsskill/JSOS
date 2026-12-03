package com.jsos.transport.rokid

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.rokid.sprite.aiapp.externalapp.auth.AuthResult
import com.rokid.sprite.aiapp.externalapp.auth.AuthorizationHelper

/** The Hi Rokid authorization screen: the app launches it for a result and hands the token on. */
object HiRokidAuthorization {
    sealed interface Outcome {
        data class Token(
            val token: String,
        ) : Outcome

        data object Cancelled : Outcome

        data class Failed(
            val message: String,
        ) : Outcome
    }

    fun isInstalled(context: Context): Boolean =
        runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(HiRokidCarrier.GLOBAL_APP, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(HiRokidCarrier.GLOBAL_APP, 0)
            }
        }.isSuccess

    fun intent(): Intent = HiRokidCarrier.authorizationIntent()

    fun parse(
        resultCode: Int,
        data: Intent?,
    ): Outcome =
        when (val result = AuthorizationHelper.INSTANCE.parseAuthorizationResult(resultCode, data)) {
            is AuthResult.AuthSuccess -> Outcome.Token(result.token)
            is AuthResult.AuthCancel -> Outcome.Cancelled
            is AuthResult.AuthFail -> Outcome.Failed("Hi Rokid authorization failed")
            else -> Outcome.Failed("Hi Rokid authorization returned an unknown result")
        }
}
