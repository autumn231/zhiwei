package app.zhiwei.chatreview.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.zhiwei.chatreview.BuildConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

data class ReleaseUpdateInfo(
    val tagName: String,
    val versionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val publishedAt: String?,
    val apkAssetName: String,
    val apkSizeBytes: Long,
    val rawDownloadUrl: String,
    val acceleratedDownloadUrl: String,
    val expectedSha256: String? = null,
)

sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState
    data object Checking : AppUpdateUiState
    data class UpToDate(val currentVersion: String, val latestTag: String) : AppUpdateUiState
    data class UpdateAvailable(val release: ReleaseUpdateInfo) : AppUpdateUiState
    data class Downloading(
        val release: ReleaseUpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : AppUpdateUiState {
        val progressFraction: Float?
            get() = if (totalBytes > 0L) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
    }

    data class ReadyToInstall(val release: ReleaseUpdateInfo, val apkFile: File) : AppUpdateUiState
    data class NeedInstallPermission(val release: ReleaseUpdateInfo, val apkFile: File) : AppUpdateUiState
    data class Error(
        val message: String,
        val retryRelease: ReleaseUpdateInfo? = null,
    ) : AppUpdateUiState
}

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: ReleaseUpdateInfo) : UpdateCheckResult
    data class UpToDate(val latestTag: String) : UpdateCheckResult
    data class Failure(val userMessage: String) : UpdateCheckResult
}

sealed interface ApkDownloadResult {
    data class Success(val apkFile: File) : ApkDownloadResult
    data class Failure(val userMessage: String) : ApkDownloadResult
}

data class ApkCleanupResult(
    val deletedFiles: Int,
    val freedBytes: Long,
)

internal data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val hasPrerelease: Boolean = false,
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        return when {
            hasPrerelease == other.hasPrerelease -> 0
            hasPrerelease -> -1
            else -> 1
        }
    }
}

object UpdateVersionParser {
    private val SEMVER_REGEX = Regex("""^[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+.*)?$""")

    internal fun parse(raw: String): SemanticVersion? {
        val match = SEMVER_REGEX.matchEntire(raw.trim()) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
        val prerelease = match.groupValues[4].isNotEmpty()
        return SemanticVersion(major, minor, patch, prerelease)
    }

    fun normalizeVersionName(raw: String): String = raw.trim().removePrefix("v").removePrefix("V")

    fun isNewerVersion(remoteTagOrVersion: String, currentVersion: String): Boolean {
        val remote = parse(remoteTagOrVersion) ?: return false
        val current = parse(currentVersion) ?: return false
        return remote > current
    }
}

