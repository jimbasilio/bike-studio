package io.github.jimbasilio.bikestudio

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

enum class CatalogTier {
    ESSENTIALS,
    TRAINER,
    TRACK_ONLY,
}

data class CatalogSnapshot(
    val schemaVersion: Int,
    val revision: Int,
    val apps: List<TrackedApp>,
)

/**
 * Loads the baked-in app catalog (`catalog/v1/apps.json` via Android assets) and optionally
 * applies a validated, patch-only remote overlay from the dedicated `catalog` branch.
 *
 * Security invariants:
 * - Bike Studio's own self-update entry is hardcoded in Kotlin and can never be modified remotely.
 * - Remote overlays can only patch safe metadata (`assetRegex`, `summary`, `disclaimer`, `tier`,
 *   `paused`, `pausedVersions`, `conflictsWith`, `conflictNote`) or add extra signer fingerprints
 *   on existing baked-in `id`s, or add low-risk `AURORA_POINTER` cards.
 * - Remote overlays can never change `repo`, `packageName`, or `source`, never remove baked-in
 *   signers, and never add a new direct-install app.
 */
object CatalogStore {
    const val SCHEMA_VERSION = 1
    const val MAX_DIRECT_INSTALL_APPS = 12
    const val MAX_REMOTE_BYTES = 64 * 1024
    const val MAX_REGEX_LENGTH = 200
    const val REMOTE_REFRESH_TTL_MS = 6L * 60L * 60L * 1000L
    const val ASSET_PATH = "v1/apps.json"
    const val REMOTE_CATALOG_URL =
        "https://raw.githubusercontent.com/jimbasilio/bike-studio/catalog/catalog/v1/apps.json"

    private const val USER_AGENT = "BikeStudio-Updater"
    private val REPO_PATTERN = Regex("^[A-Za-z0-9-]{1,39}/[A-Za-z0-9._-]{1,100}$")
    private val PACKAGE_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private val SHA256_PATTERN = Regex("^[0-9a-f]{64}$")
    private val ID_PATTERN = Regex("^[a-z][a-z0-9_]{1,48}$")

    /** Hardcoded self-update entry; never parsed from or modified by catalog JSON. */
    val bikeStudioSelfApp = TrackedApp(
        id = "bike_studio",
        packageName = "io.github.jimbasilio.bikestudio",
        displayName = "Bike Studio",
        repo = "jimbasilio/bike-studio",
        assetRegex = Regex("^(bike-studio|bikestudio|app-release).*\\.apk$", RegexOption.IGNORE_CASE),
        isSelf = true,
        minSdk = 24,
        tier = CatalogTier.TRACK_ONLY,
        summary = "Your Peloton home screen and app updater",
        approxSizeMb = 1,
    )

    fun isReservedPackage(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase(Locale.ROOT)
        return pkg == bikeStudioSelfApp.packageName ||
            pkg == "android" ||
            pkg.startsWith("com.android.") ||
            pkg.startsWith("com.peloton.") ||
            pkg.startsWith("com.onepeloton.")
    }

    fun isValidRepo(source: UpdateSource, repo: String, packageName: String): Boolean = when (source) {
        UpdateSource.GITHUB -> REPO_PATTERN.matches(repo) && !repo.contains("..")
        UpdateSource.FDROID -> repo == "fdroid/$packageName"
        UpdateSource.AURORA_POINTER -> repo.isEmpty()
    }

    fun compileSafeRegex(raw: String): Regex? {
        if (raw.isEmpty() || raw.length > MAX_REGEX_LENGTH) return null
        return try {
            Regex(raw, RegexOption.IGNORE_CASE)
        } catch (_: Exception) {
            null
        }
    }

