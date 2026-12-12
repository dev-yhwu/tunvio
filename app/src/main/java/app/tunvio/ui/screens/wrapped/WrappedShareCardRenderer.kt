package app.tunvio.ui.screens.wrapped

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import app.tunvio.R
import app.tunvio.data.wrapped.WrappedStats
import java.text.NumberFormat
import java.util.Locale

/**
 * Renders the Wrapped summary card to a bitmap with a manual Canvas —
 * the same precedent as the lyrics share card and Soundprint receipt.
 * 1080×1350 (4:5), dark background tinted by the top song's artwork
 * accent, gothic-T logo, top song/artist, minutes and archetype.
 */
object WrappedShareCardRenderer {
    private const val WIDTH = 1080
    private const val HEIGHT = 1350

    fun render(
        context: Context,
        stats: WrappedStats,
        accentColorInt: Int,
        artwork: Bitmap?,
        logo: Bitmap?,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val ink = 0xFF0B0B10.toInt()
        val white = 0xFFFFFFFF.toInt()
        val muted = 0xFFB9B9C4.toInt()
        canvas.drawColor(ink)
        // Accent wash across the top, fading into the ink background.
        val wash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, 0f, HEIGHT * 0.75f,
                accentColorInt, ink,
                android.graphics.Shader.TileMode.CLAMP,
            )
            alpha = 150
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), wash)

        fun type(size: Float, color: Int, weight: Int = Typeface.NORMAL) =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                this.color = color
                typeface = Typeface.create("sans-serif", weight)
            }

        fun fitted(text: String, p: TextPaint, maxWidth: Float): String {
            var result = text.ifBlank { "—" }
            while (result.length > 2 && p.measureText(result) > maxWidth) {
                result = result.dropLast(2).trimEnd() + "…"
            }
            return result
        }

        val margin = 84f
        val contentWidth = WIDTH - margin * 2
        var y = 120f

        // Logo + wordmark row.
        if (logo != null && !logo.isRecycled) {
            val logoSize = 92f
            canvas.drawBitmap(
                logo,
                Rect(0, 0, logo.width, logo.height),
                RectF(margin, y - logoSize + 24f, margin + logoSize, y + 24f),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
        }
        canvas.drawText(
            context.getString(R.string.wrapped_opener_kicker).uppercase(Locale.ROOT),
            margin + if (logo != null) 116f else 0f,
            y,
            type(40f, white, Typeface.BOLD),
        )
        y += 96f
        canvas.drawText(
            fitted(context.getString(R.string.wrapped_opener_title), type(84f, white, Typeface.BOLD), contentWidth),
            margin, y, type(84f, white, Typeface.BOLD),
        )
        y += 64f

        // Top-song artwork, rounded.
        if (artwork != null && !artwork.isRecycled) {
            val artSize = 380f
            val left = (WIDTH - artSize) / 2f
            val dest = RectF(left, y, left + artSize, y + artSize)
            val clip = android.graphics.Path().apply {
                addRoundRect(dest, 40f, 40f, android.graphics.Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clip)
            val side = minOf(artwork.width, artwork.height)
            val srcLeft = (artwork.width - side) / 2
            val srcTop = (artwork.height - side) / 2
            canvas.drawBitmap(
                artwork,
                Rect(srcLeft, srcTop, srcLeft + side, srcTop + side),
                dest,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
            canvas.restore()
            y += artSize + 56f
        } else {
            y += 40f
        }

        val numberFormat = NumberFormat.getIntegerInstance(Locale.getDefault())
        fun statRow(labelRes: Int, value: String) {
            canvas.drawText(
                context.getString(labelRes).uppercase(Locale.ROOT),
                margin, y, type(30f, muted, Typeface.BOLD),
            )
            y += 54f
            val valuePaint = type(56f, white, Typeface.BOLD)
            canvas.drawText(fitted(value, valuePaint, contentWidth), margin, y, valuePaint)
            y += 76f
        }

        statRow(
            R.string.wrapped_summary_minutes,
            numberFormat.format(stats.totalMinutes),
        )
        stats.topSong?.let {
            statRow(R.string.wrapped_summary_top_song, "${it.title} — ${it.artist}")
        }
        stats.topArtist?.let {
            statRow(R.string.wrapped_summary_top_artist, it.name)
        }
        statRow(
            R.string.wrapped_summary_personality,
            context.getString(stats.archetype.nameRes()),
        )

        // Footer counts.
        val footer = buildString {
            append(numberFormat.format(stats.uniqueSongs))
            append(" ")
            append(context.getString(R.string.wrapped_summary_songs).lowercase(Locale.ROOT))
            append("  ·  ")
            append(numberFormat.format(stats.uniqueArtists))
            append(" ")
            append(context.getString(R.string.wrapped_summary_artists).lowercase(Locale.ROOT))
            if (stats.likedSongs > 0) {
                append("  ·  ")
                append(numberFormat.format(stats.likedSongs))
                append(" ")
                append(context.getString(R.string.wrapped_summary_liked).lowercase(Locale.ROOT))
            }
        }
        canvas.drawText(
            fitted(footer, type(34f, muted), contentWidth),
            margin, HEIGHT - 72f, type(34f, muted),
        )

        return bitmap
    }
}
