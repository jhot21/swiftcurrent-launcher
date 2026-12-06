package me.jhot.swiftcurrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Reads the source manifest: package visibility is a manifest property no Robolectric call resolves faithfully. */
class ManifestTest {
    private val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement

    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun queryIntents(): List<Pair<Set<String>, Set<String>>> {
        val intents = manifest.getElementsByTagName("queries").item(0).let { (it as Element).getElementsByTagName("intent") }
        return (0 until intents.length).map { i ->
            val intent = intents.item(i) as Element
            fun names(tag: String) = (0 until intent.getElementsByTagName(tag).length).map {
                (intent.getElementsByTagName(tag).item(it) as Element).getAttributeNS(androidNs, "name")
            }.toSet()
            names("action") to names("category")
        }
    }

    @Test
    fun the_manifest_queries_launchable_apps() {
        assertTrue(
            queryIntents().any { (actions, categories) ->
                "android.intent.action.MAIN" in actions && "android.intent.category.LAUNCHER" in categories
            },
        )
    }

    @Test
    fun the_manifest_handles_confirm_pin_shortcut_in_an_exported_activity() {
        val activities = manifest.getElementsByTagName("activity")
        val handlers = (0 until activities.length).map { activities.item(it) as Element }.filter { a ->
            val actions = a.getElementsByTagName("action")
            (0 until actions.length).any { (actions.item(it) as Element).getAttributeNS(androidNs, "name") == "android.content.pm.action.CONFIRM_PIN_SHORTCUT" }
        }
        assertEquals(1, handlers.size)
        assertEquals("true", handlers.single().getAttributeNS(androidNs, "exported"))
    }

    @Test
    fun the_manifest_still_queries_create_shortcut_activities() {
        assertTrue(queryIntents().any { (actions, _) -> "android.intent.action.CREATE_SHORTCUT" in actions })
    }

    @Test
    fun the_manifest_asks_for_blanket_package_visibility_so_archived_apps_stay_listed() {
        val perms = manifest.getElementsByTagName("uses-permission")
        val names = (0 until perms.length).map { (perms.item(it) as Element).getAttributeNS(androidNs, "name") }
        assertTrue("android.permission.QUERY_ALL_PACKAGES" in names)
    }

    // Room declares it direct-boot aware with no process: left in the main one, opening the clock database from
    // :alarm before the first unlock would start the launcher process, which crashes there.
    @Test
    fun rooms_invalidation_service_runs_in_the_alarm_process() {
        val services = manifest.getElementsByTagName("service")
        val service = (0 until services.length).map { services.item(it) as Element }
            .single { it.getAttributeNS(androidNs, "name") == "androidx.room.MultiInstanceInvalidationService" }
        assertEquals(":alarm", service.getAttributeNS(androidNs, "process"))
        assertEquals("false", service.getAttributeNS(androidNs, "exported"))
        assertEquals("merge", service.getAttributeNS("http://schemas.android.com/tools", "node"))
    }

    private fun elements(tag: String) = manifest.getElementsByTagName(tag).let { list ->
        (0 until list.length).map { list.item(it) as Element }
    }

    private fun Element.attr(name: String) = getAttributeNS(androidNs, name)

    private fun receiver(name: String) = elements("receiver").single { it.attr("name") == name }

    private val alarmReceivers = listOf("CommandReceiver", "FireReceiver", "SystemReceiver").map { ".clock.engine.$it" }

    @Test
    fun alarms_need_exact_alarms_and_the_boot_broadcast() {
        val names = elements("uses-permission").map { it.attr("name") }
        assertTrue("android.permission.USE_EXACT_ALARM" in names)
        assertTrue("android.permission.RECEIVE_BOOT_COMPLETED" in names)
    }

    // Before the first unlock only :alarm may run; the launcher process would crash on credential storage.
    @Test
    fun alarm_receivers_run_in_the_alarm_process_before_unlock() {
        for (name in alarmReceivers) {
            val receiver = receiver(name)
            assertEquals(name, ":alarm", receiver.attr("process"))
            assertEquals(name, "true", receiver.attr("directBootAware"))
        }
        assertEquals("false", receiver(".clock.engine.CommandReceiver").attr("exported"))
        assertEquals("false", receiver(".clock.engine.FireReceiver").attr("exported"))
    }

