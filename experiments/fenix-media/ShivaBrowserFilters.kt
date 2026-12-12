package org.shiva.video

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.net.URI
import java.util.Locale
import java.util.WeakHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import org.json.JSONArray
import org.json.JSONObject

/** Reuses the existing global switch and exact-host rules in the native browser. */
object ShivaBrowserFilters {
    private const val CHANNEL = "shiva_filters"
    private const val ID = "shiva-filters@shiva.invalid"
    private const val EXCEPTIONS = "ad_exceptions"
    private const val DESKTOP = "desktop"
    private val main = Handler(Looper.getMainLooper())
    private var extension: WebExtension? = null
    private var revision = 0L
    data class AppliedPolicy(val enabled: Boolean, val exceptions: Set<String>, val rulesReady: Boolean)
    enum class Status { WAITING, OFF, EXCEPTION, ACTIVE, UNAVAILABLE }
    private data class PendingPolicy(val revision: Long, val connection: Port, val enabled: Boolean, val exceptions: Set<String>)
    private var pendingPolicy: PendingPolicy? = null
    private val confirmed = MutableStateFlow<AppliedPolicy?>(null)
    val appliedPolicy = confirmed.asStateFlow()
    private var onApplied: (() -> Unit)? = null

    fun status(policy: AppliedPolicy?, page: String): Status = when {
        policy == null -> Status.WAITING
        !policy.enabled -> Status.OFF
        host(page) in policy.exceptions -> Status.EXCEPTION
        !policy.rulesReady -> Status.UNAVAILABLE
        !BrowserSession.safeUrl(page) -> Status.UNAVAILABLE
        else -> Status.ACTIVE
    }
    private val desktopSessions = WeakHashMap<EngineSession, Boolean>()

    private fun settings(context: Context) = context.getSharedPreferences("browser_settings", Context.MODE_PRIVATE)
    private fun sites(context: Context) = context.getSharedPreferences("site_options", Context.MODE_PRIVATE)
    private fun exceptions(context: Context) = sites(context).getStringSet(EXCEPTIONS, emptySet()).orEmpty()
    private fun enabled(context: Context) = settings(context).getBoolean("adblock", true)
    private fun host(url: String): String? = try {
        URI(url).host?.lowercase(Locale.ROOT)?.trimEnd('.')
    } catch (_: java.net.URISyntaxException) {
        null
    }

    fun install(context: Context, engine: Engine) {
        val application = context.applicationContext
        Thread({
            try {
                application.assets.open("shiva-filters/ad_hosts.txt").use { ads ->
                    application.assets.open("shiva-filters/popup_hosts.txt").use { popups ->
                        AdBlockRules.install(ads, popups)
                    }
                }
            } catch (_: java.io.IOException) {
                // The in-code host set is available if a packaged file cannot be read.
            }
        }, "shiva-filters-load").start()
        engine.installBuiltInWebExtension(ID, "resource://android/assets/shiva-filters/", onSuccess = { installed ->
            if (installed.isAllowedInPrivateBrowsing()) {
                connect(application, installed)
            } else {
                engine.setAllowedInPrivateBrowsing(installed, true,
                    onSuccess = { connect(application, it) }, onError = { connect(application, installed) })
            }
        }, onError = { main.post { extension = null; pendingPolicy = null; confirmed.value = null; onApplied = null } })
    }

    private fun connect(context: Context, installed: WebExtension) {
        extension = installed
        confirmed.value = null
        pendingPolicy = null
        installed.registerBackgroundMessageHandler(CHANNEL, object : MessageHandler {
            override fun onPortConnected(port: Port) {
                main.post { if (extension === installed) publish(context) }
            }

            override fun onPortDisconnected(port: Port) {
                main.post {
                    if (extension === installed && installed.getConnectedPort(CHANNEL) == null) {
                        pendingPolicy = null
                        confirmed.value = null
                        onApplied = null
                    }
                }
            }

            override fun onPortMessage(message: Any, port: Port) {
                main.post {
                    val sent = pendingPolicy ?: return@post
                    if (extension === installed && port.name() == CHANNEL && port.engineSession == null &&
                        installed.getConnectedPort(CHANNEL) === sent.connection &&
                        message is JSONObject && message.optLong("revision", -1L) == sent.revision
                    ) {
                        pendingPolicy = null
                        confirmed.value = AppliedPolicy(sent.enabled, sent.exceptions, message.optBoolean("rulesReady", false))
                        val action = onApplied
                        onApplied = null
                        action?.invoke()
                    }
                }
            }
        })
        publish(context)
    }

