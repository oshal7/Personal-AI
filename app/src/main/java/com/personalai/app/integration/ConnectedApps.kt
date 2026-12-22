package com.personalai.app.integration

import android.content.Context
import android.content.Intent

/**
 * Another of the user's own apps that can receive entries from here. Everything goes through
 * Android's standard "share text" action, so the other app shows its own screen to confirm what's
 * saved, and adding an app means adding one entry (plus its package under <queries> in the manifest).
 */
data class ConnectedApp(val name: String, val packageName: String)

class ConnectedApps(private val context: Context) {

    /** The connected apps that are installed on this phone. */
    fun installed(): List<ConnectedApp> = known.filter { shareIntent(it, "").resolveActivity(context.packageManager) != null }

    fun shareIntent(app: ConnectedApp, text: String): Intent = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .setPackage(app.packageName)
        .putExtra(Intent.EXTRA_TEXT, text)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private companion object {
        val known = listOf(
            // The travel companion. It reads bookings out of shared text, or files it as a note on a trip.
            ConnectedApp("Wander", "com.oshal.wander"),
        )
    }
}
