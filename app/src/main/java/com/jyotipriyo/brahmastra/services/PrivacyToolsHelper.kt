package com.jyotipriyo.brahmastra.services

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PrivacyToolsHelper {

    fun imagesToPdf(context: Context, uris: List<Uri>): Result<String> {
        if (uris.isEmpty()) return Result.failure(IllegalArgumentException("No images selected"))
        val pdf = PdfDocument()
        return try {
            var pageNum = 1
            for (uri in uris) {
                val bmp = decodeScaledBitmap(context, uri, maxDim = 1600) ?: continue
                val pageInfo = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, pageNum++).create()
                val page = pdf.startPage(pageInfo)
                page.canvas.drawBitmap(bmp, 0f, 0f, null)
                pdf.finishPage(page)
                bmp.recycle()
            }
            if (pageNum == 1) {
                pdf.close()
                return Result.failure(IllegalStateException("Could not decode selected images"))
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "Brahmastra_$stamp.pdf"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val outUri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Failed to create PDF in Downloads")
                context.contentResolver.openOutputStream(outUri)?.use { pdf.writeTo(it) }
                    ?: throw IllegalStateException("Cannot write PDF stream")
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, fileName)).use { pdf.writeTo(it) }
            }
            pdf.close()
            Result.success(fileName)
        } catch (e: Exception) {
            try { pdf.close() } catch (_: Exception) {}
            Result.failure(e)
        }
    }

    fun stripExifFromImage(context: Context, uri: Uri): Result<Pair<String, Uri>> {
        return try {
            val bmp = decodeScaledBitmap(context, uri, maxDim = 2400)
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

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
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
