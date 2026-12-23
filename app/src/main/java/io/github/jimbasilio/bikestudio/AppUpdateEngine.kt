package io.github.jimbasilio.bikestudio

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class TrackedApp(
    val packageName: String,
    val displayName: String,
    val repo: String,
    val assetRegex: Regex,
    val prereleaseAssetRegex: Regex? = null,
    val isSelf: Boolean = false,
    val minSdk: Int = 24,
    val onlyIfInstalled: Boolean = false,
) {
    fun isSupportedOn(apiLevel: Int): Boolean = apiLevel >= minSdk

    fun minAndroidLabel(): String = when (minSdk) {
        29 -> "Android 10"
        28 -> "Android 9"
        26 -> "Android 8"
        24 -> "Android 7"
        21 -> "Android 5"
        else -> "Android $minSdk"
    }
}

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val publishedDate: String,
    val body: String,
    val prerelease: Boolean,
    val apkName: String?,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    /** SHA-256 GitHub published for the file, when it has one. */
    val apkSha256: String? = null,
)

data class AppUpdateStatus(
    val app: TrackedApp,
    val installedVersion: String,
    val installedVersionCode: Long,
    val latestRelease: ReleaseInfo?,
    val newerReleases: List<ReleaseInfo>,
    val error: String? = null,
    val isInstalled: Boolean = true,
    val isUnsupported: Boolean = false,
) {
    val hasUpdate: Boolean
        get() = !isUnsupported &&
            isInstalled &&
            latestRelease != null &&
            newerReleases.isNotEmpty() &&
            latestRelease.apkDownloadUrl != null

    val canFreshInstall: Boolean
        get() = !isUnsupported &&
            !isInstalled &&
            latestRelease?.apkDownloadUrl != null

    val isActionable: Boolean
        get() = !isUnsupported && (hasUpdate || canFreshInstall)
}

object AppUpdateEngine {
    const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private const val USER_AGENT = "BikeStudio-Updater"

