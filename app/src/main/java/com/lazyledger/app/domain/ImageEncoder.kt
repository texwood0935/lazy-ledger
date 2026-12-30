package com.lazyledger.app.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Bulletproof single-pass screenshot encoder:
 * - Opens the URI at most ONCE (avoids one-shot ContentProvider / Share stream failures on Xiaomi/OPPO/vivo ROMs)
 * - Falls back to AssetFileDescriptor, file:// path, and Android P+ ImageDecoder (HEIC/WEBP/special gallery URIs)
 * - Downscales to max 1280px and compresses to compact Base64 JPEG (~100-250 KB)
 */
object ImageEncoder {
    private const val MAX_DIMENSION_PX = 1280
    private const val JPEG_QUALITY = 82

    suspend fun encodeUriToBase64Jpeg(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = decodeBitmapSafely(context, uri)
                val scaled = scaleDownIfNeeded(bitmap, MAX_DIMENSION_PX)
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                if (scaled !== bitmap) bitmap.recycle()
                scaled.recycle()

                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        }

    private fun decodeBitmapSafely(context: Context, uri: Uri): Bitmap {
        val resolver = context.contentResolver
        val errors = mutableListOf<String>()

        // Strategy 1: Single-pass raw bytes via ContentResolver / AssetFileDescriptor / File
        val rawBytes: ByteArray? = runCatching {
            resolver.openInputStream(uri)?.use { it.readBytes() }
        }.onFailure { errors.add("stream:${it.javaClass.simpleName}") }.getOrNull()
            ?: runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    afd.createInputStream().use { it.readBytes() }
                }
            }.onFailure { errors.add("afd:${it.javaClass.simpleName}") }.getOrNull()
            ?: if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                runCatching { File(uri.path!!).readBytes() }
                    .onFailure { errors.add("file:${it.javaClass.simpleName}") }
                    .getOrNull()
            } else null

        if (rawBytes != null && rawBytes.isNotEmpty()) {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            if (rawW > 0 && rawH > 0) {
                var sampleSize = 1
                while ((rawW / sampleSize) > MAX_DIMENSION_PX * 2 || (rawH / sampleSize) > MAX_DIMENSION_PX * 2) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                if (decoded != null) return decoded
            }
        }

        // Strategy 2: Android 9+ ImageDecoder (handles HEIC, WebP, and ROM-specific MediaStore URIs)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val viaDecoder = runCatching {
                val source = ImageDecoder.createSource(resolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = max(info.size.width, info.size.height)
                    if (longest > MAX_DIMENSION_PX) {
                        val ratio = MAX_DIMENSION_PX.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (info.size.width * ratio).roundToInt().coerceAtLeast(1),
                            (info.size.height * ratio).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
            }.onFailure { errors.add("imgDecoder:${it.javaClass.simpleName}:${it.message}") }.getOrNull()
            if (viaDecoder != null) return viaDecoder
        }

        val detail = errors.joinToString("; ").ifBlank { "scheme=${uri.scheme}" }
        error("无法读取所选截图（$detail）")
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / longest.toFloat()
        val newW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}
