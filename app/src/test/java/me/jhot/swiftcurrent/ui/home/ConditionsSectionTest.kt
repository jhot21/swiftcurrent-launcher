package me.jhot.swiftcurrent.ui.home

import android.Manifest
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.context.DefaultMeldModes
import me.jhot.swiftcurrent.context.PairedDevice
import me.jhot.swiftcurrent.context.WifiProblem
import me.jhot.swiftcurrent.core.AccessPoint
import me.jhot.swiftcurrent.core.Condition
import me.jhot.swiftcurrent.core.ContextState
import me.jhot.swiftcurrent.core.WifiState
import me.jhot.swiftcurrent.ui.ScreenshotBackdrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList

/** The "Show when..." section of the favorite edit sheet: staged conditions, pickers and permissions. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class ConditionsSectionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val names = mutableListOf<String>()
    private val saved = mutableListOf<List<Condition>>()
    private var dismissed = 0
    private val requests = CopyOnWriteArrayList<String>()
    private val pairedLoads = CopyOnWriteArrayList<Boolean>()
    private val modeLoads = CopyOnWriteArrayList<Boolean>()

    private val wifiLoads = CopyOnWriteArrayList<Boolean>()
    private val forgotten = CopyOnWriteArrayList<String>()

    private val focused = mutableStateOf(true)
    private val live = mutableStateOf(ContextState())
    private var problem: WifiProblem? = null
    private var refreshes = 0
    private var locationSettingsOpened = 0

    private fun onMain() = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()

    private val earbuds = Condition.Bluetooth("AA:BB:CC:DD:EE:01", "Earbuds")
    private val church = Condition.MeldMode("church")

    private fun res(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    private fun show(
        conditions: List<Condition>? = listOf(earbuds, church),
        context: ContextState = ContextState(),
        paired: List<PairedDevice>? = listOf(PairedDevice("AA:BB:CC:DD:EE:02", "Zed speaker"), PairedDevice("AA:BB:CC:DD:EE:03", "Car")),
        modes: () -> List<String>? = { listOf("church", "work") },
        grant: (String) -> Boolean = { true },
        showCursor: Boolean = true,
        wifi: WifiChoices = WifiChoices(WifiState.Connected("HomeNet", "a4:2b:00:00:00:1f", 7), listOf("HomeNet", "Office", "Cafe")),
    ) {
        live.value = context
        val window = object : WindowInfo {
            override val isWindowFocused: Boolean get() = focused.value
        }
        compose.setContent {
            ScreenshotBackdrop {
                CompositionLocalProvider(LocalWindowInfo provides window) {
                    RenameSheet(
                        currentLabel = "Browser", defaultLabel = "IronFox",
                        onSave = { names += it }, onReset = {}, onDismiss = { dismissed++ },
                        showCursor = showCursor,
                        conditions = conditions,
                        context = live.value,
                        wifiProblem = { problem },
                        onRefresh = { refreshes++ },
                        onOpenLocationSettings = { locationSettingsOpened++ },
                        onConditionsChange = { saved += it },
                        loadPairedDevices = { pairedLoads += onMain(); paired },
                        loadModes = { modeLoads += onMain(); modes() },
                        requestPermission = { p, answer -> requests += p; answer(grant(p)) },
                        loadWifi = { wifiLoads += onMain(); wifi },
                        forgetNetwork = { forgotten += it },
                    )
                }
            }
        }
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitForTag(tag: String) = compose.waitUntil(5_000) { exists(tag) }
    private fun click(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()
    private fun save() = click("rename-save")

    @Test
    fun renders_one_card_per_condition_with_remove_at_the_far_right() {
        show()
        compose.onAllNodesWithTag("condition-0", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag("condition-1", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag("condition-2", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText(res(R.string.conditions_card, res(R.string.conditions_kind_bluetooth), "Earbuds"), useUnmergedTree = true).assertExists()
        compose.onNodeWithText(res(R.string.conditions_card, res(R.string.conditions_kind_meld), "church"), useUnmergedTree = true).assertExists()
        for (i in 0..1) {
            val card = compose.onNodeWithTag("condition-$i", useUnmergedTree = true).getBoundsInRoot()
            val toggle = compose.onNodeWithTag("condition-toggle-$i", useUnmergedTree = true).getBoundsInRoot()
            val remove = compose.onNodeWithTag("condition-remove-$i").getBoundsInRoot()
            assertTrue("remove sits right of the toggle", remove.left >= toggle.right)
            // Nothing else in the card is further right than the remove button.
            assertTrue("remove is at the card's right edge", card.right - remove.right < toggle.left - card.left)
        }
    }

    @Test
    fun toggle_flips_whenTrue() {
        show()
        compose.onNodeWithTag("rename-save").assertIsNotEnabled()
        compose.onNodeWithText(res(R.string.conditions_not_connected)).performScrollTo().performClick()
        compose.onNodeWithText(res(R.string.conditions_inactive)).performScrollTo().performClick()
        compose.onNodeWithTag("rename-save").assertIsEnabled()
        save()
        assertEquals(listOf(listOf(earbuds.copy(whenTrue = false), church.copy(whenTrue = false))), saved)
        // The name did not change, so only the conditions are saved.
        assertEquals(emptyList<String>(), names)
    }

    @Test
    fun remove_drops_the_condition() {
        show()
        click("condition-remove-0")
        compose.onAllNodesWithTag("condition-1", useUnmergedTree = true).assertCountEquals(0)
        save()
        assertEquals(listOf(listOf<Condition>(church)), saved)
    }

    @Test
    fun broken_condition_shows_never_matches_message() {
        // Paired devices are known and the earbuds are not among them.
        show(context = ContextState(pairedBluetooth = setOf("AA:BB:CC:DD:EE:02"), knownModes = setOf("church")))
        compose.onNodeWithText(res(R.string.conditions_broken_device), useUnmergedTree = true).assertExists()
        compose.onAllNodesWithText(res(R.string.conditions_broken_mode), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun add_bluetooth_lists_any_first_then_paired_devices() {
        show(conditions = emptyList())
        click("condition-add")
        click("condition-add-bluetooth")
        waitForTag("bt-device-AA:BB:CC:DD:EE:03")
        assertEquals(listOf(Manifest.permission.BLUETOOTH_CONNECT), requests.toList())
        // Read off the main thread.
        assertEquals(listOf(false), pairedLoads.toList())
        val any = compose.onNodeWithTag("bt-any").getBoundsInRoot()
        val car = compose.onNodeWithTag("bt-device-AA:BB:CC:DD:EE:03").getBoundsInRoot()
        val zed = compose.onNodeWithTag("bt-device-AA:BB:CC:DD:EE:02").getBoundsInRoot()
        // Any first, then by friendly name.
        assertTrue(any.top < car.top && car.top < zed.top)
        click("bt-device-AA:BB:CC:DD:EE:02")
        compose.waitUntil(5_000) { !exists("bt-any") }
        click("condition-add")
        click("condition-add-bluetooth")
        // "Any" is there before the list and moves up when it arrives, which can swallow the tap.
        waitForTag("bt-device-AA:BB:CC:DD:EE:03")
        click("bt-any")
        save()
        assertEquals(
            listOf(listOf(Condition.Bluetooth("AA:BB:CC:DD:EE:02", "Zed speaker"), Condition.Bluetooth(null, res(R.string.conditions_any_bluetooth)))),
            saved,
        )
    }

    @Test
    fun a_device_with_a_blank_name_is_stored_under_its_address() {
        show(conditions = emptyList(), paired = listOf(PairedDevice("AA:BB:CC:DD:EE:04", " ")))
        click("condition-add")
        click("condition-add-bluetooth")
        waitForTag("bt-device-AA:BB:CC:DD:EE:04")
        click("bt-device-AA:BB:CC:DD:EE:04")
        save()
        assertEquals(listOf(listOf(Condition.Bluetooth("AA:BB:CC:DD:EE:04", "AA:BB:CC:DD:EE:04"))), saved)
    }

    @Test
    fun add_bluetooth_requests_permission_first_and_adds_nothing_when_denied() {
        show(conditions = emptyList(), grant = { false })
        click("condition-add")
        click("condition-add-bluetooth")
        compose.waitForIdle()
        assertEquals(listOf(Manifest.permission.BLUETOOTH_CONNECT), requests.toList())
        assertEquals(false, exists("bt-any"))
        assertEquals(emptyList<Boolean>(), pairedLoads.toList())
        compose.onAllNodesWithTag("condition-0", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("rename-save").assertIsNotEnabled()
    }

    @Test
    fun add_meld_requests_permission_then_lists_modes_read_at_open() {
        var modes = listOf("church", "work")
        show(conditions = emptyList(), modes = { modes })
        click("condition-add")
        click("condition-add-meld")
        waitForTag("meld-mode-work")
        assertEquals(listOf(DefaultMeldModes.PERMISSION), requests.toList())
        click("meld-mode-work")
        compose.waitUntil(5_000) { !exists("meld-mode-work") }
        // A mode made since the last open shows the next time the picker opens.
        modes = listOf("church", "work", "gym")
        click("condition-add")
        click("condition-add-meld")
        waitForTag("meld-mode-gym")
        assertEquals(2, modeLoads.size)
        assertEquals(listOf(false, false), modeLoads.toList())
        click("meld-mode-gym")
        save()
        assertEquals(listOf(listOf<Condition>(Condition.MeldMode("work"), Condition.MeldMode("gym"))), saved)
    }

    @Test
    fun adding_a_duplicate_condition_is_ignored() {
        show(conditions = listOf(church))
        click("condition-add")
        click("condition-add-meld")
        waitForTag("meld-mode-church")
        click("meld-mode-church")
        compose.waitUntil(5_000) { !exists("meld-mode-church") }
        compose.onAllNodesWithTag("condition-1", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("rename-save").assertIsNotEnabled()
    }

    @Test
    fun saving_applies_staged_conditions_and_dismiss_discards_them() {
        show()
        click("condition-remove-1")
        compose.onNodeWithTag("rename-field").performTextReplacement("Web")
        save()
        assertEquals(listOf(listOf<Condition>(earbuds)), saved)
        assertEquals(listOf("Web"), names)
    }

    @Test
    fun dismissing_discards_staged_conditions() {
        show()
        click("condition-remove-1")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(1, dismissed)
        assertEquals(emptyList<List<Condition>>(), saved)
        assertEquals(emptyList<String>(), names)
    }

    @Test
    fun section_absent_when_conditions_null() {
        show(conditions = null)
        compose.onAllNodesWithTag("conditions-section", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag("condition-add").assertCountEquals(0)
    }

    @Test
    fun an_empty_list_offers_add_without_the_must_hold_line() {
        show(conditions = emptyList())
        compose.onAllNodesWithTag("conditions-section", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText(res(R.string.conditions_all_must_hold), useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("condition-add").assertExists()
    }

    @Test
    fun all_conditions_must_hold_line_shown() {
        show()
        compose.onNodeWithText(res(R.string.conditions_all_must_hold), useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun rename_sheet_with_conditions() {
        show(context = ContextState(pairedBluetooth = setOf("AA:BB:CC:DD:EE:02"), knownModes = setOf("church")), showCursor = false)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/snapshots/rename_sheet_conditions.png")
    }

    @Test
    fun adding_same_name_keeps_the_pinned_list() {
        val pinned = listOf<Condition>(Condition.Wifi("X", listOf("a4:2b:00:00:00:1f")))
        assertEquals(pinned, pinned.adding(Condition.Wifi("X")))
    }

    private fun openWifiPicker() {
        click("condition-add")
        click("condition-add-wifi")
        waitForTag("wifi-name-field")
    }

    private fun pickWifi(tag: String) {
        openWifiPicker()
        waitForTag(tag)
        click(tag)
        compose.waitUntil(5_000) { !exists("wifi-name-field") }
    }

    @Test
    fun add_wifi_offers_the_current_network_first_then_the_others_seen() {
        show(conditions = emptyList())
        openWifiPicker()
        waitForTag("wifi-seen-Cafe")
        assertEquals(listOf(Manifest.permission.ACCESS_FINE_LOCATION), requests.toList())
        assertEquals(listOf(false), wifiLoads.toList())
        val current = compose.onNodeWithTag("wifi-current").getBoundsInRoot()
        val office = compose.onNodeWithTag("wifi-seen-Office").getBoundsInRoot()
        val cafe = compose.onNodeWithTag("wifi-seen-Cafe").getBoundsInRoot()
        assertTrue(current.top < office.top && office.top < cafe.top)
        // The current network is listed once, and cannot be forgotten while connected.
        assertEquals(false, exists("wifi-seen-HomeNet"))
        assertEquals(false, exists("wifi-forget-HomeNet"))
    }

    @Test
    fun the_current_a_seen_and_a_typed_network_can_each_be_added() {
        show(conditions = emptyList())
        pickWifi("wifi-current")
        pickWifi("wifi-seen-Office")
        openWifiPicker()
        assertEquals(false, exists("wifi-name-add"))
        compose.onNodeWithTag("wifi-name-field").performTextReplacement("   ")
        assertEquals(false, exists("wifi-name-add"))
        compose.onNodeWithTag("wifi-name-field").performTextReplacement("Library")
        click("wifi-name-add")
        compose.waitUntil(5_000) { !exists("wifi-name-field") }
        save()
        assertEquals(listOf(listOf<Condition>(Condition.Wifi("HomeNet"), Condition.Wifi("Office"), Condition.Wifi("Library"))), saved)
    }

    @Test
    fun a_typed_name_loses_the_space_a_keyboard_adds() {
        show(conditions = emptyList())
        openWifiPicker()
        compose.onNodeWithTag("wifi-name-field").performTextReplacement("Coffee Shop ")
        click("wifi-name-add")
        compose.waitUntil(5_000) { !exists("wifi-name-field") }
        save()
        assertEquals(listOf(listOf<Condition>(Condition.Wifi("Coffee Shop"))), saved)
    }

    @Test
    fun the_name_field_asks_the_keyboard_not_to_correct_or_capitalize() {
        show(conditions = emptyList())
        openWifiPicker()
        compose.onNodeWithTag("wifi-name-field").performClick()
        compose.waitForIdle()
        val info = EditorInfo()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView.findFocus()
            assertNotNull(view.onCreateInputConnection(info))
        }
        assertEquals(0, info.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        assertEquals(0, info.inputType and (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS))
    }

    @Test
    fun forgetting_a_network_removes_its_row() {
        show(conditions = emptyList())
        openWifiPicker()
        waitForTag("wifi-forget-Office")
        click("wifi-forget-Office")
        compose.waitUntil(5_000) { !exists("wifi-seen-Office") && forgotten.isNotEmpty() }
        assertEquals(listOf("Office"), forgotten.toList())
        assertTrue(exists("wifi-seen-Cafe"))
    }

    @Test
    fun a_hidden_network_name_is_said_rather_than_listed() {
        show(conditions = emptyList(), wifi = WifiChoices(WifiState.Hidden(7), emptyList()))
        openWifiPicker()
        compose.waitUntil(5_000) { compose.onAllNodesWithText(res(R.string.conditions_wifi_hidden)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(false, exists("wifi-current"))
    }

    @Test
    fun wifi_picker() {
        show(conditions = emptyList(), showCursor = false)
        openWifiPicker()
        waitForTag("wifi-seen-Cafe")
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().captureRoboImage("src/test/snapshots/wifi_picker.png")
    }

    private val first = "a4:2b:00:00:00:1f"
    private val second = "a4:2b:00:00:00:20"
    private fun at(bssid: String?, ssid: String = "HomeNet") = ContextState(wifi = WifiState.Connected(ssid, bssid, 7))
    private val home = Condition.Wifi("HomeNet")
    private fun shows(id: Int) = compose.onAllNodesWithText(res(id), substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun refocus() {
        compose.runOnUiThread { focused.value = false }
        compose.waitForIdle()
        compose.runOnUiThread { focused.value = true }
        compose.waitForIdle()
    }

    @Test
    fun a_missing_permission_is_said_on_the_card_and_allow_asks_for_it() {
        problem = WifiProblem.NeedsPermission
        show(conditions = listOf(home), grant = { problem = null; true })
        assertTrue(shows(R.string.conditions_wifi_needs_permission))
        click("wifi-problem")
        compose.waitForIdle()
        assertEquals(listOf(Manifest.permission.ACCESS_FINE_LOCATION), requests.toList())
        assertEquals(false, shows(R.string.conditions_wifi_needs_permission))
    }

    @Test
    fun location_off_opens_its_settings_and_the_hint_clears_on_return() {
        problem = WifiProblem.LocationOff
        show(conditions = listOf(home))
        click("wifi-problem")
        assertEquals(1, locationSettingsOpened)
        assertTrue(shows(R.string.conditions_wifi_location_off))
        assertEquals(0, refreshes)

        problem = null
        refocus()
        assertEquals(false, shows(R.string.conditions_wifi_location_off))
        assertEquals(1, refreshes)
    }

    @Test
    fun only_wifi_cards_carry_the_hint_and_refocus_without_one_refreshes_nothing() {
        problem = WifiProblem.LocationOff
        show(conditions = listOf(earbuds, church))
        assertEquals(false, exists("wifi-problem"))
        assertEquals(false, exists("wifi-ap-add"))
        refocus()
        assertEquals(0, refreshes)
    }

    @Test
    fun the_current_access_point_is_pinned_and_unpinned_back_to_any() {
        show(conditions = listOf(home), context = at(first))
        assertTrue(shows(R.string.conditions_wifi_any_ap))
        click("wifi-ap-add")
        assertEquals(false, shows(R.string.conditions_wifi_any_ap))
        compose.onNodeWithTag("wifi-ap-add").assertIsNotEnabled()
        save()
        assertEquals(listOf(listOf<Condition>(home.copy(accessPoints = listOf(first)))), saved)

        click("wifi-ap-remove-$first")
        assertTrue(shows(R.string.conditions_wifi_any_ap))
    }

    @Test
    fun add_current_needs_this_network_and_a_known_unlisted_access_point() {
        show(conditions = listOf(home.copy(accessPoints = listOf(first))), context = at(second))
        compose.onNodeWithTag("wifi-ap-add").assertIsEnabled()
        // Each of these is reached with the sheet already open.
        for (state in listOf(at(first), at(second, ssid = "Office"), at(null), ContextState(wifi = WifiState.Hidden(7)), ContextState())) {
            compose.runOnUiThread { live.value = state }
            compose.waitForIdle()
            compose.onNodeWithTag("wifi-ap-add").assertIsNotEnabled()
        }
    }

    @Test
    fun a_tall_wifi_card_keeps_its_remove_button_by_the_title() {
        show(conditions = listOf(home.copy(accessPoints = listOf(first, second))))
        val remove = compose.onNodeWithTag("condition-remove-0").getBoundsInRoot()
        val toggle = compose.onNodeWithTag("condition-toggle-0", useUnmergedTree = true).getBoundsInRoot()
        val pinned = compose.onNodeWithTag("wifi-ap-remove-$first").getBoundsInRoot()
        // Level with the title and toggle, so it cannot be taken for a row's own cross.
        assertTrue(remove.bottom <= toggle.bottom)
        assertTrue(remove.bottom <= pinned.top)
    }

    @Test
    fun wifi_card() {
        problem = WifiProblem.LocationOff
        show(conditions = listOf(home.copy(accessPoints = listOf(first, second))), showCursor = false)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/snapshots/wifi_card.png")
    }

    private val lodge = Condition.Wifi("Lodge", nearby = true)
    private fun near(vararg bssids: String) = ContextState(nearby = bssids.map { AccessPoint("Lodge", it) })

    @Test
    fun a_nearby_network_that_was_never_joined_can_be_picked() {
        show(conditions = emptyList(), wifi = WifiChoices(WifiState.Off, listOf("Office")))
        openWifiPicker()
        waitForTag("wifi-seen-Office")
        // A scan can land after the picker has opened.
        compose.runOnUiThread { live.value = near(first) }
        waitForTag("wifi-seen-Lodge")
        // Only a joined network can be forgotten.
        assertEquals(false, exists("wifi-forget-Lodge"))
        click("wifi-mode-nearby")
        val lodgeRow = compose.onNodeWithTag("wifi-seen-Lodge").getBoundsInRoot()
        val office = compose.onNodeWithTag("wifi-seen-Office").getBoundsInRoot()
        assertTrue(lodgeRow.top < office.top)
        click("wifi-seen-Lodge")
        compose.waitUntil(5_000) { !exists("wifi-name-field") }
        save()
        assertEquals(listOf(listOf<Condition>(lodge)), saved)
    }

    @Test
    fun a_wifi_card_switches_between_connected_and_nearby() {
        show(conditions = listOf(home))
        click("wifi-mode-nearby")
        save()
        assertEquals(listOf(listOf<Condition>(home.copy(nearby = true))), saved)
        compose.onNodeWithTag("wifi-mode-nearby").assertIsSelected()
        click("wifi-mode-connected")
        compose.onNodeWithTag("wifi-mode-connected").assertIsSelected()
    }

    @Test
    fun a_nearby_card_pins_every_access_point_in_range() {
        show(conditions = listOf(lodge), context = near(first, second))
        click("wifi-ap-add")
        compose.onNodeWithTag("wifi-ap-add").assertIsNotEnabled()
        save()
        assertEquals(listOf(listOf<Condition>(lodge.copy(accessPoints = listOf(first, second)))), saved)
    }

    private fun says(id: Int) = compose.onAllNodesWithText(res(id)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun an_empty_nearby_list_says_why() {
        show(conditions = emptyList(), wifi = WifiChoices(WifiState.Off, emptyList(), WifiProblem.LocationOff))
        openWifiPicker()
        click("wifi-mode-nearby")
        assertTrue(says(R.string.conditions_wifi_location_off))
        assertEquals(false, says(R.string.conditions_wifi_none_nearby))
    }

    @Test
    fun an_empty_nearby_list_without_a_problem_says_nothing_is_in_range() {
        show(conditions = emptyList(), wifi = WifiChoices(WifiState.Off, emptyList()))
        openWifiPicker()
        assertEquals(false, says(R.string.conditions_wifi_none_nearby))
        click("wifi-mode-nearby")
        assertTrue(says(R.string.conditions_wifi_none_nearby))
    }

    private fun top(tag: String) = compose.onNodeWithTag(tag).getBoundsInRoot().top
    private fun type(name: String) {
        compose.onNodeWithTag("wifi-name-field").performTextReplacement(name)
        compose.waitForIdle()
    }

    @Test
    fun the_name_field_sits_above_every_network() {
        show(conditions = emptyList(), context = near(first), wifi = WifiChoices(WifiState.Off, listOf("Office")))
        openWifiPicker()
        waitForTag("wifi-seen-Lodge")
        for (mode in listOf("wifi-mode-connected", "wifi-mode-nearby")) {
            click(mode)
            assertTrue(top("wifi-name-field") < top("wifi-seen-Office") && top("wifi-name-field") < top("wifi-seen-Lodge"))
        }
    }

    @Test
    fun typing_narrows_the_list_by_any_part_of_a_name_ignoring_case() {
        show(conditions = emptyList())
        openWifiPicker()
        waitForTag("wifi-seen-Cafe")
        type("FF")
        assertTrue(exists("wifi-seen-Office"))
        assertEquals(false, exists("wifi-seen-Cafe"))
        assertEquals(false, exists("wifi-current"))
        type("net")
        assertTrue(exists("wifi-current"))
    }

    @Test
    fun adding_is_offered_first_unless_the_name_is_listed() {
        show(conditions = emptyList())
        openWifiPicker()
        waitForTag("wifi-seen-Office")
        type("Off")
        assertTrue(top("wifi-name-add") < top("wifi-seen-Office"))
        type("Office")
        assertEquals(false, exists("wifi-name-add"))
        type("HomeNet")
        assertEquals(false, exists("wifi-name-add"))
        // Names differ by case, so another casing is still a network of its own.
        type("office")
        assertTrue(exists("wifi-name-add"))
    }

    @Test
    fun the_keyboards_done_takes_the_listed_name_over_the_typed_casing() {
        show(conditions = emptyList())
        openWifiPicker()
        waitForTag("wifi-seen-Office")
        type("office")
        compose.onNodeWithTag("wifi-name-field").performImeAction()
        compose.waitUntil(5_000) { !exists("wifi-name-field") }
        save()
        assertEquals(listOf(listOf<Condition>(Condition.Wifi("Office"))), saved)
    }

    private val many = WifiChoices(WifiState.Off, (10..39).map { "Network $it" })
    private fun sheetTop() = compose.onAllNodesWithTag("sheet-surface").onLast().getBoundsInRoot().top

    @Test
    fun a_long_list_takes_the_height_of_the_screen_and_scrolls_under_the_field() {
        show(conditions = emptyList(), wifi = many)
        openWifiPicker()
        waitForTag("wifi-seen-Network 39")
        assertTrue("sheet top ${sheetTop()}", sheetTop() < 60.dp)
        val field = top("wifi-name-field")
        compose.onNodeWithTag("wifi-seen-Network 39").performScrollTo().assertIsDisplayed()
        assertEquals(field, top("wifi-name-field"))
        // Typing goes back to the top, where adding is offered.
        type("Network 3")
        compose.onNodeWithTag("wifi-name-add").assertIsDisplayed()
    }

    @Test
    fun filtering_does_not_shrink_the_sheet() {
        show(conditions = emptyList(), wifi = many)
        openWifiPicker()
        waitForTag("wifi-seen-Network 39")
        val before = sheetTop()
        type("Network 11")
        assertEquals(before, sheetTop())
    }

    @Test
    fun a_nearby_card_can_pin_the_connected_access_point_before_a_scan_lists_it() {
        show(conditions = listOf(home.copy(nearby = true)), context = at(first))
        click("wifi-ap-add")
        save()
        assertEquals(listOf(listOf<Condition>(home.copy(nearby = true, accessPoints = listOf(first)))), saved)
    }

    @Test
    fun switching_a_card_onto_another_ones_subject_leaves_one_card() {
        show(conditions = listOf(home, home.copy(nearby = true)))
        compose.onAllNodesWithTag("wifi-mode-nearby")[0].performScrollTo().performClick()
        save()
        assertEquals(listOf(listOf<Condition>(home.copy(nearby = true))), saved)
    }
}
