package me.jhot.swiftcurrent.core

/**
 * The icons the owner picked by hand, kept in [LauncherData.icons]. An app's is filed under the app, so it follows it
 * everywhere the way its name does; a shortcut's and a folder's under their own ids.
 */
object IconChoices {
    fun key(target: Target, entryId: String): String = when (target) {
        is Target.App -> target.component
        is Target.Shortcut -> "shortcut:${target.key}"
        Target.Folder -> "folder:$entryId"
    }

    fun builtin(name: String) = "builtin:$name"

    fun pack(packageName: String, drawable: String) = "pack:$packageName:$drawable"

    /** A null [choice] puts the default back. */
    fun set(data: LauncherData, key: String, choice: String?): LauncherData =
        data.copy(icons = if (choice == null) data.icons - key else data.icons + (key to choice))
}
