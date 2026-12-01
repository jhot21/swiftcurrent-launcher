package me.jhot.swiftcurrent.shell

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import me.jhot.swiftcurrent.search.LaunchOutcome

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

/**
 * Opens [url] in [browser], or in the default one when that is null or will not take it. [forget] is told of
 * a chosen browser that is no longer on the phone.
 */
fun openWeb(
    url: String,
    browser: String?,
    start: (Intent) -> LaunchOutcome,
    installed: (String) -> Boolean,
    forget: (String) -> Unit,
): LaunchOutcome {
    // Made afresh each time, as starting one may change it. The scheme is matched by case, and an owner's
    // address may be typed with capitals.
    fun view() = Intent(Intent.ACTION_VIEW, Uri.parse(url).normalizeScheme())
    if (browser == null) return start(view())
    val chosen = start(view().setPackage(browser))
    if (chosen == LaunchOutcome.Launched) return chosen
    val fallback = start(view())
    if (!installed(browser)) forget(browser)
    return fallback
}
