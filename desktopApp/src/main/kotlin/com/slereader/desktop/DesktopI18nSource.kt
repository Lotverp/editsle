package com.slereader.desktop

import com.slereader.core.storage.I18nResourceSource
import java.io.File
import java.net.JarURLConnection
import java.util.jar.JarFile

/**
 * Discovers `i18n/<lang>.json` dynamically from the local `i18n/` directory or
 * packaged JVM classpath resources (`file:` or `jar:`), supporting hot-added JSON files.
 */
class DesktopI18nSource(
    private val localDir: File? = listOf(File("i18n"), File("../i18n")).firstOrNull { it.isDirectory },
    private val classLoader: ClassLoader = DesktopI18nSource::class.java.classLoader,
) : I18nResourceSource {

    override fun discoverLanguages(): List<String> {
        val codes = linkedSetOf<String>()

        // 1. Local directory override/dev mode
        localDir?.listFiles { f -> f.isFile && f.extension == "json" }?.forEach { file ->
            codes += file.nameWithoutExtension
        }

        // 2. Classpath `i18n/` directory or JAR entries
        val resources = runCatching { classLoader.getResources("i18n").toList() }.getOrDefault(emptyList())
        for (url in resources) {
            when (url.protocol) {
                "file" -> {
                    val dir = File(url.toURI())
                    dir.listFiles { f -> f.isFile && f.extension == "json" }?.forEach { file ->
                        codes += file.nameWithoutExtension
                    }
                }
                "jar" -> {
                    val conn = url.openConnection() as? JarURLConnection ?: continue
                    val jarFile: JarFile = conn.jarFile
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
            }
        }

        return codes.sorted()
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
}
