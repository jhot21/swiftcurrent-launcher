package me.jhot.swiftcurrent

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import me.jhot.swiftcurrent.clock.engine.ClockCommands
import me.jhot.swiftcurrent.lock.Screen
import me.jhot.swiftcurrent.shell.LauncherShell
import me.jhot.swiftcurrent.ui.design.Backgrounds
import me.jhot.swiftcurrent.ui.design.Tokens
import me.jhot.swiftcurrent.ui.settings.SettingsRoute

class HomeActivity : ComponentActivity() {
    /** True from onStop until the next onResume: the launcher was out of sight, not just paused. */
    private var wasStopped = false

    /** A HOME intent arrived for this return, so it is not a Back and must not reopen the app list. */
    private var homeIntentPending = false

    /** What this instance's window was made with. */
    var showsWallpaper = false
        private set

    /** Called once the settings are read; starts over if this instance has the wrong kind of window. */
    fun matchWallpaper(look: Look) {
        StoredLook.write(this, look)
        // The new instance goes by what is stored, so if that could not be saved it would start over again and again.
        if (showsWallpaper == look.wallpaper || (StoredLook.read(this)?.wallpaper == true) != look.wallpaper) return
        // Not recreate(): a relaunch keeps the old window, and with it the old buffer format.
        // The intent this one was started with, so a Home instance stays one.
        val again = Intent(intent).setClass(this, HomeActivity::class.java).putExtra(STARTED_OVER, true)
        startActivity(again.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    /**
     * singleTask: a Home press, or a return from another app, arrives here instead of onCreate.
     * By then Android has already moved the activity to STARTED in both cases (a resumed launcher is
     * paused first, a stopped one is restarted first), so the lifecycle state at this point cannot
     * tell Home-on-Home from a return. Whether onStop ran since the last onResume can.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openSettingsForIconTap(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            homeIntentPending = true
            (application as SwiftcurrentApp).session.clearListReturn()
            val app = application as SwiftcurrentApp
            val session = app.session
            if (wasStopped) {
                session.navigate(Screen.Home)
            } else {
                app.shellState.onHomePressed(session)
            }
        }
    }

    /** The app-icon entry other launchers list: it opens Settings, which is where this app's own controls live. */
    private fun openSettingsForIconTap(intent: Intent) {
        if (intent.hasCategory(Intent.CATEGORY_LAUNCHER) && !intent.hasCategory(Intent.CATEGORY_HOME)) {
            val app = application as SwiftcurrentApp
            app.shellState.openSettings(SettingsRoute.Root)
            app.session.navigate(Screen.Settings)
        }
    }

    override fun onStop() {
        super.onStop()
        wasStopped = true
    }

    override fun onResume() {
        super.onResume()
        wasStopped = false
        if (!homeIntentPending) (application as SwiftcurrentApp).session.onReturnedWithoutHome(SystemClock.elapsedRealtime())
        homeIntentPending = false
        // Meld sends nothing for a new, renamed or deleted inactive mode, and a grant made in Settings or
        // a Meld installed later arrives silently too; reading on every return heals all of them.
        (application as SwiftcurrentApp).dependencies.refreshContext()
        // Home resuming is a calendar check trigger for event alarms; the alarm process does the work.
        ClockCommands.reconcile(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        showsWallpaper = StoredLook.read(this)?.wallpaper == true
        if (showsWallpaper) setTheme(R.style.Theme_Swiftcurrent_Wallpaper)
        super.onCreate(savedInstanceState)
        val look = StoredLook.use(this)
        // As far as the stored look knows them; the settings have the last word once they are read.
        Tokens.wallpaper = look?.let { Backgrounds.wallpaper(it.background, it.dim, it.pageDim) }
        // A recreation replays the original intent; only a fresh launch is a tap on the icon.
        if (savedInstanceState == null && !intent.getBooleanExtra(STARTED_OVER, false)) openSettingsForIconTap(intent)
        // Light icons on any system theme unless the owner chose dark text; the default style follows the system theme.
        edgeToEdge(look?.darkText == true)
        if (look?.hideStatusBar == true) showStatusBar(false)
        setContent {
            val app = application as SwiftcurrentApp
            LauncherShell(app.dependencies, state = app.shellState, model = app.shellData)
        }
    }

    private companion object {
        const val STARTED_OVER = "startedOver"
    }
}
