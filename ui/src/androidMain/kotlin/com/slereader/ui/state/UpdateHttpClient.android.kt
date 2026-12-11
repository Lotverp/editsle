package com.slereader.ui.state

import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URI

object UpdateHttpClient {
    private val json = Json { ignoreUnknownKeys = true }

    fun fetchLatestRelease(
        owner: String,
        repo: String,
        currentVersion: String,
        platform: UpdateTargetPlatform,
    ): AppUpdateInfo? {
        val url = URI("https://api.github.com/repos/$owner/$repo/releases/latest").toURL()
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Editsle/$currentVersion")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val release = json.decodeFromString<GithubReleaseResponse>(body)
            UpdateAssetSelector.parseReleaseIfNewer(release, currentVersion, platform)
        } finally {
            conn.disconnect()
        }
    }
}
