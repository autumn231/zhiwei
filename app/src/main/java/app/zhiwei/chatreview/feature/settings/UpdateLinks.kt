package app.zhiwei.chatreview.feature.settings

/**
 * Repository and accelerated update endpoints.
 * Network calls are strictly manual (user taps "检查更新"); chat data never leaves the device.
 */
object UpdateLinks {
    const val REPO_OWNER = "autumn231"
    const val REPO_NAME = "zhiwei"
    const val REPO_DISPLAY = "github.com/$REPO_OWNER/$REPO_NAME"
    const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val RELEASES_URL = "$REPO_URL/releases"
    const val RELEASE_DOWNLOAD_PREFIX = "$REPO_URL/releases/download/"
    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    const val MIRROR_HOST = "github.tbit.xin"
    const val MIRROR_HOME_URL = "https://github.tbit.xin/"
    const val MIRROR_PROXY_PREFIX = "https://github.tbit.xin/x/"

    val LATEST_RELEASE_MIRROR_API_URL: String = buildAcceleratedUrl(LATEST_RELEASE_API_URL)

    val ALLOWED_DOWNLOAD_HOSTS: Set<String> = setOf(
        MIRROR_HOST,
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    fun buildAcceleratedUrl(githubUrl: String): String {
        val trimmed = githubUrl.trim()
        require(!trimmed.any { it.isWhitespace() || it.isISOControl() }) {
            "URL must not contain whitespace or control characters"
        }
        require(
            trimmed.startsWith("https://github.com/") ||
                trimmed.startsWith("https://api.github.com/"),
        ) { "Only GitHub HTTPS URLs are supported" }
        return "$MIRROR_PROXY_PREFIX$trimmed"
    }

    fun isTrustedReleaseAssetUrl(url: String): Boolean {
        val trimmed = url.trim()
        return !trimmed.any { it.isWhitespace() || it.isISOControl() } &&
            trimmed.startsWith(RELEASE_DOWNLOAD_PREFIX)
    }
}
