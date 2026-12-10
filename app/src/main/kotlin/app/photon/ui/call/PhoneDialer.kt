package app.photon.ui.call

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/**
 * "Call by Phone": hands a number to the phone's own dialer, ready to call.
 * LightOS' Phone app when it's there (the LP3 also has AOSP's dialer, which
 * would make Android ask which to use), else whatever dials.
 */
object PhoneDialer {
    private const val LIGHTOS = "com.lightos"

    fun intent(phone: String, pkg: String? = LIGHTOS): Intent =
        Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .apply { pkg?.let(::setPackage) }

    fun dial(context: Context, phone: String) {
        for (pkg in listOf(LIGHTOS, null)) {
            try {
                context.startActivity(intent(phone, pkg))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
        Log.w("PhotonService", "No dialer to call by phone")
    }
}
