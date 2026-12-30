package com.jyotipriyo.brahmastra.services

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PrivacyToolsHelper {

    /**
     * Streaming PDF 1.4 Writer: writes each photo as a DCTDecode (JPEG) XObject directly
     * to disk and recycles its Bitmap immediately. Supports 200-500+ pages without OOM.
     */
    fun imagesToPdfStreaming(
        context: Context,
        uris: List<Uri>,
        onProgress: ((current: Int, total: Int) -> Unit)? = null
    ): Result<Pair<String, Int>> {
        if (uris.isEmpty()) return Result.failure(IllegalArgumentException("No images selected"))
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "Brahmastra_$stamp.pdf"

        var createdMediaUri: Uri? = null
        var createdFile: File? = null

        return try {
            val rawOut: OutputStream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val outUri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Failed to create PDF in Downloads")
                createdMediaUri = outUri
                context.contentResolver.openOutputStream(outUri)
                    ?: throw IllegalStateException("Cannot open PDF output stream")
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val f = File(dir, fileName)
                createdFile = f
                FileOutputStream(f)
            }

            val writtenPages = BufferedOutputStream(rawOut, 64 * 1024).use { bos ->
                var offset = 0L
                fun writeBytes(bytes: ByteArray) {
                    bos.write(bytes)
                    offset += bytes.size
                }
                fun writeAscii(text: String) {
                    writeBytes(text.toByteArray(Charsets.ISO_8859_1))
                }

                // PDF 1.4 Header + binary marker
                writeAscii("%PDF-1.4\n")
                writeBytes(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

                // Reserve Object 1 (Catalog) and Object 2 (Pages) to write at the end
                val offsets = HashMap<Int, Long>()
                val pageIds = ArrayList<Int>(uris.size)
                var nextObjId = 3
                val jpegBuffer = ByteArrayOutputStream(128 * 1024)
                val total = uris.size

                uris.forEachIndexed { idx, uri ->
                    onProgress?.invoke(idx + 1, total)
                    val bmp = decodeOrientedBitmap(context, uri, maxDim = 1600) ?: return@forEachIndexed
                    val w = bmp.width
                    val h = bmp.height

                    jpegBuffer.reset()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, jpegBuffer)
                    bmp.recycle()
                    val jpegBytes = jpegBuffer.toByteArray()

                    // Fit to standard A4 width (595 pt) preserving exact photo aspect ratio
                    val ptW = 595.0
                    val ptH = (h.toDouble() / w.toDouble()) * ptW
                    val wStr = String.format(Locale.US, "%.2f", ptW)
                    val hStr = String.format(Locale.US, "%.2f", ptH)

                    val imgObjId = nextObjId++
                    val contentObjId = nextObjId++
                    val pageObjId = nextObjId++

                    // Image XObject
                    offsets[imgObjId] = offset
                    writeAscii(
                        "$imgObjId 0 obj\n" +
                            "<< /Type /XObject /Subtype /Image /Width $w /Height $h " +
                            "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode " +
                            "/Length ${jpegBytes.size} >>\nstream\n"
                    )
                    writeBytes(jpegBytes)
                    writeAscii("\nendstream\nendobj\n")

                    // Page content stream
                    val contentStream = "q $wStr 0 0 $hStr 0 0 cm /Im0 Do Q\n".toByteArray(Charsets.ISO_8859_1)
                    offsets[contentObjId] = offset
                    writeAscii("$contentObjId 0 obj\n<< /Length ${contentStream.size} >>\nstream\n")
                    writeBytes(contentStream)
                    writeAscii("endstream\nendobj\n")

                    // Page object
                    offsets[pageObjId] = offset
                    writeAscii(
                        "$pageObjId 0 obj\n" +
                            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $wStr $hStr] " +
                            "/Resources << /XObject << /Im0 $imgObjId 0 R >> >> " +
                            "/Contents $contentObjId 0 R >>\nendobj\n"
                    )
                    pageIds.add(pageObjId)
                }

                if (pageIds.isEmpty()) {
                    throw IllegalStateException("Could not decode any of the selected images")
                }

                // Object 1: Catalog
                offsets[1] = offset
                writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

                // Object 2: Pages Tree
                val kidsStr = pageIds.joinToString(" ") { "$it 0 R" }
                offsets[2] = offset
                writeAscii("2 0 obj\n<< /Type /Pages /Kids [ $kidsStr ] /Count ${pageIds.size} >>\nendobj\n")

                // Cross-reference table
                val xrefOffset = offset
                writeAscii("xref\n0 $nextObjId\n")
                writeAscii("0000000000 65535 f \n")
                for (id in 1 until nextObjId) {
                    val objOff = offsets[id] ?: 0L
                    writeAscii(String.format(Locale.US, "%010d 00000 n \n", objOff))
                }

                // Trailer
                writeAscii(
                    "trailer\n<< /Size $nextObjId /Root 1 0 R >>\n" +
                        "startxref\n$xrefOffset\n%%EOF\n"
                )
                bos.flush()
                pageIds.size
            }

            Result.success(fileName to writtenPages)
        } catch (e: Exception) {
            try { createdMediaUri?.let { context.contentResolver.delete(it, null, null) } } catch (_: Exception) {}
            try { createdFile?.delete() } catch (_: Exception) {}
            Result.failure(e)
        }
    }

    fun stripExifFromImage(context: Context, uri: Uri): Result<Pair<String, Uri>> {
        return try {
            val bmp = decodeOrientedBitmap(context, uri, maxDim = 2400)
                ?: return Result.failure(IllegalStateException("Unable to read image"))
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "Brahmastra_Clean_$stamp.jpg"

            val savedUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Brahmastra_Clean")
                }
                val outUri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Failed to save clean photo")
                context.contentResolver.openOutputStream(outUri)?.use {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 95, it)
                }
                outUri
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Brahmastra_Clean"
                )
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                Uri.fromFile(outFile)
            }
            bmp.recycle()
            Result.success(fileName to savedUri)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun clearAppCacheKb(context: Context): Long {
        var bytes = 0L
        fun deleteRec(file: File?) {
            if (file == null || !file.exists()) return
            if (file.isDirectory) {
                file.listFiles()?.forEach { deleteRec(it) }
            } else {
                bytes += file.length()
                file.delete()
            }
        }
        deleteRec(context.cacheDir)
        deleteRec(context.externalCacheDir)
        return (bytes / 1024L).coerceAtLeast(0L)
    }

    fun wipeClipboard(context: Context) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cm.clearPrimaryClip()
            } else {
                cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        } catch (_: Exception) {}
    }

    private fun decodeOrientedBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null

        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val deg = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (deg == 0f) return raw

        return try {
            val matrix = Matrix().apply { postRotate(deg) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated != raw) raw.recycle()
            rotated
        } catch (_: Exception) {
            raw
        }
    }
}

object PrivacyShadeOverlay {
    private var shadeView: View? = null
    var isActive: Boolean = false
        private set

    fun setShade(context: Context, enabled: Boolean, darkness: Float): Boolean {
        val appCtx = context.applicationContext
        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        if (!enabled) {
            shadeView?.let {
                try { wm.removeView(it) } catch (_: Exception) {}
            }
            shadeView = null
            isActive = false
            return true
        }
        if (!Settings.canDrawOverlays(appCtx)) return false
        val alpha = (darkness.coerceIn(0.2f, 0.85f) * 255).toInt()
        val color = Color.argb(alpha, 0, 0, 0)
        val existing = shadeView
        if (existing != null) {
            existing.setBackgroundColor(color)
            isActive = true
            return true
        }
        return try {
            val v = View(appCtx).apply { setBackgroundColor(color) }
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            wm.addView(v, params)
            shadeView = v
            isActive = true
            true
        } catch (_: Exception) {
            false
        }
    }
}