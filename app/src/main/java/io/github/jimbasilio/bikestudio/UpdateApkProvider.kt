package io.github.jimbasilio.bikestudio

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/**
 * Read-only ContentProvider that hands a SHA-256 and signature-verified Bike Studio self-update
 * APK to Android's package installer via ACTION_VIEW without requiring AndroidX FileProvider.
 */
class UpdateApkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? =
        if (resolveFromUri(uri) != null) APK_MIME_TYPE else null

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val file = resolveFromUri(uri) ?: return null
        val cols = projection?.takeIf { it.isNotEmpty() } ?: DEFAULT_PROJECTION
        val cursor = MatrixCursor(cols, 1)
        val row = Array<Any?>(cols.size) { idx ->
            when (cols[idx]) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") {
            throw SecurityException("Read-only provider: mode '$mode' is not allowed.")
        }
        val file = resolveFromUri(uri) ?: throw FileNotFoundException("APK not found for $uri")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Read-only provider")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Read-only provider")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("Read-only provider")

    private fun resolveFromUri(uri: Uri): File? {
        val ctx = context ?: return null
        if (uri.authority != authorityFor(ctx)) return null
        val segments = uri.pathSegments
        if (segments.size != 1) return null
        return resolveApkFile(ctx.cacheDir, segments[0])
    }

    companion object {
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val SELF_UPDATE_DIR = "self-updates"
        private val SAFE_APK_NAME_REGEX = Regex("^[A-Za-z0-9._-]+\\.apk$")
        private val DEFAULT_PROJECTION = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)

        fun authorityFor(context: Context): String = "${context.packageName}.apkprovider"

        fun uriFor(context: Context, fileName: String): Uri =
            Uri.Builder()
                .scheme("content")
                .authority(authorityFor(context))
                .appendPath(fileName)
                .build()

        fun isValidApkFileName(fileName: String?): Boolean {
            if (fileName.isNullOrBlank()) return false
            if (fileName.contains("..")) return false
            return SAFE_APK_NAME_REGEX.matches(fileName)
        }

        fun resolveApkFile(cacheDir: File, fileName: String?): File? {
            if (!isValidApkFileName(fileName)) return null
            val dir = File(cacheDir, SELF_UPDATE_DIR).canonicalFile
            val candidate = File(dir, fileName!!).canonicalFile
            if (candidate.parentFile != dir) return null
            return candidate.takeIf { it.isFile }
        }

        /**
         * Moves or copies an already-verified APK into the dedicated self-update directory
         * with a unique name and marks it read-only before handing its content URI to Android.
         */
        fun stageVerifiedSelfUpdateApk(context: Context, verifiedFile: File, versionLabel: String): File {
            val dir = File(context.cacheDir, SELF_UPDATE_DIR).apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }

            val safeVer = versionLabel.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "update" }
            val nonce = UUID.randomUUID().toString().substring(0, 8)
            val staged = File(dir, "bike-studio-$safeVer-$nonce.apk")
            if (!verifiedFile.renameTo(staged)) {
                verifiedFile.copyTo(staged, overwrite = true)
                verifiedFile.delete()
            }
            staged.setReadOnly()
            return staged
        }

        fun cleanupStagedSelfUpdates(context: Context) {
            val dir = File(context.cacheDir, SELF_UPDATE_DIR)
            dir.listFiles()?.forEach { file ->
                file.setWritable(true)
                file.delete()
            }
        }
    }
}
