package com.slereader.ui.state

import kotlinx.serialization.json.Json
import java.io.File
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

    fun downloadFile(
        downloadUrl: String,
        targetFile: File,
        userAgent: String,
        onProgress: (Float) -> Unit,
    ): File {
        var currentUrl = downloadUrl
        var redirects = 0
        while (redirects < 5) {
            val conn = (URI(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 20000
                setRequestProperty("User-Agent", userAgent)
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) error("Redirect without Location header")
                currentUrl = loc
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                error("HTTP $code while downloading update")
            }

            try {
                val totalBytes = conn.contentLengthLong
                targetFile.parentFile?.mkdirs()
                val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
                conn.inputStream.use { input ->
                    tempFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                onProgress(1f)
                return targetFile
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects while downloading update")
    }
}
