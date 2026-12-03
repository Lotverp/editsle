package com.slereader.core.storage

import kotlinx.serialization.json.Json

/**
 * Abstraction over platform resource discovery for `i18n/<lang>.json` files.
 */
interface I18nResourceSource {
    /** Returns sorted available language codes (e.g. `["en", "es", "fr", "ge", "pt", "tr"]`). */
    fun discoverLanguages(): List<String>

    /** Reads raw UTF-8 JSON content for [langCode], or `null` if unavailable. */
    fun readLanguageJson(langCode: String): String?
}

/**
 * Multiplatform i18n catalog preserving all keys from the original `i18n/<lang>.json` files.
 *
 * Resolution order: `currentLanguage -> "en" -> "es" -> key`.
 */
class I18nCatalog(
    private val source: I18nResourceSource,
    initialLanguage: String = "es",
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = mutableMapOf<String, Map<String, String>>()

    val availableLanguages: List<String> = source.discoverLanguages().sorted()

    var currentLanguage: String = resolveInitialLanguage(initialLanguage)
        private set

    init {
        loadLanguage(currentLanguage)
        if ("es" in availableLanguages) loadLanguage("es")
        if ("en" in availableLanguages) loadLanguage("en")
    }

    private fun resolveInitialLanguage(requested: String): String = when {
        requested in availableLanguages -> requested
        "en" in availableLanguages -> "en"
        "es" in availableLanguages -> "es"
        availableLanguages.isNotEmpty() -> availableLanguages.first()
        else -> requested
    }

    fun setLanguage(langCode: String) {
        require(langCode in availableLanguages) {
            "Language '$langCode' not found in available languages: $availableLanguages"
        }
        loadLanguage(langCode)
        currentLanguage = langCode
    }

    fun tr(key: String): String {
        val current = cache[currentLanguage]
        if (current != null && key in current) return current.getValue(key)

        val en = cache["en"]
        if (en != null && key in en) return en.getValue(key)

        val es = cache["es"]
        if (es != null && key in es) return es.getValue(key)

        return key
    }

    fun keysFor(langCode: String): Set<String> = loadLanguage(langCode).keys

    private fun loadLanguage(langCode: String): Map<String, String> {
        cache[langCode]?.let { return it }
        val raw = source.readLanguageJson(langCode) ?: return emptyMap()
        val parsed: Map<String, String> = json.decodeFromString(raw)
        cache[langCode] = parsed
        return parsed
    }

    companion object {
        fun displayName(code: String): String = when (code.lowercase()) {
            "en" -> "English"
            "es" -> "Español"
            "fr" -> "Français"
            "ge", "de" -> "Deutsch"
            "it" -> "Italiano"
            "pt" -> "Português"
            "tr" -> "Türkçe"
            else -> code.uppercase()
        }
    }
}
