package org.shiva.video

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

/** SHIVA commands inside the native scrollable toolbar, not over the page. */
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
    var summary by remember(tab.id, page, tab.content.loading, summaryAllowed) {
        mutableStateOf<ShivaMediaBridge.MediaSummary?>(null)
    }
    LaunchedEffect(activity, tab.id, page, tab.content.loading, summaryAllowed) {
        if (!summaryAllowed || tab.content.loading) return@LaunchedEffect
        activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            summary = null
            delay(700)
            repeat(2) { attempt ->
                if (!current() || !ShivaMediaBridge.summaryEligible(activity, page) ||
                    store.state.selectedTab?.content?.loading != false
                ) return@repeatOnLifecycle
                val result = suspendCancellableCoroutine<ShivaMediaBridge.MediaSummary?> { continuation ->
                    ShivaMediaBridge.requestSummary(activity, page) { value ->
                        if (continuation.isActive) continuation.resume(value)
                    }
                }
                if (!current()) return@repeatOnLifecycle
                summary = result
                if (result != null && (result.videos > 0 || result.streams > 0)) return@repeatOnLifecycle
                if (attempt == 0) delay(1500)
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
    val adTint = when (adStatus) {
        ShivaBrowserFilters.Status.ACTIVE -> Color(0xFF2E9D62)
        ShivaBrowserFilters.Status.WAITING, ShivaBrowserFilters.Status.UNAVAILABLE -> Color(0xFFD19A32)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            QuickAction(R.drawable.shiva_quick_preview, "Rezoluții video SHIVA", media) {
                if (current()) ShivaMediaBridge.request(activity, page)
            }
            QuickAction(R.drawable.shiva_quick_stream, "Fluxuri video SHIVA", summaryAllowed) {
                if (current()) ShivaStreamTools.open(activity, page, current)
            }
            QuickAction(R.drawable.shiva_quick_downloads, "Transferuri SHIVA", true) {
                if (current()) {
                    val host = activity.supportFragmentManager.findFragmentById(R.id.container) as? NavHostFragment
                    val nav = host?.navController
                    if (nav?.currentDestination?.id == R.id.browserFragment) {
                        nav.navigate(R.id.action_global_downloadsFragment)
                    }
                }
            }
            QuickAction(R.drawable.shiva_quick_image, "Galerie SHIVA", ShivaLocalMediaBridge.eligible(activity)) {
                if (current()) ShivaLocalMediaBridge.open(activity)
            }
            QuickAction(R.drawable.shiva_quick_search, "Caută imagini SHIVA", true) {
                if (current()) ShivaImageSearchActivity.open(activity)
            }
            QuickAction(R.drawable.shiva_quick_shield, "AdBlock SHIVA", true, adTint, adLabel) {
                if (current()) ShivaBrowserFilters.open(activity, page, store.state.selectedTab?.engineState?.engineSession, current)
            }
        }
        val detected = summary
        if (detected != null && (detected.videos > 0 || detected.streams > 0)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                if (detected.videos > 0) {
                    val quality = if (detected.highest > 0) " · ${detected.highest}p" else ""
                    TextButton(onClick = { if (current()) ShivaMediaBridge.request(activity, page) }) {
                        Text("Video detectat$quality")
                    }
                }
                if (detected.streams > 0) {
                    TextButton(onClick = { if (current()) ShivaStreamTools.open(activity, page, current) }) {
                        Text("Fluxuri · ${detected.streams}")
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickAction(
    icon: Int,
    label: String,
    enabled: Boolean,
    tint: Color? = null,
    status: String? = null,
    action: () -> Unit,
) {
    val modifier = if (status == null) Modifier else Modifier.semantics { stateDescription = status }
    IconButton(onClick = action, enabled = enabled, modifier = modifier) {
        if (tint == null) {
            Icon(painter = painterResource(icon), contentDescription = label)
        } else {
            Icon(painter = painterResource(icon), contentDescription = label, tint = tint)
        }
    }
}
