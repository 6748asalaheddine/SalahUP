package com.salamat.messenger

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CircleCrop

object AvatarUtils {

    private val palette = intArrayOf(
        0xFF3D63D9.toInt(),
        0xFF2F8F83.toInt(),
        0xFF7C5CD6.toInt(),
        0xFFB5752F.toInt(),
        0xFFB04A6B.toInt(),
        0xFF3E7FB8.toInt(),
        0xFF8A6A2F.toInt(),
        0xFF4F6B99.toInt()
    )

    fun load(view: ImageView, name: String?, avatar: String?, sizePx: Int = 220) {
        val fallback = fallback(view.context, name, sizePx)
        val url = ApiClient.absolute(avatar)
        try {
            if (url.isNullOrBlank()) {
                Glide.with(view).clear(view)
                view.setImageDrawable(fallback)
            } else {
                Glide.with(view)
                    .load(url)
                    .placeholder(fallback)
                    .error(fallback)
                    .transform(CircleCrop())
                    .into(view)
            }
        } catch (_: Exception) {
            view.setImageDrawable(fallback)
        }
    }

    fun fallback(context: Context, name: String?, sizePx: Int = 220): Drawable {
        return BitmapDrawable(context.resources, initialsBitmap(name, sizePx))
    }

    private fun initialsBitmap(name: String?, sizePx: Int): Bitmap {
        val safeName = name?.trim().orEmpty().ifBlank { "?" }
        val words = safeName.split(Regex("\\s+")).filter { it.isNotBlank() }
        val initials = when {
            words.isEmpty() -> "?"
            words.size == 1 -> words[0].take(1).uppercase()
            else -> (words[0].take(1) + words[1].take(1)).uppercase()
        }
        val colorIndex = ((safeName.hashCode() % palette.size) + palette.size) % palette.size

        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette[colorIndex]
        }
        canvas.drawOval(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), background)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = sizePx * 0.38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val metrics = textPaint.fontMetrics
        val baseline = sizePx / 2f - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(initials, sizePx / 2f, baseline, textPaint)

        return bitmap
    }
}
