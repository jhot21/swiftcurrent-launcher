package me.jhot.swiftcurrent.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Asks the system for one runtime permission; the answer comes back through the callback given when it was made. */
interface PermissionRequester {
    /**
     * Asks for [permission], with any [companions] in the same dialog (Android will not grant fine location
     * unless coarse is asked with it). The answer reported is [permission]'s.
     */
    fun request(permission: String, vararg companions: String)

    /** False after the owner chose not to be asked again, when [request] would return a denial with no dialog. */
    fun shouldShowRationale(permission: String): Boolean
}

/** Makes a requester that reports each answer as (permission, granted); a seam so tests need no system dialog. */
typealias PermissionRequesterFactory = @Composable (onResult: (String, Boolean) -> Unit) -> PermissionRequester

@Composable
fun rememberActivityPermissionRequester(onResult: (String, Boolean) -> Unit): PermissionRequester {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onResult)
    // The contract carries no permission name back, so the one in flight is kept here, saved with the activity: the
    // answer to a request made before a rotation arrives in the recreated one.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val asked = pending
        pending = null
        asked?.let { latest(it, granted) }
    }
    // Its own launcher, so a single request stays the plain one-permission request it was.
    val together = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val asked = pending
        pending = null
        asked?.let { latest(it, results[it] == true) }
    }
    return remember(launcher, together, context) {
        object : PermissionRequester {
            override fun request(permission: String, vararg companions: String) {
                pending = permission
                if (companions.isEmpty()) launcher.launch(permission) else together.launch(arrayOf(permission, *companions))
            }

            override fun shouldShowRationale(permission: String) =
                context.findActivity()?.shouldShowRequestPermissionRationale(permission) ?: false
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
