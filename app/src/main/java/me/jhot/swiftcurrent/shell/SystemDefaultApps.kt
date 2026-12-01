package me.jhot.swiftcurrent.shell

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import android.telecom.TelecomManager
import me.jhot.swiftcurrent.search.DefaultApps

/** The phone's default SMS app, dialer and email app, read when a search starts so a change in Settings shows at once. */
fun systemDefaultApps(context: Context): DefaultApps = try {
    DefaultApps(
        sms = Telephony.Sms.getDefaultSmsPackage(context),
        dialer = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage,
        email = defaultEmailPackage(context),
    )
} catch (e: RuntimeException) {
    DefaultApps()
}

/** The app a mailto: link opens with no chooser; null when the owner has not picked one (the system resolver answers). */
private fun defaultEmailPackage(context: Context): String? {
    val probe = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
    val pkg = context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    return pkg?.takeIf { it != "android" }
}
