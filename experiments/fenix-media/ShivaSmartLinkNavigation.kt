package org.shiva.video

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import java.lang.ref.WeakReference
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.request.ErrorType
import mozilla.components.concept.engine.request.RequestInterceptor.InterceptionResponse

/** One explicitly approved, same-session navigation, with Gecko handling the requests. */
object ShivaSmartLinkNavigation {
    private const val WINDOW_MS = 60_000L
    private val transientErrors = setOf(
        ErrorType.ERROR_CONNECTION_REFUSED, ErrorType.ERROR_NET_INTERRUPT, ErrorType.ERROR_NET_RESET,
        ErrorType.ERROR_NET_TIMEOUT, ErrorType.ERROR_UNKNOWN_HOST,
    )
    private val main = Handler(Looper.getMainLooper())
    private var running: Chain? = null
    private var destination: Pair<WeakReference<EngineSession>, String>? = null

    fun destination(session: EngineSession?, page: String): String? =
        destination?.takeIf { session != null && it.first.get() === session && it.second == page }?.second

    fun start(activity: Activity, session: EngineSession, page: String, isCurrentTab: () -> Boolean) {
        if (!ShivaSmartLink.enabled(activity) || SmartLinkProvider.detect(page) == null) return
        val chain = Chain(activity, session, page, isCurrentTab)
        if (!chain.canContinue() || !chain.resolver.begin(page, page) || !chain.resetGuard()) return
        running?.stop()
        destination = null
        running = chain
        session.register(chain)
        main.postDelayed(chain.expiry, WINDOW_MS)
        session.loadUrl(page)
    }

    fun intercept(
        session: EngineSession,
        url: String,
        redirect: Boolean,
        direct: Boolean,
        subframe: Boolean,
    ): InterceptionResponse? {
        val chain = running?.takeIf { it.session === session && !subframe } ?: return null
        if (!chain.canContinue()) {
            chain.stop()
            return if (redirect) InterceptionResponse.Deny else null
        }
        if (!redirect) {
            if (chain.retryPending && url.startsWith("about:")) return null
            if (direct && chain.starting && NavigationGuard.sameDocument(chain.source, url)) {
                chain.starting = false
            } else {
                chain.stop()
            }
            return null
        }
        if (chain.starting || chain.retryPending ||
            !chain.guard.followRedirect(url, true, true, SystemClock.uptimeMillis())
        ) {
            chain.stop("Redirecționarea a fost oprită. Verifică destinația pe pagina serviciului.")
            return InterceptionResponse.Deny
        }
        chain.resolver.redirected(url)
        return null
    }

    fun error(session: EngineSession, url: String?, error: ErrorType) {
        val chain = running?.takeIf { it.session === session && url != null &&
            NavigationGuard.sameDocument(it.guard.approved(), url) } ?: return
        val ticket = if (error in transientErrors && chain.canContinue()) {
            chain.resolver.deferTransientFailure(url)
        } else {
            null
        }
        if (ticket == null) {
            chain.stop("Destinația nu a putut fi deschisă. Verifică pagina serviciului.")
            return
        }
        chain.retryPending = true
        main.postDelayed({
            if (running !== chain) return@postDelayed
            if (!chain.canContinue() || !chain.resolver.retry(ticket) || !chain.resetGuard()) {
                chain.stop()
                return@postDelayed
            }
            chain.retryPending = false
            chain.starting = true
            chain.session.loadUrl(chain.source)
        }, 3_000L)
    }

    private class Chain(
        val activity: Activity,
        val session: EngineSession,
        val source: String,
        val isCurrentTab: () -> Boolean,
    ) : EngineSession.Observer {
        val guard = NavigationGuard(source)
        val resolver = SmartLinkResolver()
        val expiry = Runnable { stop("Timpul pentru redirecționări a expirat.") }
        private val deadline = SystemClock.uptimeMillis() + WINDOW_MS
        var retryPending = false
        var starting = true
        private var committed = ""

        fun canContinue(): Boolean {
            val lifecycle = (activity as? LifecycleOwner)?.lifecycle ?: return false
            return lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                ShivaAppProtection.authorized(activity) && ShivaSmartLink.enabled(activity) &&
                isCurrentTab() && SystemClock.uptimeMillis() < deadline
        }

        fun resetGuard(): Boolean {
            committed = ""
            guard.begin(source, false)
            return guard.startRedirectChain(source, SystemClock.uptimeMillis())
        }

        override fun onLocationChange(url: String, hasUserGesture: Boolean) {
            if (!retryPending) committed = url
        }

        override fun onLoadingStateChange(loading: Boolean) {
            if (loading || retryPending || starting || committed.isEmpty() || running !== this) return
            if (canContinue()) {
                resolver.finished(committed)?.let { url ->
                    destination = WeakReference(session) to url
                    ShivaSmartLink.recordDestination(activity, url)
                }
            }
            stop()
        }

        fun stop(message: String? = null) {
            if (running !== this) return
            main.removeCallbacks(expiry)
            running = null
            session.unregister(this)
            if (message != null && isCurrentTab() && ShivaAppProtection.authorized(activity)) {
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