    @Test
    fun system_receiver_hears_boot_update_and_clock_changes() {
        val actions = receiver(".clock.engine.SystemReceiver").getElementsByTagName("action").let { list ->
            (0 until list.length).map { (list.item(it) as Element).attr("name") }.toSet()
        }
        assertEquals(
            setOf(
                "android.intent.action.LOCKED_BOOT_COMPLETED",
                "android.intent.action.BOOT_COMPLETED",
                "android.intent.action.MY_PACKAGE_REPLACED",
                "android.intent.action.TIME_SET",
                "android.intent.action.TIMEZONE_CHANGED",
            ),
            actions,
        )
    }

    private val permissions get() = elements("uses-permission").map { it.attr("name") }

    @Test
    fun ringing_has_the_permissions_it_needs() {
        val needed = listOf(
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED",
            "android.permission.USE_FULL_SCREEN_INTENT",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.WAKE_LOCK",
        )
        assertEquals(emptyList<String>(), needed - permissions.toSet())
    }

    // The spec's anti-list: nothing that reaches past an alarm's own business.
    @Test
    fun ringing_asks_for_no_overreaching_permission() {
        val refused = setOf(
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.ACCESS_NOTIFICATION_POLICY",
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
        )
        assertEquals(emptySet<String>(), refused.intersect(permissions.toSet()))
    }

    @Test
    fun ringing_service_runs_in_the_alarm_process_before_unlock() {
        val service = elements("service").single { it.attr("name") == ".clock.ring.RingingService" }
        assertEquals(":alarm", service.attr("process"))
        assertEquals("true", service.attr("directBootAware"))
        assertEquals("false", service.attr("exported"))
        assertEquals("systemExempted", service.attr("foregroundServiceType"))
    }

    @Test
    fun ringing_screen_shows_over_the_lock_screen_and_nowhere_else() {
        val activity = elements("activity").single { it.attr("name") == ".clock.ring.RingingActivity" }
        assertEquals(":alarm", activity.attr("process"))
        assertEquals("true", activity.attr("directBootAware"))
        assertEquals("false", activity.attr("exported"))
        assertEquals("true", activity.attr("showWhenLocked"))
        assertEquals("true", activity.attr("turnScreenOn"))
        assertEquals("true", activity.attr("excludeFromRecents"))
        assertTrue(activity.hasAttributeNS(androidNs, "taskAffinity"))
        assertEquals("", activity.attr("taskAffinity"))
        assertEquals(0, activity.getElementsByTagName("intent-filter").length)
    }

    @Test
    fun the_launcher_itself_is_not_direct_boot_aware() {
        val application = elements("application").single()
        assertTrue(application.attr("directBootAware") != "true")
        assertTrue(home.attr("directBootAware") != "true")
        assertTrue(application.attr("process").isEmpty())
    }

    private val home: Element
        get() {
            val activities = manifest.getElementsByTagName("activity")
            return (0 until activities.length).map { activities.item(it) as Element }
                .single { it.getAttributeNS(androidNs, "name") == ".HomeActivity" }
        }

    @Test
    fun home_handles_every_configuration_change_itself_so_shell_state_is_never_rebuilt() {
        val handled = home.getAttributeNS(androidNs, "configChanges").split("|").toSet()
        val required = setOf(
            "orientation", "screenSize", "smallestScreenSize", "screenLayout", "keyboardHidden", "uiMode",
            "fontScale", "density", "locale", "layoutDirection", "fontWeightAdjustment", "colorMode",
            "navigation", "touchscreen", "mcc", "mnc",
        )
        assertEquals(emptySet<String>(), required - handled)
    }

    @Test
    fun home_is_locked_to_portrait_because_the_capacity_math_is_portrait_only() {
        assertEquals("portrait", home.getAttributeNS(androidNs, "screenOrientation"))
    }

    // The import reads the launcher's credential-protected database, so its receiver is in the main process and not
    // direct-boot aware: BOOT_COMPLETED arrives after the first unlock.
    @Test
    fun the_old_alarm_import_runs_in_the_main_process_after_boot_and_update() {
        val import = receiver(".clock.events.ImportReceiver")
        assertEquals("", import.attr("process"))
        assertEquals("", import.attr("directBootAware"))
        val actions = import.getElementsByTagName("action").let { list ->
            (0 until list.length).map { (list.item(it) as Element).attr("name") }.toSet()
        }
        assertEquals(setOf("android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED"), actions)
        assertTrue(elements("receiver").none { it.attr("name") == ".alarms.AlarmWakeReceiver" })
    }

