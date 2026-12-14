package me.jhot.swiftcurrent.lock

interface SessionListener {
    /**
     * Called synchronously, on the thread that changed the screen, only when the screen was set.
     * Overlays render above every screen, so none may survive a change of screen.
     */
    fun screenChanged(screen: Screen)

    /** Called after a screen-off, with the new reset token. */
    fun resetTokenChanged(token: Int)
}
