package me.jhot.swiftcurrent.shell

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.net.Uri

/** An installed browser, as the engine settings offer it. */
data class Browser(val packageName: String, val label: String, val icon: Drawable?)

/** Apps that open any web address, by name. Blocking. */
fun browsersOf(
    packageManager: PackageManager,
    ownPackage: String,
    // A seam so a test can see what was asked; the platform's answer cannot be faked by flags.
    query: (Intent, Int) -> List<ResolveInfo> = { intent, flags -> packageManager.queryIntentActivities(intent, flags) },
): List<Browser> {
    val plain = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
    // MATCH_ALL, or a set default browser would be the only answer.
    return query(plain, PackageManager.MATCH_ALL)
        .mapNotNull { it.activityInfo?.applicationInfo }
        .filterNot { it.packageName == ownPackage }
        .distinctBy { it.packageName }
        .map { Browser(it.packageName, packageManager.getApplicationLabel(it).toString(), it.loadIcon(packageManager)) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
}
