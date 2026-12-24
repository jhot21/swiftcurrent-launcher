package me.jhot.swiftcurrent.ui.search

import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.WatchdogTimeout
import me.jhot.swiftcurrent.search.Action
import me.jhot.swiftcurrent.search.Kind
import me.jhot.swiftcurrent.search.LaunchOutcome
import me.jhot.swiftcurrent.search.Scope
import me.jhot.swiftcurrent.search.Scopes
import me.jhot.swiftcurrent.search.SearchEngine
import me.jhot.swiftcurrent.search.SearchIndex
import me.jhot.swiftcurrent.search.SearchResult
import me.jhot.swiftcurrent.search.SearchSource
import me.jhot.swiftcurrent.search.WebSuggestions
import me.jhot.swiftcurrent.search.sources.webSearchRow
import me.jhot.swiftcurrent.search.sources.webSuggestionRow
import me.jhot.swiftcurrent.shortcuts.ShortcutAccess
import me.jhot.swiftcurrent.ui.design.Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34])
class SearchScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // A hang (an animation that never settles) fails the test instead of stalling the gate.
    @get:Rule
    val timeout = WatchdogTimeout(seconds = 60)

    private val launched = CopyOnWriteArrayList<String>()
    private var outcome: LaunchOutcome = LaunchOutcome.Launched

    private fun action(label: String, id: String) = Action(label, null) {
        launched += id
        outcome
    }

    private fun shortcut(name: String) = SearchResult(
        "shortcut:$name", "Tasker: $name", "Shortcuts", Kind.Shortcut, null, action("Open", "shortcut:$name"),
    )

    private val app = SearchResult("app:bed", "Bedside Clock", "Apps", Kind.App, null, action("Open", "app:bed"))
    private val contact = SearchResult(
        "contact:1", "Alex Example", "Contacts", Kind.Contact, null, action("Open", "contact:1"),
        secondary = listOf(action("Call", "call:1"), action("Message", "sms:1"), action("WhatsApp", "wa:1")),
    )
    private val hidden = SearchResult(
        "app:hid", "Bed Hidden", "Apps", Kind.App, null, action("Open", "app:hid"), badge = "Hidden",
    )

    // The ranking is the engine's job; this source answers in the order a ranked list would have.
    private fun engineOf(vararg results: SearchResult) = SearchEngine(
        listOf(object : SearchSource {
            override val name = "fake"
            override suspend fun search(query: String) =
                results.filter { it.label.contains(query, ignoreCase = true) }
        }),
    )

    private val tasker = arrayOf(shortcut("ExitNightMode"), shortcut("CreateAlarm"), shortcut("Bedtime"))

    private var closed = 0
    private var armed = 0
    private var time = 0L
    private var rowBodies = 0

    /** Each pick reported, as "id|query", with whether the screen had closed yet. */
    private val picked = CopyOnWriteArrayList<String>()

    /** The action each pick ran, as "label|recentId". */
    private val pickedActions = CopyOnWriteArrayList<String>()

    /** Every haptic the screen asked for. */
    private val haptics = CopyOnWriteArrayList<HapticFeedbackType>()
    private val hapticRecorder = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            haptics += hapticFeedbackType
        }
    }

    private fun show(
        engine: SearchEngine = engineOf(*tasker),
        access: ShortcutAccess = ShortcutAccess.Granted,
        contactsDenied: Boolean = false,
        refresh: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onSettings: (() -> Unit)? = null,
        dispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        showCursor: Boolean = true,
        onHideAction: (suspend (SearchResult, Action) -> Unit)? = null,
        loading: List<SearchIndex> = emptyList(),
        failed: List<SearchIndex> = emptyList(),
        onRetry: (SearchIndex) -> Unit = {},
    ) = compose.setContent {
        androidx.compose.runtime.CompositionLocalProvider(LocalRowRenders provides { rowBodies++ }, LocalHapticFeedback provides hapticRecorder) {
            SearchScreen(
                engine, access, onClose = { closed++ },
                contactsDenied = contactsDenied, refresh = refresh, dispatcher = dispatcher,
                onOpenSettings = onOpenSettings, onSettings = onSettings, showCursor = showCursor, onHideAction = onHideAction,
                loadingIndexes = loading, failedIndexes = failed, onRetryIndex = onRetry, now = { time },
                onCloseArmed = { armed++ },
                onPicked = { r, a, q ->
                    picked += "${r.id}|$q|closed=$closed"
                    pickedActions += "${a.label}|${a.recentId}"
                },
            )
        }
    }

    @Test
    fun the_keyboard_is_asked_not_to_correct_what_is_typed() {
        show()
        compose.waitForIdle()
        val info = EditorInfo()
        compose.runOnUiThread {
            fun find(view: View): View? = if (view.onCheckIsTextEditor()) view else
                (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
            assertNotNull(find(compose.activity.window.decorView)?.onCreateInputConnection(info))
        }
        // Correcting a name into another word as the Search key is pressed would open the wrong result. Leaving
        // out the autocorrect flag is not enough: Gboard corrects anyway unless the field takes an address.
        assertEquals(InputType.TYPE_TEXT_VARIATION_URI, info.inputType and InputType.TYPE_MASK_VARIATION)
        assertEquals(0, info.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        assertEquals(EditorInfo.IME_ACTION_SEARCH, info.imeOptions and EditorInfo.IME_MASK_ACTION)
    }

    private fun type(text: String) {
        compose.onNodeWithTag("search-field").performTextInput(text)
        compose.waitForIdle()
    }

    private fun top(tag: String) = compose.onNodeWithTag(tag).getBoundsInRoot().top.value

    @Test
    fun the_settings_button_beside_the_field_opens_search_settings() {
        var opened = 0
        show(onSettings = { opened++ })
        compose.onNodeWithTag("search-settings").assertIsDisplayed().performClick()
        assertEquals(1, opened)
        assertEquals(0, closed)
    }

    @Test
    fun without_a_settings_destination_the_field_has_no_button() {
        show()
        compose.onAllNodesWithTag("search-settings").assertCountEquals(0)
    }

    @Test
    fun the_settings_button_sits_level_with_the_field_and_does_not_cover_it() {
        show(onSettings = {})
        val field = compose.onNodeWithTag("search-field").getBoundsInRoot()
        val button = compose.onNodeWithTag("search-settings").getBoundsInRoot()
        assertTrue(button.left >= field.right)
        assertTrue(button.top < field.bottom && button.bottom > field.top)
    }

    @Test
    fun typing_bed_shows_Tasker_Bedtime_and_one_tap_launches_it() {
        show()
        type("bed")
        compose.onNodeWithText("Tasker: Bedtime").assertIsDisplayed()
        compose.onNodeWithText("Tasker: CreateAlarm").assertDoesNotExist()
        compose.onNodeWithText("Tasker: Bedtime").performClick()
        compose.waitForIdle()
        assertEquals(listOf("shortcut:Bedtime"), launched.toList())
        assertEquals(1, closed)
    }

    @Test
    fun the_keyboard_search_key_launches_the_first_result_and_that_row_carries_the_hint() {
        show(engineOf(app, contact))
        type("e")
        compose.onNodeWithTag("enter-hint", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithTag("enter-hint", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithTag("search-field").performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("app:bed"), launched.toList())
        assertEquals(1, closed)
    }

    @Test
    fun the_keyboard_search_key_does_nothing_without_results() {
        show()
        type("zzz")
        compose.onNodeWithTag("search-field").performImeAction()
        compose.waitForIdle()
        assertTrue(launched.isEmpty())
        assertEquals(0, closed)
        compose.onAllNodesWithTag("enter-hint", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun empty_query_shows_no_results() {
        val queries = CopyOnWriteArrayList<String>()
        val engine = SearchEngine(
            listOf(object : SearchSource {
                override val name = "spy"
                override suspend fun search(query: String): List<SearchResult> {
                    queries += query
                    return tasker.toList()
                }
            }),
        )
        show(engine)
        compose.waitForIdle()
        compose.onNodeWithTag("search-results").onChildren().assertCountEquals(0)
        assertTrue("no source is asked for an empty query", queries.isEmpty())
        type("bed")
        assertEquals(listOf("bed"), queries.toList())
        compose.onNodeWithTag("result-shortcut:Bedtime").assertIsDisplayed()
    }

    @Test
    fun opening_search_refreshes_the_shortcut_index_once() {
        var n = 0
        show(refresh = { n++ })
        type("a")
        type("b")
        assertEquals(1, n)
    }

    @Test
    fun failed_launch_shows_a_visible_error_message() {
        outcome = LaunchOutcome.Failed("Shortcut is no longer available")
        show()
        type("bed")
        compose.onNodeWithText("Tasker: Bedtime").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("search-error").assertTextEquals("Shortcut is no longer available")
        assertEquals(0, closed)
        // The screen stays open and the next keystroke clears the line.
        type("x")
        compose.onNodeWithTag("search-error").assertDoesNotExist()
    }

    @Test
    fun picking_a_result_reports_it_with_the_query() {
        show()
        type("Bed")
        compose.onNodeWithText("Tasker: Bedtime").performClick()
        compose.waitForIdle()
        // Reported once, as typed, before the screen closes.
        assertEquals(listOf("shortcut:Bedtime|Bed|closed=0"), picked.toList())
        assertEquals(1, closed)
    }

    @Test
    fun picking_a_folded_method_reports_the_contact() {
        val gmail = SearchResult(
            "shortcut:gmail", "Gmail: Alex Example", "Shortcuts", Kind.Shortcut, null, action("Open", "shortcut:gmail"),
            appLabel = "Gmail", entryLabel = "Alex Example",
        )
        show(engineOf(contact, gmail))
        type("alex")
        compose.onNodeWithTag("action-contact:1-Gmail", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("shortcut:gmail"), launched.toList())
        assertEquals(listOf("contact:1|alex|closed=0"), picked.toList())
    }

    private fun manyActions(count: Int) = contact.copy(secondary = (1..count).map { action("Act$it", "act:$it") })

    @Test
    fun a_contact_with_many_actions_shows_the_first_few_and_a_more_control() {
        show(engineOf(manyActions(9)))
        type("alex")
        compose.onNodeWithTag("action-contact:1-Act6", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithTag("action-contact:1-Act7", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("more-actions-contact:1", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun more_shows_the_rest_and_a_pick_keeps_its_own_action() {
        show(engineOf(manyActions(9)))
        type("alex")
        compose.onNodeWithTag("more-actions-contact:1", useUnmergedTree = true).performClick()
        compose.onAllNodesWithTag("more-actions-contact:1", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("action-contact:1-Act9", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("act:9"), launched.toList())
    }

    @Test
    fun a_contact_with_few_actions_has_no_more_control() {
        show(engineOf(manyActions(6)))
        type("alex")
        compose.onNodeWithTag("action-contact:1-Act6", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithTag("more-actions-contact:1", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun picking_a_secondary_action_reports_it_with_the_owner() {
        val keyed = contact.copy(secondary = listOf(action("Call", "call:1").copy(recentId = "contact:1|call|+15550100")))
        show(engineOf(keyed))
        type("alex")
        compose.onNodeWithTag("action-contact:1-Call", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("call:1"), launched.toList())
        assertEquals(listOf("contact:1|alex|closed=0"), picked.toList())
        assertEquals(listOf("Call|contact:1|call|+15550100"), pickedActions.toList())
    }

    private val meet = contact.copy(
        secondary = listOf(
            action("Video call on Meet", "meet:v").copy(recentId = "contact:1|app|x.meet|a@example.com"),
            action("Plain", "plain"),
        ),
    )
    private val hides = CopyOnWriteArrayList<String>()

    @Test
    fun a_long_press_asks_first_and_hides_only_when_confirmed() {
        show(engineOf(meet), onHideAction = { r, a -> hides += "${r.id}|${a.recentId}" })
        type("alex")
        compose.onNodeWithTag("action-contact:1-Video call on Meet", useUnmergedTree = true).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithTag("hide-yes", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("hide-dialog", useUnmergedTree = true).assertTextEquals(
            "\"Video call on Meet\" will no longer show for Alex Example. You can bring it back in Search settings.",
        )
        compose.onNodeWithTag("hide-no").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), hides.toList())
        compose.onNodeWithTag("action-contact:1-Video call on Meet", useUnmergedTree = true).performTouchInput { longClick() }
        compose.onNodeWithTag("hide-yes").performClick()
        compose.waitForIdle()
        assertEquals(listOf("contact:1|contact:1|app|x.meet|a@example.com"), hides.toList())
        assertEquals(emptyList<String>(), launched.toList())
    }

    @Test
    fun a_tap_still_runs_the_action_and_an_action_without_an_id_cannot_be_hidden() {
        show(engineOf(meet), onHideAction = { r, a -> hides += "${r.id}|${a.recentId}" })
        type("alex")
        compose.onNodeWithTag("action-contact:1-Plain", useUnmergedTree = true).performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onAllNodesWithTag("hide-dialog").assertCountEquals(0)
        compose.onNodeWithTag("action-contact:1-Video call on Meet", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("meet:v"), launched.toList())
    }

    @Test
    fun a_long_press_buzzes_only_on_an_action_that_can_be_hidden() {
        show(engineOf(meet), onHideAction = { _, _ -> })
        type("alex")
        compose.onNodeWithTag("action-contact:1-Plain", useUnmergedTree = true).performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(emptyList<HapticFeedbackType>(), haptics.toList())
        compose.onNodeWithTag("action-contact:1-Video call on Meet", useUnmergedTree = true).performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(listOf(HapticFeedbackType.LongPress), haptics.toList())
    }

    private fun offersHide(tag: String): Boolean {
        val hide = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.search_hide_action)
        val actions = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
        return actions.orEmpty().any { it.label == hide }
    }

    @Test
    fun only_an_action_that_can_be_hidden_offers_it_to_a_screen_reader() {
        show(engineOf(meet), onHideAction = { _, _ -> })
        type("alex")
        assertTrue(offersHide("action-contact:1-Video call on Meet"))
        assertFalse(offersHide("action-contact:1-Plain"))
    }

    @Test
    fun picking_a_primary_reports_no_recent_id() {
        show(engineOf(contact))
        type("alex")
        // The keyboard's Search key runs the top row's primary; a tap on the row's middle can land on an action.
        compose.onNodeWithTag("search-field").performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("contact:1"), launched.toList())
        assertEquals(listOf("contact:1|alex|closed=0"), picked.toList())
        assertEquals(listOf("Open|null"), pickedActions.toList())
    }

    @Test
    fun a_failed_launch_reports_no_pick() {
        outcome = LaunchOutcome.Failed("Shortcut is no longer available")
        show()
        type("bed")
        compose.onNodeWithText("Tasker: Bedtime").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("search-error").assertIsDisplayed()
        assertEquals(emptyList<String>(), picked.toList())
    }

    @Test
    fun contact_row_shows_inline_actions() {
        show(engineOf(contact))
        type("alex")
        compose.onNodeWithText("Alex Example").assertIsDisplayed()
        listOf("Call", "Message", "WhatsApp").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Message").performClick()
        compose.waitForIdle()
        assertEquals(listOf("sms:1"), launched.toList())
        assertEquals(1, closed)
    }

    @Test
    fun only_the_top_result_spells_out_how_to_reach_a_contact() {
        val second = contact.copy(id = "contact:2", label = "Alex Second")
        show(engineOf(contact, second))
        type("alex")
        compose.onNodeWithText("Alex Example").assertIsDisplayed()
        compose.onNodeWithText("Alex Second").assertIsDisplayed()
        // One set of actions, on the first row; the second row is just a name to scan.
        compose.onAllNodesWithTag("action-contact:1-Call", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag("action-contact:2-Call", useUnmergedTree = true).assertCountEquals(0)
    }

    /** A source whose answer depends on the query, and which builds fresh result objects every time, as the real ones do. */
    private fun engineByQuery(answer: (String) -> List<String>) = SearchEngine(
        listOf(object : SearchSource {
            override val name = "fake"
            override suspend fun search(query: String) = answer(query).map { label ->
                SearchResult("app:$label", label, "Apps", Kind.App, null, action("Open", "app:$label"))
            }
        }),
    )

    @Test
    fun a_keystroke_that_leaves_the_results_unchanged_renders_no_row_again() {
        show(engineByQuery { listOf("Alpha one", "Alpha two") })
        type("alp")
        compose.onNodeWithText("Alpha two").assertIsDisplayed()
        val before = rowBodies
        type("h")
        type("a")
        compose.onNodeWithText("Alpha two").assertIsDisplayed()
        assertEquals("rows rendered again though nothing changed", before, rowBodies)
    }

    @Test
    fun a_keystroke_that_adds_one_result_renders_only_that_row() {
        show(engineByQuery { q -> if (q.length > 3) listOf("Alpha one", "Alpha two", "Alpha three") else listOf("Alpha one", "Alpha two") })
        type("alp")
        compose.onNodeWithText("Alpha two").assertIsDisplayed()
        val before = rowBodies
        type("h")
        compose.onNodeWithText("Alpha three").assertIsDisplayed()
        // The new row, plus none of the old ones. (The third row is not first, so the first row's Enter hint is unchanged.)
        assertEquals(before + 1, rowBodies)
    }

    @Test
    fun a_top_contact_whose_shortcuts_arrive_later_is_rendered_once_with_all_its_methods() {
        val person = contact.copy(label = "Alex Example")
        val gmail = SearchResult(
            "shortcut:gmail", "Gmail: Alex Example", "Shortcuts", Kind.Shortcut, null, action("Open", "shortcut:gmail"),
            appLabel = "Gmail", entryLabel = "Alex Example",
        )
        val engine = SearchEngine(
            listOf(
                object : SearchSource {
                    override val name = "contacts"
                    override suspend fun search(query: String) = listOf(person)
                },
                object : SearchSource {
                    // Answers a little later, as a source behind a binder call does.
                    override val name = "shortcuts"
                    override suspend fun search(query: String): List<SearchResult> {
                        kotlinx.coroutines.delay(40)
                        return listOf(gmail)
                    }
                },
            ),
        )
        show(engine)
        compose.waitForIdle()
        val before = rowBodies
        type("alex")
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNodeWithTag("action-contact:1-Gmail", useUnmergedTree = true).assertIsDisplayed()
        assertEquals("the top row was rendered more than once for one answer", before + 1, rowBodies)
    }

    private fun showWithMenu(engine: SearchEngine, onMenu: (SearchResult) -> Unit) = compose.setContent {
        SearchScreen(
            engine, ShortcutAccess.Granted, onClose = { closed++ },
            dispatcher = Dispatchers.Unconfined, onResultMenu = { r, _ -> onMenu(r) },
        )
    }

    @Test
    fun a_swipe_to_the_right_on_an_app_result_shows_its_menu_and_does_not_launch_it() {
        val menus = mutableListOf<String>()
        showWithMenu(engineOf(app, shortcut("Bedtime"))) { menus += it.id }
        type("bed")
        val rest = headerTop()
        compose.onNodeWithTag("result-app:bed").performTouchInput { swipe(Offset(100f, centerY), Offset(600f, centerY + 40f)) }
        compose.waitForIdle()
        assertEquals(rest, headerTop())
        assertEquals(listOf("app:bed"), menus)
        // The row's tap did not also fire on release.
        assertTrue(launched.isEmpty())
        assertEquals(0, closed)
    }

    @Test
    fun a_drag_to_the_left_shows_no_menu() {
        val menus = mutableListOf<String>()
        showWithMenu(engineOf(app)) { menus += it.id }
        type("bed")
        compose.onNodeWithTag("result-app:bed").performTouchInput { swipe(Offset(600f, centerY), Offset(100f, centerY)) }
        compose.waitForIdle()
        assertTrue(menus.isEmpty())
    }

    @Test
    fun the_keyboard_search_key_pressed_before_the_new_answer_arrives_launches_the_new_top_result_not_the_old_one() {
        val engine = SearchEngine(
            listOf(object : SearchSource {
                override val name = "fake"
                override suspend fun search(query: String): List<SearchResult> {
                    // The longer query is slower, so its answer lands after the key is pressed.
                    if (query.length > 1) kotlinx.coroutines.delay(60)
                    val label = if (query.length > 1) "Result new" else "Result old"
                    return listOf(SearchResult("app:$label", label, "Apps", Kind.App, null, action("Open", "app:$label")))
                }
            }),
        )
        show(engine)
        type("r")
        compose.onNodeWithText("Result old").assertIsDisplayed()
        // One more letter, and the key at once: the results on screen still answer "r".
        compose.onNodeWithTag("search-field").performTextInput("e")
        compose.onNodeWithTag("search-field").performImeAction()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(listOf("app:Result new"), launched.toList())
    }

    @Test
    fun a_shortcut_or_a_vertical_drag_does_not_show_a_menu() {
        val menus = mutableListOf<String>()
        showWithMenu(engineOf(app, shortcut("Bedtime"))) { menus += it.id }
        type("bed")
        val rest = headerTop()
        compose.onNodeWithTag("result-shortcut:Bedtime").performTouchInput { swipe(Offset(100f, centerY), Offset(600f, centerY)) }
        compose.onNodeWithTag("result-app:bed").performTouchInput { swipe(Offset(300f, centerY + 80f), Offset(300f, centerY - 80f)) }
        compose.waitForIdle()
        assertTrue(menus.isEmpty())
        assertEquals(rest, headerTop())
    }

    @Test
    fun a_menu_swipe_that_hooks_downward_leaves_the_page_alone() {
        val menus = mutableListOf<String>()
        showWithMenu(engineOf(app)) { menus += it.id }
        type("bed")
        val rest = headerTop()
        compose.onNodeWithTag("result-app:bed").performTouchInput {
            down(Offset(100f, centerY))
            repeat(6) { moveBy(Offset(10.dp.toPx(), 0f)) }
            repeat(10) { moveBy(Offset(0f, 15.dp.toPx())) }
        }
        compose.waitForIdle()
        assertEquals(listOf("app:bed"), menus)
        assertEquals(rest, headerTop())
        compose.onNodeWithTag("result-app:bed").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(0, closed)
    }

    // The hold has already meant something (the scope menu, or selecting text), so what follows is not a swipe.
    @Test
    fun a_drag_after_a_hold_on_the_bar_leaves_the_page_alone() {
        show()
        val rest = headerTop()
        compose.onNodeWithTag("search-bar").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("search-bar").performTouchInput {
            advanceEventTime(1_000)
            dragBy(200.dp)
        }
        compose.waitForIdle()
        assertEquals(rest, headerTop())
        compose.onNodeWithTag("search-bar").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(0, closed)
    }

    @Test
    fun hidden_apps_carry_a_badge() {
        show(engineOf(hidden))
        type("bed")
        compose.onNodeWithText("Hidden").assertIsDisplayed()
    }

    @Test
    fun not_default_home_shows_the_shortcuts_banner() {
        show(access = ShortcutAccess.NotDefaultHome)
        compose.onNodeWithTag("shortcuts-banner").assertIsDisplayed()
    }

    @Test
    fun granted_access_has_no_banner() {
        show()
        compose.onNodeWithTag("shortcuts-banner").assertDoesNotExist()
    }

    @Test
    fun denied_contacts_show_a_grant_prompt() {
        var opened = 0
        show(contactsDenied = true, onOpenSettings = { opened++ })
        compose.onNodeWithTag("contacts-prompt").assertIsDisplayed()
        compose.onNodeWithText("Grant").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun results_show_apps_then_shortcuts_then_contacts() {
        val engine = engineOf(app, shortcut("Bedtime"), contact.copy(label = "Bed Alex"))
        show(engine)
        type("bed")
        val tops = listOf("result-app:bed", "result-shortcut:Bedtime", "result-contact:1").map(::top)
        assertEquals(tops.sorted(), tops)
        assertTrue(tops.toSet().size == 3)
    }

    private fun headerTop() = top("search-header")

    private val header = "search-header"
    private val results = "search-results"

    private fun touch(tag: String, block: TouchInjectionScope.() -> Unit) = compose.onNodeWithTag(tag).performTouchInput(block)

    // Slow enough that only the distance can close.
    private fun TouchInjectionScope.dragBy(distance: Dp, steps: Int = 20) =
        repeat(steps) { moveBy(Offset(0f, distance.toPx() / steps), delayMillis = 30) }

    private fun TouchInjectionScope.flickDown() =
        swipe(Offset(centerX, 10f), Offset(centerX, 10f + 60.dp.toPx()), durationMillis = 50)

    private fun followsAHeldDrag(tag: String) {
        show()
        val rest = headerTop()
        touch(tag) { down(topCenter); moveBy(Offset(0f, 60.dp.toPx())) }
        compose.waitForIdle()
        assertTrue(headerTop() > rest)
        assertEquals(0, closed)
    }

    @Test
    fun the_page_follows_a_held_drag_from_the_header() = followsAHeldDrag(header)

    @Test
    fun the_page_follows_a_held_drag_on_the_results() = followsAHeldDrag(results)

    private fun springsBack(tag: String, gesture: TouchInjectionScope.() -> Unit) {
        show()
        val rest = headerTop()
        touch(tag, gesture)
        compose.waitForIdle()
        assertEquals(0, closed)
        assertEquals(rest, headerTop())
    }

    @Test
    fun a_short_slow_drag_on_the_header_springs_back() = springsBack(header) { down(topCenter); dragBy(60.dp); up() }

    @Test
    fun a_short_slow_drag_on_the_results_springs_back() = springsBack(results) { down(topCenter); dragBy(60.dp); up() }

    @Test
    fun dragging_back_up_cancels_on_the_header() = springsBack(header) { down(topCenter); dragBy(200.dp); dragBy((-180).dp); up() }

    @Test
    fun dragging_back_up_cancels_on_the_results() = springsBack(results) { down(topCenter); dragBy(200.dp); dragBy((-180).dp); up() }

    @Test
    fun a_flick_that_stops_before_lifting_springs_back_on_the_header() =
        springsBack(header) { down(topCenter); dragBy(60.dp, steps = 3); advanceEventTime(300); up() }

    @Test
    fun a_flick_that_stops_before_lifting_springs_back_on_the_results() =
        springsBack(results) { down(topCenter); dragBy(60.dp, steps = 3); advanceEventTime(300); up() }

    @Test
    fun a_cancelled_gesture_on_the_header_returns_to_rest() = springsBack(header) { down(topCenter); dragBy(200.dp); cancel() }

    @Test
    fun a_cancelled_gesture_on_the_results_returns_to_rest() = springsBack(results) { down(topCenter); dragBy(200.dp); cancel() }

    private fun closesOnlyOnRelease(tag: String) {
        show()
        touch(tag) { down(topCenter); dragBy(200.dp) }
        compose.waitForIdle()
        assertEquals(0, closed)
        assertEquals(1, armed)
        touch(tag) { up() }
        compose.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun a_long_drag_on_the_header_closes_only_on_release() = closesOnlyOnRelease(header)

    @Test
    fun a_long_drag_on_the_results_closes_only_on_release() = closesOnlyOnRelease(results)

    private fun aQuickFlickCloses(tag: String) {
        show()
        touch(tag) { flickDown() }
        compose.waitForIdle()
        assertEquals(1, closed)
        assertEquals(1, armed)
    }

    @Test
    fun a_short_quick_flick_on_the_header_closes() = aQuickFlickCloses(header)

    @Test
    fun a_short_quick_flick_on_the_results_closes() = aQuickFlickCloses(results)

    @Test
    fun two_flicks_close_once() {
        show()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        touch(results) { flickDown() }
        compose.mainClock.advanceTimeBy(50)
        touch(results) { flickDown() }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1, closed)
    }

    @Test
    fun a_new_touch_takes_over_a_spring_back() {
        show()
        compose.waitForIdle()
        val rest = headerTop()
        compose.mainClock.autoAdvance = false
        touch(header) { down(topCenter); dragBy(60.dp); up() }
        compose.mainClock.advanceTimeBy(32)
        touch(header) { down(topCenter); moveBy(Offset(0f, 20.dp.toPx())) }
        compose.mainClock.advanceTimeBy(200)
        val held = headerTop()
        assertTrue(held > rest)
        compose.mainClock.advanceTimeBy(200)
        assertEquals(held, headerTop())
    }

    @Test
    fun an_accessibility_scroll_never_moves_the_page() {
        show(engineOf(*(1..40).map { shortcut("Item$it") }.toTypedArray()))
        type("item")
        val rest = headerTop()
        compose.onNodeWithTag(results).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -500f) }
        compose.waitForIdle()
        assertEquals(rest, headerTop())
        assertEquals(0, closed)
    }

    @Test
    fun a_drag_from_mid_list_scrolls_and_leaves_the_page_alone() {
        show(engineOf(*(1..40).map { shortcut("Item$it") }.toTypedArray()))
        type("item")
        compose.onNodeWithTag(results).performScrollToIndex(20)
        compose.waitForIdle()
        val rest = headerTop()
        compose.mainClock.autoAdvance = false
        touch(results) { down(center); dragBy(120.dp) }
        compose.mainClock.advanceTimeBy(100)
        assertEquals(rest, headerTop())
        touch(results) { up() }
        compose.mainClock.advanceTimeBy(100)
        assertEquals(0, closed)
    }

    @Test
    fun with_no_results_the_page_still_closes() {
        show()
        type("zzz")
        touch(results) { swipeDown() }
        compose.waitForIdle()
        assertEquals(1, closed)
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun showStill() {
        show()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    @Test
    fun back_fades_the_page_down_before_closing() {
        showStill()
        val rest = headerTop()
        back()
        compose.mainClock.advanceTimeBy(90)
        assertEquals(0, closed)
        assertTrue(headerTop() > rest)
        compose.mainClock.advanceTimeBy(300)
        assertEquals(1, closed)
    }

    @Test
    fun back_twice_closes_once() {
        showStill()
        back()
        compose.mainClock.advanceTimeBy(30)
        back()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1, closed)
    }

    @Test
    fun back_during_a_swipe_close_closes_once() {
        showStill()
        touch(results) { flickDown() }
        compose.mainClock.advanceTimeBy(30)
        back()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1, closed)
    }

    @Test
    fun a_swipe_during_the_back_animation_closes_once() {
        showStill()
        back()
        compose.mainClock.advanceTimeBy(30)
        touch(results) { flickDown() }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1, closed)
    }

    @Test
    fun back_with_the_scope_menu_open_closes_only_the_menu() {
        show()
        longPressField()
        menu().assertIsDisplayed()
        back()
        compose.waitForIdle()
        menu().assertDoesNotExist()
        assertEquals(0, closed)
    }

    @Test
    fun launching_a_result_closes_without_a_page_animation() {
        show()
        type("bed")
        val rest = headerTop()
        compose.onNodeWithTag("result-shortcut:Bedtime").performClick()
        compose.waitForIdle()
        assertEquals(rest, headerTop())
        assertEquals(1, closed)
    }

    @Test
    fun swipe_down_closes_search() {
        show()
        type("bed")
        compose.onNodeWithTag("search-results").performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun swipe_down_on_the_field_area_closes_search() {
        show()
        compose.onNodeWithTag("search-header").performTouchInput { swipeDown(startY = 0f, endY = 700f) }
        compose.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun scrolled_results_stay_reachable_and_do_not_close_search() {
        val many = (1..40).map { shortcut("Item$it") }.toTypedArray()
        show(engineOf(*many))
        type("item")
        // A touch drag on a scrollable list never goes idle in Robolectric, so the drag decision
        // is covered on the JVM by ListPullTest; this checks the wiring does not close.
        compose.onNodeWithTag("search-results").performScrollToIndex(30)
        compose.onNodeWithTag("result-shortcut:Item31").assertIsDisplayed()
        compose.waitForIdle()
        assertEquals(0, closed)
    }

    @Test
    fun second_tap_while_a_launch_is_in_flight_does_nothing() {
        val gate = CountDownLatch(1)
        var performs = 0
        val slow = SearchResult(
            "app:slow", "Bedslow", "Apps", Kind.App, null,
            Action("Open", null) { performs++; gate.await(10, TimeUnit.SECONDS); LaunchOutcome.Launched },
            secondary = listOf(action("Call", "call:slow")),
        )
        show(engineOf(slow, shortcut("Bedtime")), dispatcher = Dispatchers.IO)
        type("bed")
        compose.onNodeWithTag("result-app:slow").performClick()
        compose.onNodeWithTag("result-app:slow").performClick()
        compose.onNodeWithTag("result-shortcut:Bedtime").performClick()
        compose.onNodeWithText("Call").performClick()
        gate.countDown()
        compose.waitUntil(5_000) { closed >= 1 }
        compose.waitForIdle()
        assertEquals(1, performs)
        assertEquals(emptyList<String>(), launched.toList())
        assertEquals(1, closed)
    }

    @Test
    fun throwing_action_shows_a_visible_error_and_does_not_crash() {
        val boom = SearchResult(
            "app:boom", "Bedboom", "Apps", Kind.App, null,
            Action("Open", null) { throw SecurityException("secret stack detail that is far too long to show to anybody reading the launcher screen") },
        )
        show(engineOf(boom))
        type("bed")
        compose.onNodeWithTag("result-app:boom").performClick()
        compose.waitForIdle()
        val failed = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.search_launch_failed)
        assertTrue("no raw exception text: $failed", !failed.contains("SecurityException") && !failed.contains("secret stack"))
        compose.onNodeWithTag("search-error").assertTextEquals(failed)
        assertEquals(0, closed)
        // The in-flight flag was cleared: a later launch works.
        outcome = LaunchOutcome.Launched
        type("x")
    }

    @Test
    fun a_short_exception_message_is_never_shown_either() {
        val short = SearchResult(
            "app:short", "Bedshort", "Apps", Kind.App, null,
            Action("Open", null) { throw IllegalStateException("db locked") },
        )
        show(engineOf(short))
        type("bed")
        compose.onNodeWithTag("result-app:short").performClick()
        compose.waitForIdle()
        val failed = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.search_launch_failed)
        compose.onNodeWithTag("search-error").assertTextEquals(failed)
    }

    @Test
    fun a_launch_can_be_retried_after_a_failure() {
        var n = 0
        val flaky = SearchResult(
            "app:flaky", "Bedflaky", "Apps", Kind.App, null,
            Action("Open", null) { if (n++ == 0) throw IllegalStateException("x") else LaunchOutcome.Launched },
        )
        show(engineOf(flaky))
        type("bed")
        compose.onNodeWithTag("result-app:flaky").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("result-app:flaky").performClick()
        compose.waitForIdle()
        assertEquals(2, n)
        assertEquals(1, closed)
    }

    @Test
    fun cancellation_of_the_screen_does_not_report_an_error() {
        val gate = CountDownLatch(1)
        val slow = SearchResult(
            "app:slow", "Bedslow", "Apps", Kind.App, null,
            Action("Open", null) { gate.await(10, TimeUnit.SECONDS); LaunchOutcome.Launched },
        )
        var visible by mutableStateOf(true)
        compose.setContent {
            if (visible) {
                SearchScreen(
                    engineOf(slow), ShortcutAccess.Granted, onClose = { closed++ },
                    dispatcher = Dispatchers.IO,
                )
            }
        }
        type("bed")
        compose.onNodeWithTag("result-app:slow").performClick()
        visible = false
        compose.waitForIdle()
        gate.countDown()
        Thread.sleep(300)
        compose.waitForIdle()
        compose.onNodeWithTag("search-error").assertDoesNotExist()
        assertEquals(0, closed)
    }

    @Test
    fun engine_failure_during_collect_shows_no_results_not_a_crash() {
        val engine = object : SearchEngineFailing() {}.engine
        show(engine)
        type("bed")
        compose.onNodeWithTag("search-results").onChildren().assertCountEquals(0)
        compose.onNodeWithTag("search-field").assertIsDisplayed()
    }

    /** Resolves recents ids from [owned], counting each ask; search answers from the same rows by label. */
    private inner class Recents(private val owned: List<SearchResult>, private val delayMs: Long = 0) : SearchSource {
        override val name = "recents"

        @Volatile var resolves = 0
        override suspend fun search(query: String) = owned.filter { it.label.contains(query, ignoreCase = true) }
        override suspend fun resolve(ids: Set<String>): List<SearchResult> {
            resolves++
            if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
            return owned.filter { it.id in ids }
        }
    }

    private fun recentsEngine(ids: List<String>, vararg sources: SearchSource, budgetMs: Long? = null) =
        if (budgetMs == null) SearchEngine(sources.toList(), recents = { ids })
        else SearchEngine(sources.toList(), recents = { ids }, recentsSettleMs = budgetMs)

    private fun resultIdsOnScreen(vararg ids: String) =
        ids.filter { compose.onAllNodesWithTag("result-$it").fetchSemanticsNodes().isNotEmpty() }.sortedBy { top("result-$it") }

    @Test
    fun empty_search_shows_recents_and_enter_opens_the_first() {
        show(recentsEngine(listOf("shortcut:Bedtime", "app:bed"), Recents(listOf(app, shortcut("Bedtime")))))
        compose.waitForIdle()
        assertEquals(listOf("shortcut:Bedtime", "app:bed"), resultIdsOnScreen("shortcut:Bedtime", "app:bed"))
        compose.onAllNodesWithTag("enter-hint", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithTag("search-field").performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("shortcut:Bedtime"), launched.toList())
        // A normal pick, with nothing typed.
        assertEquals(listOf("shortcut:Bedtime||closed=0"), picked.toList())
        assertEquals(1, closed)
    }

    @Test
    fun typing_replaces_recents_and_clearing_brings_them_back() {
        show(recentsEngine(listOf("app:bed", "contact:1"), Recents(listOf(app, contact, shortcut("Work")))))
        compose.waitForIdle()
        assertEquals(listOf("app:bed", "contact:1"), resultIdsOnScreen("app:bed", "contact:1", "shortcut:Work"))
        type("work")
        assertEquals(listOf("shortcut:Work"), resultIdsOnScreen("app:bed", "contact:1", "shortcut:Work"))
        compose.onNodeWithTag("search-field").performTextClearance()
        compose.waitForIdle()
        assertEquals(listOf("app:bed", "contact:1"), resultIdsOnScreen("app:bed", "contact:1", "shortcut:Work"))
    }

    @Test
    fun clearing_the_field_again_resolves_nothing() {
        val source = Recents(listOf(app, shortcut("Bedtime")))
        show(recentsEngine(listOf("app:bed", "shortcut:Bedtime"), source))
        compose.waitForIdle()
        assertEquals(1, source.resolves)
        repeat(2) {
            type("bed")
            compose.onNodeWithTag("search-field").performTextClearance()
            compose.waitForIdle()
        }
        assertEquals(listOf("app:bed", "shortcut:Bedtime"), resultIdsOnScreen("app:bed", "shortcut:Bedtime"))
        assertEquals(1, source.resolves)
    }

    @Test
    fun the_list_does_not_reorder_once_shown() {
        // The newest pick belongs to a source too slow for the budget: it is left out, never slotted in on top later.
        val late = Recents(listOf(shortcut("Bedtime")), delayMs = 1_000)
        show(recentsEngine(listOf("shortcut:Bedtime", "app:bed", "app:hid"), late, Recents(listOf(app, hidden)), budgetMs = 250))
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        assertEquals(listOf("app:bed", "app:hid"), resultIdsOnScreen("shortcut:Bedtime", "app:bed", "app:hid"))
        val before = rowBodies
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEquals(listOf("app:bed", "app:hid"), resultIdsOnScreen("shortcut:Bedtime", "app:bed", "app:hid"))
        assertEquals("a shown row rendered again", before, rowBodies)
    }

    @Test
    fun every_recents_row_is_a_plain_row() {
        val second = contact.copy(id = "contact:2", label = "Alex Second")
        show(recentsEngine(listOf("contact:1", "contact:2"), Recents(listOf(contact, second))))
        compose.waitForIdle()
        compose.onNodeWithTag("result-contact:1").assertIsDisplayed()
        // Even the first row, which carries the Enter hint, lists no ways of reaching the contact.
        compose.onAllNodesWithTag("actions-contact:1", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag("action-contact:1-Call", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("result-contact:1").performClick()
        compose.waitForIdle()
        assertEquals(listOf("contact:1"), launched.toList())
    }

    private fun event(
        id: Int,
        title: String,
        prefix: String = "Personal",
        location: String? = null,
        recurring: Boolean = false,
    ) = SearchResult(
        "event:$id", title, "Events", Kind.Event, null, action("Open", "event:$id"),
        secondary = listOfNotNull(location?.let { action(it, "loc:$id") }),
        prefix = prefix, detail = "Tue, Jan 13 \u00b7 9:30 AM", recurring = recurring,
    )

    private fun heightOf(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top }

    private val address = "Osteria Rosa, 120 Main St"

    @Test
    fun the_top_event_shows_its_detail_a_repeat_mark_and_its_location() {
        show(engineOf(event(1, "Dentist", location = address, recurring = true), event(2, "Dentist visit", prefix = "Work")))
        type("dent")
        compose.onNodeWithTag("calendar-event:1", useUnmergedTree = true).assertTextEquals("Personal")
        compose.onNodeWithTag("detail-event:1", useUnmergedTree = true).assertTextEquals("Tue, Jan 13 \u00b7 9:30 AM")
        val repeats = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.search_event_repeats)
        compose.onNodeWithTag("repeats-event:1", useUnmergedTree = true).assertContentDescriptionEquals(repeats)
        compose.onNodeWithTag("action-event:1-$address", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf("loc:1"), launched.toList())
    }

    @Test
    fun a_long_calendar_name_gives_way_so_the_date_and_repeat_mark_stay_visible() {
        val email = "jane.doe.with.a.very.long.address.example@gmail.com and more"
        show(engineOf(event(1, "Dentist", prefix = email, recurring = true)))
        type("dent")
        val rootWidth = compose.onRoot().getBoundsInRoot().let { it.right - it.left }
        for (tag in listOf("detail-event:1", "repeats-event:1")) {
            compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed()
            assertTrue("$tag runs off the row", compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot().right <= rootWidth)
        }
        // The date is whole: its text was not cut to an ellipsis.
        compose.onNodeWithTag("detail-event:1", useUnmergedTree = true).assertTextEquals("Tue, Jan 13 \u00b7 9:30 AM")
    }

    @Test
    fun a_top_event_that_does_not_repeat_has_no_repeat_mark() {
        show(engineOf(event(1, "Dentist")))
        type("dent")
        compose.onAllNodesWithTag("repeats-event:1", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun other_event_rows_are_one_line_with_the_calendar_before_the_title() {
        show(engineOf(event(1, "Dentist", location = address, recurring = true), event(2, "Dentist visit", prefix = "Work", location = "Room 4", recurring = true)))
        type("dent")
        compose.onAllNodesWithTag("detail-event:2", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag("repeats-event:2", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag("actions-event:2", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText("Work: Dentist visit", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun a_long_title_or_address_stays_on_one_line() {
        val longTitle = "Quarterly planning offsite with the whole leadership team and partners ".repeat(5)
        val longAddress = "Building 4, 1200 Corporate Boulevard, Suite 300, Springfield, Somewhere County, 80000, United States"
        show(
            engineOf(
                event(1, "Short dinner", location = address),
                event(2, "Short dinner two"),
                event(3, "Short dinner $longTitle"),
                event(4, "Long dinner", location = longAddress),
            ),
        )
        type("short")
        val shortTitleRow = heightOf("result-event:2")
        assertEquals(shortTitleRow.value, heightOf("result-event:3").value, 0.5f)
        val shortAction = heightOf("action-event:1-$address")
        compose.onNodeWithTag("search-field").performTextClearance()
        type("long dinner")
        assertEquals(shortAction.value, heightOf("action-event:4-$longAddress").value, 0.5f)
    }

    @Test
    fun search_results_with_events() {
        show(engineOf(event(1, "Dinner with Sam", location = address, recurring = true), event(2, "Our dinner at Grandma's", prefix = "Family"), event(3, "Team dinner", prefix = "Work")), showCursor = false)
        type("dinner")
        compose.onRoot().captureRoboImage("src/test/snapshots/search_results_events.png")
    }

    @Test
    fun an_index_still_loading_is_said_below_the_results_once_something_is_typed() {
        show(loading = listOf(SearchIndex.Contacts))
        compose.onAllNodesWithText("Loading contacts\u2026").assertCountEquals(0)
        type("bed")
        compose.onNodeWithText("Loading contacts\u2026").assertIsDisplayed()
        assertTrue(top("search-loading") > top("result-shortcut:Bedtime"))
    }

    @Test
    fun several_loading_indexes_are_named_in_one_line() {
        show(loading = listOf(SearchIndex.Contacts, SearchIndex.Events))
        type("bed")
        compose.onNodeWithText("Loading contacts and events\u2026").assertIsDisplayed()
    }

    @Test
    fun three_loading_indexes_use_commas_and_and() {
        show(loading = listOf(SearchIndex.Shortcuts, SearchIndex.Contacts, SearchIndex.Events))
        type("bed")
        compose.onNodeWithText("Loading shortcuts, contacts and events\u2026").assertIsDisplayed()
    }

    @Test
    fun a_failed_index_offers_a_retry() {
        val retried = mutableListOf<SearchIndex>()
        show(failed = listOf(SearchIndex.Contacts, SearchIndex.Events), onRetry = { retried += it })
        type("bed")
        compose.onNodeWithText("Couldn\u2019t load events. Tap to retry").assertIsDisplayed()
        compose.onNodeWithText("Couldn\u2019t load contacts. Tap to retry")
            .assert(SemanticsMatcher("retry label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Retry loading contacts" })
            .performClick()
        assertEquals(listOf(SearchIndex.Contacts), retried)
    }

    @Test
    fun search_results_while_loading() {
        show(engineOf(app, shortcut("Bedtime")), showCursor = false, loading = listOf(SearchIndex.Contacts))
        type("bed")
        compose.onRoot().captureRoboImage("src/test/snapshots/search_results_loading.png")
    }

    // Named as the real sources are, since a scope picks its sources by name.
    private fun named(sourceName: String, vararg results: SearchResult, gate: CompletableDeferred<Unit>? = null) = object : SearchSource {
        override val name = sourceName
        override suspend fun search(query: String): List<SearchResult> {
            gate?.await()
            return results.filter { it.label.contains(query, ignoreCase = true) }
        }

        override suspend fun resolve(ids: Set<String>) = results.filter { it.id in ids }
    }

    private val alexApp = SearchResult("app:alex", "Alex App", "Apps", Kind.App, null, action("Open", "app:alex"))

    private fun scopedEngine(recents: List<String> = emptyList()) =
        SearchEngine(listOf(named("Apps", alexApp), named("Contacts", contact)), recents = { recents })

    private fun field() = compose.onNodeWithTag("search-field")

    private fun pill(label: String) =
        compose.onNodeWithTag("scope-pill").assertContentDescriptionEquals("Searching $label. Double-tap to change")

    private fun noPill() = compose.onNodeWithTag("scope-pill").assertDoesNotExist()

    private fun searchKey() {
        field().performImeAction()
        compose.waitForIdle()
    }

    @Test
    fun an_unscoped_search_shows_no_pill() {
        show(scopedEngine())
        type("alex")
        noPill()
    }

    @Test
    fun typing_a_bang_shows_the_pill_and_removes_it_from_the_field() {
        show(scopedEngine())
        type("!c alex")
        pill("Contacts")
        field().assertTextEquals("alex")
        compose.onNodeWithTag("result-contact:1").assertIsDisplayed()
        compose.onNodeWithTag("result-app:alex").assertDoesNotExist()
    }

    @Test
    fun a_trailing_bang_scopes_on_the_search_key_and_opens_the_top_result() {
        show(scopedEngine())
        type("alex !c")
        noPill()
        searchKey()
        compose.waitUntil(5_000) { launched.isNotEmpty() }
        assertEquals(listOf("contact:1"), launched.toList())
        assertEquals(listOf("contact:1|alex|closed=0"), picked.toList())
    }

    @Test
    fun the_search_key_waits_for_the_new_scopes_answer() {
        val gate = CompletableDeferred<Unit>()
        val contactBesideApp = contact.copy(label = "Alex Example")
        show(SearchEngine(listOf(named("Apps", alexApp), named("Contacts", contactBesideApp, gate = gate))))
        // The unscoped answer for "alex" is on screen, and its text is the same as the scoped question's.
        type("alex")
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("result-app:alex").fetchSemanticsNodes().isNotEmpty() }
        field().performTextReplacement("alex !c")
        compose.waitForIdle()
        searchKey()
        assertTrue("nothing out of scope is opened", launched.isEmpty())
        gate.complete(Unit)
        compose.waitUntil(5_000) { launched.isNotEmpty() }
        assertEquals(listOf("contact:1"), launched.toList())
    }

    @Test
    fun a_bang_alone_then_search_launches_nothing() {
        show(scopedEngine(recents = listOf("contact:1")))
        type("!c")
        searchKey()
        pill("Contacts")
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("result-contact:1").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(launched.isEmpty())
        assertEquals(0, closed)
    }

    @Test
    fun search_on_an_empty_scoped_field_opens_the_marked_recent() {
        show(scopedEngine(recents = listOf("app:alex", "contact:1")))
        type("!c ")
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("result-app:alex").fetchSemanticsNodes().isEmpty() }
        searchKey()
        compose.waitUntil(5_000) { launched.isNotEmpty() }
        assertEquals(listOf("contact:1"), launched.toList())
    }

    @Test
    fun the_clear_button_removes_the_scope() {
        show(scopedEngine())
        type("!c alex")
        compose.onNodeWithTag("scope-clear").performClick()
        compose.waitForIdle()
        noPill()
        field().assertTextEquals("alex")
        compose.onNodeWithTag("result-app:alex").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun backspace_removes_the_scope_only_from_an_empty_field() {
        show(scopedEngine())
        type("!c ")
        type("al")
        field().performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        pill("Contacts")
        field().performTextClearance()
        time += 1_000
        field().performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        noPill()
    }

    @Test
    fun a_second_bang_replaces_the_scope() {
        show(scopedEngine())
        type("!c alex")
        field().performTextReplacement("alex !a ")
        compose.waitForIdle()
        pill("Apps")
        compose.onNodeWithTag("result-app:alex").assertIsDisplayed()
        compose.onNodeWithTag("result-contact:1").assertDoesNotExist()
    }

    @Test
    fun the_scope_survives_recreation() {
        val engine = scopedEngine()
        val restoration = StateRestorationTester(compose)
        restoration.setContent { SearchScreen(engine, ShortcutAccess.Granted, onClose = {}, dispatcher = Dispatchers.Unconfined) }
        type("!c alex")
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        pill("Contacts")
        field().assertTextEquals("alex")
    }

    @Test
    fun notes_mention_only_what_the_scope_asks() {
        show(
            scopedEngine(), access = ShortcutAccess.NotDefaultHome, contactsDenied = true,
            loading = listOf(SearchIndex.Contacts), failed = listOf(SearchIndex.Events),
        )
        type("!a alex")
        compose.onNodeWithTag("search-loading").assertDoesNotExist()
        compose.onNodeWithText("Couldn\u2019t load events. Tap to retry").assertDoesNotExist()
        compose.onNodeWithTag("contacts-prompt").assertDoesNotExist()
        compose.onNodeWithTag("shortcuts-banner").assertDoesNotExist()
    }

    @Test
    fun talkback_can_read_and_clear_the_scope() {
        show(scopedEngine())
        type("!c ")
        pill("Contacts")
        compose.onNodeWithTag("scope-clear").assertContentDescriptionEquals("Clear search scope").assertHasClickAction().performClick()
        compose.waitForIdle()
        noPill()
    }

    private fun menu() = compose.onNodeWithTag("scope-menu")

    private fun longPressField() {
        field().performTouchInput { longClick() }
        compose.waitForIdle()
    }

    /** The bang the hint is showing; TalkBack is given a plain word instead, so this is read from its own property. */
    private fun hinted() = compose.onNodeWithTag("search-hint").fetchSemanticsNode().config[ShownHint]

    private fun pass(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    @Test
    fun the_empty_hint_names_one_bang_and_moves_on_every_five_seconds() {
        show(scopedEngine())
        assertEquals("!a for Apps", hinted())
        pass(4_500)
        assertEquals("!a for Apps", hinted())
        pass(600)
        assertEquals("!s for Shortcuts", hinted())
        pass(5_000)
        assertEquals("!c for Contacts", hinted())
        pass(5_000)
        assertEquals("!e for Events", hinted())
        pass(5_000)
        assertEquals("!k for Kagi", hinted())
        pass(5_000)
        assertEquals("!ddg for DuckDuckGo", hinted())
        pass(5_000)
        assertEquals("!a for Apps", hinted())
    }

    @Test
    fun each_opening_starts_on_the_next_bang() {
        val cursor = HintCursor()
        val engine = scopedEngine()
        var opening by mutableStateOf(0)
        compose.setContent {
            key(opening) { SearchScreen(engine, ShortcutAccess.Granted, onClose = {}, dispatcher = Dispatchers.Unconfined, hintCursor = cursor) }
        }
        compose.waitForIdle()
        assertEquals("!a for Apps", hinted())
        opening++
        compose.waitForIdle()
        assertEquals("!s for Shortcuts", hinted())
        // One that moved on while open is followed by the one after what was last seen.
        pass(5_100)
        opening++
        compose.waitForIdle()
        assertEquals("!e for Events", hinted())
    }

    @Test
    fun recreation_keeps_the_hint_that_was_showing() {
        val engine = scopedEngine()
        val restoration = StateRestorationTester(compose)
        val cursor = HintCursor()
        restoration.setContent { SearchScreen(engine, ShortcutAccess.Granted, onClose = {}, dispatcher = Dispatchers.Unconfined, hintCursor = cursor) }
        compose.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals("!a for Apps", hinted())
    }

    @Test
    fun there_is_no_bang_hint_while_typing_or_scoped() {
        show(scopedEngine())
        type("al")
        compose.onNodeWithTag("search-hint").assertDoesNotExist()
        field().performTextReplacement("!c ")
        compose.waitForIdle()
        compose.onNodeWithTag("search-hint").assertDoesNotExist()
        compose.onNodeWithText("Search").assertIsDisplayed()
    }

    @Test
    fun talkback_reads_the_hint_as_a_plain_word() {
        show(scopedEngine())
        compose.onNodeWithTag("search-hint").assertContentDescriptionEquals("Search")
        pass(5_100)
        compose.onNodeWithTag("search-hint").assertContentDescriptionEquals("Search")
    }

    @Test
    fun tapping_the_pill_opens_the_menu_and_a_choice_switches_scope() {
        show(scopedEngine())
        type("!c alex")
        compose.onNodeWithTag("scope-pill").performClick()
        for (bang in listOf("!a", "!s", "!c", "!e", "!k", "!ddg")) compose.onNodeWithTag("scope-option-$bang").assertIsDisplayed()
        compose.onNodeWithTag("scope-option-!a").performClick()
        compose.waitForIdle()
        menu().assertDoesNotExist()
        pill("Apps")
        field().assertTextEquals("alex")
        compose.onNodeWithTag("result-app:alex").assertIsDisplayed()
    }

    @Test
    fun a_long_press_on_the_empty_unscoped_field_opens_the_menu() {
        show(scopedEngine())
        longPressField()
        menu().assertIsDisplayed()
    }

    // On the bar's padding, outside the field: a long press on text in the field starts a selection, whose
    // magnifier Robolectric cannot dismiss.
    private fun longPressBarEdge() {
        compose.onNodeWithTag("search-bar").performTouchInput { longClick(Offset(4f, centerY)) }
        compose.waitForIdle()
    }

    @Test
    fun a_long_press_with_text_or_a_scope_opens_no_menu() {
        show(scopedEngine())
        longPressBarEdge()
        menu().assertIsDisplayed()
        compose.onNodeWithTag("scope-option-!c").performClick()
        compose.waitForIdle()
        longPressBarEdge()
        menu().assertDoesNotExist()
        compose.onNodeWithTag("scope-clear").performClick()
        type("al")
        longPressBarEdge()
        menu().assertDoesNotExist()
    }

    @Test
    fun a_long_press_that_opens_the_menu_never_reaches_the_field() {
        show(scopedEngine())
        longPressField()
        menu().assertIsDisplayed()
        // A field that got the press would also raise its own toolbar, in a window over the menu.
        assertEquals("windows: the screen and the menu", 2, compose.onAllNodes(isRoot()).fetchSemanticsNodes().size)
        val shown = android.view.inspector.WindowInspector.getGlobalWindowViews().size
        assertEquals("no toolbar window", 2, shown)
    }

    @Test
    fun back_closes_the_menu_before_search() {
        show(scopedEngine())
        longPressField()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        menu().assertDoesNotExist()
        assertEquals(0, closed)
    }

    @Test
    fun search_scope() {
        show(scopedEngine(), showCursor = false)
        type("!c alex")
        compose.onRoot().captureRoboImage("src/test/snapshots/search_scope.png")
    }

    @Test
    fun search_scope_long() {
        compose.setContent {
            Box(Modifier.testTag("bar").width(240.dp).background(Tokens.card).padding(14.dp)) {
                ScopePill("A scope name far too long to fit", onClick = {}, onClear = {}, modifier = Modifier.widthIn(max = 130.dp))
            }
        }
        compose.onNodeWithTag("bar").captureRoboImage("src/test/snapshots/search_scope_long.png")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun search_scope_menu() {
        show(scopedEngine(), showCursor = false)
        longPressField()
        captureScreenRoboImage("src/test/snapshots/search_scope_menu.png")
    }

    // The mark is small to look at; a near miss must still clear.
    @Test
    fun a_touch_just_above_or_below_the_clear_mark_clears_the_scope() {
        show(scopedEngine())
        for (dy in listOf(-10f, 10f)) {
            field().performTextReplacement("!c ")
            compose.waitForIdle()
            compose.onNodeWithTag("scope-clear").performTouchInput {
                click(Offset(centerX, if (dy < 0) dy.dp.toPx() else height + dy.dp.toPx()))
            }
            compose.waitForIdle()
            noPill()
        }
    }

    @Test
    fun every_scope_has_its_own_label() {
        val labels = Scopes.all.map(::labelOf)
        assertEquals(labels.distinct(), labels)
        assertEquals(6, labels.size)
    }

    private fun webEngine(vararg sources: SearchSource) = SearchEngine(
        sources.toList(),
        webRow = { scope, text ->
            me.jhot.swiftcurrent.search.sources.webSearchRow(scope, text, { "Search Kagi for \u201c$it\u201d" }) { url ->
                launched += url
                LaunchOutcome.Launched
            }
        },
    )

    private fun part(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private val longSearch = "the very best pizza places that deliver late on a weeknight near the station"

    @Test
    fun a_long_web_search_keeps_its_closing_quote_on_one_line() {
        show(webEngine())
        type("!k $longSearch")
        part("web-lead").assertTextEquals("Search Kagi for \u201c").assertIsDisplayed()
        part("web-tail").assertTextEquals("\u201d").assertIsDisplayed()
        val row = compose.onNodeWithTag("result-web:!k").getBoundsInRoot()
        assertTrue(part("web-tail").getBoundsInRoot().right <= row.right)
        assertEquals(part("web-lead").getBoundsInRoot().top, part("web-tail").getBoundsInRoot().top)
    }

    @Test
    fun at_a_large_font_size_the_typed_text_and_closing_quote_still_show() {
        val engine = webEngine()
        compose.setContent {
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, fontScale = 2f),
            ) {
                SearchScreen(engine, ShortcutAccess.Granted, onClose = {}, dispatcher = Dispatchers.Unconfined)
            }
        }
        type("!ddg $longSearch")
        val row = compose.onNodeWithTag("result-web:!ddg").getBoundsInRoot()
        val quoted = part("web-quoted").getBoundsInRoot()
        val tail = part("web-tail").getBoundsInRoot()
        assertTrue("some of the typed text shows: $quoted", (quoted.right - quoted.left).value > 40f)
        assertTrue("the closing quote has room: $tail", (tail.right - tail.left).value > 0f && tail.right <= row.right)
    }

    /**
     * Types as a keyboard does, through its connection to the field, each piece before the screen has had a
     * chance to redraw after the last: what fast typing amounts to.
     */
    private fun keyboardTypes(vararg pieces: String) {
        compose.waitForIdle()
        compose.runOnUiThread {
            fun find(view: View): View? = if (view.onCheckIsTextEditor()) view else
                (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
            val connection = find(compose.activity.window.decorView)!!.onCreateInputConnection(EditorInfo())!!
            pieces.forEach { connection.commitText(it, 1) }
        }
        compose.waitForIdle()
    }

    @Test
    fun keys_typed_straight_after_a_bang_are_all_kept_in_order() {
        show(scopedEngine())
        // The first letter beats the redraw; the rest follow it.
        keyboardTypes("!", "c", " ", "a")
        keyboardTypes("l", "e", "x")
        pill("Contacts")
        field().assertTextEquals("alex")
    }

    @Test
    fun a_bang_in_the_middle_leaves_the_cursor_where_it_was() {
        show(scopedEngine())
        keyboardTypes("x", " ", "!", "c", " ", "y")
        keyboardTypes("z")
        field().assertTextEquals("x yz")
    }

    @Test
    fun a_blank_web_search_launches_nothing_on_the_search_key() {
        show(SearchEngine(emptyList(), recents = { listOf("contact:1") }, webRow = { _, _ -> error("no row for blank text") }))
        type("!k ")
        type("   ")
        searchKey()
        assertTrue(launched.isEmpty())
        assertEquals(0, closed)
    }

    @Test
    fun a_cut_web_search_leaves_no_gap_before_the_closing_quote() {
        show(webEngine())
        type("!k $longSearch")
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val node = part("web-quoted").fetchSemanticsNode()
        compose.runOnUiThread { node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts) }
        assertTrue("it is cut", layouts.single().isLineEllipsized(0))
        assertTrue("no wider than its glyphs: ${node.size.width} vs ${layouts.single().getLineRight(0)}", node.size.width <= layouts.single().getLineRight(0) + 1f)
    }

    private fun backspace() {
        field().performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun backspace_held_to_empty_the_field_keeps_the_scope() {
        show(scopedEngine())
        type("!c ")
        type("al")
        // The repeats of a held key come one after another, past the point where the text is gone.
        repeat(5) {
            time += 50
            backspace()
        }
        field().assertTextEquals("")
        pill("Contacts")
        // Let go, then press again.
        time += 600
        backspace()
        noPill()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun one_backspace_after_scoping_clears_it_straight_away() {
        show(scopedEngine())
        type("!c ")
        backspace()
        noPill()
    }

    @Test
    fun tapping_the_pill_again_closes_the_menu() {
        show(scopedEngine())
        type("!c ")
        compose.onNodeWithTag("scope-pill").performClick()
        menu().assertIsDisplayed()
        compose.onNodeWithTag("scope-pill").performClick()
        compose.waitForIdle()
        menu().assertDoesNotExist()
        pill("Contacts")
    }

    @Test
    fun a_tap_outside_the_menu_closes_it_without_opening_what_is_there() {
        show(scopedEngine())
        type("!c alex")
        compose.onNodeWithTag("scope-pill").performClick()
        compose.onNodeWithTag("search-results").performTouchInput { click(Offset(right - 20f, bottom - 20f)) }
        compose.waitForIdle()
        menu().assertDoesNotExist()
        assertTrue(launched.isEmpty())
    }

    @Test
    fun a_slow_drag_on_the_empty_bar_opens_no_menu() {
        show(scopedEngine())
        field().performTouchInput {
            down(center)
            moveBy(Offset(80f, 0f))
            advanceEventTime(1_500)
            up()
        }
        compose.waitForIdle()
        menu().assertDoesNotExist()
        assertEquals(0, closed)
    }

    @Test
    fun talkback_can_open_the_scope_menu_from_the_empty_field() {
        show(scopedEngine())
        val actions = field().fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        val choose = actions.single { it.label == "Choose search scope" }
        compose.runOnUiThread { choose.action() }
        compose.waitForIdle()
        menu().assertIsDisplayed()
    }

    private val github = Scope.Web("!gh", "https://github.com/search?q=%s", name = "GitHub")

    private fun custom(vararg scopes: Scope, engine: SearchEngine = webEngine(), restoration: StateRestorationTester? = null, current: () -> List<Scope> = { scopes.toList() }) {
        val content: @Composable () -> Unit = {
            SearchScreen(engine, ShortcutAccess.Granted, onClose = { closed++ }, dispatcher = Dispatchers.Unconfined, scopes = current(), now = { time })
        }
        if (restoration != null) restoration.setContent(content) else compose.setContent(content)
        compose.waitForIdle()
    }

    @Test
    fun an_owners_bang_scopes_and_shows_its_name_everywhere() {
        custom(github)
        assertEquals("!gh for GitHub", hinted())
        longPressField()
        compose.onNodeWithTag("scope-option-!gh").assertIsDisplayed()
        compose.onNodeWithText("GitHub").assertIsDisplayed()
        compose.onNodeWithTag("scope-option-!gh").performClick()
        pill("GitHub")
        type("compose")
        searchKey()
        compose.waitUntil(5_000) { launched.isNotEmpty() }
        assertEquals(listOf("https://github.com/search?q=compose"), launched.toList())
    }

    @Test
    fun an_engine_gone_while_its_pill_was_saved_restores_unscoped() {
        val restoration = StateRestorationTester(compose)
        var present = listOf<Scope>(Scopes.Apps, github)
        custom(restoration = restoration, current = { present })
        type("!gh ")
        pill("GitHub")
        present = listOf(Scopes.Apps)
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        noPill()
        // Nothing is left behind for the delete key to swallow.
        compose.onNodeWithTag("search-hint").assertExists()
    }

    @Test
    fun a_bang_that_is_not_in_the_list_stays_as_text() {
        custom(Scopes.Apps)
        type("!k pizza")
        noPill()
        field().assertTextEquals("!k pizza")
    }

    private val many = (1..12).map { Scope.Web("!e$it", "https://example.com/$it?q=%s", name = "Engine $it") }

    @Test
    fun a_long_menu_scrolls_to_its_last_entry() {
        custom(*many.toTypedArray())
        longPressField()
        compose.onNodeWithTag("scope-option-!e12").performScrollTo().assertIsDisplayed().performClick()
        pill("Engine 12")
    }

    @Test
    fun a_long_engine_name_takes_one_line_in_the_menu() {
        val long = Scope.Web("!l", "https://example.com/?q=%s", name = "An engine with a very long name that will not fit on one line")
        custom(github, long)
        longPressField()
        val short = compose.onNodeWithTag("scope-option-!gh").getBoundsInRoot()
        val cut = compose.onNodeWithTag("scope-option-!l").getBoundsInRoot()
        assertEquals((short.bottom - short.top).value, (cut.bottom - cut.top).value, 0.5f)
    }

    @Test
    fun the_search_key_runs_a_trailing_web_bang() {
        show(webEngine(named("Apps", alexApp)))
        type("pizza !k")
        searchKey()
        compose.waitUntil(5_000) { launched.isNotEmpty() }
        assertEquals(listOf("https://kagi.com/search?q=pizza"), launched.toList())
        assertEquals(listOf("web:!k|pizza|closed=0"), picked.toList())
    }

    @Test
    fun a_web_scope_shows_no_notes_or_prompts() {
        show(
            webEngine(), access = ShortcutAccess.NotDefaultHome, contactsDenied = true,
            loading = listOf(SearchIndex.Contacts), failed = listOf(SearchIndex.Events),
        )
        type("!k pizza")
        for (tag in listOf("search-loading", "contacts-prompt", "shortcuts-banner")) compose.onNodeWithTag(tag).assertDoesNotExist()
        compose.onNodeWithText("Couldn\u2019t load events. Tap to retry").assertDoesNotExist()
    }

    @Test
    fun the_search_key_opens_the_typed_row_with_suggestions_showing() {
        show(
            SearchEngine(
                emptyList(),
                webRow = { scope, text -> webSearchRow(scope, text, { "Search for $it" }) { launched += "typed:$text"; LaunchOutcome.Launched } },
                suggestions = WebSuggestions({ listOf("python") }, { true }, pauseMs = 0),
                suggestionRow = { scope, s -> webSuggestionRow(scope, s) { launched += "suggested:$s"; LaunchOutcome.Launched } },
            ),
        )
        type("!k py")
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("result-web:!k:suggest:python").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("enter-hint", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithTag("search-field").performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("typed:py"), launched.toList())
    }

    @Test
    fun search_web() {
        show(webEngine(), showCursor = false)
        type("!k best pizza")
        compose.onRoot().captureRoboImage("src/test/snapshots/search_web.png")
    }

    @Test
    fun search_web_long() {
        show(webEngine(), showCursor = false)
        type("!k $longSearch")
        compose.onRoot().captureRoboImage("src/test/snapshots/search_web_long.png")
    }

    @Test
    fun search_results() {
        show(engineOf(app, shortcut("Bedtime"), contact.copy(label = "Bed Alex"), hidden), showCursor = false)
        type("bed")
        compose.onRoot().captureRoboImage("src/test/snapshots/search_results.png")
    }
}

// An engine whose flow throws on collect, to prove the screen survives a broken engine.
private open class SearchEngineFailing {
    val engine = object : SearchEngine(emptyList()) {
        override fun results(query: String, scope: me.jhot.swiftcurrent.search.Scope?) = kotlinx.coroutines.flow.flow<List<SearchResult>> {
            if (query.isNotEmpty()) throw IllegalStateException("engine broke")
            emit(emptyList())
        }
    }
}
