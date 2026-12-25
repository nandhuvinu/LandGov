package com.landgov.app.data.device

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import java.io.ByteArrayOutputStream
import androidx.core.content.FileProvider
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.landgov.app.data.gis.LatLngPoint
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.io.File
import java.security.MessageDigest

data class PickedFileInfo(
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256Hex: String,
    val base64Content: String? = null,
    val rawBytes: ByteArray? = null
)

object DeviceHelpers {
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Text(text: String): String =
        sha256Hex(text.toByteArray(Charsets.UTF_8))

    fun readUriFileInfo(
        context: Context,
        uri: Uri,
        includeBase64: Boolean = false,
        includeBytes: Boolean = false
    ): PickedFileInfo? {
        val resolver = context.contentResolver
        var displayName = "document_${System.currentTimeMillis()}"
        var reportedSize = -1L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) reportedSize = cursor.getLong(sizeIdx)
                }
            }

        val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val rawMime = resolver.getType(uri)?.takeIf {
            it.isNotBlank() && it != "application/octet-stream"
        } ?: inferMimeFromName(displayName)
        val initialMime = normalizeAllowedMime(rawMime, displayName)

        val (preparedBytes, finalMime, finalName) = if (includeBytes && rawBytes.isNotEmpty()) {
            prepareDocumentBytes(rawBytes, initialMime, displayName)
        } else {
            Triple(rawBytes, initialMime, displayName)
        }
        val actualSize = if (includeBytes) preparedBytes.size.toLong()
        else if (reportedSize > 0) reportedSize else rawBytes.size.toLong()

        return PickedFileInfo(
            fileName = finalName,
            mimeType = finalMime,
            sizeBytes = actualSize,
            sha256Hex = sha256Hex(preparedBytes),
            base64Content = if (includeBase64 && preparedBytes.size <= 5 * 1024 * 1024) {
                Base64.encodeToString(preparedBytes, Base64.NO_WRAP)
            } else null,
            rawBytes = if (includeBytes) preparedBytes else null
        )
    }

    /**
     * Downscales and compresses large photos so they fit swiftly in 1 Firestore chunk (~100-400 KB),
     * while keeping PDFs and small images untouched.
     */
    private fun prepareDocumentBytes(
        rawBytes: ByteArray,
        mimeType: String,
        fileName: String
    ): Triple<ByteArray, String, String> {
        if (!mimeType.startsWith("image/")) {
            return Triple(rawBytes, mimeType, fileName)
        }
        // Keep small images untouched to preserve original quality
        if (rawBytes.size <= 350_000) {
            return Triple(rawBytes, mimeType, fileName)
        }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val maxDim = 1280
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return@runCatching Triple(rawBytes, mimeType, fileName)

            val scaled = if (maxOf(bmp.width, bmp.height) > maxDim) {
                val scale = maxDim.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true
                ).also { if (it !== bmp) bmp.recycle() }
            } else {
                bmp
            }

            var best = rawBytes
            for (quality in listOf(82, 68, 54)) {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                best = out.toByteArray()
                if (best.size <= 420_000) break
            }
            scaled.recycle()

            val jpgName = fileName.substringBeforeLast('.').ifBlank { "image" } + ".jpg"
            Triple(best, "image/jpeg", jpgName)
        }.getOrElse {
            Triple(rawBytes, mimeType, fileName)
        }
    }

    private fun inferMimeFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            else -> "image/jpeg"
        }
    }

    private fun normalizeAllowedMime(mime: String, fileName: String): String = when (mime.lowercase()) {
        "application/pdf", "image/png", "image/jpeg", "image/webp" -> mime.lowercase()
        "image/jpg" -> "image/jpeg"
        else -> inferMimeFromName(fileName)
    }

    fun createCameraCaptureUri(context: Context): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "landgov_capture_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun shareGeoJsonFile(context: Context, fileName: String, geoJsonContent: String) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeText(geoJsonContent, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/geo+json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "LandGov GIS Export: $fileName")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Export GeoJSON"))
    }

    fun writeDocumentPreviewFile(
        context: Context,
        docId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): File {
        val dir = File(context.cacheDir, "doc_previews").apply { mkdirs() }
        val ext = when (mimeType.lowercase()) {
            "application/pdf" -> ".pdf"
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            else -> ".jpg"
        }
        val safeBase = fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").take(80).ifBlank { docId }
        val finalName = if (safeBase.contains('.')) "${docId}_$safeBase" else "${docId}_$safeBase$ext"
        return File(dir, finalName).apply { writeBytes(bytes) }
    }

    fun openDocumentExternally(
        context: Context,
        docId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): Result<Unit> = runCatching {
        val file = writeDocumentPreviewFile(context, docId, fileName, mimeType, bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open $fileName"))
    }

    fun shareDocumentFile(
        context: Context,
        docId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): Result<Unit> = runCatching {
        val file = writeDocumentPreviewFile(context, docId, fileName, mimeType, bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share $fileName"))
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(context: Context): Result<LatLngPoint> = try {
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cts = CancellationTokenSource()
        val loc = client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
            ?: client.lastLocation.await()
        if (loc != null) {
            Result.success(LatLngPoint(loc.latitude, loc.longitude))
        } else {
            Result.failure(IllegalStateException("Unable to acquire GPS fix. Ensure location services are enabled."))
        }
    } catch (e: Exception) {
        Result.failure(IllegalStateException(e.localizedMessage ?: "Location lookup failed."))
    }

    fun observeNetworkConnectivity(context: Context): Flow<Boolean> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        fun checkConnected(): Boolean {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

        trySend(checkConnected())

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(true)
            }

            override fun onLost(network: Network) {
                trySend(checkConnected())
            }
        }

        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        cm.registerNetworkCallback(req, callback)
        awaitClose { cm.unregisterNetworkCallback(callback) }
    }
}
