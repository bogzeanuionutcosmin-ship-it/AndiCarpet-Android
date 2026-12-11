package org.mozilla.fenix.shiva

import android.view.WindowManager
import android.widget.Toast
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import mozilla.appservices.places.BookmarkRoot
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.state.createTab
import org.mozilla.fenix.HomeActivity
import org.mozilla.fenix.ext.components
import org.shiva.video.LegacyBrowserImport
import org.shiva.video.LegacyBrowserImportPlan
import org.shiva.video.ShivaAppProtection
import org.shiva.video.ShivaAutomaticTranslation
import org.shiva.video.ShivaUpdaterBridge

/** Native regular-browser tools; deliberately no WebView, external login or cookie import. */
object ShivaMigrationPreferences {
    private val lock = Mutex()

    fun install(fragment: PreferenceFragmentCompat) {
        val context = fragment.requireContext()
        val category = PreferenceCategory(context).apply {
            key = "shiva_native_tools"
            title = "SHIVA"
            order = 0
        }
        fragment.preferenceScreen.addPreference(category)
        category.addPreference(protectionPreference(fragment, false))
        category.addPreference(protectionPreference(fragment, true))
        category.addPreference(SwitchPreferenceCompat(context).apply {
            key = "shiva_auto_translate_english"
            title = "Traducere automată în engleză"
            isPersistent = false
            isChecked = ShivaAutomaticTranslation.enabled(context)
            setOnPreferenceChangeListener { _, value ->
                if (!authorized(fragment) || value !is Boolean) {
                    false
                } else {
                    ShivaAutomaticTranslation.setEnabled(context, value)
                    true
                }
            }
        })
        category.addPreference(SwitchPreferenceCompat(context).apply {
            key = "shiva_show_translation_banner"
            title = "Afișează bara de traducere"
            summary = "Afișează comenzile Firefox în partea de jos la revenirea în browser"
            isPersistent = false
            isChecked = ShivaAutomaticTranslation.showBanner(context)
            setOnPreferenceChangeListener { _, value ->
                if (!authorized(fragment) || value !is Boolean) {
                    false
                } else {
                    ShivaAutomaticTranslation.setShowBanner(context, value)
                    true
                }
            }
        })
        val migration = Preference(context).apply {
            key = "shiva_import_normal_metadata"
            title = "Importă datele SHIVA"
            summary = "Taburi și semne de carte din versiunea anterioară"
            isPersistent = false
        }
        category.addPreference(migration)
        migration.setOnPreferenceClickListener {
            fragment.lifecycleScope.launch { review(fragment, migration) }
            true
        }
        // Never allow an internal package to offer an APK from the stable release feed.
        if (ShivaUpdaterBridge.eligible(context)) {
            val update = Preference(context).apply {
                key = "shiva_stable_update"
                title = "Update"
                summary = "Verifică versiunea stabilă SHIVA"
                isPersistent = false
            }
            category.addPreference(update)
            val bridge = ShivaUpdaterBridge(fragment.requireActivity()) { label -> update.title = label }
            fragment.lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onResume(owner: LifecycleOwner) = bridge.resume()
                override fun onPause(owner: LifecycleOwner) = bridge.pause()
                override fun onDestroy(owner: LifecycleOwner) = bridge.pause()
            })
            update.setOnPreferenceClickListener { bridge.click(); true }
        }
    }

    private fun protectionPreference(fragment: PreferenceFragmentCompat, gallery: Boolean): SwitchPreferenceCompat {
        val context = fragment.requireContext()
        val read = {
            if (gallery) ShivaAppProtection.galleryEnabled(context) else ShivaAppProtection.enabled(context)
        }
        return SwitchPreferenceCompat(context).apply {
            key = if (gallery) "shiva_gallery_protection" else "shiva_app_protection"
            title = if (gallery) "Blocare galerie" else "Blocare aplicație"
            isPersistent = false
            isChecked = read()
            setOnPreferenceChangeListener { _, requested ->
                val activity = fragment.activity
                if (activity != null && requested is Boolean && authorized(fragment)) {
                    isEnabled = false
                    ShivaAppProtection.setProtection(activity, gallery, requested) {
                        isChecked = read()
                        isEnabled = true
                    }
                }
                false
            }
        }
    }

    private fun normalMode(fragment: PreferenceFragmentCompat): Boolean {
        val activity = fragment.activity as? HomeActivity ?: return false
        return !activity.browsingModeManager.mode.isPrivate
    }

    private fun authorized(fragment: PreferenceFragmentCompat): Boolean {
        val activity = fragment.activity as? HomeActivity ?: return false
        return fragment.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            normalMode(fragment) && ShivaAppProtection.authorized(activity)
    }

    private suspend fun review(fragment: PreferenceFragmentCompat, preference: Preference) {
        if (!normalMode(fragment)) { message(fragment,"Ieși întâi din navigarea privată."); return }
        val access = authorized(fragment)
        if (!access) return
        val context = fragment.context ?: return
        val plan = withContext(Dispatchers.IO) { LegacyBrowserImport.read(context, access) }
        if (!authorized(fragment)) return
        when {
            plan.blocked -> message(fragment,"Deblochează SHIVA pentru a importa datele.")
            plan.completed -> { preference.summary = "Datele SHIVA au fost importate"; message(fragment,"Datele SHIVA au fost deja importate.") }
            plan.tabs.isEmpty() && plan.bookmarks.isEmpty() -> message(fragment,"Nu există date SHIVA eligibile pentru import.")
            else -> showReview(fragment, preference, plan)
        }
    }

    private fun showReview(fragment: PreferenceFragmentCompat, preference: Preference, plan: LegacyBrowserImportPlan) {
        val lifecycle = fragment.lifecycle
        var job: Job? = null
        val dialog = MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle("Importă datele SHIVA")
            .setMessage("${plan.tabs.size} taburi, ${plan.bookmarks.size} semne de carte. " +
                "${plan.skipped} adrese sensibile sau neeligibile sunt omise. " +
                "Conectează-te din nou pe site-urile care solicită autentificare. " +
                "Semnele de carte pot fi sincronizate dacă sincronizarea este activă.")
            .setPositiveButton("Importă") { _, _ ->
                job = fragment.lifecycleScope.launch { performImport(fragment, preference, plan, false) }
            }
            .setNegativeButton("Anulează", null)
            .apply {
                if (plan.previousSelection.isNotEmpty()) {
                    setNeutralButton("Importă și deschide tabul") { _, _ ->
                        job = fragment.lifecycleScope.launch { performImport(fragment, preference, plan, true) }
                    }
                }
            }.create()
        val observer = object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                dialog.dismiss()
                job?.cancel()
                lifecycle.removeObserver(this)
            }
        }
        lifecycle.addObserver(observer)
        dialog.setOnDismissListener {
            val importJob = job
            if (importJob == null) {
                lifecycle.removeObserver(observer)
            } else {
                fragment.lifecycleScope.launch {
                    try {
                        importJob.join()
                    } finally {
                        lifecycle.removeObserver(observer)
                    }
                }
            }
        }
        if (ShivaAppProtection.enabled(fragment.requireContext())) {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialog.show()
    }

    private suspend fun performImport(
        fragment: PreferenceFragmentCompat,
        preference: Preference,
        plan: LegacyBrowserImportPlan,
        selectPrevious: Boolean,
    ) {
        val access = authorized(fragment)
        if (!access || !lock.tryLock()) return
        val context = fragment.context
        if (context == null) { lock.unlock(); return }
        preference.isEnabled = false
        try {
            // Recheck the old lock and completion flags immediately before mutating the store.
            val current = withContext(Dispatchers.IO) { LegacyBrowserImport.read(context, access) }
            if (current.blocked || current.completed || !authorized(fragment)) return
            if (!plan.sameMetadata(current)) {
                message(fragment,"Datele SHIVA s-au schimbat. Verifică și confirmă din nou importul.")
                return
            }
            val core = context.components.core
            val store = core.store
            val state = store.state
            val ids = state.tabs.mapTo(mutableSetOf()) { it.id }
            val now = System.currentTimeMillis()
            val remaining = current.tabs.filter { it.id !in ids }.map { tab ->
                createTab(url = tab.url, id = tab.id, title = tab.title, private = false,
                    restored = true, lastAccess = now, source = SessionState.Source.Internal.NewTab)
            }
            if (remaining.isNotEmpty()) {
                // AddMultipleTabs picks the first normal tab when there is no selection.
                // A local blank tab avoids implicitly loading any imported page.
                val batch = if (state.selectedTabId == null) listOf(createTab(url = "about:blank")) + remaining else remaining
                store.dispatch(TabListAction.AddMultipleTabsAction(batch))
                check(remaining.all { added -> store.state.tabs.any { it.id == added.id } })
                check(state.selectedTabId == null || state.selectedTabId == store.state.selectedTabId)
            }
            if (selectPrevious && current.previousSelection.isNotEmpty() &&
                store.state.tabs.any { it.id == current.previousSelection && !it.content.private }
            ) {
                store.dispatch(TabListAction.SelectTabAction(current.previousSelection))
                check(store.state.selectedTabId == current.previousSelection)
            }
            // Write the native session before marking the original snapshot imported.
            withContext(Dispatchers.IO) {
                val storage = core.bookmarksStorage
                for (bookmark in current.bookmarks) {
                    if (storage.getBookmarksWithUrl(bookmark.url).getOrThrow().isEmpty()) {
                        storage.addItem(BookmarkRoot.Mobile.id, bookmark.url, bookmark.title.ifBlank { bookmark.url }, null).getOrThrow()
                    }
                }
                check(core.sessionStorage.save(store.state))
                check(LegacyBrowserImport.complete(context))
            }
            preference.summary = "Datele SHIVA au fost importate"
            message(fragment, "Datele SHIVA au fost importate.")
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // The original snapshot stays intact. Stable tab IDs and URL lookup enable retry.
            message(fragment,"Importul nu s-a încheiat. Încearcă din nou; datele vechi rămân intacte.")
        } finally {
            preference.isEnabled = true
            lock.unlock()
        }
    }

    private fun message(fragment: PreferenceFragmentCompat, text: String) {
        fragment.context?.let { Toast.makeText(it, text, Toast.LENGTH_LONG).show() }
    }
}
