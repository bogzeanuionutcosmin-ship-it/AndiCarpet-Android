package org.shiva.video

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.NavHostFragment
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.lib.state.ext.observeAsComposableState
import org.mozilla.fenix.R

const val SHIVA_QUICK_BAR_HEIGHT_DP = 48

/** SHIVA commands in the native bottom navigation area, outside page content. */
@Composable
fun ShivaQuickActions(activity: AppCompatActivity, store: BrowserStore) {
    val tab = store.observeAsComposableState { it.selectedTab }.value ?: return
    if (tab.content.private || tab.content.fullScreen) return
    val page = tab.content.url
    val current = {
        val selected = store.state.selectedTab
        !activity.isFinishing && !activity.isDestroyed &&
            selected != null && selected.id == tab.id && !selected.content.private &&
            !selected.content.fullScreen && selected.content.url == page &&
            ShivaAppProtection.authorized(activity)
    }
    val media = ShivaMediaBridge.eligible(activity, page)
    val summaryAllowed = ShivaMediaBridge.summaryEligible(activity, page)
    // Recognize a canonical video page, not a confirmed or downloadable format.
    val publicVideoPage = media && ShivaStreamTools.isPublicVideoPage(page)
    var summary by remember(tab.id, page, tab.content.loading, summaryAllowed) {
        mutableStateOf<ShivaMediaBridge.MediaSummary?>(null)
    }
    LaunchedEffect(activity, tab.id, page, tab.content.loading, summaryAllowed) {
        if (!summaryAllowed || tab.content.loading) return@LaunchedEffect
        activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            summary = null
            delay(700)
            // Bounded retry window for lazy players, only while this tab is selected.
            val retryDelays = listOf(1_500L, 3_000L, 6_000L, 10_000L)
            repeat(retryDelays.size + 1) { attempt ->
                if (!current() || !ShivaMediaBridge.summaryEligible(activity, page) ||
                    store.state.selectedTab?.content?.loading != false
                ) return@repeatOnLifecycle
                val result = suspendCancellableCoroutine<ShivaMediaBridge.MediaSummary?> { continuation ->
                    ShivaMediaBridge.requestSummary(activity, page) { value ->
                        if (continuation.isActive) continuation.resume(value)
                    }
                }
                if (!current()) return@repeatOnLifecycle
                if (result != null) summary = result
                if (result != null && (result.videos > 0 || result.streams > 0)) return@repeatOnLifecycle
                if (attempt < retryDelays.size) delay(retryDelays[attempt])
            }
        }
    }
    val applied by ShivaBrowserFilters.appliedPolicy.collectAsState()
    val adStatus = ShivaBrowserFilters.status(applied, page)
    val adLabel = when (adStatus) {
        ShivaBrowserFilters.Status.ACTIVE -> "Filtru activ"
        ShivaBrowserFilters.Status.OFF -> "Dezactivat"
        ShivaBrowserFilters.Status.EXCEPTION -> "Excepție pentru site"
        ShivaBrowserFilters.Status.WAITING -> "În așteptarea confirmării"
        ShivaBrowserFilters.Status.UNAVAILABLE -> "Filtru indisponibil pentru această pagină"
    }
    val darkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val foreground = if (darkSurface) Color(0xFFF2F2F7) else Color(0xFF202124)
    val success = if (darkSurface) Color(0xFF8DE9B2) else Color(0xFF146C35)
    val warning = if (darkSurface) Color(0xFFFFD166) else Color(0xFF815200)
    val adTint = when (adStatus) {
        ShivaBrowserFilters.Status.ACTIVE -> success
        ShivaBrowserFilters.Status.WAITING, ShivaBrowserFilters.Status.UNAVAILABLE -> warning
        else -> foreground
    }
    val detected = summary
    val videoLabel = if (detected != null && detected.videos > 0) {
        if (detected.highest > 0) "Video detectat · ${detected.highest}p" else "Video detectat"
    } else null
    val streamLabel = detected?.streams?.takeIf { it > 0 }?.let { "Fluxuri · $it" }
    val observedOnly = detected != null && detected.players > 0 && detected.videos == 0 && detected.streams == 0
    val streamOnly = detected != null && detected.videos == 0 && detected.streams > 0
    val publicLabel = "YouTube · verifică formatele publice"
    val videoStatus = when {
        publicVideoPage -> "Pagină video recunoscută · formate neconfirmate"
        streamOnly -> "Fluxuri declarate · verifică sursele"
        observedOnly -> "Player detectat · sursă compatibilă neconfirmată"
        else -> videoLabel
    }
    val videoTint = when {
        publicVideoPage || observedOnly || streamOnly -> warning
        videoLabel != null -> success
        else -> foreground
    }
    Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(SHIVA_QUICK_BAR_HEIGHT_DP.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            QuickAction(
                R.drawable.shiva_quick_preview, "Rezoluții video SHIVA", media || (summaryAllowed && streamOnly),
                videoTint, videoStatus, if (publicVideoPage) publicLabel else videoLabel,
            ) {
                if (current()) {
                    if (publicVideoPage || streamOnly) {
                        ShivaStreamTools.open(activity, page, current)
                    } else {
                        ShivaMediaBridge.request(activity, page)
                    }
                }
            }
            QuickAction(R.drawable.shiva_quick_stream, "Fluxuri video SHIVA", summaryAllowed, if (streamLabel != null) success else foreground, streamLabel) {
                if (current()) ShivaStreamTools.open(activity, page, current)
            }
            QuickAction(R.drawable.shiva_quick_downloads, "Transferuri SHIVA", true, foreground) {
                if (current()) {
                    val host = activity.supportFragmentManager.findFragmentById(R.id.container) as? NavHostFragment
                    val nav = host?.navController
                    if (nav?.currentDestination?.id == R.id.browserFragment) {
                        nav.navigate(R.id.action_global_downloadsFragment)
                    }
                }
            }
            QuickAction(R.drawable.shiva_quick_image, "Galerie SHIVA", ShivaLocalMediaBridge.eligible(activity), foreground) {
                if (current()) ShivaLocalMediaBridge.open(activity)
            }
            QuickAction(R.drawable.shiva_quick_search, "Caută imagini SHIVA", true, foreground) {
                if (current()) ShivaImageSearchActivity.open(activity)
            }
            QuickAction(R.drawable.shiva_quick_shield, "AdBlock SHIVA", true, adTint, adLabel) {
                if (current()) ShivaBrowserFilters.open(activity, page, store.state.selectedTab?.engineState?.engineSession, current)
            }
        }
    }
}

@Composable
private fun QuickAction(
    icon: Int,
    label: String,
    enabled: Boolean,
    tint: Color,
    status: String? = null,
    detectedLabel: String? = null,
    action: () -> Unit,
) {
    val modifier = if (status == null) Modifier else Modifier.semantics { stateDescription = status }
    IconButton(onClick = action, enabled = enabled, modifier = modifier) {
        Icon(
            painter = painterResource(icon),
            contentDescription = detectedLabel ?: label,
            modifier = Modifier.size(24.dp),
            tint = if (enabled) tint else tint.copy(alpha = 0.45f),
        )
    }
}
