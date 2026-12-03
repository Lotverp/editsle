package com.slereader.android

import android.content.res.AssetManager
import com.slereader.core.storage.I18nResourceSource

class AndroidI18nSource(
    private val assets: AssetManager,
) : I18nResourceSource {

    override fun discoverLanguages(): List<String> {
        val rootFiles = runCatching { assets.list("")?.toList().orEmpty() }.getOrDefault(emptyList())
        return rootFiles
            .filter { it.endsWith(".json", ignoreCase = true) }
            .map { it.removeSuffix(".json") }
            .distinct()
            .sorted()
    }

    override fun readLanguageJson(langCode: String): String? = runCatching {
        assets.open("$langCode.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrNull()
}
