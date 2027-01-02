package io.github.jimbasilio.bikestudio

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

enum class UpdateSource {
    GITHUB,
    FDROID,
    AURORA_POINTER,
}

enum class UpdateGroup {
    RIDE,
    OTHER,
}

enum class UpdateErrorKind(val metricValue: String) {
    RATE_LIMIT("rate_limit"),
    NETWORK("network"),
    SERVER("server"),
}

data class TrackedApp(
    val packageName: String,
    val displayName: String,
    val repo: String,
    val assetRegex: Regex,
    val prereleaseAssetRegex: Regex? = null,
    val isSelf: Boolean = false,
    val minSdk: Int = 24,
    val onlyIfInstalled: Boolean = false,
    val source: UpdateSource = UpdateSource.GITHUB,
    val group: UpdateGroup = UpdateGroup.RIDE,
    val id: String = packageName,
    val tier: CatalogTier = if (onlyIfInstalled) CatalogTier.TRACK_ONLY else CatalogTier.ESSENTIALS,
    val summary: String = "",
    val disclaimer: String? = null,
    val conflictsWith: List<String> = emptyList(),
    val conflictNote: String? = null,
    val signerSha256: Set<String> = emptySet(),
    val paused: Boolean = false,
    val pausedVersions: Set<String> = emptySet(),
    val minAppVersionCode: Long = 0L,
    val paidApp: Boolean = false,
    val approxSizeMb: Int = 0,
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
    /** Numeric Android versionCode when the feed provides one (e.g. F-Droid). */
    val versionCode: Long? = null,
)

data class AppUpdateStatus(
    val app: TrackedApp,
    val installedVersion: String,
    val installedVersionCode: Long,
    val latestRelease: ReleaseInfo?,
    val newerReleases: List<ReleaseInfo>,
    val error: String? = null,
    val errorKind: UpdateErrorKind? = null,
    val isInstalled: Boolean = true,
    val isUnsupported: Boolean = false,
    val managedElsewhere: Boolean = false,
    val installedSizeBytes: Long = 0L,
) {
    val hasUpdate: Boolean
        get() = !isUnsupported &&
            !managedElsewhere &&
            !app.paused &&
            isInstalled &&
            latestRelease != null &&
            newerReleases.isNotEmpty() &&
            latestRelease.apkDownloadUrl != null

    val canFreshInstall: Boolean
        get() = !isUnsupported &&
            !app.paused &&
            !isInstalled &&
            app.source != UpdateSource.AURORA_POINTER &&
            latestRelease?.apkDownloadUrl != null

    val isActionable: Boolean
        get() = !isUnsupported && !managedElsewhere && (hasUpdate || canFreshInstall)
}

object AppUpdateEngine {
    const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    /** Binary MiB (1024 * 1024), matching BikeHealth and download progress formatting across the app. */
    const val BYTES_PER_MB = 1024L * 1024L
    private const val USER_AGENT = "BikeStudio-Updater"

