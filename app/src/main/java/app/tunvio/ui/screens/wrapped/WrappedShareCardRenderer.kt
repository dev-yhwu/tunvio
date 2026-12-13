package app.tunvio.ui.screens.wrapped

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import app.tunvio.R
import app.tunvio.data.wrapped.WrappedStats
import java.text.NumberFormat
import java.util.Locale

/**
 * Renders the Wrapped summary card to a bitmap with a manual Canvas.
 * 1080×1350 (4:5), matching the on-screen summary: top-artist photo on a
 * dynamic-colour swirl, Top Artists left, Top Songs right, minutes and
 * listening personality below, gothic-T TUNVIO WRAPPED footer.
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
        val muted = 0xFFC9C9D4.toInt()
        canvas.drawColor(ink)

        val wash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
                accentColorInt, ink,
                android.graphics.Shader.TileMode.CLAMP,
            )
            alpha = 165
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), wash)
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 26f
            color = white
        }
        listOf(190f, 300f, 430f, 580f).forEachIndexed { index, radius ->
            ringPaint.alpha = 34 - index * 6
            canvas.drawCircle(WIDTH / 2f, 330f, radius, ringPaint)
        }

        fun type(size: Float, color: Int, weight: Int = Typeface.NORMAL) =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                this.color = color
                typeface = Typeface.create("sans-serif", weight)
            }

        fun fitted(text: String, paint: TextPaint, maxWidth: Float): String {
            var result = text.ifBlank { "—" }
            while (result.length > 2 && paint.measureText(result) > maxWidth) {
                result = result.dropLast(2).trimEnd() + "…"
            }
            return result
        }

        fun centered(text: String, y: Float, paint: TextPaint, maxWidth: Float = WIDTH - 168f) {
            val value = fitted(text, paint, maxWidth)
            canvas.drawText(value, (WIDTH - paint.measureText(value)) / 2f, y, paint)
        }

        val margin = 84f
        if (logo != null && !logo.isRecycled) {
            val logoSize = 76f
            canvas.drawBitmap(
                logo,
                Rect(0, 0, logo.width, logo.height),
                RectF(margin, 64f, margin + logoSize, 64f + logoSize),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
        }
        canvas.drawText(
            context.getString(R.string.wrapped_opener_kicker).uppercase(Locale.ROOT),
            margin + if (logo != null) 100f else 0f,
            118f,
            type(42f, white, Typeface.BOLD),
        )

        val photoSize = 330f
        val photoLeft = (WIDTH - photoSize) / 2f
        val photoTop = 178f
        val photoRect = RectF(photoLeft, photoTop, photoLeft + photoSize, photoTop + photoSize)
        val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = white
            alpha = 42
        }
        canvas.drawCircle(WIDTH / 2f, photoTop + photoSize / 2f, photoSize / 2f + 10f, glassPaint)
        if (artwork != null && !artwork.isRecycled) {
            val clip = Path().apply { addOval(photoRect, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clip)
            val side = minOf(artwork.width, artwork.height)
            val srcLeft = (artwork.width - side) / 2
            val srcTop = (artwork.height - side) / 2
            canvas.drawBitmap(
                artwork,
                Rect(srcLeft, srcTop, srcLeft + side, srcTop + side),
                photoRect,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
            canvas.restore()
        } else if (logo != null && !logo.isRecycled) {
            val inset = 72f
            canvas.drawBitmap(
                logo,
                Rect(0, 0, logo.width, logo.height),
                RectF(photoLeft + inset, photoTop + inset, photoLeft + photoSize - inset, photoTop + photoSize - inset),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
        }
        stats.topArtist?.let { centered(it.name, 586f, type(58f, white, Typeface.BOLD)) }

        val columnWidth = (WIDTH - margin * 2 - 56f) / 2f
        val leftX = margin
        val rightX = margin + columnWidth + 56f
        var y = 676f
        canvas.drawText(context.getString(R.string.wrapped_summary_top_artists), leftX, y, type(42f, white, Typeface.BOLD))
        canvas.drawText(context.getString(R.string.wrapped_summary_top_songs), rightX, y, type(42f, white, Typeface.BOLD))
        y += 58f
        val rowPaint = type(38f, white, Typeface.BOLD)
        val rankPaint = type(38f, muted, Typeface.BOLD)
        repeat(5) { index ->
            val artist = stats.topArtists.getOrNull(index)?.name
            val song = stats.topSongs.getOrNull(index)?.title
            if (artist != null) {
                canvas.drawText("${index + 1}", leftX, y, rankPaint)
                canvas.drawText(fitted(artist, rowPaint, columnWidth - 52f), leftX + 52f, y, rowPaint)
            }
            if (song != null) {
                canvas.drawText("${index + 1}", rightX, y, rankPaint)
                canvas.drawText(fitted(song, rowPaint, columnWidth - 52f), rightX + 52f, y, rowPaint)
            }
            y += 54f
        }

        y += 28f
        val numberFormat = NumberFormat.getIntegerInstance(Locale.getDefault())
        canvas.drawText(context.getString(R.string.wrapped_summary_minutes), leftX, y, type(40f, white, Typeface.BOLD))
        canvas.drawText(context.getString(R.string.wrapped_summary_personality), rightX, y, type(40f, white, Typeface.BOLD))
        y += 62f
        canvas.drawText(numberFormat.format(stats.totalMinutes), leftX, y, type(58f, muted, Typeface.BOLD))
        val archetypePaint = type(46f, muted, Typeface.BOLD)
        canvas.drawText(
            fitted(context.getString(stats.archetype.nameRes()), archetypePaint, columnWidth),
            rightX, y, archetypePaint,
        )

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
        centered(footer, HEIGHT - 96f, type(34f, muted))
        centered(
            context.getString(R.string.wrapped_opener_kicker).uppercase(Locale.ROOT),
            HEIGHT - 48f,
            type(30f, white, Typeface.BOLD),
        )
        return bitmap
    }
}