class AppUpdateManager(
    private val updateCacheDir: File,
    private val currentVersionName: String = BuildConfig.VERSION_NAME,
    private val primaryReleaseApiUrl: String = UpdateLinks.LATEST_RELEASE_MIRROR_API_URL,
    private val fallbackReleaseApiUrl: String? = UpdateLinks.LATEST_RELEASE_API_URL,
    private val downloadUrlTransform: (String) -> String = UpdateLinks::buildAcceleratedUrl,
    private val requireHttpsAndTrustedHosts: Boolean = true,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
        private const val MAX_API_BYTES = 512 * 1024
        private const val MAX_REDIRECTS = 5
        private const val MIN_VALID_APK_BYTES = 1024L
        private const val PROGRESS_EMIT_INTERVAL_MS = 100L
        private const val PROGRESS_EMIT_STEP_BYTES = 65_536L
        private val APK_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val SAFE_FILENAME_REGEX = Regex("[^0-9A-Za-z._-]")
        private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

        fun createDefault(context: Context): AppUpdateManager =
            AppUpdateManager(updateCacheDir = File(context.cacheDir, "updates"))

        fun buildInstallIntent(
            context: Context,
            apkFile: File,
            addNewTaskFlag: Boolean = true,
        ): Intent {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (addNewTaskFlag) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }

        fun readInstalledPackageLastUpdateTime(context: Context): Long = runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.lastUpdateTime
        }.getOrDefault(0L)

        fun buildUnknownSourcesSettingsIntent(context: Context): Intent =
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            )

        fun canRequestPackageInstalls(context: Context): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.packageManager.canRequestPackageInstalls()
            } else {
                true
            }

        fun parseLatestReleaseJson(
            jsonText: String,
            downloadUrlTransform: (String) -> String = UpdateLinks::buildAcceleratedUrl,
            enforceTrustedAssetUrl: Boolean = true,
        ): ReleaseUpdateInfo {
            val obj = JSONObject(jsonText)
            val tagName = obj.optString("tag_name").trim()
            require(tagName.isNotEmpty()) { "Release metadata missing tag_name" }
            val versionName = UpdateVersionParser.normalizeVersionName(tagName)
            val title = obj.optString("name").trim().ifEmpty { "知微 v$versionName" }
            val notes = obj.optString("body").trim()
            val publishedAt = obj.optString("published_at").trim().ifEmpty { null }

            val assets = obj.optJSONArray("assets")
                ?: throw IllegalArgumentException("Release metadata missing assets")

            data class Candidate(
                val name: String,
                val size: Long,
                val url: String,
                val sha256: String?,
                val priority: Int,
            )

            val candidates = mutableListOf<Candidate>()
            for (i in 0 until assets.length()) {
                val item = assets.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                val rawUrl = item.optString("browser_download_url").trim()
                if (!name.lowercase(Locale.ROOT).endsWith(".apk") || rawUrl.isEmpty()) continue
                if (enforceTrustedAssetUrl && !UpdateLinks.isTrustedReleaseAssetUrl(rawUrl)) continue
                val size = item.optLong("size", -1L)
                val digestRaw = item.optString("digest").trim()
                val sha256 = digestRaw
                    .takeIf { it.startsWith("sha256:", ignoreCase = true) }
                    ?.substringAfter(":")
                    ?.trim()
                    ?.lowercase(Locale.ROOT)
                    ?.takeIf { SHA256_HEX_REGEX.matches(it) }

                val lower = name.lowercase(Locale.ROOT)
                val priority = when {
                    lower.contains("arm64") -> 0
                    lower.startsWith("zhiwei-v") -> 1
                    else -> 2
                }
                candidates.add(Candidate(name, size, rawUrl, sha256, priority))
            }

            val best = candidates.minByOrNull { it.priority }
                ?: throw IllegalStateException("该版本暂未附带可安装的 APK 安装包")

            return ReleaseUpdateInfo(
                tagName = tagName,
                versionName = versionName,
                releaseTitle = title,
                releaseNotes = notes,
                publishedAt = publishedAt,
                apkAssetName = best.name,
                apkSizeBytes = best.size,
                rawDownloadUrl = best.url,
                acceleratedDownloadUrl = downloadUrlTransform(best.url),
                expectedSha256 = best.sha256,
            )
        }
    }

    fun cleanupStaleApks() {
        cleanupCachedApks()
    }

    fun cleanupCachedApks(): ApkCleanupResult {
        var deletedFiles = 0
        var freedBytes = 0L
        runCatching {
            if (!updateCacheDir.exists()) return ApkCleanupResult(0, 0L)
            updateCacheDir.listFiles()?.forEach { file ->
                if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                    val size = file.length().coerceAtLeast(0L)
                    if (file.delete()) {
                        deletedFiles += 1
                        freedBytes += size
                    }
                }
            }
        }
        return ApkCleanupResult(deletedFiles = deletedFiles, freedBytes = freedBytes)
    }

    fun cleanupAfterInstall(
        apkFile: File? = null,
        targetVersionName: String? = null,
        installedVersionName: String = currentVersionName,
        installSucceeded: Boolean = false,
    ): ApkCleanupResult {
        val alreadyInstalledTargetOrNewer = targetVersionName != null &&
            !UpdateVersionParser.isNewerVersion(targetVersionName, installedVersionName)
        if (!installSucceeded && !alreadyInstalledTargetOrNewer) {
            return ApkCleanupResult(deletedFiles = 0, freedBytes = 0L)
        }
        var deletedFiles = 0
        var freedBytes = 0L
        if (apkFile != null && apkFile.isFile) {
            val size = apkFile.length().coerceAtLeast(0L)
            if (apkFile.delete()) {
                deletedFiles += 1
                freedBytes += size
            }
        }
        val dirCleanup = cleanupCachedApks()
        return ApkCleanupResult(
            deletedFiles = deletedFiles + dirCleanup.deletedFiles,
            freedBytes = freedBytes + dirCleanup.freedBytes,
        )
    }

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(ioDispatcher) {
        val urls = listOfNotNull(primaryReleaseApiUrl, fallbackReleaseApiUrl).distinct()
        var lastStatusCode = -1
        var lastException: Exception? = null

        for (url in urls) {
            coroutineContext.ensureActive()
            try {
                val (code, body) = fetchJson(url)
                if (code == HttpURLConnection.HTTP_OK && body != null) {
                    val release = parseLatestReleaseJson(
                        jsonText = body,
                        downloadUrlTransform = downloadUrlTransform,
                        enforceTrustedAssetUrl = requireHttpsAndTrustedHosts,
                    )
                    return@withContext if (
                        UpdateVersionParser.isNewerVersion(release.tagName, currentVersionName)
                    ) {
                        UpdateCheckResult.UpdateAvailable(release)
                    } else {
                        UpdateCheckResult.UpToDate(release.tagName)
                    }
                }
                lastStatusCode = code
                // If mirror returned 404 or rate-limit or 5xx, try fallback before failing.
            } catch (ex: Exception) {
                lastException = ex
            }
        }

        UpdateCheckResult.Failure(mapCheckError(lastStatusCode, lastException))
    }

    suspend fun downloadApk(
        release: ReleaseUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): ApkDownloadResult = withContext(ioDispatcher) {
        updateCacheDir.mkdirs()
        val safeVersion = release.versionName.replace(SAFE_FILENAME_REGEX, "_").ifEmpty { "latest" }
        val targetFile = File(updateCacheDir, "zhiwei-v$safeVersion.apk")
        val partFile = File(updateCacheDir, "zhiwei-v$safeVersion.apk.part")

        try {
            if (partFile.exists()) partFile.delete()
            val conn = openWithSafeRedirects(
                initialUrl = release.acceleratedDownloadUrl,
                acceptHeader = "application/octet-stream",
                readTimeoutMs = DOWNLOAD_READ_TIMEOUT_MS,
            )
            try {
                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    return@withContext ApkDownloadResult.Failure(mapDownloadHttpError(code))
                }

                val contentLength = conn.contentLengthLong
                val expectedTotal = when {
                    contentLength > 0L -> contentLength
                    release.apkSizeBytes > 0L -> release.apkSizeBytes
                    else -> -1L
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var totalRead = 0L
                val headerMagic = ByteArray(4)
                var headerRead = 0
                var lastEmitTime = 0L
                var lastEmitBytes = 0L

                onProgress(0L, expectedTotal)

                BufferedInputStream(conn.inputStream).use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n <= 0) break
                            if (headerRead < 4) {
                                val toCopy = minOf(4 - headerRead, n)
                                System.arraycopy(buffer, 0, headerMagic, headerRead, toCopy)
                                headerRead += toCopy
                            }
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            totalRead += n

                            val now = System.currentTimeMillis()
                            if (
                                now - lastEmitTime >= PROGRESS_EMIT_INTERVAL_MS ||
                                totalRead - lastEmitBytes >= PROGRESS_EMIT_STEP_BYTES
                            ) {
                                onProgress(totalRead, expectedTotal)
                                lastEmitTime = now
                                lastEmitBytes = totalRead
                            }
                        }
                        output.flush()
                    }
                }

                onProgress(totalRead, if (expectedTotal > 0L) expectedTotal else totalRead)

                if (totalRead < MIN_VALID_APK_BYTES) {
                    partFile.delete()
                    return@withContext ApkDownloadResult.Failure("安装包文件异常（体积过小），请重试下载")
                }
                if (contentLength > 0L && totalRead != contentLength) {
                    partFile.delete()
                    return@withContext ApkDownloadResult.Failure("安装包下载不完整，请检查网络后重试")
                }
                if (headerRead < 4 || !headerMagic.contentEquals(APK_MAGIC)) {
                    partFile.delete()
                    return@withContext ApkDownloadResult.Failure("下载内容不是有效的 APK 安装包，可能触发了加速站限流，请稍后重试")
                }

                val expectedSha = release.expectedSha256
                if (expectedSha != null) {
                    val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                        partFile.delete()
                        return@withContext ApkDownloadResult.Failure("安装包 SHA-256 校验失败，已中止安装")
                    }
                }

                // Clear older APKs before finalizing
                updateCacheDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.endsWith(".apk") && file != targetFile) {
                        file.delete()
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.delete()
                    return@withContext ApkDownloadResult.Failure("写入本地安装包失败，请检查存储空间后重试")
                }

                ApkDownloadResult.Success(targetFile)
            } finally {
                conn.disconnect()
            }
        } catch (ex: kotlinx.coroutines.CancellationException) {
            partFile.delete()
            throw ex
        } catch (ex: Exception) {
            partFile.delete()
            ApkDownloadResult.Failure(mapNetworkException(ex, "下载更新失败"))
        }
    }

    private fun fetchJson(url: String): Pair<Int, String?> {
        val conn = openWithSafeRedirects(
            initialUrl = url,
            acceptHeader = "application/vnd.github+json",
            readTimeoutMs = READ_TIMEOUT_MS,
        )
        return try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                code to null
            } else {
                val bytes = conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_API_BYTES) {
                            throw IOException("Release API response exceeded size limit")
                        }
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                code to bytes.toString(Charsets.UTF_8)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openWithSafeRedirects(
        initialUrl: String,
        acceptHeader: String,
        readTimeoutMs: Int,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECTS) {
            validateRequestUrl(currentUrl)
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "Zhiwei-Android/$currentVersionName")
                setRequestProperty("Accept", acceptHeader)
            }
            val code = conn.responseCode
            if (code in setOf(
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307,
                    308,
                )
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect response missing Location header")
                }
                val resolved = URI(currentUrl).resolve(location).toString()
                currentUrl = resolved
                continue
            }
            return conn
        }
        throw IOException("Too many redirects")
    }

    private fun validateRequestUrl(rawUrl: String) {
        val uri = URI(rawUrl)
        if (!requireHttpsAndTrustedHosts) return
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host?.lowercase(Locale.ROOT)
        require(scheme == "https") { "Only HTTPS update URLs are allowed" }
        require(
            host != null && (
                host in UpdateLinks.ALLOWED_DOWNLOAD_HOSTS ||
                    host == "api.github.com"
                ),
        ) { "Untrusted update host: $host" }
    }

    private fun mapCheckError(statusCode: Int, ex: Exception?): String = when {
        statusCode == HttpURLConnection.HTTP_NOT_FOUND ->
            "暂未检测到公开版本（GitHub Release 尚未发布）"
        statusCode == 429 || statusCode == HttpURLConnection.HTTP_FORBIDDEN ->
            "检查更新请求过于频繁，请稍后再试"
        statusCode in 500..599 ->
            "更新服务暂时不可用（HTTP $statusCode），请稍后重试"
        ex != null ->
            mapNetworkException(ex, "检查更新失败")
        statusCode > 0 ->
            "检查更新失败（HTTP $statusCode），请稍后重试"
        else ->
            "检查更新失败，请检查网络连接后重试"
    }

    private fun mapDownloadHttpError(statusCode: Int): String = when (statusCode) {
        HttpURLConnection.HTTP_NOT_FOUND -> "未找到新版安装包文件，请稍后重试"
        429, HttpURLConnection.HTTP_FORBIDDEN -> "加速站当前访问受限（HTTP $statusCode），请稍后重试"
        in 500..599 -> "加速站暂时繁忙（HTTP $statusCode），请稍后重试"
        else -> "下载更新失败（HTTP $statusCode），请稍后重试"
    }

    private fun mapNetworkException(ex: Exception, prefix: String): String = when (ex) {
        is UnknownHostException -> "$prefix：无法解析更新服务器地址，请检查网络连接"
        is SocketTimeoutException -> "$prefix：连接超时，请检查网络后重试"
        is IllegalStateException -> ex.message ?: "$prefix：版本数据异常"
        is IOException -> "$prefix：网络连接中断，请稍后重试"
        else -> "$prefix：请稍后重试"
    }
}
