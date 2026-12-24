package me.jhot.swiftcurrent.icons

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.Xml
import me.jhot.swiftcurrent.ui.design.IconPack
import org.xmlpull.v1.XmlPullParser

/**
 * A pack's `appfilter.xml` as component ("package/class") to drawable name. Entries that name no component, such as
 * the stand-ins for "whatever browser there is", are left out.
 */
fun parseAppFilter(parser: XmlPullParser): Map<String, String> {
    val map = HashMap<String, String>()
    try {
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG || parser.name != "item") continue
            val component = parser.getAttributeValue(null, "component") ?: continue
            val drawable = parser.getAttributeValue(null, "drawable") ?: continue
            val pkg = component.substringAfter('{').substringBefore('/', "")
            val cls = component.substringAfter('/', "").substringBefore('}')
            if (pkg.isEmpty() || cls.isEmpty()) continue
            map.putIfAbsent("$pkg/${if (cls.startsWith('.')) pkg + cls else cls}", drawable)
        }
    } catch (e: Exception) {
        Log.w("IconPacks", "appfilter breaks off after ${map.size} entries", e)
    }
    return map
}

/** The icon packs on the phone, each parsed once per installed version. Blocking. */
class IconPacks(context: Context) {
    private val packageManager = context.applicationContext.packageManager

    private class Filter(val updated: Long, val drawables: Map<String, String>)

    private val filters = HashMap<String, Filter>()

    /** Packs announce themselves to ADW-style launchers or to Nova; most to both. */
    fun installed(): List<IconPack> {
        val intents = listOf(Intent("org.adw.launcher.THEMES"), Intent(Intent.ACTION_MAIN).addCategory("com.novalauncher.THEME"))
        return intents.flatMap { packageManager.queryIntentActivities(it, 0) }
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .map { IconPack(it.packageName, packageManager.getApplicationLabel(it).toString()) }
            .sortedBy { it.label.lowercase() }
    }

    /** What [pack] draws for [component]; null when it does not cover it, or is gone. */
    fun icon(pack: String, component: String, densityDpi: Int): Drawable? =
        filter(pack)[component]?.let { drawable(pack, it, densityDpi) }

    @Suppress("DiscouragedApi") // A pack's drawables are only known by name.
    fun drawable(pack: String, name: String, densityDpi: Int): Drawable? {
        val resources = packageManager.getResourcesForApplication(pack)
        val id = resources.getIdentifier(name, "drawable", pack)
        return if (id == 0) null else resources.getDrawableForDensity(id, densityDpi, null)
    }

    /** Every drawable the pack maps an app to, the one for [component] first. */
    fun names(pack: String, component: String?): List<String> {
        val map = filter(pack)
        val own = component?.let(map::get)
        val rest = map.values.toSortedSet()
        return if (own == null) rest.toList() else listOf(own) + (rest - own)
    }

    // Held while parsing, so rows asking together wait for one parse in place of each making their own.
    @Synchronized
    private fun filter(pack: String): Map<String, String> {
        val updated = packageManager.getPackageInfo(pack, 0).lastUpdateTime
        filters[pack]?.takeIf { it.updated == updated }?.let { return it.drawables }
        return read(pack).also { filters[pack] = Filter(updated, it) }
    }

    /** The plain asset most packs ship, else the compiled resource. */
    @Suppress("DiscouragedApi")
    private fun read(pack: String): Map<String, String> {
        val resources = packageManager.getResourcesForApplication(pack)
        val asset = runCatching { resources.assets.open("appfilter.xml") }.getOrNull()
        if (asset != null) return asset.use { parseAppFilter(Xml.newPullParser().apply { setInput(it, null) }) }
        val id = resources.getIdentifier("appfilter", "xml", pack)
        return if (id == 0) emptyMap() else resources.getXml(id).use { parseAppFilter(it) }
    }
}
