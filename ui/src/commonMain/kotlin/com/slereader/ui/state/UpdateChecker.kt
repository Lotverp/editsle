package com.slereader.ui.state

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

object AppVersion {
    const val CURRENT = "1.1.3"
    const val GITHUB_OWNER = "Lotverp"
    const val GITHUB_REPO = "editsle"
}

enum class UpdateTargetPlatform {
    LINUX,
    WINDOWS,
    MACOS,
    ANDROID,
}

@Serializable
data class GithubReleaseAsset(
    val name: String,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String,
    val size: Long = 0L,
)

@Serializable
data class GithubReleaseResponse(
    @SerialName("tag_name")
    val tagName: String,
    val name: String = "",
    @SerialName("html_url")
    val htmlUrl: String,
    val body: String = "",
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<GithubReleaseAsset> = emptyList(),
)

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val assetName: String?,
    val assetDownloadUrl: String?,
    val assetSizeBytes: Long,
) {
    val preferredDownloadUrl: String get() = assetDownloadUrl ?: releasePageUrl
}

object VersionComparator {
    fun normalize(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    fun parseNumericParts(version: String): List<Int> {
        val clean = normalize(version).substringBefore('-').substringBefore('+')
        if (clean.isEmpty()) return emptyList()
        return clean.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remoteParts = parseNumericParts(remoteVersion)
        val currentParts = parseNumericParts(currentVersion)
        if (remoteParts.isEmpty() || currentParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }
}

object UpdateAssetSelector {
    fun selectAsset(
        assets: List<GithubReleaseAsset>,
        platform: UpdateTargetPlatform,
    ): GithubReleaseAsset? {
        if (platform == UpdateTargetPlatform.ANDROID) {
            val apks = assets.filter { it.name.lowercase().endsWith(".apk") }
            return apks.firstOrNull { "standard" in it.name.lowercase() }
                ?: apks.firstOrNull { "fdroid" !in it.name.lowercase() }
                ?: apks.firstOrNull()
        }
        val extensions = when (platform) {
            UpdateTargetPlatform.LINUX -> listOf(".deb", ".appimage", ".tar.gz")
            UpdateTargetPlatform.WINDOWS -> listOf(".exe", ".msi", ".zip")
            UpdateTargetPlatform.MACOS -> listOf(".dmg", ".pkg", ".zip")
            UpdateTargetPlatform.ANDROID -> listOf(".apk")
        }
        for (ext in extensions) {
            val match = assets.firstOrNull { it.name.lowercase().endsWith(ext) }
            if (match != null) return match
        }
        return null
    }

    fun parseReleaseIfNewer(
        release: GithubReleaseResponse,
        currentVersion: String,
        platform: UpdateTargetPlatform,
    ): AppUpdateInfo? {
        if (release.draft || release.prerelease) return null
        val normalizedRemote = VersionComparator.normalize(release.tagName)
        if (!VersionComparator.isNewer(normalizedRemote, currentVersion)) return null
        val asset = selectAsset(release.assets, platform)
        return AppUpdateInfo(
            currentVersion = VersionComparator.normalize(currentVersion),
            latestVersion = normalizedRemote,
            releaseTitle = release.name.ifBlank { "v$normalizedRemote" },
            releaseNotes = release.body.trim(),
            releasePageUrl = release.htmlUrl,
            assetName = asset?.name,
            assetDownloadUrl = asset?.browserDownloadUrl,
            assetSizeBytes = asset?.size ?: 0L,
        )
    }
}
