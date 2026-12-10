package org.shiva.video

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Button
import mozilla.components.concept.engine.EngineSession
import org.json.JSONArray
import org.json.JSONObject

/** The status panel reads only the visible page in an opted-in regular browser tab. */
object ShivaSmartLink {
    private const val PREFERENCES = "shiva_smart_links"
    private const val ENABLED = "smart_links_enabled"
    private const val HISTORY = "smart_link_history"
    private const val ENTRIES = "entries"
    private const val PREVIEW_FIXTURE = "http://127.0.0.1:18080/short-link-demo"
    private const val STATUS_LIFETIME_MS = 600_000L
    private val actions = setOf("continue", "next", "get link", "proceed")
    private val main = Handler(Looper.getMainLooper())

    private fun preferences(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean {
        val legacy = context.getSharedPreferences("browser_settings", Context.MODE_PRIVATE)
        return preferences(context).getBoolean(ENABLED, legacy.getBoolean(ENABLED, false))
    }

    fun open(
        activity: Activity,
        page: String,
        session: EngineSession?,
        isCurrentTab: () -> Boolean,
        isCurrent: () -> Boolean,
    ) {
        if (!ShivaAppProtection.authorized(activity) || !isCurrent()) return
        val provider = providerLabel(activity, page)
        val active = enabled(activity)
        val destination = ShivaSmartLinkNavigation.destination(session, page)
        val message = provider ?: "Deschide un link scurtat acceptat în tabul curent."
        val builder = AlertDialog.Builder(activity)
            .setTitle("Smart Link Resolver")
            .setMessage(when {
                !active -> "Smart Link este dezactivat."
                destination != null -> "Destinație deschisă"
                else -> message
            })
            .setNegativeButton("Închide", null)
            .setNeutralButton(if (active) "Dezactivează" else "Activează") { _, _ ->
                preferences(activity).edit().putBoolean(ENABLED, !active).apply()
                if (!active && isCurrent()) open(activity, page, session, isCurrentTab, isCurrent)
            }
        if (active && session != null) {
            when {
                destination != null -> builder.setPositiveButton("Copiază linkul") { _, _ ->
                    if (isCurrent()) copy(activity, destination)
                }
                SmartLinkProvider.detect(page) != null -> builder.setPositiveButton("Urmărește linkul") { _, _ ->
                    if (isCurrent()) ShivaSmartLinkNavigation.start(activity, session, page, isCurrentTab)
                }
            }
            builder.setView(Button(activity).apply {
                text = "Istoric"
                setOnClickListener {
                    if (isCurrentTab()) showHistory(activity, session, isCurrentTab)
                }
            })
        }
        val dialog = show(activity, builder)
        if (destination == null) dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = false
        if (active && provider != null) {
            val deadline = SystemClock.uptimeMillis() + STATUS_LIFETIME_MS
            inspect(dialog, page, message, deadline) {
                ShivaAppProtection.authorized(activity) && isCurrent()
            }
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
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled =
                status != null && !challenge && seconds !in 1..600 && action !in actions
            if (!challenge && seconds in 1..600 && SystemClock.uptimeMillis() < deadline) {
                main.postDelayed({ inspect(dialog, page, message, deadline, isCurrent) }, 1000)
            }
        }
    }

    fun recordDestination(context: Context, url: String) {
        val eligible = SmartLinkResolver.historyUrl(url) ?: return
        val entries = readHistory(context)
        val updated = JSONArray().put(JSONObject().put("url", eligible)
            .put("title", "").put("time", System.currentTimeMillis()))
        entries.filter { it.optString("url") != eligible }.take(99).forEach { updated.put(it) }
        context.getSharedPreferences(HISTORY, Context.MODE_PRIVATE).edit().putString(ENTRIES, updated.toString()).apply()
    }

    private fun readHistory(context: Context): List<JSONObject> = try {
        val raw = context.getSharedPreferences(HISTORY, Context.MODE_PRIVATE).getString(ENTRIES, "[]")
        val entries = JSONArray(raw ?: "[]")
        (0 until minOf(entries.length(), 500)).mapNotNull { entries.optJSONObject(it) }
            .filter { SmartLinkResolver.historyUrl(it.optString("url")) != null }
    } catch (_: org.json.JSONException) {
        emptyList()
    }

    private fun showHistory(activity: Activity, session: EngineSession, isCurrentTab: () -> Boolean) {
        if (!ShivaAppProtection.authorized(activity)) return
        val urls = readHistory(activity).map { it.optString("url") }.toTypedArray()
        val builder = AlertDialog.Builder(activity).setTitle("Istoric Smart Link").setNegativeButton("Închide", null)
        if (urls.isEmpty()) {
            builder.setMessage("Nicio destinație salvată.")
        } else {
            builder.setItems(urls) { _, selected ->
                if (!isCurrentTab() || !ShivaAppProtection.authorized(activity)) return@setItems
                val url = urls[selected]
                show(activity, AlertDialog.Builder(activity).setTitle("Destinație Smart Link")
                    .setMessage(url)
                    .setPositiveButton("Deschide") { _, _ ->
                        if (isCurrentTab() && ShivaAppProtection.authorized(activity)) session.loadUrl(url)
                    }
                    .setNeutralButton("Copiază linkul") { _, _ -> copy(activity, url) }
                    .setNegativeButton("Închide", null))
            }.setNeutralButton("Șterge istoricul") { _, _ ->
                if (ShivaAppProtection.authorized(activity)) {
                    activity.getSharedPreferences(HISTORY, Context.MODE_PRIVATE).edit().remove(ENTRIES).apply()
                }
            }
        }
        show(activity, builder)
    }

    private fun copy(activity: Activity, url: String) {
        if (!ShivaAppProtection.authorized(activity)) return
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SHIVA", url))
    }

    private fun show(activity: Activity, builder: AlertDialog.Builder): AlertDialog = builder.create().apply {
        if (ShivaAppProtection.enabled(activity)) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        show()
    }
}
