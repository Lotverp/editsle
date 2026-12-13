package com.slereader.desktop

import com.slereader.core.storage.I18nCatalog
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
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

    @Test
    fun discovers_languages_from_proguard_jar_without_directory_entries() {
        val tempDir = Files.createTempDirectory("i18n-jar-test").toFile()
        try {
            val jarFile = File(tempDir, "stripped.jar")
            JarOutputStream(jarFile.outputStream()).use { jos ->
                // Intentionally write file entries WITHOUT an "i18n/" directory entry, matching ProGuard output.
                jos.putNextEntry(JarEntry("i18n/en.json"))
                jos.write("""{"btn.auth_psc":"Verify PSC","menu.language":"Language"}""".toByteArray(Charsets.UTF_8))
                jos.closeEntry()

                jos.putNextEntry(JarEntry("i18n/it.json"))
                jos.write("""{"btn.auth_psc":"Verifica PSC","menu.language":"Lingua"}""".toByteArray(Charsets.UTF_8))
                jos.closeEntry()
            }

            URLClassLoader(arrayOf(jarFile.toURI().toURL()), null).use { isolatedLoader ->
                val source = DesktopI18nSource(localDir = null, classLoader = isolatedLoader)
                val catalog = I18nCatalog(source, initialLanguage = "en")
                assertEquals(listOf("en", "it"), catalog.availableLanguages)
                assertEquals("Verify PSC", catalog.tr("btn.auth_psc"))

                catalog.setLanguage("it")
                assertEquals("Verifica PSC", catalog.tr("btn.auth_psc"))
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
