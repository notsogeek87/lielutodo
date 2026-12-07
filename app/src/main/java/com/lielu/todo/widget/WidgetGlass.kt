package com.lielu.todo.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

internal fun widgetGlassFile(
    context: Context,
    widgetId: Int,
): AtomicFile = AtomicFile(File(context.noBackupFilesDir, "widget-glass-$widgetId.png"))

internal fun saveWidgetGlass(
    context: Context,
    widgetId: Int,
    uri: Uri,
) {
    val resolver = context.contentResolver
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Invalid image")
    options.inSampleSize = max(options.outWidth, options.outHeight) / 160
    options.inJustDecodeBounds = false
    val image =
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Invalid image")

    // Reduce the image to a small color field and interpolate it when drawing the backdrop.
    val width = (image.width * 20f / max(image.width, image.height)).roundToInt().coerceAtLeast(1)
    val height = (image.height * 20f / max(image.width, image.height)).roundToInt().coerceAtLeast(1)
    val reduced = Bitmap.createScaledBitmap(image, width, height, true)
    val file = widgetGlassFile(context, widgetId)
    val output = file.startWrite()
    try {
        if (!reduced.compress(Bitmap.CompressFormat.PNG, 100, output)) throw IOException("Cannot encode image")
        file.finishWrite(output)
    } catch (error: IOException) {
        file.failWrite(output)
        throw error
    }
}

internal fun readWidgetGlass(
    context: Context,
    widgetId: Int,
    options: Bundle,
): Bitmap? {
    val image =
        try {
            widgetGlassFile(context, widgetId).openRead().use { BitmapFactory.decodeStream(it) }
        } catch (_: IOException) {
            null
        } ?: return null

    val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val widthKey =
        if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH
    val heightKey =
        if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT
    val widthDp = options.getInt(widthKey, 250).coerceIn(1, 2000)
    val heightDp = options.getInt(heightKey, 180).coerceIn(1, 2000)
    val scale = 320f / max(widthDp, heightDp)
    val width = (widthDp * scale).roundToInt().coerceAtLeast(1)
    val height = (heightDp * scale).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    // Flatten transparency before rounding the corners so the sharp wallpaper cannot show through.
    val backdrop = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
    Canvas(backdrop).apply {
        drawColor(Color.BLACK)
        drawBitmap(image, null, Rect(0, 0, image.width, image.height), null)
        drawColor(Color.argb(133, 0, 0, 0))
    }
    val shader = BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    shader.setLocalMatrix(Matrix().apply { setScale(width.toFloat() / image.width, height.toFloat() / image.height) })
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
    val radius = 24 * scale
    Canvas(bitmap).drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
    return bitmap
}
