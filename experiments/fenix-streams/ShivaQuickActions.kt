package org.shiva.video

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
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
    Row(
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        QuickAction(R.drawable.shiva_quick_preview, "Rezoluții video SHIVA", media) {
            if (current()) ShivaMediaBridge.request(activity, page)
        }
        QuickAction(R.drawable.shiva_quick_stream, "Fluxuri video SHIVA", media) {
            if (current()) ShivaStreamTools.open(activity, page, current)
        }
        QuickAction(R.drawable.shiva_quick_downloads, "Transferuri SHIVA", true) {
            if (current()) ShivaDownloadsActivity.open(activity)
        }
        QuickAction(R.drawable.shiva_quick_image, "Galerie SHIVA", ShivaLocalMediaBridge.eligible(activity)) {
            if (current()) ShivaLocalMediaBridge.open(activity)
        }
        QuickAction(R.drawable.shiva_quick_search, "Caută imagini SHIVA", true) {
            if (current()) ShivaImageSearchActivity.open(activity)
        }
        QuickAction(R.drawable.shiva_quick_shield, "AdBlock SHIVA", true) {
            if (current()) ShivaBrowserFilters.open(activity, page, store.state.selectedTab?.engineState?.engineSession, current)
        }
    }
}

@Composable
private fun QuickAction(icon: Int, label: String, enabled: Boolean, action: () -> Unit) {
    IconButton(onClick = action, enabled = enabled) {
        Icon(painter = painterResource(icon), contentDescription = label)
    }
}