    val defaultTrackedApps: List<TrackedApp> = listOf(
        TrackedApp(
            id = "openride",
            packageName = AppCatalog.PKG_OPENRIDE,
            displayName = "OpenRide",
            repo = "digitalducktape/openride",
            assetRegex = Regex("^openride-real-.*\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 29,
            tier = CatalogTier.ESSENTIALS,
            summary = "Free guided classes, live numbers and ride history",
            approxSizeMb = 98,
            signerSha256 = setOf("4d33b06722ac36b244d17a35eecc341d008f376e2bc4e4662812c409a1bcdd83"),
        ),
        TrackedApp(
            id = "grupetto",
            packageName = AppCatalog.PKG_GRUPETTO,
            displayName = "Grupetto",
            repo = "doudar/grupetto",
            assetRegex = Regex("^grupetto-.*\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 21,
            tier = CatalogTier.TRAINER,
            summary = "Turns your bike into a smart trainer for Zwift, Rouvy, watches and floating numbers",
            approxSizeMb = 3,
            conflictsWith = listOf("qz"),
            conflictNote = "Only run one trainer bridge at a time so Zwift and watches don't see two bikes.",
            signerSha256 = setOf("61ae87b671ea3f4d8095440d4c826da6dc938e7a90bc8114bea9bb945b53a2bb"),
        ),
        TrackedApp(
            id = "smartspin2k",
            packageName = AppCatalog.PKG_SMARTSPIN2K,
            displayName = "SmartSpin2k",
            repo = "doudar/SS2kConfigApp",
            assetRegex = Regex("^ss2kconfigapp-.*\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 24,
            onlyIfInstalled = true,
            tier = CatalogTier.TRAINER,
            summary = "Control and ERG workouts for SmartSpin2k motorized resistance hardware",
            approxSizeMb = 154,
            signerSha256 = setOf("61ae87b671ea3f4d8095440d4c826da6dc938e7a90bc8114bea9bb945b53a2bb"),
        ),
        TrackedApp(
            id = "afferfree",
            packageName = AppCatalog.PKG_AFFERFREE,
            displayName = "AfferFree",
            repo = "doudar/AfferFree",
            assetRegex = Regex("^AfferFree-.*\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 26,
            onlyIfInstalled = true,
            tier = CatalogTier.TRACK_ONLY,
            summary = "Shared bike sensor service (only needed if Bike Status asks for it)",
            approxSizeMb = 1,
            signerSha256 = setOf("57ca10e5b2d201506c07e59d0374d9c5000d0957dd148ab0cfc5a211c2dcc0bd"),
        ),
        CatalogStore.bikeStudioSelfApp,
        TrackedApp(
            id = "smarttube",
            packageName = "org.smarttube.stable",
            displayName = "SmartTube",
            repo = "yuliskov/SmartTube",
            assetRegex = Regex("^SmartTube_stable_.*\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 21,
            onlyIfInstalled = true,
            group = UpdateGroup.OTHER,
            tier = CatalogTier.ESSENTIALS,
            summary = "YouTube built for big screens, without Google Play",
            approxSizeMb = 26,
            disclaimer = "SmartTube is an unofficial third-party YouTube app. YouTube changes can occasionally require an update, and using it may conflict with YouTube's Terms of Service.",
            signerSha256 = setOf("109735aa24fe85e2e1623ebb3b1ecc4bf4263f4c6374e4411d646bfa2eda482a"),
        ),
        TrackedApp(
            id = "metrolist",
            packageName = "com.metrolist.music",
            displayName = "Metrolist",
            repo = "MetrolistGroup/Metrolist",
            assetRegex = Regex("^Metrolist\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 24,
            onlyIfInstalled = true,
            group = UpdateGroup.OTHER,
            tier = CatalogTier.ESSENTIALS,
            summary = "YouTube Music on this bike, with or without signing in",
            approxSizeMb = 17,
            disclaimer = "Metrolist is an unofficial third-party YouTube Music app. YouTube changes can occasionally require an update, and using it may conflict with YouTube's Terms of Service.",
            signerSha256 = setOf("e32c4f2efd7ee9548faee22e45a60425f7728a55a610fd5e8ab9364f74b7bcc9"),
        ),
        TrackedApp(
            id = "moonlight",
            packageName = "com.limelight",
            displayName = "Moonlight",
            repo = "moonlight-stream/moonlight-android",
            assetRegex = Regex("^app-nonRoot-release\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 21,
            onlyIfInstalled = true,
            group = UpdateGroup.OTHER,
            tier = CatalogTier.TRAINER,
            summary = "Stream Zwift, Rouvy or your PC onto this screen",
            approxSizeMb = 11,
            signerSha256 = setOf("d6ce3a4df15060fe488fe52441a549dee4ba199b36e2cb1ed9085cca8bfa1aca"),
        ),
        TrackedApp(
            id = "obtainium",
            packageName = "dev.imranr.obtainium",
            displayName = "Obtainium",
            repo = "ImranR98/Obtainium",
            assetRegex = Regex("^app-(?:(?:arm64-v8a|armeabi-v7a|x86_64|x86)-)?release\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 26,
            onlyIfInstalled = true,
            group = UpdateGroup.OTHER,
            tier = CatalogTier.TRACK_ONLY,
            summary = "On-bike app updater",
            approxSizeMb = 33,
            signerSha256 = setOf("b353601f6a1d5fd6603ae2f50be80cf301367b86b6ab8b1f66243da96cd57362"),
        ),
        TrackedApp(
            id = "obtainium_fdroid",
            packageName = "dev.imranr.obtainium.fdroid",
            displayName = "Obtainium",
            repo = "ImranR98/Obtainium",
            assetRegex = Regex("^app-(?:(?:arm64-v8a|armeabi-v7a|x86_64|x86)-)?fdroid-release\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 26,
            onlyIfInstalled = true,
            group = UpdateGroup.OTHER,
            tier = CatalogTier.TRACK_ONLY,
            summary = "On-bike app updater",
            approxSizeMb = 33,
            signerSha256 = setOf("b353601f6a1d5fd6603ae2f50be80cf301367b86b6ab8b1f66243da96cd57362"),
        ),
        TrackedApp(
            id = "droidify",
            packageName = "com.looker.droidify",
            displayName = "Droid-ify",
            repo = "Droid-ify/client",
            assetRegex = Regex("^app-release\\.apk$", RegexOption.IGNORE_CASE),
            minSdk = 23,
            onlyIfInstalled = true,
            group = UpdateGroup.OTHER,
            tier = CatalogTier.TRACK_ONLY,
            summary = "Open-source app store",
            approxSizeMb = 6,
            signerSha256 = setOf("ed8859c55af311162658b94af982b9f091dcd27628d4de3486d1217ebf3c9935"),
        ),
        TrackedApp(
            id = "aurora_store",
            packageName = AppCatalog.PKG_AURORA,
            displayName = "Aurora Store",
            repo = "fdroid/${AppCatalog.PKG_AURORA}",
            assetRegex = Regex("^com\\.aurora\\.store_\\d+\\.apk$"),
            minSdk = 23,
            onlyIfInstalled = true,
            source = UpdateSource.FDROID,
            group = UpdateGroup.OTHER,
            tier = CatalogTier.ESSENTIALS,
            summary = "Get Netflix, Spotify, Prime Video, Disney+, Plex and QZ",
            approxSizeMb = 9,
            signerSha256 = setOf("5c83c7672b929955dc0a1db89a5e6ae4389e2eae7ec939956041694e5815f532"),
        ),
    )

    fun isAllowedDownloadUrl(
        rawUrl: String?,
        source: UpdateSource = UpdateSource.GITHUB,
        packageName: String? = null,
    ): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        return try {
            val uri = URI(rawUrl)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            if (scheme != "https" || uri.userInfo != null) return false
            if (uri.port != -1 && uri.port != 443) return false
            when (source) {
                UpdateSource.GITHUB ->
                    host == "github.com" ||
                        host.endsWith(".github.com") ||
                        host == "githubusercontent.com" ||
                        host.endsWith(".githubusercontent.com")
                UpdateSource.FDROID -> {
                    if (host != "f-droid.org") return false
                    val path = uri.rawPath ?: return false
                    val pkgPattern = packageName?.let { Regex.escape(it) } ?: "[A-Za-z0-9._]+"
                    Regex("^/repo/${pkgPattern}_\\d+\\.apk$").matches(path)
                }
                UpdateSource.AURORA_POINTER -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    internal data class CandidateAsset(
        val fileName: String,
        val downloadUrl: String,
        val sizeBytes: Long,
        val sha256: String?,
    )

    private val ABI_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""(?:^|[._-])(arm64[-_]?v8a|aarch64|arm64)(?=$|[._-])""", RegexOption.IGNORE_CASE) to "arm64-v8a",
        Regex("""(?:^|[._-])(armeabi[-_]?v7a|armv7a?|arm32)(?=$|[._-])""", RegexOption.IGNORE_CASE) to "armeabi-v7a",
        Regex("""(?:^|[._-])(x86_64|x86-64|amd64)(?=$|[._-])""", RegexOption.IGNORE_CASE) to "x86_64",
        Regex("""(?:^|[._-])x86(?=$|[._-])""", RegexOption.IGNORE_CASE) to "x86",
        Regex("""(?:^|[._-])armeabi(?=$|[._-])""", RegexOption.IGNORE_CASE) to "armeabi",
    )

    /** Extracts a canonical Android ABI from an asset filename, or null for universal/untagged files. */
    internal fun extractAssetAbi(fileName: String): String? {
        val base = fileName.substringBeforeLast('.')
        for ((pattern, abi) in ABI_PATTERNS) {
            if (pattern.containsMatchIn(base)) return abi
        }
        return null
    }

    /**
     * Picks the best matching asset for [supportedAbis], preferring [installedAbi] first (for
     * split-ABI upgrades like Flutter apps) and rejecting APKs tagged for unsupported ABIs.
     */
    internal fun selectBestAsset(
        candidates: List<CandidateAsset>,
        supportedAbis: List<String>,
        installedAbi: String? = null,
    ): CandidateAsset? {
        if (candidates.isEmpty()) return null
        val preferred = buildList {
            if (installedAbi != null && installedAbi in supportedAbis) add(installedAbi)
            for (abi in supportedAbis) {
                if (abi !in this) add(abi)
            }
        }
        var best: CandidateAsset? = null
        var bestRank = Int.MAX_VALUE
        for (candidate in candidates) {
            val abi = extractAssetAbi(candidate.fileName)
            val rank = when {
                abi == null -> preferred.size
                preferred.isEmpty() -> continue
                else -> {
                    val idx = preferred.indexOf(abi)
                    if (idx < 0) continue
                    idx
                }
            }
            if (rank < bestRank) {
                bestRank = rank
                best = candidate
            }
        }
        return best
    }

    internal data class Prerelease(val rank: Int, val identifiers: List<String>)

    internal data class ParsedVersion(val core: List<Int>, val prerelease: Prerelease?)

    private val PRERELEASE_QUALIFIERS: Map<String, Int> = mapOf(
        "dev" to 0,
        "nightly" to 0,
        "snapshot" to 0,
        "canary" to 0,
        "alpha" to 1,
        "beta" to 2,
        "pre" to 3,
        "preview" to 3,
        "rc" to 4,
    )

    private val BUILD_FLAVORS: Set<String> = setOf(
        "real",
        "mock",
        "usb",
        "signed",
        "release",
        "debug",
    )

    private val MULTI_TOKEN_FLAVORS = Regex("""(?:^|[-.])test-key(?=$|[-.])""")
    private val CORE_VERSION_REGEX = Regex("""^(\d+(?:\.\d+)*)""")
    private val QUALIFIER_NUMBER_REGEX = Regex("""^([a-z]+)(\d+)$""")

    /**
     * Parses a semantic-ish version string (e.g. "v0.0.70", "1.4.0-real", "2.0.0")
     * into numeric segments. Returns null if no leading numeric version exists.
     */
    fun parseVersionParts(raw: String?): List<Int>? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val match = CORE_VERSION_REGEX.find(cleaned) ?: return null
        val parts = match.groupValues[1].split(".").map { it.toIntOrNull() ?: return null }
        return parts.takeIf { it.isNotEmpty() }
    }

    /**
     * Parses [raw] into a canonical [ParsedVersion] with a strict total order:
     * normalized core numeric segments plus an optional SemVer pre-release qualifier.
     * Build-flavor suffixes (`-real`, `-usb`, `-signed`, `-release`, `-debug`, `-test-key`)
     * and unrecognized suffixes are ignored so flavor builds compare equal to their base release.
     */
    internal fun parseVersion(raw: String?): ParsedVersion? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val match = CORE_VERSION_REGEX.find(cleaned) ?: return null
        val core = match.groupValues[1]
            .split(".")
            .map { it.toIntOrNull() ?: return null }
            .dropLastWhile { it == 0 }

        val suffix = MULTI_TOKEN_FLAVORS.replace(
            cleaned.substring(match.value.length).lowercase(Locale.ROOT),
            "",
        )
        val tokens = suffix.split('-', '.').filter { it.isNotEmpty() && it !in BUILD_FLAVORS }
        val first = tokens.firstOrNull() ?: return ParsedVersion(core, null)

        val qualMatch = QUALIFIER_NUMBER_REGEX.matchEntire(first)
        val word = qualMatch?.groupValues?.get(1) ?: first
        val rank = PRERELEASE_QUALIFIERS[word] ?: return ParsedVersion(core, null)
        val identifiers = if (rank == 0) {
            // Dev/nightly/snapshot/canary builds carry arbitrary hashes or timestamps; treat them as equal.
            emptyList()
        } else {
            listOfNotNull(qualMatch?.groupValues?.get(2)) + tokens.drop(1)
        }
        return ParsedVersion(core, Prerelease(rank, identifiers))
    }

    private fun compareIdentifier(a: String, b: String): Int {
        val aNumeric = a.isNotEmpty() && a.all(Char::isDigit)
        val bNumeric = b.isNotEmpty() && b.all(Char::isDigit)
        return when {
            aNumeric && bNumeric -> {
                val ax = a.trimStart('0')
                val bx = b.trimStart('0')
                if (ax.length != bx.length) ax.length.compareTo(bx.length) else ax.compareTo(bx)
            }
            aNumeric -> -1
            bNumeric -> 1
            else -> a.compareTo(b)
        }
    }

    internal fun compareParsed(a: ParsedVersion, b: ParsedVersion): Int {
        val maxLen = maxOf(a.core.size, b.core.size)
        for (i in 0 until maxLen) {
            val av = a.core.getOrElse(i) { 0 }
            val bv = b.core.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        val pa = a.prerelease
        val pb = b.prerelease
        if (pa == null || pb == null) {
            return when {
                pa == pb -> 0
                pa == null -> 1
                else -> -1
            }
        }
        if (pa.rank != pb.rank) return pa.rank.compareTo(pb.rank)
        val minIds = minOf(pa.identifiers.size, pb.identifiers.size)
        for (i in 0 until minIds) {
            val cmp = compareIdentifier(pa.identifiers[i], pb.identifiers[i])
            if (cmp != 0) return cmp
        }
        return pa.identifiers.size.compareTo(pb.identifiers.size)
    }

    fun isPrereleaseVersion(raw: String?): Boolean = parseVersion(raw)?.prerelease != null

    /**
     * Returns > 0 if [candidate] is newer than [installed], 0 if equal/uncomparable, < 0 if older.
     * Pre-release qualifiers (such as `-rc4`, `-beta.1`, `-dev.*`) rank below the matching stable release.
     */
    fun compareVersions(candidate: String?, installed: String?): Int {
        val a = parseVersion(candidate) ?: return 0
        val b = parseVersion(installed) ?: return 0
        return compareParsed(a, b)
    }

    fun parseReleasesJson(
        json: String,
        assetRegex: Regex,
        includePrereleases: Boolean = false,
        prereleaseAssetRegex: Regex? = null,
        supportedAbis: List<String> = emptyList(),
        installedAbi: String? = null,
    ): List<ReleaseInfo> {
        val array = JSONArray(json)
        val out = mutableListOf<ReleaseInfo>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue
            val tag = obj.optString("tag_name", "").trim()
            if (tag.isEmpty()) continue
            val isPre = obj.optBoolean("prerelease", false) || isPrereleaseVersion(tag)
            if (isPre && !includePrereleases) continue
            val name = obj.optString("name", "").trim().ifEmpty { tag }
            val publishedRaw = obj.optString("published_at", "").trim()
            val publishedDate = if (publishedRaw.length >= 10) publishedRaw.substring(0, 10) else ""
            val body = obj.optString("body", "").trim()

            var chosen: CandidateAsset? = null
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                val patterns = if (includePrereleases && prereleaseAssetRegex != null) {
                    listOf(assetRegex, prereleaseAssetRegex)
                } else {
                    listOf(assetRegex)
                }
                for (pattern in patterns) {
                    val matched = mutableListOf<CandidateAsset>()
                    for (a in 0 until assets.length()) {
                        val asset = assets.optJSONObject(a) ?: continue
                        val fileName = asset.optString("name", "").trim()
                        val url = asset.optString("browser_download_url", "").trim()
                        if (pattern.matches(fileName) && isAllowedDownloadUrl(url, UpdateSource.GITHUB)) {
                            matched.add(
                                CandidateAsset(
                                    fileName = fileName,
                                    downloadUrl = url,
                                    sizeBytes = asset.optLong("size", 0L),
                                    sha256 = parseSha256Digest(asset.optString("digest", "")),
                                ),
                            )
                        }
                    }
                    if (matched.isNotEmpty()) {
                        chosen = if (supportedAbis.isNotEmpty()) {
                            selectBestAsset(matched, supportedAbis, installedAbi)
                        } else {
                            matched.first()
                        }
                        if (chosen != null) break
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
                    apkName = chosen?.fileName,
                    apkDownloadUrl = chosen?.downloadUrl,
                    apkSizeBytes = chosen?.sizeBytes ?: 0L,
                    apkSha256 = chosen?.sha256,
                ),
            )
        }
        return out
    }

    /** Parses F-Droid's lightweight package metadata JSON (`api/v1/packages/<pkg>`). */
    fun parseFdroidPackageJson(
        packageName: String,
        json: String,
        includePrereleases: Boolean = false,
    ): List<ReleaseInfo> {
        val obj = JSONObject(json)
        val suggested = obj.optLong("suggestedVersionCode", 0L)
        val packages = obj.optJSONArray("packages") ?: return emptyList()
        val entries = mutableListOf<Pair<Long, String>>()
        for (i in 0 until packages.length()) {
            val item = packages.optJSONObject(i) ?: continue
            val code = item.optLong("versionCode", 0L)
            val name = item.optString("versionName", "").trim()
            if (code > 0L && name.isNotEmpty()) {
                entries.add(code to name)
            }
        }
        if (entries.isEmpty()) return emptyList()
        val chosen = if (includePrereleases) {
            entries.maxByOrNull { it.first }
        } else {
            entries.firstOrNull { it.first == suggested }
                ?: entries.filter { suggested <= 0L || it.first <= suggested }.maxByOrNull { it.first }
        } ?: return emptyList()

        val (code, versionName) = chosen
        val fileName = "${packageName}_$code.apk"
        val url = "https://f-droid.org/repo/$fileName"
        if (!isAllowedDownloadUrl(url, UpdateSource.FDROID, packageName)) return emptyList()
        return listOf(
            ReleaseInfo(
                tagName = versionName,
                title = versionName,
                publishedDate = "",
                body = "",
                prerelease = suggested > 0L && code > suggested,
                apkName = fileName,
                apkDownloadUrl = url,
                apkSizeBytes = 0L,
                apkSha256 = null,
                versionCode = code,
            ),
        )
    }

    /** Reads GitHub's "sha256:<hex>" asset digest; null when absent or in another format. */
    fun parseSha256Digest(raw: String?): String? =
        raw?.trim()?.lowercase()?.takeIf { Regex("^sha256:[0-9a-f]{64}$").matches(it) }?.removePrefix("sha256:")

    /**
     * Looks up one app's latest release for a first install (blocking, call off the UI thread).
     * Supports both GitHub Releases (with device ABI matching) and F-Droid packages.
     */
    fun fetchForFirstInstall(
        app: TrackedApp,
        supportedAbis: List<String> = deviceSupportedAbis(),
    ): AppUpdateStatus {
        if (app.paused) {
            return AppUpdateStatus(
                app = app,
                installedVersion = "",
                installedVersionCode = 0L,
                latestRelease = null,
                newerReleases = emptyList(),
                error = "${app.displayName} installs are temporarily paused. Please try again later.",
                isInstalled = false,
            )
        }
        val (fetch, releases) = when (app.source) {
            UpdateSource.GITHUB -> {
                val res = requestReleases("https://api.github.com/repos/${app.repo}/releases/latest")
                val parsed = try {
                    res.json?.let {
                        parseReleasesJson(
                            json = "[$it]",
                            assetRegex = app.assetRegex,
                            supportedAbis = supportedAbis,
                        )
                    }.orEmpty()
                } catch (_: Exception) {
                    emptyList()
                }
                res to parsed
            }
            UpdateSource.FDROID -> {
                val res = requestReleases(
                    "https://f-droid.org/api/v1/packages/${app.packageName}",
                    accept = "application/json",
                )
                val parsed = try {
                    res.json?.let { parseFdroidPackageJson(app.packageName, it, includePrereleases = false) }.orEmpty()
                } catch (_: Exception) {
                    emptyList()
                }
                res to parsed
            }
            UpdateSource.AURORA_POINTER -> {
                return AppUpdateStatus(
                    app = app,
                    installedVersion = "",
                    installedVersionCode = 0L,
                    latestRelease = null,
                    newerReleases = emptyList(),
                    error = "Install ${app.displayName} from Aurora Store.",
                    isInstalled = false,
                )
            }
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
        managedElsewhere: Boolean = false,
        installedSizeBytes: Long = 0L,
    ): AppUpdateStatus {
        val installable = if (app.paused) {
            emptyList()
        } else {
            releases.mapNotNull { release ->
                if (release.apkDownloadUrl == null) return@mapNotNull null
                if (release.tagName in app.pausedVersions) return@mapNotNull null
                val parsed = parseVersion(release.tagName) ?: return@mapNotNull null
                release to parsed
            }
        }
        val sorted = installable.sortedWith(
            Comparator { a, b ->
                val vcA = a.first.versionCode
                val vcB = b.first.versionCode
                if (vcA != null && vcB != null && vcA != vcB) {
                    vcB.compareTo(vcA)
                } else {
                    val cmp = compareParsed(b.second, a.second)
                    if (cmp != 0) cmp else b.first.publishedDate.compareTo(a.first.publishedDate)
                }
            },
        )
        val latest = sorted.firstOrNull()?.first
        val installedParsed = if (isInstalled) parseVersion(installedVersion) else null
        val newer = if (isInstalled && !managedElsewhere && !app.paused) {
            sorted.mapNotNull { (release, parsed) ->
                val isNewer = when {
                    release.versionCode != null && installedVersionCode > 0L ->
                        release.versionCode > installedVersionCode
                    installedParsed != null -> compareParsed(parsed, installedParsed) > 0
                    else -> false
                }
                if (isNewer) release else null
            }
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
            managedElsewhere = managedElsewhere,
            installedSizeBytes = installedSizeBytes,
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
                if (rel.prerelease) append("  (Beta)")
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
     * Formats a package size in plain ASCII (Roboto-safe across Peloton tablets).
     * Prefers exact [bytes] when known (> 0); otherwise falls back to catalog [approxSizeMb]
     * prefixed with `~`. Rounds before selecting MB vs GB so 1023.6 MiB renders as `1.0 GB`.
     */
    fun formatPackageSize(bytes: Long, approxSizeMb: Int = 0): String? = when {
        bytes > 0L -> formatSizeBytes(bytes, approximate = false)
        approxSizeMb > 0 -> formatSizeBytes(approxSizeMb.toLong() * BYTES_PER_MB, approximate = true)
        else -> null
    }

    internal fun formatSizeBytes(bytes: Long, approximate: Boolean = false): String? {
        if (bytes <= 0L) return null
        if (!approximate && bytes < BYTES_PER_MB) return "< 1 MB"
        val roundedMb = ((bytes + (BYTES_PER_MB / 2L)) / BYTES_PER_MB).coerceAtLeast(1L)
        val formatted = if (roundedMb >= 1024L) {
            String.format(Locale.US, "%.1f GB", roundedMb / 1024.0)
        } else {
            BikeHealth.formatMb(roundedMb)
        }
        return if (approximate) "~$formatted" else formatted
    }

    /**
     * Formats the combined download size for all pending updates in [statuses].
     * Appends `+` if any update has no known size; otherwise prefixes with `~` if any update uses
     * a catalog estimate.
     */
    fun formatBatchDownloadSize(statuses: List<AppUpdateStatus>): String? {
        var totalBytes = 0L
        var anyApprox = false
        var anyUnknown = false
        for (status in statuses) {
            if (!status.hasUpdate) continue
            val exact = status.latestRelease?.apkSizeBytes ?: 0L
            when {
                exact > 0L -> totalBytes += exact
                status.app.approxSizeMb > 0 -> {
                    totalBytes += status.app.approxSizeMb.toLong() * BYTES_PER_MB
                    anyApprox = true
                }
                else -> anyUnknown = true
            }
        }
        if (totalBytes <= 0L) return null
        if (anyUnknown) {
            val base = formatSizeBytes(totalBytes, approximate = false) ?: return null
            return "$base+"
        }
        return formatSizeBytes(totalBytes, approximate = anyApprox)
    }

    /**
     * Reads the installed package's base and split package file sizes with zero extra permissions.
     * Returns 0 if unavailable or unreadable.
     */
    internal fun installedPackageSizeBytes(appInfo: ApplicationInfo?): Long {
        if (appInfo == null) return 0L
        var total = 0L
        fun addPath(path: String?) {
            if (path.isNullOrBlank()) return
            try {
                val len = File(path).length()
                if (len > 0L) total += len
            } catch (_: Exception) {
            }
        }
        addPath(appInfo.sourceDir)
        appInfo.splitSourceDirs?.forEach { addPath(it) }
        return total
    }

    /**
     * Checks installed tracked apps against official releases (blocking — call off UI thread).
     * Updates is maintenance-only: uninstalled apps are skipped here (except AfferFree when
     * Bike Status flags a legacy sensor-sharing gap) and live in Get Apps instead.
     */
    fun checkInstalledApps(
        context: Context,
        prefs: StudioPreferences,
        tracked: List<TrackedApp>? = null,
        apiLevel: Int = Build.VERSION.SDK_INT,
        includePrereleases: Boolean = prefs.includeBetaUpdates,
        refreshCatalog: Boolean = false,
    ): List<AppUpdateStatus> {
        if (tracked == null) {
            CatalogStore.refreshRemoteCatalogIfStale(context, prefs, force = refreshCatalog)
        }
        val effectiveTracked = tracked ?: CatalogStore.loadEffectiveApps(context, prefs)
        val pm = context.packageManager
        val supportedAbis = deviceSupportedAbis()
        val results = mutableListOf<AppUpdateStatus>()
        val fetchedFeeds = mutableMapOf<String, FetchResult>()

        for (app in effectiveTracked) {
            if (app.source == UpdateSource.AURORA_POINTER) continue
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
            if (!isInstalled && !needsAfferFreeBridge) continue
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
            val installedAbi = installedAbiOf(pkgInfo)
            val installedSizeBytes = installedPackageSizeBytes(pkgInfo?.applicationInfo)
            val managedElsewhere = isInstalled && isManagedElsewhere(pm, app)
            if (managedElsewhere) {
                results.add(
                    AppUpdateStatus(
                        app = app,
                        installedVersion = installedVersion,
                        installedVersionCode = installedCode,
                        latestRelease = null,
                        newerReleases = emptyList(),
                        isInstalled = true,
                        managedElsewhere = true,
                        installedSizeBytes = installedSizeBytes,
                    ),
                )
                continue
            }

            val fetch = fetchedFeeds.getOrPut(app.repo) { fetchAppFeed(app, prefs) }
            if (fetch.error != null) {
                // Fall back to cached data if available so offline checks stay helpful.
                val cached = prefs.cachedReleasesJson(app.repo)
                if (cached != null) {
                    val releases = parseAppFeed(app, cached, includePrereleases, supportedAbis, installedAbi)
                    results.add(
                        evaluateApp(
                            app = app,
                            installedVersion = installedVersion,
                            installedVersionCode = installedCode,
                            releases = releases,
                            isInstalled = isInstalled,
                            installedSizeBytes = installedSizeBytes,
                        ).copy(error = fetch.error, errorKind = fetch.errorKind),
                    )
                } else {
                    results.add(
                        AppUpdateStatus(
                            app = app,
                            installedVersion = installedVersion,
                            installedVersionCode = installedCode,
                            latestRelease = null,
                            newerReleases = emptyList(),
                            error = fetch.error,
                            errorKind = fetch.errorKind,
                            isInstalled = isInstalled,
                            installedSizeBytes = installedSizeBytes,
                        ),
                    )
                }
            } else {
                val raw = fetch.json ?: if (app.source == UpdateSource.FDROID) "{}" else "[]"
                val releases = try {
                    parseAppFeedOrThrow(app, raw, includePrereleases, supportedAbis, installedAbi)
                } catch (_: Exception) {
                    results.add(
                        AppUpdateStatus(
                            app = app,
                            installedVersion = installedVersion,
                            installedVersionCode = installedCode,
                            latestRelease = null,
                            newerReleases = emptyList(),
                            error = "Could not read release list",
                            errorKind = UpdateErrorKind.SERVER,
                            isInstalled = isInstalled,
                            installedSizeBytes = installedSizeBytes,
                        ),
                    )
                    continue
                }
                results.add(
                    evaluateApp(
                        app = app,
                        installedVersion = installedVersion,
                        installedVersionCode = installedCode,
                        releases = releases,
                        isInstalled = isInstalled,
                        installedSizeBytes = installedSizeBytes,
                    ),
                )
            }
        }

        prefs.lastUpdateCheckMs = System.currentTimeMillis()
        return sortStatuses(results)
    }

    /**
     * Builds an instant status snapshot from cached responses (zero network I/O).
     */
    fun loadCachedStatuses(
        context: Context,
        prefs: StudioPreferences,
        tracked: List<TrackedApp>? = null,
        apiLevel: Int = Build.VERSION.SDK_INT,
        includePrereleases: Boolean = prefs.includeBetaUpdates,
    ): List<AppUpdateStatus> {
        val effectiveTracked = tracked ?: CatalogStore.loadEffectiveApps(context, prefs)
        val pm = context.packageManager
        val supportedAbis = deviceSupportedAbis()
        val results = mutableListOf<AppUpdateStatus>()
        for (app in effectiveTracked) {
            if (app.source == UpdateSource.AURORA_POINTER) continue
            val pkgInfo = try {
                pm.getPackageInfo(app.packageName, 0)
            } catch (_: Exception) {
                null
            }
            if (pkgInfo == null && app.isSelf) continue

            val isInstalled = pkgInfo != null
            val needsAfferFreeBridge = app.packageName == AppCatalog.PKG_AFFERFREE &&
                needsSharedAfferFree(pm)
            if (!isInstalled && !needsAfferFreeBridge) continue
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
            val installedAbi = installedAbiOf(pkgInfo)
            val installedSizeBytes = installedPackageSizeBytes(pkgInfo?.applicationInfo)
            val managedElsewhere = isInstalled && isManagedElsewhere(pm, app)
            if (managedElsewhere) {
                results.add(
                    AppUpdateStatus(
                        app = app,
                        installedVersion = installedVersion,
                        installedVersionCode = installedCode,
                        latestRelease = null,
                        newerReleases = emptyList(),
                        isInstalled = true,
                        managedElsewhere = true,
                        installedSizeBytes = installedSizeBytes,
                    ),
                )
                continue
            }
            val cached = prefs.cachedReleasesJson(app.repo)
            val releases = if (cached != null) {
                parseAppFeed(app, cached, includePrereleases, supportedAbis, installedAbi)
            } else {
                emptyList()
            }
            results.add(
                evaluateApp(
                    app = app,
                    installedVersion = installedVersion,
                    installedVersionCode = installedCode,
                    releases = releases,
                    isInstalled = isInstalled,
                    installedSizeBytes = installedSizeBytes,
                ),
            )
        }
        return sortStatuses(results)
    }

    /**
     * Returns true when an installed app's signing certificates do not overlap the pinned upstream
     * signers in [app]. Allows seamless takeover of apps installed via OpenPelo or ADB when signed
     * by the same upstream developer key, while avoiding futile update attempts on incompatible keys.
     */
    internal fun isManagedElsewhere(pm: PackageManager, app: TrackedApp): Boolean {
        if (app.isSelf || app.signerSha256.isEmpty()) return false
        val installedDigests = ApkInstaller.readInstalledSigningDigests(pm, app.packageName)
        return isSignerMismatch(installedDigests, app.signerSha256)
    }

    fun isSignerMismatch(installedDigests: Set<String>, expectedSigners: Set<String>): Boolean {
        if (installedDigests.isEmpty() || expectedSigners.isEmpty()) return false
        return installedDigests.none { it in expectedSigners }
    }

    private fun parseAppFeed(
        app: TrackedApp,
        raw: String,
        includePrereleases: Boolean,
        supportedAbis: List<String>,
        installedAbi: String?,
    ): List<ReleaseInfo> = try {
        parseAppFeedOrThrow(app, raw, includePrereleases, supportedAbis, installedAbi)
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseAppFeedOrThrow(
        app: TrackedApp,
        raw: String,
        includePrereleases: Boolean,
        supportedAbis: List<String>,
        installedAbi: String?,
    ): List<ReleaseInfo> = when (app.source) {
        UpdateSource.GITHUB -> parseReleasesJson(
            raw,
            app.assetRegex,
            includePrereleases,
            app.prereleaseAssetRegex,
            supportedAbis,
            installedAbi,
        )
        UpdateSource.FDROID -> parseFdroidPackageJson(app.packageName, raw, includePrereleases)
        UpdateSource.AURORA_POINTER -> emptyList()
    }

    private fun fetchAppFeed(app: TrackedApp, prefs: StudioPreferences): FetchResult = when (app.source) {
        UpdateSource.GITHUB -> fetchReleasesJson(app.repo, prefs)
        UpdateSource.FDROID -> fetchFdroidJson(app.packageName, app.repo, prefs)
        UpdateSource.AURORA_POINTER -> FetchResult(json = "[]")
    }

    private fun deviceSupportedAbis(): List<String> = try {
        Build.SUPPORTED_ABIS?.filter { it.isNotBlank() }.orEmpty()
    } catch (_: Throwable) {
        emptyList()
    }

    private fun installedAbiOf(pkgInfo: PackageInfo?): String? {
        val dir = pkgInfo?.applicationInfo?.nativeLibraryDir ?: return null
        return when (dir.substringAfterLast('/').lowercase(Locale.ROOT)) {
            "arm64" -> "arm64-v8a"
            "arm" -> "armeabi-v7a"
            "x86_64" -> "x86_64"
            "x86" -> "x86"
            else -> null
        }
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
                .thenBy { it.app.group.ordinal }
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

    private data class FetchResult(
        val json: String? = null,
        val error: String? = null,
        val errorKind: UpdateErrorKind? = null,
    )

    private fun requestReleases(
        apiUrl: String,
        accept: String = "application/vnd.github+json",
    ): FetchResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", USER_AGENT)
            }
            when (conn.responseCode) {
                HttpURLConnection.HTTP_OK ->
                    FetchResult(json = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() })
                403, 429 -> FetchResult(
                    error = "The download server is busy. Please try again in a few minutes.",
                    errorKind = UpdateErrorKind.RATE_LIMIT,
                )
                else -> FetchResult(
                    error = "Couldn't reach the download server. Please try again.",
                    errorKind = UpdateErrorKind.SERVER,
                )
            }
        } catch (_: Exception) {
            FetchResult(
                error = "No internet connection. Check Wi-Fi and try again.",
                errorKind = UpdateErrorKind.NETWORK,
            )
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
                403, 429 -> FetchResult(
                    error = "Update server is busy — please try again in a few minutes",
                    errorKind = UpdateErrorKind.RATE_LIMIT,
                )
                else -> FetchResult(
                    error = "Couldn't reach the update server — please try again",
                    errorKind = UpdateErrorKind.SERVER,
                )
            }
        } catch (_: Exception) {
            FetchResult(
                error = "No internet connection — check Wi-Fi and tap Refresh",
                errorKind = UpdateErrorKind.NETWORK,
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchFdroidJson(packageName: String, cacheKey: String, prefs: StudioPreferences): FetchResult {
        val apiUrl = "https://f-droid.org/api/v1/packages/$packageName"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                prefs.cachedEtag(cacheKey)?.let { setRequestProperty("If-None-Match", it) }
            }
            when (conn.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                    val etag = conn.getHeaderField("ETag")
                    prefs.saveReleasesCache(cacheKey, etag, body)
                    FetchResult(json = body)
                }
                HttpURLConnection.HTTP_NOT_MODIFIED ->
                    FetchResult(json = prefs.cachedReleasesJson(cacheKey) ?: "{}")
                HttpURLConnection.HTTP_NOT_FOUND ->
                    FetchResult(json = "{}")
                403, 429 -> FetchResult(
                    error = "Update server is busy — please try again in a few minutes",
                    errorKind = UpdateErrorKind.RATE_LIMIT,
                )
                else -> FetchResult(
                    error = "Couldn't reach the update server — please try again",
                    errorKind = UpdateErrorKind.SERVER,
                )
            }
        } catch (_: Exception) {
            FetchResult(
                error = "No internet connection — check Wi-Fi and tap Refresh",
                errorKind = UpdateErrorKind.NETWORK,
            )
        } finally {
            conn?.disconnect()
        }
    }
}
