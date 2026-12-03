package com.slereader.core

import com.slereader.core.storage.I18nCatalog
import com.slereader.core.storage.I18nResourceSource
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class I18nCatalogJvmTest {

    private class FileSystemI18nSource(private val dir: File) : I18nResourceSource {
        override fun discoverLanguages(): List<String> =
            dir.listFiles { f -> f.isFile && f.extension == "json" }
                ?.map { it.nameWithoutExtension }
                ?.sorted()
                ?: emptyList()

        override fun readLanguageJson(langCode: String): String? {
            val file = File(dir, "$langCode.json")
            return if (file.exists()) file.readText(Charsets.UTF_8) else null
        }
    }

    @Test
    fun discovers_and_loads_all_original_i18n_json_files_with_fallback() {
        val i18nDir = listOf(File("../i18n"), File("i18n")).first { it.isDirectory }
        val catalog = I18nCatalog(FileSystemI18nSource(i18nDir), initialLanguage = "en")

        assertEquals(listOf("en", "es", "fr", "ge", "it", "pt", "tr"), catalog.availableLanguages)
        assertEquals("Authenticate PIN", catalog.tr("btn.auth_psc"))

        catalog.setLanguage("ge")
        assertEquals("PIN authentifizieren", catalog.tr("btn.auth_psc"))

        // Verify 100% key parity across all discovered language files
        val enKeys = catalog.keysFor("en")
        assertTrue(enKeys.isNotEmpty())
        for (lang in catalog.availableLanguages) {
            assertEquals(enKeys, catalog.keysFor(lang), "Key mismatch for language '$lang'")
        }
        assertEquals("nonexistent.key", catalog.tr("nonexistent.key"))
    }
}
