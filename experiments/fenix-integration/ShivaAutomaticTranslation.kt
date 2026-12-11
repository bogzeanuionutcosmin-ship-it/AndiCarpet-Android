package org.shiva.video

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.browser.state.action.TranslationsAction
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.concept.engine.translate.LanguageSetting
import org.mozilla.fenix.HomeActivity
import org.mozilla.fenix.ext.components

/** Uses the native on-device translator for the selected page and keeps SHIVA's original switch. */
object ShivaAutomaticTranslation {
    private const val KEY = "auto_translate_english"
    private const val BANNER = "show_translation_banner"
    private fun preferences(context: Context) = context.getSharedPreferences("browser_settings", Context.MODE_PRIVATE)
    fun enabled(context: Context): Boolean = preferences(context).getBoolean(KEY, true)
    fun setEnabled(context: Context, enabled: Boolean) = preferences(context).edit().putBoolean(KEY, enabled).apply()

    // Default to the compact SHIVA UI. The user may restore the native banner independently.
    fun showBanner(context: Context): Boolean = preferences(context).getBoolean(BANNER, false)
    fun setShowBanner(context: Context, enabled: Boolean) = preferences(context).edit().putBoolean(BANNER, enabled).apply()

    fun attach(activity: HomeActivity) {
        val store = activity.components.core.store
        val attempted = LinkedHashMap<String, String>(16, 0.75f, true)
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                store.stateFlow.map { state ->
                    val tab = state.selectedTab
                    if (tab == null || tab.content.loading || !state.translationEngine.isTranslationsEnabled ||
                        state.translationEngine.isEngineSupported != true
                    ) return@map null
                    val detected = tab.translationsState.translationEngineState?.detectedLanguages ?: return@map null
                    val language = detected.documentLangTag ?: return@map null
                    val origin = MediaSelection.origin(tab.content.url)
                    if (detected.supportedDocumentLang != true ||
                        language.substringBefore('-').equals("en", ignoreCase = true) ||
                        tab.translationsState.isTranslated || tab.translationsState.isTranslateProcessing ||
                        tab.translationsState.pageSettings?.neverTranslateSite == true ||
                        tab.translationsState.pageSettings?.neverTranslateLanguage == true ||
                        state.translationEngine.neverTranslateSites?.any { MediaSelection.origin(it) == origin } == true ||
                        state.translationEngine.languageSettings?.get(language) == LanguageSetting.NEVER ||
                        !BrowserSession.safeUrl(tab.content.url) || BrowserAuthentication.sensitive(tab.content.url)
                    ) return@map null
                    Triple(tab.id, tab.content.url, language)
                }.distinctUntilChanged().collect { request ->
                    if (request != null && enabled(activity) && ShivaAppProtection.authorized(activity)) {
                        val (id, url, language) = request
                        // Keep the manual Original command effective for this page.
                        if (attempted[id] != url) {
                            attempted[id] = url
                            if (attempted.size > 128) attempted.remove(attempted.keys.first())
                            store.dispatch(TranslationsAction.TranslateAction(id, language, "en", null))
                        }
                    }
                }
            }
        }
    }
}