    fun parseBakedCatalog(
        json: String,
        appVersionCode: Long = Long.MAX_VALUE,
    ): CatalogSnapshot {
        val root = JSONObject(json)
        val schema = root.optInt("schemaVersion", -1)
        require(schema == SCHEMA_VERSION) { "Unsupported catalog schemaVersion=$schema" }
        val revision = root.optInt("revision", 0)
        require(revision >= 1) { "Catalog revision must be >= 1" }
        val arr = root.optJSONArray("apps") ?: JSONArray()
        val parsed = mutableListOf<TrackedApp>()
        val seenIds = mutableSetOf<String>()
        val seenPackages = mutableSetOf<String>()
        var directCount = 0

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val entry = parseFullEntry(obj, appVersionCode) ?: continue
            if (!seenIds.add(entry.id)) continue
            if (!seenPackages.add(entry.packageName)) continue
            if (entry.source != UpdateSource.AURORA_POINTER) {
                if (directCount >= MAX_DIRECT_INSTALL_APPS) continue
                directCount++
            }
            parsed.add(entry)
        }
        return CatalogSnapshot(schemaVersion = schema, revision = revision, apps = parsed)
    }

    /**
     * Applies a remote catalog JSON as a safe overlay on top of [base].
     * Malformed or unsupported individual entries are skipped rather than rejecting the catalog.
     */
    fun mergeCatalogOverlay(
        base: CatalogSnapshot,
        overlayJson: String,
        appVersionCode: Long = Long.MAX_VALUE,
    ): CatalogSnapshot {
        val root = try {
            JSONObject(overlayJson)
        } catch (_: Exception) {
            return base
        }
        val schema = root.optInt("schemaVersion", -1)
        if (schema != SCHEMA_VERSION) return base
        val revision = root.optInt("revision", -1)
        if (revision < base.revision) return base
        val arr = root.optJSONArray("apps") ?: return base

        val byId = LinkedHashMap<String, TrackedApp>(base.apps.size)
        val seenPackages = mutableSetOf<String>()
        for (app in base.apps) {
            byId[app.id] = app
            seenPackages.add(app.packageName)
        }

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (!ID_PATTERN.matches(id)) continue
            val minAppVc = obj.optLong("minAppVersionCode", 0L)
            if (minAppVc > appVersionCode) continue

            val existing = byId[id]
            if (existing != null) {
                val pkgInOverlay = obj.optString("packageName", "").trim()
                if (pkgInOverlay.isNotEmpty() && pkgInOverlay != existing.packageName) continue
                byId[id] = patchExistingEntry(existing, obj)
            } else {
                // Remote overlay may only introduce low-risk Aurora pointer cards.
                val sourceRaw = obj.optString("source", "").trim().uppercase(Locale.ROOT)
                if (sourceRaw != UpdateSource.AURORA_POINTER.name) continue
                val pointer = parseFullEntry(obj, appVersionCode) ?: continue
                if (pointer.source != UpdateSource.AURORA_POINTER) continue
                if (seenPackages.add(pointer.packageName)) {
                    byId[pointer.id] = pointer
                }
            }
        }
        return CatalogSnapshot(schemaVersion = SCHEMA_VERSION, revision = revision, apps = byId.values.toList())
    }

    private fun parseFullEntry(obj: JSONObject, appVersionCode: Long): TrackedApp? {
        val id = obj.optString("id", "").trim()
        if (!ID_PATTERN.matches(id)) return null
        val minAppVc = obj.optLong("minAppVersionCode", 0L)
        if (minAppVc > appVersionCode) return null
        val packageName = obj.optString("packageName", "").trim()
        if (!PACKAGE_PATTERN.matches(packageName) || isReservedPackage(packageName)) return null
        val displayName = obj.optString("displayName", "").trim()
        if (displayName.isEmpty()) return null
        val source = parseSource(obj.optString("source", "")) ?: return null
        val repo = obj.optString("repo", "").trim()
        if (!isValidRepo(source, repo, packageName)) return null

        val regex = if (source == UpdateSource.AURORA_POINTER) {
            Regex("$^")
        } else {
            val rawRegex = obj.optString("assetRegex", "").trim()
            compileSafeRegex(rawRegex) ?: return null
        }

        val minSdk = obj.optInt("minSdk", 24).coerceIn(16, 40)
        val group = parseGroup(obj.optString("group", "OTHER")) ?: UpdateGroup.OTHER
        val tier = parseTier(obj.optString("tier", "TRACK_ONLY")) ?: return null
        val summary = obj.optString("summary", "").trim()
        val disclaimer = obj.optString("disclaimer", "").trim().takeIf { it.isNotEmpty() }
        val conflicts = parseStringList(obj.optJSONArray("conflictsWith")).filter { ID_PATTERN.matches(it) }
        val conflictNote = obj.optString("conflictNote", "").trim().takeIf { it.isNotEmpty() }
        val signers = parseSignerSet(obj.optJSONArray("signerSha256"))
        val paused = obj.optBoolean("paused", false)
        val pausedVersions = parseStringList(obj.optJSONArray("pausedVersions")).toSet()
        val paidApp = obj.optBoolean("paidApp", false)
        val approxSizeMb = obj.optInt("approxSizeMb", 0).coerceIn(0, 10_000)

        return TrackedApp(
            id = id,
            packageName = packageName,
            displayName = displayName,
            repo = repo,
            assetRegex = regex,
            isSelf = false,
            minSdk = minSdk,
            onlyIfInstalled = tier == CatalogTier.TRACK_ONLY,
            source = source,
            group = group,
            tier = tier,
            summary = summary,
            disclaimer = disclaimer,
            conflictsWith = conflicts,
            conflictNote = conflictNote,
            signerSha256 = signers,
            paused = paused,
            pausedVersions = pausedVersions,
            minAppVersionCode = minAppVc,
            paidApp = paidApp,
            approxSizeMb = approxSizeMb,
        )
    }

    private fun patchExistingEntry(existing: TrackedApp, obj: JSONObject): TrackedApp {
        val nextRegex = if (existing.source != UpdateSource.AURORA_POINTER && obj.has("assetRegex")) {
            compileSafeRegex(obj.optString("assetRegex", "").trim()) ?: existing.assetRegex
        } else {
            existing.assetRegex
        }
        val nextDisplay = obj.optString("displayName", "").trim().ifEmpty { existing.displayName }
        val nextSummary = if (obj.has("summary")) obj.optString("summary", "").trim() else existing.summary
        val nextDisclaimer = if (obj.has("disclaimer")) {
            obj.optString("disclaimer", "").trim().takeIf { it.isNotEmpty() }
        } else {
            existing.disclaimer
        }
        val nextTier = if (obj.has("tier")) {
            parseTier(obj.optString("tier", "")) ?: existing.tier
        } else {
            existing.tier
        }
        val nextPaused = if (obj.has("paused")) obj.optBoolean("paused", existing.paused) else existing.paused
        val nextPausedVersions = if (obj.has("pausedVersions")) {
            parseStringList(obj.optJSONArray("pausedVersions")).toSet()
        } else {
            existing.pausedVersions
        }
        val nextConflicts = if (obj.has("conflictsWith")) {
            parseStringList(obj.optJSONArray("conflictsWith")).filter { ID_PATTERN.matches(it) }
        } else {
            existing.conflictsWith
        }
        val nextConflictNote = if (obj.has("conflictNote")) {
            obj.optString("conflictNote", "").trim().takeIf { it.isNotEmpty() }
        } else {
            existing.conflictNote
        }
        val nextPaidApp = if (obj.has("paidApp")) obj.optBoolean("paidApp", existing.paidApp) else existing.paidApp
        val nextApproxSizeMb = if (obj.has("approxSizeMb")) {
            obj.optInt("approxSizeMb", existing.approxSizeMb).coerceIn(0, 10_000)
        } else {
            existing.approxSizeMb
        }
        // Only union additional valid signers; never remove baked-in signers remotely.
        val addedSigners = parseSignerSet(obj.optJSONArray("signerSha256"))
        val mergedSigners = existing.signerSha256 + addedSigners

        return existing.copy(
            displayName = nextDisplay,
            assetRegex = nextRegex,
            onlyIfInstalled = nextTier == CatalogTier.TRACK_ONLY,
            tier = nextTier,
            summary = nextSummary,
            disclaimer = nextDisclaimer,
            conflictsWith = nextConflicts,
            conflictNote = nextConflictNote,
            signerSha256 = mergedSigners,
            paused = nextPaused,
            pausedVersions = nextPausedVersions,
            paidApp = nextPaidApp,
            approxSizeMb = nextApproxSizeMb,
        )
    }

    private fun parseSource(raw: String): UpdateSource? = when (raw.trim().uppercase(Locale.ROOT)) {
        "GITHUB" -> UpdateSource.GITHUB
        "FDROID" -> UpdateSource.FDROID
        "AURORA_POINTER" -> UpdateSource.AURORA_POINTER
        else -> null
    }

    private fun parseGroup(raw: String): UpdateGroup? = when (raw.trim().uppercase(Locale.ROOT)) {
        "RIDE" -> UpdateGroup.RIDE
        "OTHER" -> UpdateGroup.OTHER
        else -> null
    }

    private fun parseTier(raw: String): CatalogTier? = when (raw.trim().uppercase(Locale.ROOT)) {
        "ESSENTIALS" -> CatalogTier.ESSENTIALS
        "TRAINER" -> CatalogTier.TRAINER
        "TRACK_ONLY" -> CatalogTier.TRACK_ONLY
        else -> null
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }

    private fun parseSignerSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val out = linkedSetOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim().lowercase(Locale.ROOT)
            if (SHA256_PATTERN.matches(s)) out.add(s)
        }
        return out
    }

    fun loadBakedSnapshot(context: Context): CatalogSnapshot {
        val versionCode = currentAppVersionCode(context)
        return try {
            val json = context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
            parseBakedCatalog(json, versionCode)
        } catch (_: Exception) {
            CatalogSnapshot(
                schemaVersion = SCHEMA_VERSION,
                revision = 1,
                apps = AppUpdateEngine.defaultTrackedApps.filterNot { it.isSelf },
            )
        }
    }

    /**
     * Returns the full active catalog (baked-in + validated cached overlay + hardcoded self entry).
     * Never performs network I/O.
     */
    fun loadEffectiveApps(context: Context, prefs: StudioPreferences): List<TrackedApp> {
        val versionCode = currentAppVersionCode(context)
        val baked = loadBakedSnapshot(context)
        val cached = prefs.cachedCatalogJson
        val merged = if (!cached.isNullOrBlank()) {
            mergeCatalogOverlay(baked, cached, versionCode)
        } else {
            baked
        }
        val apps = merged.apps.filterNot { isReservedPackage(it.packageName) }
        return apps + bikeStudioSelfApp
    }

    /**
     * Resolves a single app from the effective catalog (baked-in + validated cached overlay)
     * so all install paths (Get Apps and Music setup) honor remote pauses, regex fixes, and signers.
     */
    fun resolveApp(context: Context, prefs: StudioPreferences, packageName: String): TrackedApp? =
        loadEffectiveApps(context, prefs).firstOrNull { it.packageName == packageName }

    /**
     * Validates that a remote catalog payload has the right schema version, non-regressing
     * revision, and an actual JSON `apps` array before persisting it to preferences.
     */
    fun isValidRemoteCatalogPayload(body: String, minRevision: Int): Boolean = try {
        val root = JSONObject(body)
        root.optInt("schemaVersion", -1) == SCHEMA_VERSION &&
            root.optInt("revision", -1) >= minRevision &&
            root.optJSONArray("apps") != null
    } catch (_: Exception) {
        false
    }

    /**
     * Refreshes the optional remote catalog overlay from the dedicated `catalog` branch.
     * Bounded to 3s connect/read and 64 KB body; silently no-ops when offline or 404.
     */
    fun refreshRemoteCatalogIfStale(
        context: Context,
        prefs: StudioPreferences,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val last = prefs.lastCatalogFetchMs
        val delta = nowMs - last
        if (!force && last > 0L && delta in 0L until REMOTE_REFRESH_TTL_MS) {
            return false
        }
        val baked = loadBakedSnapshot(context)
        val versionCode = currentAppVersionCode(context)
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(REMOTE_CATALOG_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_000
                readTimeout = 3_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                prefs.cachedCatalogEtag?.let { setRequestProperty("If-None-Match", it) }
            }
            when (conn.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val body = readBoundedUtf8(conn, MAX_REMOTE_BYTES) ?: return false
                    if (isValidRemoteCatalogPayload(body, baked.revision)) {
                        mergeCatalogOverlay(baked, body, versionCode)
                        prefs.saveCatalogCache(conn.getHeaderField("ETag"), body, nowMs)
                        true
                    } else {
                        false
                    }
                }
                HttpURLConnection.HTTP_NOT_MODIFIED -> {
                    prefs.lastCatalogFetchMs = nowMs
                    false
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun readBoundedUtf8(conn: HttpURLConnection, maxBytes: Int): String? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        conn.inputStream.use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > maxBytes) return null
                out.write(buf, 0, n)
            }
        }
        return out.toString("UTF-8")
    }

    private fun currentAppVersionCode(context: Context): Long = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    } catch (_: Exception) {
        Long.MAX_VALUE
    }
}