    fun blocksNavigation(
        context: Context, url: String, lastUri: String?, direct: Boolean, subframe: Boolean, privateMode: Boolean,
    ): Boolean {
        if (direct || subframe || !enabled(context) || !BrowserSession.safeUrl(url)) return false
        val destination = host(url) ?: return false
        val source = lastUri?.let(::host)
        // Keep intentional top-level visits and same-host browsing intact. Use exact
        // per-site exceptions only in regular tabs; never retain private URLs.
        if (destination == source) return false
        if (!privateMode) {
            val allowed = exceptions(context)
            if (destination in allowed || source in allowed) return false
        }
        // Only known advertising destinations: do not block arbitrary OAuth,
        // checkout, user links or redirects just because their host differs.
        return AdBlockRules.blocksNavigation(destination)
    }

    fun rememberDesktop(context: Context, session: EngineSession?, url: String, desktop: Boolean) {
        val site = host(url)?.takeIf { BrowserSession.safeUrl(url) } ?: return
        val preferences = sites(context)
        val hosts = preferences.getStringSet(DESKTOP, emptySet()).orEmpty().toMutableSet()
        if (desktop) hosts.add(site) else hosts.remove(site)
        preferences.edit().putStringSet(DESKTOP, hosts).apply()
        if (session != null) desktopSessions[session] = desktop
    }

    fun applyDesktop(context: Context, session: EngineSession, url: String) {
        val site = host(url)?.takeIf { BrowserSession.safeUrl(url) } ?: return
        val desired = site in sites(context).getStringSet(DESKTOP, emptySet()).orEmpty()
        val previous = desktopSessions[session] ?: false
        if (previous != desired) {
            desktopSessions[session] = desired
            // Gecko's normal mobile and desktop profiles control the user agent and viewport.
            session.toggleDesktopMode(desired, reload = false)
        }
    }

    fun open(activity: Activity, page: String, session: EngineSession?, isCurrent: () -> Boolean) {
        if (!ShivaAppProtection.authorized(activity) || !isCurrent()) return
        val site = host(page)?.takeIf { BrowserSession.safeUrl(page) }
        val isEnabled = enabled(activity)
        val isExcepted = site != null && site in exceptions(activity)
        val options = mutableListOf(if (isEnabled) "Oprește AdBlock" else "Pornește AdBlock")
        if (site != null) options += if (isExcepted) "Blochează reclame pe $site" else "Permite reclame pe $site"
        val builder = AlertDialog.Builder(activity).setTitle("AdBlock SHIVA")
            .setNegativeButton("Închide", null)
            .setItems(options.toTypedArray()) { _, index ->
                if (!ShivaAppProtection.authorized(activity) || !isCurrent()) return@setItems
                if (index == 0) {
                    settings(activity).edit().putBoolean("adblock", !isEnabled).apply()
                } else if (site != null) {
                    val next = exceptions(activity).toMutableSet()
                    if (isExcepted) next.remove(site) else next.add(site)
                    sites(activity).edit().putStringSet(EXCEPTIONS, next).apply()
                }
                val applied = {
                    if (isCurrent() && ShivaAppProtection.authorized(activity)) session?.reload()
                    Unit
                }
                if (!publish(activity, applied)) {
                    Toast.makeText(activity, "Setarea se va aplica la reconectarea filtrului.", Toast.LENGTH_SHORT).show()
                }
            }
        ShivaAppProtection.showLocalDialog(activity, builder)
    }

    private fun publish(context: Context, applied: (() -> Unit)? = null): Boolean {
        // A preference change or reconnect invalidates the previously confirmed policy.
        confirmed.value = null
        pendingPolicy = null
        onApplied = null
        val port = extension?.getConnectedPort(CHANNEL) ?: return false
        val sent = ++revision
        val policy = PendingPolicy(sent, port, enabled(context), exceptions(context).toSet())
        pendingPolicy = policy
        onApplied = applied
        val config = JSONObject().put("revision", sent).put("enabled", policy.enabled)
            .put("exceptions", JSONArray(policy.exceptions.toList()))
        return try {
            port.postMessage(config)
            main.postDelayed({
                if (pendingPolicy === policy) {
                    pendingPolicy = null
                    confirmed.value = null
                    onApplied = null
                }
            }, 5_000L)
            true
        } catch (_: RuntimeException) {
            pendingPolicy = null
            confirmed.value = null
            onApplied = null
            false
        }
    }
}
