package com.qingsr.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlin.math.max

/**
 * 图片尺寸（已按 EXIF 摆正后的宽高）。
 * [preOriented] 为 true 表示解码器（ImageDecoder 兜底路径）输出的像素本身已经摆正，
 * 后续不要再套 EXIF 变换，否则会转两次。
 */
data class ImageDimensions(
    val width: Int,
    val height: Int,
    val orientation: Int,
    val preOriented: Boolean = false,
)

/**
 * 图片读写杂项：EXIF 方向、采样解码、存相册、分享。
 * 方向处理逻辑复用自图片分割软件 Mochi v2.0.4（ImageSplitter 的对应部分）。
 */
object ImageSupport {

    private val SWAP_AXIS_ORIENTATIONS = setOf(
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_TRANSVERSE,
    )

    fun isSwapAxis(orientation: Int): Boolean = orientation in SWAP_AXIS_ORIENTATIONS

    fun readDimensions(context: Context, uri: Uri): ImageDimensions? {
        var rawWidth = 0
        var rawHeight = 0

        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(input, null, options)
                rawWidth = options.outWidth
                rawHeight = options.outHeight
            }
        }

        // BitmapFactory 不识别的格式交给系统 ImageDecoder 兜底，例如部分 HEIF/AVIF 编码。
        // ImageDecoder 输出的宽高已经包含 EXIF 旋转，不能再次交换宽高。
        if (rawWidth <= 0 || rawHeight <= 0) {
            runCatching {
                val decoded = decodeWithImageDecoder(context, uri, sampleSize = 8)
                val w = decoded.width
                val h = decoded.height
                decoded.recycle()
                // 采样解码的尺寸是约数，按采样率放大回原尺寸（误差至多几像素，
                // 真正推理时引擎以全图解码的实际尺寸为准再校验）。
                ImageDimensions(w * 8, h * 8, ExifInterface.ORIENTATION_NORMAL, preOriented = true)
            }.onSuccess { return it }
        }

        if (rawWidth <= 0 || rawHeight <= 0) return null

        val orientation = readOrientation(context, uri)
        return if (orientation in SWAP_AXIS_ORIENTATIONS) {
            ImageDimensions(rawHeight, rawWidth, orientation)
        } else {
            ImageDimensions(rawWidth, rawHeight, orientation)
        }
    }

    fun readOrientation(context: Context, uri: Uri): Int {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    }

    fun orientationMatrix(width: Int, height: Int, orientation: Int): Matrix {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> matrix.reset()
        }
        val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
        matrix.mapRect(bounds)
        matrix.postTranslate(-bounds.left, -bounds.top)
        return matrix
    }

    fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = orientationMatrix(bitmap.width, bitmap.height, orientation)
        if (matrix.isIdentity) return bitmap
        val transformed = Bitmap.createBitmap(
            bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true,
        )
        if (transformed !== bitmap) bitmap.recycle()
        return transformed
    }

    /** BitmapFactory 原像素解码（不摆正方向，调用方按需 applyOrientation）。 */
    fun decodeWithBitmapFactory(context: Context, uri: Uri, sampleSize: Int): Bitmap? {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize.coerceAtLeast(1)
                inScaled = false
                inDensity = Bitmap.DENSITY_NONE
                inTargetDensity = Bitmap.DENSITY_NONE
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return BitmapFactory.decodeStream(input, null, options)
        }
        return null
    }

    /** ImageDecoder 解码，输出像素已按 EXIF 摆正。 */
    fun decodeWithImageDecoder(context: Context, uri: Uri, sampleSize: Int): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(sampleSize.coerceAtLeast(1))
        }
    }

    /**
     * 采样解码一张已摆正方向的预览图，最长边不超过 [maxEdge]（约数，采样率是 2 的幂）。
     * 只用于界面预览/缩略图，绝不用于推理输入。
     */
    fun decodeOrientedPreview(context: Context, uri: Uri, maxEdge: Int): Bitmap? {
        val dims = readDimensions(context, uri) ?: return null
        var sample = 1
        while (max(dims.width, dims.height) / (sample * 2) >= maxEdge) sample *= 2
        return runCatching {
            if (dims.preOriented) {
                decodeWithImageDecoder(context, uri, sample)
            } else {
                val raw = decodeWithBitmapFactory(context, uri, sample)
                    ?: decodeWithImageDecoder(context, uri, sample).also {
                        return@runCatching it
                    }
                applyOrientation(raw, dims.orientation)
            }
        }.getOrNull()
    }

    /** 从本地结果文件采样解码预览图（结果文件无 EXIF，直接解）。 */
    fun decodeFilePreview(file: File, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }.getOrNull()
    }

    fun displayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "image"
    }

    fun cleanBaseName(original: String): String {
        return original
            .substringBeforeLast('.', missingDelimiterValue = original)
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .take(50)
            .ifBlank { "image" }
    }

    /**
     * 把结果文件复制进系统相册（Pictures/小晴超分），返回相册 Uri。
     * 原图与私有目录里的结果文件都不动。
     */
    fun publishToGallery(context: Context, file: File, fileName: String, mime: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/小晴超分",
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val dest = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("无法创建相册保存文件")
        try {
            resolver.openOutputStream(dest, "w")?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
                out.flush()
            } ?: throw IOException("无法写入相册文件")
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(dest, done, null, null)
        } catch (error: Throwable) {
            runCatching { resolver.delete(dest, null, null) }
            throw error
        }
        return dest
    }

    /** 构造分享结果文件的 Intent（单张 SEND / 多张 SEND_MULTIPLE），经 FileProvider 出 content://。 */
    fun shareIntent(context: Context, files: List<File>, mime: String): Intent {
        val authority = "${context.packageName}.fileprovider"
        val uris = files.map { FileProvider.getUriForFile(context, authority, it) }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uris.first())
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(intent, "分享超分结果")
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        return "%.1f MB".format(mb)
    }
}