    private val setAlarmPermission = "com.android.alarm.permission.SET_ALARM"
    private val guardedActions = setOf(
        "android.intent.action.SET_ALARM",
        "android.intent.action.DISMISS_ALARM",
        "android.intent.action.SNOOZE_ALARM",
    )

    /** Every activity, alias, receiver and service. */
    private val components get() = listOf("activity", "activity-alias", "receiver", "service").flatMap(::elements)

    private fun Element.actions() = getElementsByTagName("action").let { list ->
        (0 until list.length).map { (list.item(it) as Element).attr("name") }.toSet()
    }

    // Other apps create, dismiss and snooze alarms only if they hold the permission Clock asks for too.
    @Test
    fun alarm_changing_intents_need_the_set_alarm_permission() {
        val handlers = components.filter { (it.actions() intersect guardedActions).isNotEmpty() }
        assertEquals(guardedActions, handlers.flatMap { it.actions() intersect guardedActions }.toSet())
        for (handler in handlers) {
            assertEquals(handler.attr("name"), setAlarmPermission, handler.attr("permission"))
            assertEquals(handler.attr("name"), "true", handler.attr("exported"))
            assertTrue("android.intent.category.DEFAULT" in handler.categories())
        }
    }

    private fun Element.categories() = getElementsByTagName("category").let { list ->
        (0 until list.length).map { (list.item(it) as Element).attr("name") }.toSet()
    }

    // The alias carries the permission; the activities behind them must not be reachable by their own names. Each
    // alias has its own activity class, which decides what is allowed (Review 11a): a singleTop instance receives
    // intents sent through any alias of its class.
    @Test
    fun the_alarm_intent_activities_are_reachable_only_through_their_own_alias() {
        val targets = mapOf(".clock.api.AlarmChangeActivity" to setAlarmPermission, ".clock.api.AlarmListActivity" to "")
        for ((name, permission) in targets) {
            val activity = elements("activity").single { it.attr("name") == name }
            assertEquals(name, "false", activity.attr("exported"))
            assertEquals(0, activity.getElementsByTagName("intent-filter").length)
            assertEquals("true", activity.attr("excludeFromRecents"))
            assertEquals("", activity.attr("taskAffinity"))
            assertTrue(activity.hasAttributeNS(androidNs, "taskAffinity"))
            // The launcher process: it writes alarms as the launcher does, and is not there before the first unlock.
            assertEquals("", activity.attr("process"))
            assertEquals("", activity.attr("directBootAware"))
            val alias = elements("activity-alias").single { it.attr("targetActivity") == name }
            assertEquals(name, permission, alias.attr("permission"))
        }
        val open = elements("activity-alias").single { it.attr("targetActivity") == ".clock.api.AlarmListActivity" }
        assertEquals(".AlarmListApi", open.attr("name"))
        assertEquals(setOf("android.intent.action.SHOW_ALARMS"), open.actions())
        assertEquals(".AlarmClockApi", elements("activity-alias").single { it.attr("targetActivity") == ".clock.api.AlarmChangeActivity" }.attr("name"))
    }

    // Opening the alarm list changes nothing, so any app may: never behind the permission. Swiftcurrent's own list
    // answers it.
    @Test
    fun show_alarms_is_never_behind_the_permission() {
        val handlers = components.filter { "android.intent.action.SHOW_ALARMS" in it.actions() }
        assertEquals(1, handlers.size)
        for (handler in handlers) {
            assertEquals(handler.attr("name"), "", handler.attr("permission"))
            assertEquals("true", handler.attr("exported"))
            assertTrue("android.intent.category.DEFAULT" in handler.categories())
        }
    }

    // Nothing opens Clock's guarded alarm list any more (Home and the import notice open Clock's launcher entry), so
    // the launcher no longer asks for the permission that guards it.
    @Test
    fun the_launcher_holds_no_set_alarm_permission() {
        assertTrue(setAlarmPermission !in permissions)
    }

    // Emulator, Task 11a: SET_ALARMs back to back (Tasker) lost all but the first. With the first still open, Android
    // only brings its task forward for an equal intent (extras do not count) unless the activity is singleTop, which
    // makes it deliver the new intent, which the activity then handles.
    @Test
    fun alarm_requests_reach_an_open_request_activity_as_new_intents() {
        for (name in listOf(".clock.api.AlarmChangeActivity", ".clock.api.AlarmListActivity")) {
            assertEquals(name, "singleTop", elements("activity").single { it.attr("name") == name }.attr("launchMode"))
        }
    }
}
