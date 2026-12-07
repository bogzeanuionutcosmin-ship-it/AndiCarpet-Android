package org.shiva.video

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject

/** The status panel reads only the visible page in an opted-in regular browser tab. */
object ShivaSmartLink {
    private const val PREFERENCES = "shiva_smart_links"
    private const val ENABLED = "smart_links_enabled"
    private const val PREVIEW_FIXTURE = "http://127.0.0.1:18080/short-link-demo"
    private const val STATUS_LIFETIME_MS = 600_000L
    private val actions = setOf("continue", "next", "get link", "proceed")
    private val main = Handler(Looper.getMainLooper())

    private fun preferences(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = preferences(context).getBoolean(ENABLED, false)

    fun open(activity: Activity, page: String, isCurrent: () -> Boolean) {
        if (activity.isFinishing || activity.isDestroyed || !isCurrent()) return
        val provider = providerLabel(activity, page)
        val active = enabled(activity)
        val message = provider ?: "Deschide un link scurtat acceptat în tabul curent."
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Smart Link Resolver")
            .setMessage(if (active) message else "Smart Link este dezactivat.")
            .setNegativeButton("Închide", null)
            .setNeutralButton(if (active) "Dezactivează" else "Activează") { _, _ ->
                preferences(activity).edit().putBoolean(ENABLED, !active).apply()
                if (!active && isCurrent()) open(activity, page, isCurrent)
            }
            .show()
        if (active && provider != null) {
            val deadline = SystemClock.uptimeMillis() + STATUS_LIFETIME_MS
            inspect(dialog, page, message, deadline, isCurrent)
        }
    }

    fun providerLabel(context: Context, page: String): String? {
        if (context.packageName == "org.shiva.video.browserpreview" && page == PREVIEW_FIXTURE) return "Smart Link fixture"
        return SmartLinkProvider.detect(page)?.label
    }

    private fun inspect(dialog: AlertDialog, page: String, message: String, deadline: Long, isCurrent: () -> Boolean) {
        if (!dialog.isShowing || !isCurrent()) return
        ShivaMediaBridge.requestShortLinkStatus(dialog.context, page) { status: JSONObject? ->
            if (!dialog.isShowing || !isCurrent()) return@requestShortLinkStatus
            val seconds = status?.optInt("seconds", -1) ?: -1
            val action = status?.optString("action").orEmpty()
            val challenge = status?.optBoolean("challenge") == true
            val hint = when {
                challenge -> "Finalizează verificarea CAPTCHA pe pagina serviciului."
                seconds in 1..600 -> "Timp afișat de pagină: $seconds s."
                action in actions -> "Buton găsit pe pagină: $action."
                status == null -> "Starea paginii nu este disponibilă."
                else -> "Urmează pașii indicați pe pagină."
            }
            dialog.setMessage("$message\n$hint")
            if (!challenge && seconds in 1..600 && SystemClock.uptimeMillis() < deadline) {
                main.postDelayed({ inspect(dialog, page, message, deadline, isCurrent) }, 1000)
            }
        }
    }
}
