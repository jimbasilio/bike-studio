package io.github.jimbasilio.bikestudio

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import javax.net.ssl.SSLException

sealed class InstallProgress {
    object Idle : InstallProgress()
    data class Downloading(
        val packageName: String,
        val displayName: String,
        val version: String,
        val bytesRead: Long,
        val totalBytes: Long,
        val queueIndex: Int,
        val queueTotal: Int,
    ) : InstallProgress()

    data class Staging(
        val packageName: String,
        val displayName: String,
        val version: String,
    ) : InstallProgress()

    data class AwaitingConfirmation(
        val packageName: String,
        val displayName: String,
        val version: String,
    ) : InstallProgress()

    data class Succeeded(
        val packageName: String,
        val displayName: String,
        val version: String,
        val packageSnapshot: PackageSnapshot? = null,
        val isUpdate: Boolean = true,
    ) : InstallProgress()

    data class Failed(
        val packageName: String,
        val displayName: String,
        val message: String,
        val cancelled: Boolean = false,
        val packageSnapshot: PackageSnapshot? = null,
        val isUpdate: Boolean = true,
    ) : InstallProgress()
}

data class PackageSnapshot(
    val versionCode: Long,
    val lastUpdateTime: Long,
)

class ApkInstaller(
    private val context: Context,
    private val prefs: StudioPreferences,
    private val onStateChanged: (InstallProgress) -> Unit,
    private val onBatchComplete: () -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val stateLock = Any()
    private val installerId = UUID.randomUUID().toString()
    private val queue = ArrayDeque<AppUpdateStatus>()
    @Volatile
    private var activeItem: AppUpdateStatus? = null
    private var activeFile: File? = null
    private var activeSessionId: Int = PackageInstaller.SessionInfo.INVALID_ID
    private var confirmedSessionId: Int = PackageInstaller.SessionInfo.INVALID_ID
    private var selfUpdateHandoffActive = false
    private var queueTotal = 0
    private var queueIndex = 0

    @Volatile
    var currentState: InstallProgress = InstallProgress.Idle
        private set

    init {
        executor.execute {
            if (activeItem == null) {
                File(context.cacheDir, "updates").listFiles()?.forEach { it.delete() }
            }
        }
    }

    fun isBusy(): Boolean = activeItem != null

    /**
     * Clears any terminal install banner ([InstallProgress.Failed] or [InstallProgress.Succeeded])
     * when no install is currently active. Returns true if state changed back to [InstallProgress.Idle].
     */
    fun clearTerminalState(): Boolean = synchronized(stateLock) {
        if (isBusy()) return@synchronized false
        val state = currentState
        if (state is InstallProgress.Succeeded || state is InstallProgress.Failed) {
            currentState = InstallProgress.Idle
            true
        } else {
            false
        }
    }

    /**
     * Clears an active ACTION_VIEW self-update handoff if the rider cancelled Android's
     * installer prompt and returned to Bike Studio without replacing the process.
     */
    fun clearSelfUpdateHandoffOnResume(): Boolean = synchronized(stateLock) {
        if (!selfUpdateHandoffActive) return@synchronized false
        selfUpdateHandoffActive = false
        if (!isBusy() && currentState is InstallProgress.AwaitingConfirmation) {
            currentState = InstallProgress.Idle
        }
        prefs.clearPendingSelfUpdate()
        true
    }

    /**
     * Clears a stale terminal banner if the target package was installed, uninstalled, or updated
     * outside this install attempt (for example, uninstalling an app after a signing-key mismatch).
     */
    fun reconcilePackageState(): Boolean {
        if (isBusy()) return false
        val state = currentState
        val pkg = when (state) {
            is InstallProgress.Succeeded -> state.packageName
            is InstallProgress.Failed -> state.packageName
            else -> return false
        }
        val currentSnapshot = readPackageSnapshot(pkg)
        if (!shouldClearTerminalState(state, currentSnapshot)) return false
        return synchronized(stateLock) {
            if (!isBusy() && currentState === state) {
                currentState = InstallProgress.Idle
                true
            } else {
                false
            }
        }
    }

    fun canRequestPackageInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            // Android 7 (API 24–25) uses the global Security -> Unknown sources setting instead of a per-app toggle.
            @Suppress("DEPRECATION")
            Settings.Secure.getInt(context.contentResolver, Settings.Secure.INSTALL_NON_MARKET_APPS, 0) == 1
        }

    fun unknownSourcesSettingsIntent(): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun startSingle(status: AppUpdateStatus) {
        if (isBusy() || !status.isActionable || status.isUnsupported || !status.app.isSupportedOn(Build.VERSION.SDK_INT)) return
        queue.clear()
        queue.addLast(status)
        queueTotal = 1
        queueIndex = 0
        startNextInQueue()
    }

    fun startBatch(statuses: List<AppUpdateStatus>) {
        if (isBusy()) return
        val eligible = statuses.filter { !it.isUnsupported && it.app.isSupportedOn(Build.VERSION.SDK_INT) }
        val ordered = AppUpdateEngine.orderForBatchUpgrade(eligible)
        if (ordered.isEmpty()) return
        queue.clear()
        ordered.forEach { queue.addLast(it) }
        queueTotal = ordered.size
        queueIndex = 0
        startNextInQueue()
    }

    private fun startNextInQueue() {
        val next = queue.removeFirstOrNull()
        if (next == null) {
            activeItem = null
            activeFile = null
            queueTotal = 0
            queueIndex = 0
            mainHandler.post { onBatchComplete() }
            return
        }
        val release = next.latestRelease
        val url = release?.apkDownloadUrl
        if (release == null || url == null || !AppUpdateEngine.isAllowedDownloadUrl(url, next.app.source, next.app.packageName)) {
            activeItem = null
            queue.clear()
            emit(
                InstallProgress.Failed(
                    packageName = next.app.packageName,
                    displayName = next.app.displayName,
                    message = "No compatible update file was found for this release.",
                    packageSnapshot = readPackageSnapshot(next.app.packageName),
                    isUpdate = next.isInstalled,
                ),
            )
            return
        }

        activeItem = next
        queueIndex += 1
        val currentIdx = queueIndex
        val currentTotal = queueTotal
        val versionLabel = AppUpdateEngine.formatVersionLabel(release.tagName)

        emit(
            InstallProgress.Downloading(
                packageName = next.app.packageName,
                displayName = next.app.displayName,
                version = versionLabel,
                bytesRead = 0L,
                totalBytes = release.apkSizeBytes,
                queueIndex = currentIdx,
                queueTotal = currentTotal,
            ),
        )

        executor.execute {
            try {
                val apkFile = downloadApk(
                    downloadUrl = url,
                    expectedSize = release.apkSizeBytes,
                    fileName = "${next.app.packageName}-${release.tagName}.apk",
                    source = next.app.source,
                    packageName = next.app.packageName,
                    displayName = next.app.displayName,
                ) { read, total ->
                    emit(
                        InstallProgress.Downloading(
                            packageName = next.app.packageName,
                            displayName = next.app.displayName,
                            version = versionLabel,
                            bytesRead = read,
                            totalBytes = total,
                            queueIndex = currentIdx,
                            queueTotal = currentTotal,
                        ),
                    )
                }
                activeFile = apkFile
                emit(InstallProgress.Staging(next.app.packageName, next.app.displayName, versionLabel))
                verifyChecksum(apkFile, release.apkSha256, next.app.displayName)
                verifyDownloadedApk(apkFile, next.app.packageName, next.app.displayName, next.app.signerSha256)
                if (next.app.packageName == context.packageName) {
                    launchSelfUpdateInstaller(apkFile, next.app.packageName, next.app.displayName, versionLabel)
                } else {
                    commitPackageSession(apkFile, next.app.packageName, versionLabel)
                }
            } catch (ex: Exception) {
                activeFile?.delete()
                activeFile = null
                activeItem = null
                queue.clear()
                emit(
                    InstallProgress.Failed(
                        packageName = next.app.packageName,
                        displayName = next.app.displayName,
                        message = describeDownloadFailure(ex),
                        packageSnapshot = readPackageSnapshot(next.app.packageName),
                        isUpdate = next.isInstalled,
                    ),
                )
            }
        }
    }

    fun handleInstallBroadcast(activity: Activity, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val receivedInstallerId = intent.getStringExtra(EXTRA_INSTALLER_ID)
        val receivedSessionId = intent.getIntExtra(
            PackageInstaller.EXTRA_SESSION_ID,
            PackageInstaller.SessionInfo.INVALID_ID,
        )
        val shouldHandle = synchronized(stateLock) {
            val allowed = shouldHandleInstallBroadcast(
                expectedInstallerId = installerId,
                receivedInstallerId = receivedInstallerId,
                activeSessionId = activeSessionId,
                receivedSessionId = receivedSessionId,
                confirmedSessionId = confirmedSessionId,
                status = status,
            )
            if (allowed && status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                confirmedSessionId = activeSessionId
            }
            allowed
        }
        if (!shouldHandle) return

        val pkg = intent.getStringExtra(EXTRA_TARGET_PACKAGE) ?: activeItem?.app?.packageName ?: return
        val version = intent.getStringExtra(EXTRA_TARGET_VERSION) ?: ""
        val displayName = activeItem?.app?.displayName
            ?: AppUpdateEngine.defaultTrackedApps.firstOrNull { it.packageName == pkg }?.displayName
            ?: pkg

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmIntent = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirmIntent != null) {
                    emit(InstallProgress.AwaitingConfirmation(pkg, displayName, version))
                    try {
                        stripGrantUriFlags(confirmIntent)
                        activity.startActivity(confirmIntent)
                    } catch (ex: Exception) {
                        finishWithFailure(pkg, displayName, "Couldn't open Android installer: ${ex.message}")
                    }
                } else {
                    finishWithFailure(pkg, displayName, "Android installer did not return a confirmation screen.")
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                val wasUpdate = activeItem?.isInstalled ?: true
                clearActiveSession()
                activeFile?.delete()
                activeFile = null
                activeItem = null
                emit(
                    InstallProgress.Succeeded(
                        packageName = pkg,
                        displayName = displayName,
                        version = version,
                        packageSnapshot = readPackageSnapshot(pkg),
                        isUpdate = wasUpdate,
                    ),
                )
                if (queue.isNotEmpty()) {
                    mainHandler.postDelayed({ startNextInQueue() }, 500L)
                } else {
                    mainHandler.post { onBatchComplete() }
                }
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                val wasUpdate = activeItem?.isInstalled ?: true
                clearActiveSession()
                activeFile?.delete()
                activeFile = null
                activeItem = null
                queue.clear()
                emit(
                    InstallProgress.Failed(
                        packageName = pkg,
                        displayName = displayName,
                        message = "Install cancelled.",
                        cancelled = true,
                        packageSnapshot = readPackageSnapshot(pkg),
                        isUpdate = wasUpdate,
                    ),
                )
            }

            else -> {
                val rawMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                finishWithFailure(pkg, displayName, explainInstallFailure(status, rawMsg, displayName))
            }
        }
    }

    private fun finishWithFailure(pkg: String, displayName: String, message: String) {
        val wasUpdate = activeItem?.isInstalled ?: true
        clearActiveSession()
        activeFile?.delete()
        activeFile = null
        activeItem = null
        queue.clear()
        emit(
            InstallProgress.Failed(
                packageName = pkg,
                displayName = displayName,
                message = message,
                packageSnapshot = readPackageSnapshot(pkg),
                isUpdate = wasUpdate,
            ),
        )
    }

    private fun clearActiveSession() {
        synchronized(stateLock) {
            activeSessionId = PackageInstaller.SessionInfo.INVALID_ID
            confirmedSessionId = PackageInstaller.SessionInfo.INVALID_ID
        }
        prefs.clearPendingSelfUpdate()
    }

    private fun downloadApk(
        downloadUrl: String,
        expectedSize: Long,
        fileName: String,
        source: UpdateSource,
        packageName: String,
        displayName: String,
        onProgress: (Long, Long) -> Unit,
    ): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean previous cached APKs so cache stays tiny.
        dir.listFiles()?.forEach { it.delete() }
        checkStorageBeforeDownload(dir, expectedSize, displayName)

        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val tempFile = File(dir, "$safeName.part")
        val finalFile = File(dir, safeName)

        var currentUrl = downloadUrl
        var hops = 0
        var conn: HttpURLConnection? = null
        try {
            while (true) {
                if (!AppUpdateEngine.isAllowedDownloadUrl(currentUrl, source, packageName)) {
                    throw SecurityException("Blocked untrusted download link.")
                }
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "BikeStudio-Updater/2.0")
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect missing Location header.")
                    conn.disconnect()
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    hops += 1
                    if (hops > 5) throw IllegalStateException("Download redirected too many times — please try again.")
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("Download failed — check Wi-Fi and try again.")
                }
                break
            }

            val connection = conn ?: throw IllegalStateException("Couldn't connect to download the update.")
            val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: expectedSize
            if (totalBytes > expectedSize) {
                checkStorageBeforeDownload(dir, totalBytes, displayName)
            }
            var bytesRead = 0L
            var lastReportMs = 0L

            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        bytesRead += n
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 120L || bytesRead == totalBytes) {
                            lastReportMs = now
                            onProgress(bytesRead, totalBytes)
                        }
                    }
                    output.flush()
                }
            }
            if (bytesRead <= 0L) {
                throw IllegalStateException("Downloaded update file was empty — please try again.")
            }
            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                throw IllegalStateException("Could not save downloaded update — check free storage.")
            }
            return finalFile
        } finally {
            conn?.disconnect()
            if (tempFile.exists()) tempFile.delete()
        }
    }

    private fun checkStorageBeforeDownload(dir: File, expectedSizeBytes: Long, displayName: String) {
        val available = BikeHealth.availableDataBytes().takeIf { it >= 0L } ?: try {
            StatFs(dir.path).availableBytes
        } catch (_: Exception) {
            return
        }
        if (!hasEnoughStorageForDownload(available, expectedSizeBytes)) {
            throw IllegalStateException(
                formatStorageShortfall(
                    displayName = displayName,
                    availableBytes = available,
                    expectedSizeBytes = expectedSizeBytes,
                ),
            )
        }
    }

    /**
     * Verifies the downloaded APK's package ID, minimum Android version, pinned catalog signers
     * (when configured), and signing-certificate SHA-256 continuity for updates before staging
     * into Android's PackageInstaller.
     */
    private fun verifyDownloadedApk(
        apkFile: File,
        expectedPackageName: String,
        displayName: String,
        expectedSigners: Set<String> = emptySet(),
    ) {
        val pm = context.packageManager
        val archiveInfo = readArchivePackageInfo(pm, apkFile.absolutePath)
            ?: throw IllegalStateException("Downloaded $displayName update file is unreadable — please try again.")

        if (archiveInfo.packageName != expectedPackageName) {
            throw SecurityException(
                "Downloaded file did not match $displayName — install cancelled for safety.",
            )
        }

        val minSdk = archiveInfo.applicationInfo?.minSdkVersion ?: 0
        if (minSdk > Build.VERSION.SDK_INT) {
            throw IllegalStateException(
                "$displayName needs a newer Android version than this tablet runs.",
            )
        }

        val candidateDigests = extractSigningDigests(archiveInfo)
        if (expectedSigners.isNotEmpty() && candidateDigests.isNotEmpty() && candidateDigests.none { it in expectedSigners }) {
            throw SecurityException(
                "$displayName failed a signature check — install cancelled for safety.",
            )
        }

        val installedInfo = readInstalledPackageInfo(pm, expectedPackageName) ?: return
        val installedDigests = extractSigningDigests(installedInfo)
        if (!signaturesMatch(installedDigests, candidateDigests)) {
            throw SecurityException(
                "$displayName was installed from another source (signed differently). Update it there instead.",
            )
        }
        val installedCode = versionCodeOf(installedInfo)
        val candidateCode = versionCodeOf(archiveInfo)
        if (installedCode > 0L && candidateCode > 0L && candidateCode < installedCode) {
            throw IllegalStateException(
                "This $displayName update is older than the version already installed.",
            )
        }
    }

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun verifyChecksum(apkFile: File, expectedSha256: String?, displayName: String) {
        if (expectedSha256 == null) return
        val digest = MessageDigest.getInstance("SHA-256")
        apkFile.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expectedSha256) {
            throw SecurityException("The $displayName download was damaged or incomplete. Please try again.")
        }
    }

    private fun readArchivePackageInfo(pm: PackageManager, apkPath: String): PackageInfo? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
        }
    } catch (_: Exception) {
        null
    }

    private fun readInstalledPackageInfo(pm: PackageManager, pkg: String): PackageInfo? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: Exception) {
        null
    }

    private fun extractSigningDigests(info: PackageInfo): Set<String> {
        val sigs: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            when {
                signingInfo == null -> emptyArray()
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures ?: emptyArray()
        }
        return sigs.map { sha256Hex(it.toByteArray()) }.toSet()
    }

    /**
     * Hands a verified Bike Studio self-update APK to Android's standalone package installer
     * via ACTION_VIEW so the installer stays on screen ("Installing..." -> "App installed [Open]")
     * instead of dropping back to whichever app was previously open when our process is killed.
     */
    private fun launchSelfUpdateInstaller(
        apkFile: File,
        expectedPackageName: String,
        displayName: String,
        versionLabel: String,
    ) {
        val staged = UpdateApkProvider.stageVerifiedSelfUpdateApk(context, apkFile, versionLabel)
        val apkUri = UpdateApkProvider.uriFor(context, staged.name)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, UpdateApkProvider.APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (installIntent.resolveActivity(context.packageManager) == null) {
            // Defensive fallback if the ROM has no ACTION_VIEW APK installer.
            commitPackageSession(staged, expectedPackageName, versionLabel)
            return
        }
        val selfNonce = UUID.randomUUID().toString()
        prefs.savePendingSelfUpdate(selfNonce, PackageInstaller.SessionInfo.INVALID_ID, versionLabel)
        activeFile = null
        activeItem = null
        queue.clear()
        emit(InstallProgress.AwaitingConfirmation(expectedPackageName, displayName, versionLabel))
        mainHandler.post {
            try {
                context.startActivity(installIntent)
                synchronized(stateLock) {
                    selfUpdateHandoffActive = true
                }
            } catch (ex: Exception) {
                prefs.clearPendingSelfUpdate()
                UpdateApkProvider.cleanupStagedSelfUpdates(context)
                synchronized(stateLock) {
                    selfUpdateHandoffActive = false
                }
                emit(
                    InstallProgress.Failed(
                        packageName = expectedPackageName,
                        displayName = displayName,
                        message = "Couldn't open Android installer: ${ex.message}",
                        packageSnapshot = readPackageSnapshot(expectedPackageName),
                        isUpdate = true,
                    ),
                )
            }
        }
    }

    private fun commitPackageSession(apkFile: File, expectedPackageName: String, versionLabel: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(expectedPackageName)
            setSize(apkFile.length())
        }
        val sessionId = installer.createSession(params)
        synchronized(stateLock) {
            activeSessionId = sessionId
            confirmedSessionId = PackageInstaller.SessionInfo.INVALID_ID
        }
        var session: PackageInstaller.Session? = null
        try {
            session = installer.openSession(sessionId)
            FileInputStream(apkFile).use { input ->
                session.openWrite("base.apk", 0L, apkFile.length()).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    session.fsync(out)
                }
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pending = if (expectedPackageName == context.packageName) {
                // Self-updates kill this process mid-install, so a dynamic BroadcastReceiver dies
                // before STATUS_SUCCESS. Use a HOME-matching activity PendingIntent so system_server
                // relaunches Bike Studio into the existing HOME task once dexopt finishes.
                val selfNonce = UUID.randomUUID().toString()
                prefs.savePendingSelfUpdate(selfNonce, sessionId, versionLabel)
                val selfIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    setPackage(context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(EXTRA_SELF_INSTALL_RESULT, true)
                    putExtra(EXTRA_SELF_UPDATE_NONCE, selfNonce)
                    putExtra(EXTRA_INSTALLER_ID, installerId)
                    putExtra(EXTRA_TARGET_PACKAGE, expectedPackageName)
                    putExtra(EXTRA_TARGET_VERSION, versionLabel)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val opts = ActivityOptions.makeBasic()
                        .setPendingIntentCreatorBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                        )
                        .toBundle()
                    PendingIntent.getActivity(context, sessionId, selfIntent, flags, opts)
                } else {
                    PendingIntent.getActivity(context, sessionId, selfIntent, flags)
                }
            } else {
                val resultIntent = Intent(ACTION_INSTALL_RESULT).apply {
                    setPackage(context.packageName)
                    putExtra(EXTRA_INSTALLER_ID, installerId)
                    putExtra(EXTRA_TARGET_PACKAGE, expectedPackageName)
                    putExtra(EXTRA_TARGET_VERSION, versionLabel)
                }
                PendingIntent.getBroadcast(context, sessionId, resultIntent, flags)
            }
            session.commit(pending.intentSender)
        } catch (ex: Exception) {
            clearActiveSession()
            try {
                session?.abandon()
            } catch (_: Exception) {
            }
            throw ex
        } finally {
            try {
                session?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun readPackageSnapshot(pkg: String): PackageSnapshot? = try {
        val info = context.packageManager.getPackageInfo(pkg, 0)
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        PackageSnapshot(versionCode = versionCode, lastUpdateTime = info.lastUpdateTime)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: Exception) {
        null
    }

    private fun emit(progress: InstallProgress) {
        synchronized(stateLock) {
            currentState = progress
        }
        mainHandler.post { onStateChanged(progress) }
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    companion object {
        /** Network and storage errors carry technical text, so put those in the rider's words. */
        fun describeDownloadFailure(ex: Exception): String = when {
            ex is SSLException -> "Couldn't connect securely. Check the tablet's date and time, then try again."
            ex is IOException && ex.message.orEmpty().contains("ENOSPC") ->
                "There isn't enough free storage. Remove an app you don't use, then try again."
            ex is IOException -> "The download stopped. Check Wi-Fi and try again."
            else -> ex.message ?: "Download or install setup failed."
        }

        const val ACTION_INSTALL_RESULT = "io.github.jimbasilio.bikestudio.ACTION_INSTALL_RESULT"
        const val EXTRA_SELF_INSTALL_RESULT = "self_install_result"
        const val EXTRA_SELF_UPDATE_NONCE = "self_update_nonce"
        private const val EXTRA_INSTALLER_ID = "installer_id"
        const val EXTRA_TARGET_PACKAGE = "target_package"
        const val EXTRA_TARGET_VERSION = "target_version"

        fun stripGrantUriFlags(intent: Intent) {
            intent.flags = intent.flags and (
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                ).inv()
        }

        fun isSelfInstallResultIntent(intent: Intent?): Boolean {
            if (intent == null) return false
            if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return false
            return intent.getBooleanExtra(EXTRA_SELF_INSTALL_RESULT, false)
        }

        fun clearSelfInstallResultExtras(intent: Intent) {
            intent.removeExtra(EXTRA_SELF_INSTALL_RESULT)
            intent.removeExtra(EXTRA_SELF_UPDATE_NONCE)
            intent.removeExtra(EXTRA_INSTALLER_ID)
            intent.removeExtra(EXTRA_TARGET_PACKAGE)
            intent.removeExtra(EXTRA_TARGET_VERSION)
            intent.removeExtra(PackageInstaller.EXTRA_STATUS)
            intent.removeExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
            intent.removeExtra(PackageInstaller.EXTRA_SESSION_ID)
            intent.removeExtra(Intent.EXTRA_INTENT)
        }

        fun isValidSelfUpdateColdStart(
            expectedNonce: String?,
            receivedNonce: String?,
            expectedSessionId: Int,
            receivedSessionId: Int,
        ): Boolean {
            if (expectedNonce.isNullOrBlank() || receivedNonce != expectedNonce) return false
            if (expectedSessionId == PackageInstaller.SessionInfo.INVALID_ID) return false
            if (receivedSessionId != PackageInstaller.SessionInfo.INVALID_ID && receivedSessionId != expectedSessionId) {
                return false
            }
            return true
        }

        fun formatSelfUpdateToast(
            status: Int,
            targetPackage: String?,
            selfPackage: String,
            version: String?,
        ): String? {
            if (status != PackageInstaller.STATUS_SUCCESS) return null
            if (targetPackage != selfPackage) return null
            val cleanVer = version?.trim().orEmpty()
            return if (cleanVer.isNotEmpty()) {
                "Bike Studio updated to $cleanVer"
            } else {
                "Bike Studio updated"
            }
        }

        const val STORAGE_SAFETY_FLOOR_MB = 500L
        const val MIN_STAGING_HEADROOM_MB = 150L
        private const val STORAGE_SAFETY_FLOOR_BYTES = STORAGE_SAFETY_FLOOR_MB * AppUpdateEngine.BYTES_PER_MB
        private const val MIN_STAGING_HEADROOM_BYTES = MIN_STAGING_HEADROOM_MB * AppUpdateEngine.BYTES_PER_MB

        fun requiredFreeBytesForDownload(expectedSizeBytes: Long): Long {
            val staging = maxOf(expectedSizeBytes.coerceAtLeast(0L) * 2L, MIN_STAGING_HEADROOM_BYTES)
            return STORAGE_SAFETY_FLOOR_BYTES + staging
        }

        fun requiredFreeBytesForApprox(approxSizeMb: Int): Long =
            requiredFreeBytesForDownload(approxSizeMb.toLong().coerceAtLeast(0L) * AppUpdateEngine.BYTES_PER_MB)

        fun requiredFreeMbForDownload(expectedSizeBytes: Long): Long {
            val bytes = requiredFreeBytesForDownload(expectedSizeBytes)
            val mb = AppUpdateEngine.BYTES_PER_MB
            return (bytes + (mb - 1L)) / mb
        }

        fun requiredFreeMbForApprox(approxSizeMb: Int): Long =
            STORAGE_SAFETY_FLOOR_MB + maxOf(approxSizeMb.toLong().coerceAtLeast(0L) * 2L, MIN_STAGING_HEADROOM_MB)

        fun hasEnoughStorageForDownload(availableBytes: Long, expectedSizeBytes: Long): Boolean =
            availableBytes >= requiredFreeBytesForDownload(expectedSizeBytes)

        /** Returns how many additional MB must be freed to satisfy the storage guard, or 0 if enough space is free. */
        fun shortfallMbForDownload(availableBytes: Long, expectedSizeBytes: Long): Long {
            val deficit = requiredFreeBytesForDownload(expectedSizeBytes) - availableBytes.coerceAtLeast(0L)
            if (deficit <= 0L) return 0L
            val mb = AppUpdateEngine.BYTES_PER_MB
            return ((deficit + (mb - 1L)) / mb).coerceAtLeast(1L)
        }

        fun shortfallMbForApprox(availableBytes: Long, approxSizeMb: Int): Long =
            shortfallMbForDownload(
                availableBytes = availableBytes,
                expectedSizeBytes = approxSizeMb.toLong().coerceAtLeast(0L) * AppUpdateEngine.BYTES_PER_MB,
            )

        /** Only allow system uninstall prompts for non-system, non-reserved, non-self apps. */
        fun canOfferUninstall(
            packageName: String,
            selfPackage: String,
            isSystemApp: Boolean = false,
            appInfo: ApplicationInfo? = null,
        ): Boolean {
            val pkg = packageName.trim()
            if (pkg.isEmpty() || pkg == selfPackage || isSystemApp) return false
            if (appInfo != null) {
                val flags = appInfo.flags
                if ((flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                ) {
                    return false
                }
            }
            return !CatalogStore.isReservedPackage(pkg)
        }

        fun formatStorageShortfall(
            displayName: String,
            availableBytes: Long,
            expectedSizeBytes: Long = 0L,
            approxSizeMb: Int = 0,
        ): String {
            val useApprox = expectedSizeBytes <= 0L && approxSizeMb > 0
            val neededMb = if (useApprox) {
                requiredFreeMbForApprox(approxSizeMb)
            } else {
                requiredFreeMbForDownload(expectedSizeBytes)
            }
            val availMb = availableBytes.coerceAtLeast(0L) / AppUpdateEngine.BYTES_PER_MB
            val prefix = if (useApprox) "~" else ""
            return "Not enough free storage for $displayName (needs $prefix${BikeHealth.formatMb(neededMb)} free  ·  you have ${BikeHealth.formatMb(availMb)}). Remove an app or free up space, then try again."
        }

        fun readInstalledSigningDigests(pm: PackageManager, pkg: String): Set<String> {
            val info = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                }
            } catch (_: Exception) {
                return emptySet()
            }
            val sigs: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = info.signingInfo
                when {
                    signingInfo == null -> emptyArray()
                    signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                    else -> signingInfo.signingCertificateHistory
                }
            } else {
                @Suppress("DEPRECATION")
                info.signatures ?: emptyArray()
            }
            return sigs.map { sha256Hex(it.toByteArray()) }.toSet()
        }

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /**
         * Returns true when both digest sets are non-empty and share at least one signing cert,
         * or when Android could not read archive signatures (defers to PackageInstaller).
         */
        fun signaturesMatch(installedDigests: Set<String>, candidateDigests: Set<String>): Boolean {
            if (installedDigests.isEmpty() || candidateDigests.isEmpty()) return true
            return installedDigests.any { it in candidateDigests }
        }

        fun shouldClearTerminalState(state: InstallProgress, currentSnapshot: PackageSnapshot?): Boolean =
            when (state) {
                is InstallProgress.Succeeded -> state.packageSnapshot != currentSnapshot
                is InstallProgress.Failed -> state.packageSnapshot != currentSnapshot
                else -> false
            }

        /**
         * Ensures only the [ApkInstaller] instance that committed [activeSessionId] handles its
         * install broadcasts, and prevents duplicate confirmation prompts for the same session.
         */
        fun shouldHandleInstallBroadcast(
            expectedInstallerId: String,
            receivedInstallerId: String?,
            activeSessionId: Int,
            receivedSessionId: Int,
            confirmedSessionId: Int,
            status: Int,
        ): Boolean {
            if (receivedInstallerId != expectedInstallerId) return false
            if (activeSessionId == PackageInstaller.SessionInfo.INVALID_ID) return false
            if (receivedSessionId != PackageInstaller.SessionInfo.INVALID_ID && receivedSessionId != activeSessionId) {
                return false
            }
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirmedSessionId == activeSessionId) {
                return false
            }
            return true
        }

        fun explainInstallFailure(status: Int, rawMessage: String, displayName: String): String {
            val upper = rawMessage.uppercase()
            return when {
                status == PackageInstaller.STATUS_FAILURE_CONFLICT ||
                    upper.contains("UPDATE_INCOMPATIBLE") ||
                    upper.contains("SIGNATURES") ->
                    "$displayName was installed from another source (signed differently). Update it there instead."
                upper.contains("VERSION_DOWNGRADE") ->
                    "This $displayName update is older than the version already installed."
                status == PackageInstaller.STATUS_FAILURE_STORAGE ->
                    "Not enough free storage on the tablet to install $displayName."
                status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                    "This update isn't compatible with this tablet's Android version."
                status == PackageInstaller.STATUS_FAILURE_BLOCKED ->
                    "Android blocked the installation. Check 'Install unknown apps' permission."
                rawMessage.isNotBlank() ->
                    "Install failed: $rawMessage"
                else ->
                    "Install failed (status $status)."
            }
        }
    }
}
