package org.shiva.video

import android.app.Activity
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import java.util.WeakHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.browser.state.state.SessionState
import mozilla.components.concept.engine.HitResult

/** Leave short and accessible long presses with Gecko. A stationary two-second hold opens image download. */
object ShivaImageHold {
    private const val HOLD_MS = 2_000L
    private enum class End { RELEASED, CANCELLED }
    private class Press(val started: Long, val x: Float, val y: Float, val slop: Float) {
        val end = MutableStateFlow<End?>(null)
    }

    private val presses = WeakHashMap<Activity, Press>()

    fun motion(activity: Activity, event: MotionEvent?) {
        if (event == null) return
        val press = presses[activity]
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                press?.end?.value = End.CANCELLED
                val slop = ViewConfiguration.get(activity).scaledTouchSlop * 1.5f
                presses[activity] = Press(event.downTime, event.rawX, event.rawY, slop)
            }
            MotionEvent.ACTION_UP -> {
                press?.end?.value = End.RELEASED
                presses.remove(activity)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                press?.end?.value = End.CANCELLED
                presses.remove(activity)
            }
            MotionEvent.ACTION_MOVE -> if (press != null &&
                kotlin.math.hypot(event.rawX - press.x, event.rawY - press.y) > press.slop
            ) {
                press.end.value = End.CANCELLED
                presses.remove(activity)
            }
        }
    }

    suspend fun handle(activity: Activity, view: View, tab: SessionState, hit: HitResult, isCurrent: () -> Boolean): Boolean {
        if (tab.content.private || (hit !is HitResult.IMAGE && hit !is HitResult.IMAGE_SRC) ||
            !BrowserSession.safeUrl(tab.content.url) || !BrowserSession.safeUrl(hit.src) ||
            BrowserAuthentication.sensitive(tab.content.url)
        ) return false
        val press = presses[activity] ?: return false
        val bounds = Rect()
        if (!view.getGlobalVisibleRect(bounds) || !bounds.contains(press.x.toInt(), press.y.toInt())) return false
        val remaining = press.started + HOLD_MS - SystemClock.uptimeMillis()
        val end = if (remaining > 0) {
            withTimeoutOrNull(remaining) { press.end.first { it != null } }
        } else {
            press.end.value
        }
        if (end != null) return end == End.CANCELLED
        if (presses[activity] !== press || !isCurrent() || !ShivaAppProtection.authorized(activity)) return true
        presses.remove(activity)
        ShivaStreamTools.downloadImage(activity, tab.content.url, hit.src, isCurrent)
        return true
    }
}