    val defaultTrackedApps: List<TrackedApp> = listOf(
        TrackedApp(
            packageName = AppCatalog.PKG_OPENRIDE,
            displayName = "OpenRide",
            repo = "digitalducktape/openride",
            assetRegex = Regex("^openride-real-.*\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 29,
        ),
        TrackedApp(
            packageName = AppCatalog.PKG_GRUPETTO,
            displayName = "Grupetto",
            repo = "doudar/grupetto",
            assetRegex = Regex("^grupetto-.*\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 21,
        ),
        TrackedApp(
            packageName = AppCatalog.PKG_AFFERFREE,
            displayName = "AfferFree",
            repo = "doudar/AfferFree",
            assetRegex = Regex("^AfferFree-.*(?:-usb(?:-release|-signed)?|-release|-signed|-test-key)\\.apk$", RegexOption.IGNORE_CASE),
            prereleaseAssetRegex = Regex("^AfferFree-.*\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 26,
            onlyIfInstalled = true,
        ),
        TrackedApp(
            packageName = "io.github.jimbasilio.bikestudio",
            displayName = "Bike Studio",
            repo = "jimbasilio/bike-studio",
            assetRegex = Regex("^(bike-studio|bikestudio|app-release).*\\.apk$", RegexOption.IGNORE_CASE),
            isSelf = true,
            minSdk = 24,
        ),
    )

    fun isAllowedDownloadUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        return try {
            val uri = URI(rawUrl)
            val scheme = uri.scheme?.lowercase() ?: return false
            val host = uri.host?.lowercase() ?: return false
            scheme == "https" && (
                host == "github.com" ||
                    host.endsWith(".github.com") ||
                    host == "githubusercontent.com" ||
                    host.endsWith(".githubusercontent.com")
                )
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Parses a semantic-ish version string (e.g. "v0.0.70", "1.4.0-real", "2.0.0")
     * into numeric segments. Returns null if no leading numeric version exists.
     */
    fun parseVersionParts(raw: String?): List<Int>? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val match = Regex("^(\\d+(?:\\.\\d+)*)").find(cleaned) ?: return null
        return match.groupValues[1].split(".").mapNotNull { it.toIntOrNull() }
    }

    /**
     * Returns > 0 if [candidate] is newer than [installed], 0 if equal/uncomparable, < 0 if older.
     */
    fun compareVersions(candidate: String?, installed: String?): Int {
        val a = parseVersionParts(candidate) ?: return 0
        val b = parseVersionParts(installed) ?: return 0
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun parseReleasesJson(
        json: String,
        assetRegex: Regex,
        includePrereleases: Boolean = false,
        prereleaseAssetRegex: Regex? = null,
    ): List<ReleaseInfo> {
        val array = JSONArray(json)
        val out = mutableListOf<ReleaseInfo>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            val isPre = obj.optBoolean("prerelease", false)
            if (isPre && !includePrereleases) continue

            val tag = obj.optString("tag_name", "").trim()
            if (tag.isEmpty()) continue
            val name = obj.optString("name", "").trim().ifEmpty { tag }
            val publishedRaw = obj.optString("published_at", "").trim()
            val publishedDate = if (publishedRaw.length >= 10) publishedRaw.substring(0, 10) else ""
            val body = obj.optString("body", "").trim()

            var matchedName: String? = null
            var matchedUrl: String? = null
            var matchedSize = 0L
            var matchedSha: String? = null
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                val patterns = if (includePrereleases && prereleaseAssetRegex != null) {
                    listOf(assetRegex, prereleaseAssetRegex)
                } else {
                    listOf(assetRegex)
                }
                outer@ for (pattern in patterns) {
                    for (a in 0 until assets.length()) {
                        val asset = assets.optJSONObject(a) ?: continue
                        val fileName = asset.optString("name", "").trim()
                        val url = asset.optString("browser_download_url", "").trim()
                        if (pattern.matches(fileName) && isAllowedDownloadUrl(url)) {
                            matchedName = fileName
                            matchedUrl = url
                            matchedSize = asset.optLong("size", 0L)
                            matchedSha = parseSha256Digest(asset.optString("digest", ""))
                            break@outer
                        }
                    }
                }
            }

            out.add(
                ReleaseInfo(
                    tagName = tag,
                    title = name,
                    publishedDate = publishedDate,
                    body = body,
                    prerelease = isPre,
                    apkName = matchedName,
                    apkDownloadUrl = matchedUrl,
                    apkSizeBytes = matchedSize,
                    apkSha256 = matchedSha,
                ),
            )
        }
        return out
    }

    /** Reads GitHub's "sha256:<hex>" asset digest; null when absent or in another format. */
    fun parseSha256Digest(raw: String?): String? =
        raw?.trim()?.lowercase()?.takeIf { Regex("^sha256:[0-9a-f]{64}$").matches(it) }?.removePrefix("sha256:")

    /**
     * Looks up one app's latest release for a first install (blocking, call off the UI thread). It isn't
     * cached or added to Updates: the app is expected to look after its own updates from then on.
     */
    fun fetchForFirstInstall(app: TrackedApp): AppUpdateStatus {
        val fetch = requestReleases("https://api.github.com/repos/${app.repo}/releases/latest")
        val releases = try {
            fetch.json?.let { parseReleasesJson("[$it]", app.assetRegex) }.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        val status = evaluateApp(app, "", 0L, releases, isInstalled = false)
        return when {
            fetch.error != null -> status.copy(error = fetch.error)
            !status.canFreshInstall -> status.copy(error = "Couldn't find the ${app.displayName} download. Please try again later.")
            else -> status
        }
    }

    fun evaluateApp(
        app: TrackedApp,
        installedVersion: String,
        installedVersionCode: Long,
        releases: List<ReleaseInfo>,
        isInstalled: Boolean = true,
    ): AppUpdateStatus {
        val installable = releases.filter { it.apkDownloadUrl != null && parseVersionParts(it.tagName) != null }
        val sorted = installable.sortedWith { a, b -> compareVersions(b.tagName, a.tagName) }
        val latest = sorted.firstOrNull()
        val newer = if (isInstalled) {
            sorted.filter { compareVersions(it.tagName, installedVersion) > 0 }
        } else {
            emptyList()
        }
        return AppUpdateStatus(
            app = app,
            installedVersion = installedVersion,
            installedVersionCode = installedVersionCode,
            latestRelease = latest,
            newerReleases = newer,
            isInstalled = isInstalled,
        )
    }

    /** Always puts self-update (Bike Studio) last so batch upgrades finish cleanly. */
    fun orderForBatchUpgrade(statuses: List<AppUpdateStatus>): List<AppUpdateStatus> =
        statuses.filter { it.hasUpdate }.sortedBy { if (it.app.isSelf) 1 else 0 }

    /**
     * Converts GitHub release markdown into clean, scannable plain text for a 22" bike display.
     */
    fun formatChangelog(rawBody: String): String {
        if (rawBody.isBlank()) return "No release notes provided."
        val linkRegex = Regex("\\[([^\\]]+)]\\([^)]+\\)")
        val headingRegex = Regex("^#{1,6}\\s+")
        val bulletRegex = Regex("^\\s*[-*+]\\s+")
        val fullChangelogRegex = Regex("^(?:full\\s+changelog\\s*:|https?://github\\.com/[^\\s]+/compare/[^\\s]+).*$", RegexOption.IGNORE_CASE)
        val trailingPrUrlRegex = Regex("\\s+in\\s+https?://github\\.com/[^\\s]+$", RegexOption.IGNORE_CASE)

        val lines = rawBody.replace("\r\n", "\n").split("\n")
        val cleaned = mutableListOf<String>()
        var lastWasBlank = true

        for (rawLine in lines) {
            var line = rawLine.trimEnd()
            if (line.isBlank()) {
                if (!lastWasBlank) {
                    cleaned.add("")
                    lastWasBlank = true
                }
                continue
            }
            line = linkRegex.replace(line, "$1")
            line = line.replace("**", "").replace("__", "").replace("`", "")
            line = trailingPrUrlRegex.replace(line, "")
            val stripped = line.trim()
            if (fullChangelogRegex.matches(stripped)) continue
            line = when {
                headingRegex.containsMatchIn(line) -> headingRegex.replace(line, "").trim()
                bulletRegex.containsMatchIn(line) -> "• " + bulletRegex.replace(line, "").trim()
                else -> stripped
            }
            if (line.isNotEmpty()) {
                cleaned.add(line)
                lastWasBlank = false
            }
        }
        while (cleaned.isNotEmpty() && cleaned.last().isEmpty()) {
            cleaned.removeAt(cleaned.lastIndex)
        }
        return if (cleaned.isEmpty()) "No release notes provided." else cleaned.joinToString("\n")
    }

    fun formatCombinedChangelog(releases: List<ReleaseInfo>): String {
        if (releases.isEmpty()) return "No release notes available."
        return releases.joinToString("\n\n") { rel ->
            val header = buildString {
                append(rel.tagName)
                if (rel.publishedDate.isNotEmpty()) append("  ·  ").append(rel.publishedDate)
                if (rel.prerelease) append("  (Pre-release)")
            }
            "$header\n${formatChangelog(rel.body)}"
        }
    }

    fun formatVersionLabel(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "unknown"
        return if (trimmed.startsWith("v", ignoreCase = true)) trimmed else "v$trimmed"
    }

    /**
     * Checks installed tracked apps against GitHub Releases (blocking — call off UI thread).
     */
    fun checkInstalledApps(
        context: Context,
        prefs: StudioPreferences,
        tracked: List<TrackedApp> = defaultTrackedApps,
        apiLevel: Int = Build.VERSION.SDK_INT,
    ): List<AppUpdateStatus> {
        val pm = context.packageManager
        val results = mutableListOf<AppUpdateStatus>()

        for (app in tracked) {
            val pkgInfo = try {
                pm.getPackageInfo(app.packageName, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } catch (_: Exception) {
                null
            }
            if (pkgInfo == null && app.isSelf) continue

            val isInstalled = pkgInfo != null
            val needsAfferFreeBridge = app.packageName == AppCatalog.PKG_AFFERFREE &&
                needsSharedAfferFree(pm)
            if (!isInstalled && app.onlyIfInstalled && !needsAfferFreeBridge) continue
            if (!app.isSupportedOn(apiLevel) && !isInstalled) {
                results.add(
                    AppUpdateStatus(
                        app = app,
                        installedVersion = "",
                        installedVersionCode = 0L,
                        latestRelease = null,
                        newerReleases = emptyList(),
                        isInstalled = false,
                        isUnsupported = true,
                    ),
                )
                continue
            }
            val installedVersion = pkgInfo?.versionName?.trim().orEmpty().ifEmpty { if (isInstalled) "0.0.0" else "" }
            val installedCode = versionCodeOf(pkgInfo)

            val fetch = fetchReleasesJson(app.repo, prefs)
            if (fetch.error != null) {
                // Fall back to cached data if available so offline checks stay helpful.
                val cached = prefs.cachedReleasesJson(app.repo)
                if (cached != null) {
                    val releases = try {
                        parseReleasesJson(cached, app.assetRegex, false, app.prereleaseAssetRegex)
                    } catch (_: Exception) {
                        emptyList()
                    }
                    results.add(evaluateApp(app, installedVersion, installedCode, releases, isInstalled).copy(error = fetch.error))
                } else {
                    results.add(
                        AppUpdateStatus(
                            app = app,
                            installedVersion = installedVersion,
                            installedVersionCode = installedCode,
                            latestRelease = null,
                            newerReleases = emptyList(),
                            error = fetch.error,
                            isInstalled = isInstalled,
                        ),
                    )
                }
            } else {
                val releases = try {
                    parseReleasesJson(fetch.json ?: "[]", app.assetRegex, false, app.prereleaseAssetRegex)
                } catch (ex: Exception) {
                    results.add(
                        AppUpdateStatus(
                            app = app,
                            installedVersion = installedVersion,
                            installedVersionCode = installedCode,
                            latestRelease = null,
                            newerReleases = emptyList(),
                            error = "Could not read release list",
                            isInstalled = isInstalled,
                        ),
                    )
                    continue
                }
                results.add(evaluateApp(app, installedVersion, installedCode, releases, isInstalled))
            }
        }

        prefs.lastUpdateCheckMs = System.currentTimeMillis()
        return sortStatuses(results)
    }

    /**
     * Builds an instant status snapshot from cached GitHub responses (zero network I/O).
     */
    fun loadCachedStatuses(
        context: Context,
        prefs: StudioPreferences,
        tracked: List<TrackedApp> = defaultTrackedApps,
        apiLevel: Int = Build.VERSION.SDK_INT,
    ): List<AppUpdateStatus> {
        val pm = context.packageManager
        val results = mutableListOf<AppUpdateStatus>()
        for (app in tracked) {
            val pkgInfo = try {
                pm.getPackageInfo(app.packageName, 0)
            } catch (_: Exception) {
                null
            }
            if (pkgInfo == null && app.isSelf) continue

            val isInstalled = pkgInfo != null
            val needsAfferFreeBridge = app.packageName == AppCatalog.PKG_AFFERFREE &&
                needsSharedAfferFree(pm)
            if (!isInstalled && app.onlyIfInstalled && !needsAfferFreeBridge) continue
            if (!app.isSupportedOn(apiLevel) && !isInstalled) {
                results.add(
                    AppUpdateStatus(
                        app = app,
                        installedVersion = "",
                        installedVersionCode = 0L,
                        latestRelease = null,
                        newerReleases = emptyList(),
                        isInstalled = false,
                        isUnsupported = true,
                    ),
                )
                continue
            }
            val installedVersion = pkgInfo?.versionName?.trim().orEmpty().ifEmpty { if (isInstalled) "0.0.0" else "" }
            val installedCode = versionCodeOf(pkgInfo)
            val cached = prefs.cachedReleasesJson(app.repo)
            val releases = if (cached != null) {
                try {
                    parseReleasesJson(cached, app.assetRegex, false, app.prereleaseAssetRegex)
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }
            results.add(evaluateApp(app, installedVersion, installedCode, releases, isInstalled))
        }
        return sortStatuses(results)
    }

    private fun needsSharedAfferFree(pm: PackageManager): Boolean {
        val openRideVer = listOf(AppCatalog.PKG_OPENRIDE, AppCatalog.PKG_OPENRIDE_BETA)
            .firstNotNullOfOrNull { pkg ->
                try {
                    pm.getPackageInfo(pkg, 0).versionName?.trim()
                } catch (_: Exception) {
                    null
                }
            } ?: return false
        val hasGrupetto = listOf(AppCatalog.PKG_GRUPETTO, AppCatalog.PKG_GRUPETTO_BETA).any { pkg ->
            try {
                pm.getPackageInfo(pkg, 0)
                true
            } catch (_: Exception) {
                false
            }
        }
        return hasGrupetto && (openRideVer.isEmpty() || compareVersions(openRideVer, "1.5.1") < 0)
    }

    private fun versionCodeOf(pkgInfo: PackageInfo?): Long {
        if (pkgInfo == null) return 0L
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
    }

    private fun sortStatuses(statuses: List<AppUpdateStatus>): List<AppUpdateStatus> =
        statuses.sortedWith(
            compareByDescending<AppUpdateStatus> { it.isInstalled }
                .thenByDescending { it.hasUpdate }
                .thenBy {
                    when {
                        it.app.packageName == AppCatalog.PKG_OPENRIDE -> 0
                        it.app.isSelf -> 2
                        else -> 1
                    }
                }
                .thenBy { it.app.displayName.lowercase() },
        )

    private data class FetchResult(val json: String? = null, val error: String? = null)

    private fun requestReleases(apiUrl: String): FetchResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            when (conn.responseCode) {
                HttpURLConnection.HTTP_OK ->
                    FetchResult(json = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() })
                403, 429 -> FetchResult(error = "The download server is busy. Please try again in a few minutes.")
                else -> FetchResult(error = "Couldn't reach the download server. Please try again.")
            }
        } catch (_: Exception) {
            FetchResult(error = "No internet connection. Check Wi-Fi and try again.")
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchReleasesJson(repo: String, prefs: StudioPreferences): FetchResult {
        val apiUrl = "https://api.github.com/repos/$repo/releases?per_page=15"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
                prefs.cachedEtag(repo)?.let { setRequestProperty("If-None-Match", it) }
            }
            when (conn.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                    val etag = conn.getHeaderField("ETag")
                    prefs.saveReleasesCache(repo, etag, body)
                    FetchResult(json = body)
                }
                HttpURLConnection.HTTP_NOT_MODIFIED -> {
                    FetchResult(json = prefs.cachedReleasesJson(repo) ?: "[]")
                }
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    // Repo not published yet (e.g. local dev fork before first release)
                    FetchResult(json = "[]")
                }
                403 -> FetchResult(error = "Update server is busy — please try again in a few minutes")
                else -> FetchResult(error = "Couldn't reach the update server — please try again")
            }
        } catch (_: Exception) {
            FetchResult(error = "No internet connection — check Wi-Fi and tap Refresh")
        } finally {
            conn?.disconnect()
        }
    }
}
