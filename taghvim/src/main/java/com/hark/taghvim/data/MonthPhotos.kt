package com.hark.taghvim.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * MP variant: one background photo per Jalali month (1..12), same photo every
 * year. Photos are copied into internal storage, downscaled, so deleting the
 * gallery original does not break the calendar. No storage permission needed:
 * the system photo picker grants read access to the chosen image only.
 */
object MonthPhotos {
    private fun dir(context: Context): File =
        File(context.filesDir, "month_photos").apply { mkdirs() }

    fun file(context: Context, month: Int): File? =
        File(dir(context), "month_$month.jpg").takeIf { it.exists() && it.length() > 0 }

    fun monthsWithPhoto(context: Context): Set<Int> =
        (1..12).filter { file(context, it) != null }.toSet()

    fun delete(context: Context, month: Int) {
        File(dir(context), "month_$month.jpg").delete()
    }

    /** Decode (downscaled, EXIF-rotated) and store as JPEG. Returns success. */
    fun save(context: Context, month: Int, uri: Uri): Boolean = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1600 || bounds.outHeight / (sample * 2) >= 1600) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return false
        // Respect EXIF orientation so portrait photos are not sideways.
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                when (ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        if (rotation != 0f) {
            val m = Matrix().apply { postRotate(rotation) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        // Final cap: longest side 1600px.
        val longest = maxOf(bmp.width, bmp.height)
        if (longest > 1600) {
            val scale = 1600f / longest
            bmp = Bitmap.createScaledBitmap(
                bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1), true
            )
        }
        val tmp = File(dir(context), "month_$month.tmp")
        FileOutputStream(tmp).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 85, out) }
        val dest = File(dir(context), "month_$month.jpg")
        if (dest.exists()) dest.delete()
        tmp.renameTo(dest)
    }.getOrDefault(false)

    fun load(file: File): Bitmap? = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
}
