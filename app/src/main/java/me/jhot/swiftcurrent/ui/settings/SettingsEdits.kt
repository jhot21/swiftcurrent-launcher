package me.jhot.swiftcurrent.ui.settings

import me.jhot.swiftcurrent.core.CustomEngine
import me.jhot.swiftcurrent.core.Entry
import me.jhot.swiftcurrent.core.HapticStrength
import me.jhot.swiftcurrent.core.HiddenContactAction
import me.jhot.swiftcurrent.core.HiddenEvent
import me.jhot.swiftcurrent.core.LauncherData
import me.jhot.swiftcurrent.core.Popup
import me.jhot.swiftcurrent.core.PopupRow
import me.jhot.swiftcurrent.core.Target
import me.jhot.swiftcurrent.ui.design.RowIconStyle

/** Pure partial writes for `LauncherStore.update`, so each settings change is one atomic step. */
object SettingsEdits {
    /** Replaces the engine with the same id, keeping its place; a new one goes last. */
    fun saveEngine(d: LauncherData, engine: CustomEngine): LauncherData {
        val old = d.settings.customEngines
        val new = if (old.any { it.id == engine.id }) old.map { if (it.id == engine.id) engine else it } else old + engine
        return d.copy(settings = d.settings.copy(customEngines = new))
    }

    fun deleteEngine(d: LauncherData, id: String): LauncherData =
        d.copy(settings = d.settings.copy(customEngines = d.settings.customEngines.filterNot { it.id == id }))

    /** Switches a built-in engine, named by its bang. */
    fun setEngineEnabled(d: LauncherData, bang: String, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(disabledEngines = if (on) d.settings.disabledEngines - bang else d.settings.disabledEngines + bang))

    /** Chooses a built-in engine's browser; null goes back to the default one. */
    fun setEngineBrowser(d: LauncherData, bang: String, pkg: String?): LauncherData {
        val browsers = d.settings.engineBrowsers
        return d.copy(settings = d.settings.copy(engineBrowsers = if (pkg == null) browsers - bang else browsers + (bang to pkg)))
    }

    /** Drops [pkg] as the browser of the engine asked for by [bang], unless the choice has changed since. */
    fun forgetBrowser(d: LauncherData, bang: String, pkg: String): LauncherData {
        val settings = d.settings
        return d.copy(
            settings = settings.copy(
                engineBrowsers = if (settings.engineBrowsers[bang] == pkg) settings.engineBrowsers - bang else settings.engineBrowsers,
                customEngines = settings.customEngines.map { if (it.bang == bang && it.browser == pkg) it.copy(browser = null) else it },
            ),
        )
    }

    fun setTheme(d: LauncherData, id: String): LauncherData =
        d.copy(settings = d.settings.copy(theme = id))

    fun setDot(d: LauncherData, id: String): LauncherData =
        d.copy(settings = d.settings.copy(dot = id))

    fun setBackground(d: LauncherData, id: String): LauncherData =
        d.copy(settings = d.settings.copy(background = id))

    fun setDim(d: LauncherData, percent: Int): LauncherData =
        d.copy(settings = d.settings.copy(dim = percent))

    fun setPageDim(d: LauncherData, percent: Int): LauncherData =
        d.copy(settings = d.settings.copy(pageDim = percent))

    fun setHideStatusBar(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(hideStatusBar = on))

    fun setDarkText(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(darkText = on))

    fun setVeil(d: LauncherData, percent: Int): LauncherData =
        d.copy(settings = d.settings.copy(veil = percent))

    fun setRowIcons(d: LauncherData, id: String): LauncherData =
        d.copy(settings = d.settings.copy(rowIcons = id))

    fun setIconPack(d: LauncherData, packageName: String): LauncherData =
        d.copy(settings = d.settings.copy(rowIcons = RowIconStyle.Pack.id, iconPack = packageName))

    fun setTintIconPack(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(tintIconPack = on))

    fun setSortByUsage(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(sortByUsage = on))

    fun setWeatherEnabled(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(weatherEnabled = on))

    /** Snaps to the nearest of [WEATHER_INTERVAL_CHOICES], so a hand-edited or restored value still reads as a choice. */
    fun setWeatherRefreshMinutes(d: LauncherData, minutes: Int): LauncherData {
        val nearest = WEATHER_INTERVAL_CHOICES.minBy { kotlin.math.abs(it - minutes) }
        return d.copy(settings = d.settings.copy(weatherRefreshMinutes = nearest))
    }

    fun setHaptics(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(haptics = on))

    fun setScrubHaptic(d: LauncherData, strength: Int): LauncherData =
        d.copy(settings = d.settings.copy(scrubHaptic = HapticStrength.clamp(strength)))

    fun setGestureHaptic(d: LauncherData, strength: Int): LauncherData =
        d.copy(settings = d.settings.copy(gestureHaptic = HapticStrength.clamp(strength)))

    fun setAppsFirst(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(appsFirst = on))

    fun setContactsFirst(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(contactsFirst = on))

    fun setWebSuggestions(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(webSuggestions = on))

    fun setLearnFromPicks(d: LauncherData, on: Boolean): LauncherData =
        d.copy(settings = d.settings.copy(learnFromPicks = on))

    fun hideContactAction(d: LauncherData, h: HiddenContactAction): LauncherData {
        val kept = d.settings.hiddenContactActions
        if (kept.any { it.contact == h.contact && it.action == h.action }) return d
        return d.copy(settings = d.settings.copy(hiddenContactActions = kept + h))
    }

    fun hideEvent(d: LauncherData, h: HiddenEvent): LauncherData =
        d.copy(settings = d.settings.copy(hiddenEvents = d.settings.hiddenEvents + h))

    fun showContactAction(d: LauncherData, contact: String, action: String): LauncherData =
        d.copy(settings = d.settings.copy(hiddenContactActions = d.settings.hiddenContactActions.filterNot { it.contact == contact && it.action == action }))

    fun setHidden(d: LauncherData, component: String, hidden: Boolean): LauncherData =
        d.copy(hiddenApps = if (hidden) d.hiddenApps + component else d.hiddenApps - component)

    /**
     * Removes a folder from the library and from everywhere it is used: favorites and pop-up rows,
     * nested pop-ups too. Anything else in those pop-ups stays, as does an app's own-shortcuts row.
     */
    fun deleteFolder(d: LauncherData, id: String): LauncherData {
        fun isIt(e: Entry) = e.id == id && e.target == Target.Folder
        fun clean(entries: List<Entry>): List<Entry> = entries.filterNot(::isIt).map { e ->
            val popup = e.popup ?: return@map e
            e.copy(
                popup = Popup(
                    popup.rows.mapNotNull { row ->
                        when {
                            row is PopupRow.Item && isIt(row.entry) -> null
                            row is PopupRow.Item -> PopupRow.Item(clean(listOf(row.entry)).single())
                            else -> row
                        }
                    },
                ),
            )
        }
        return d.copy(favorites = clean(d.favorites), folders = clean(d.folders))
    }
}
