package com.slereader.desktop

import com.slereader.core.storage.I18nResourceSource
import java.io.File
import java.net.JarURLConnection
import java.net.URL
import java.util.jar.JarFile

/**
 * Discovers `i18n/<lang>.json` dynamically from the local `i18n/` directory or
 * packaged JVM classpath resources (`file:` or `jar:`, including ProGuard-stripped
 * JARs that omit directory entries).
 */
class DesktopI18nSource(
    private val localDir: File? = listOf(File("i18n"), File("../i18n")).firstOrNull { it.isDirectory },
    private val classLoader: ClassLoader = DesktopI18nSource::class.java.classLoader,
) : I18nResourceSource {

    override fun discoverLanguages(): List<String> {
        val codes = linkedSetOf<String>()

        // 1. Local directory override/dev mode
        scanJsonDirectory(localDir, codes)

        // 2. Classpath `i18n/` directory or anchor resource (handles ProGuard JARs lacking directory entries)
        val probeTargets = listOf("i18n", "i18n/en.json")
        for (target in probeTargets) {
            val resources = runCatching { classLoader.getResources(target).toList() }.getOrDefault(emptyList())
            for (url in resources) {
                collectFromResourceUrl(url, codes)
            }
        }

        // 3. Direct codeSource JAR scan fallback
        runCatching {
            val location = DesktopI18nSource::class.java.protectionDomain?.codeSource?.location ?: return@runCatching
            val file = File(location.toURI())
            if (file.isFile && file.extension.equals("jar", ignoreCase = true)) {
                JarFile(file).use { jar -> scanJarEntries(jar, codes) }
            }
        }

        // 4. Belt-and-suspenders probe for built-in catalogs via getResource
        for (code in BUILTIN_CODES) {
            if (code !in codes && classLoader.getResource("i18n/$code.json") != null) {
                codes += code
            }
        }

        return codes.sorted()
    }

    private fun collectFromResourceUrl(url: URL, codes: MutableSet<String>) {
        when (url.protocol) {
            "file" -> runCatching {
                val target = File(url.toURI())
                val dir = if (target.isDirectory) target else target.parentFile
                scanJsonDirectory(dir, codes)
            }
            "jar" -> runCatching {
                val conn = url.openConnection() as? JarURLConnection ?: return@runCatching
                scanJarEntries(conn.jarFile, codes)
            }
        }
    }

    private fun scanJsonDirectory(dir: File?, codes: MutableSet<String>) {
        dir?.listFiles { f -> f.isFile && f.extension == "json" }?.forEach { file ->
            codes += file.nameWithoutExtension
        }
    }

    private fun scanJarEntries(jarFile: JarFile, codes: MutableSet<String>) {
        val entries = jarFile.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!entry.isDirectory && entry.name.startsWith("i18n/") && entry.name.endsWith(".json")) {
                val name = entry.name.removePrefix("i18n/").removeSuffix(".json")
                if ('/' !in name && name.isNotEmpty()) {
                    codes += name
                }
            }
        }
    }

    override fun readLanguageJson(langCode: String): String? {
        val localFile = localDir?.let { File(it, "$langCode.json") }
        if (localFile != null && localFile.isFile) {
            return localFile.readText(Charsets.UTF_8)
        }
        return classLoader.getResourceAsStream("i18n/$langCode.json")?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        }
    }

    private companion object {
        val BUILTIN_CODES = listOf("en", "es", "fr", "ge", "it", "pt", "tr")
    }
}
