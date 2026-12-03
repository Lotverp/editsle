package com.slereader.desktop

import com.slereader.core.storage.I18nCatalog
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopI18nSourceTest {

    @Test
    fun discovers_all_packaged_i18n_languages_from_resources() {
        val source = DesktopI18nSource(localDir = null)
        val catalog = I18nCatalog(source, initialLanguage = "en")
        assertEquals(listOf("en", "es", "fr", "ge", "it", "pt", "tr"), catalog.availableLanguages)
        assertEquals("Authenticate PIN", catalog.tr("btn.auth_psc"))

        catalog.setLanguage("it")
        assertEquals("Autentica PIN", catalog.tr("btn.auth_psc"))

        catalog.setLanguage("fr")
        assertEquals("Authentifier le PIN", catalog.tr("btn.auth_psc"))
    }
}
