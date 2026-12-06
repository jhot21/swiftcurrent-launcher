package me.jhot.swiftcurrent.clock.ring

import android.content.ContentResolver
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import me.jhot.swiftcurrent.R
import me.jhot.swiftcurrent.clock.Alarm
import me.jhot.swiftcurrent.clock.SILENT

private const val TAG = "SoundSource"

/**
 * Which sounds a ring tries, in order: the alarm's own, the system default alarm sound, then the tone bundled in the
 * app, which is always there. A sound that cannot be read is left out; [readable] must not throw, but a throw counts
 * as unreadable too.
 */
class SoundSource(private val bundled: Uri, private val readable: (Uri) -> Boolean) {
    /** Empty only for an alarm set to silent, which then vibrates. */
    fun candidates(alarm: Alarm, defaultUri: Uri?, unlocked: Boolean): List<Uri> {
        if (alarm.ringtone == SILENT) return emptyList()
        // Before the first unlock the user's own files are in storage that is not there yet.
        val chosen = alarm.ringtone?.let(Uri::parse)?.takeIf { unlocked || it == bundled }
        return usable(listOfNotNull(chosen, defaultUri))
    }

    /** For a ring whose alarm could not be read: never silent. */
    fun fallback(defaultUri: Uri?): List<Uri> = usable(listOfNotNull(defaultUri))

    private fun usable(uris: List<Uri>) = uris.distinct().filter { it != bundled && canRead(it) } + bundled

    private fun canRead(uri: Uri) = try {
        readable(uri)
    } catch (e: Exception) {
        Log.w(TAG, "cannot read $uri", e)
        false
    }

    companion object {
        fun bundled(context: Context): Uri = Uri.Builder()
            .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
            .authority(context.packageName)
            .appendPath(R.raw.alarm_fallback.toString())
            .build()

        fun of(context: Context): SoundSource {
            val resolver = context.contentResolver
            return SoundSource(bundled(context)) { uri ->
                resolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }
        }

        /**
         * The system default alarm sound. Unlocked, the media file it stands for, or the default's own URI if that
         * cannot be looked up. Before the first unlock the media store is not there, but the settings provider keeps a
         * copy of the default in device-protected storage, so the default's own URI is the one that can play.
         */
        fun systemDefault(context: Context, unlocked: Boolean): Uri? {
            if (!unlocked) return Settings.System.DEFAULT_ALARM_ALERT_URI
            return try {
                RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            } catch (e: Exception) {
                Log.w(TAG, "default alarm sound unknown", e)
                Settings.System.DEFAULT_ALARM_ALERT_URI
            }
        }
    }
}
