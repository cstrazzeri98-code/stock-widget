package io.github.sebytzr16.stockwidget.system

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Fmt
import io.github.sebytzr16.stockwidget.core.PricePoint
import io.github.sebytzr16.stockwidget.core.Privacy
import io.github.sebytzr16.stockwidget.core.Quote
import io.github.sebytzr16.stockwidget.core.Series
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioAnalytics
import io.github.sebytzr16.stockwidget.core.portfolio.PortfolioShare
import io.github.sebytzr16.stockwidget.widget.ChartBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/** Sharing a stock as a clean image card or a line of text. */
object ShareCard {

    fun text(context: Context, q: Quote): String = context.getString(
        R.string.share_text,
        q.displaySymbol,
        Fmt.price(q.price.takeIf { q.hasPrice }, q.currency, q.priceHint),
        Fmt.percent(q.changePercent),
    )

    fun copyText(context: Context, q: Quote) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText(q.displaySymbol, text(context, q)))
    }

    suspend fun shareImage(context: Context, q: Quote, points: List<PricePoint>, dark: Boolean) {
        val uri = withContext(Dispatchers.IO) { writeImage(context, q, points, dark) }
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, text(context, q))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun writeImage(context: Context, q: Quote, points: List<PricePoint>, dark: Boolean): Uri {
        val bitmap = render(context, q, points, dark)
        return writePng(context, bitmap, q.displaySymbol.replace(Regex("[^A-Za-z0-9]"), "_") + "-")
    }

    /** Writes each share to a fresh cache file and only then grants a read URI for it. */
    private fun writePng(context: Context, bitmap: Bitmap, prefix: String): Uri {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File.createTempFile("share-$prefix", ".png", dir)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return FileProvider.getUriForFile(context, context.packageName + ".files", file)
    }

    private fun render(context: Context, q: Quote, points: List<PricePoint>, dark: Boolean): Bitmap {
        val w = 1200
        val h = 630
        val bg = if (dark) 0xFF161918.toInt() else 0xFFFFFFFF.toInt()
        val text = if (dark) 0xFFECEEED.toInt() else 0xFF141615.toInt()
        val secondary = if (dark) 0xFFA6ACA9.toInt() else 0xFF575C5A.toInt()
        val trend = if (q.isUp) (if (dark) 0xFF45C97A.toInt() else 0xFF12783A.toInt()) else (if (dark) 0xFFF2706F.toInt() else 0xFFC42B2F.toInt())

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bg)
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fun paint(size: Float, color: Int, face: Typeface = Typeface.DEFAULT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = face
        }

        val pad = 64f
        canvas.drawText(q.displaySymbol, pad, 112f, paint(60f, text, bold))
        val symbolWidth = paint(60f, text, bold).measureText(q.displaySymbol)
        canvas.drawText(q.name.take(40), pad + symbolWidth + 24f, 112f, paint(32f, secondary))
        canvas.drawText(Fmt.price(q.price.takeIf { q.hasPrice }, q.currency, q.priceHint), pad, 220f, paint(88f, text, medium))
        val change = Fmt.quoteChange(q)
        canvas.drawText(change, pad, 278f, paint(38f, trend, medium))

        val chart = ChartBitmap.render(
            prices = points.map { it.price },
            baseline = q.previousClose,
            color = if (q.isUp) ChartBitmap.UP else ChartBitmap.DOWN,
            width = (w - pad * 2).toInt(),
            height = 220,
            stroke = 5f,
            positions = Series.sessionPositions(points, q.regular),
        )
        canvas.drawBitmap(chart, pad, 320f, null)

        val footer = paint(26f, secondary)
        canvas.drawText(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date()), pad, h - 40f, footer)
        val brand = context.getString(R.string.app_name)
        canvas.drawText(brand, w - pad - footer.measureText(brand), h - 40f, footer)
        return bitmap
    }

    /**
     * Shares the portfolio snapshot card, built by the same image → cache file → FileProvider →
     * share-sheet pipeline as a stock card. [text] is the accompanying line, already masked by
     * the caller when the user hides amounts.
     */
    suspend fun sharePortfolio(context: Context, share: PortfolioShare, dark: Boolean, text: String) {
        val uri = withContext(Dispatchers.IO) { writePortfolioImage(context, share, dark) }
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun writePortfolioImage(context: Context, share: PortfolioShare, dark: Boolean): Uri {
        val bitmap = renderPortfolio(context, share, dark)
        return writePng(context, bitmap, "portfolio-")
    }

    private fun renderPortfolio(context: Context, share: PortfolioShare, dark: Boolean): Bitmap {
        val w = 1200
        val h = 630
        val bg = if (dark) 0xFF161918.toInt() else 0xFFFFFFFF.toInt()
        val textColor = if (dark) 0xFFECEEED.toInt() else 0xFF141615.toInt()
        val secondary = if (dark) 0xFFA6ACA9.toInt() else 0xFF575C5A.toInt()
        val up = if (dark) 0xFF45C97A.toInt() else 0xFF12783A.toInt()
        val down = if (dark) 0xFFF2706F.toInt() else 0xFFC42B2F.toInt()
        val track = if (dark) 0xFF2A2E2D.toInt() else 0xFFEDEDEA.toInt()

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bg)
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fun paint(size: Float, color: Int, face: Typeface = Typeface.DEFAULT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = face
        }
        val locale = Locale.getDefault()
        val pad = 64f

        canvas.drawText(context.getString(R.string.portfolio), pad, 96f, paint(34f, secondary, medium))
        canvas.drawText(
            moneyOrMask(share.value, share.currency, hidden = share.hidden, locale = locale),
            pad, 190f, paint(80f, textColor, bold),
        )
        canvas.drawText(
            context.getString(R.string.portfolio_day_change) + "  " +
                changeText(share.dayChange, share.dayChangePercent, share.currency, share.hidden, locale),
            pad, 244f, paint(34f, trendColor(share.dayChangePercent ?: share.dayChange, up, down), medium),
        )
        canvas.drawText(
            context.getString(R.string.total_return) + "  " +
                changeText(share.totalReturn, share.totalReturnPercent, share.currency, share.hidden, locale),
            pad, 296f, paint(34f, trendColor(share.totalReturnPercent ?: share.totalReturn, up, down), medium),
        )
        if (share.partialPrices || share.partialFx) {
            val warning = paint(24f, secondary)
            var warningY = 348f
            if (share.partialPrices) {
                canvas.drawText(context.getString(R.string.portfolio_partial_prices), pad, warningY, warning)
                warningY += 32f
            }
            if (share.partialFx) {
                canvas.drawText(context.getString(R.string.portfolio_partial_fx), pad, warningY, warning)
            }
        }

        donut(context, canvas, share, RectF(560f, 70f, 1136f, 500f), track, textColor, secondary, locale) { size, color, face ->
            paint(size, color, face)
        }

        val footer = paint(26f, secondary)
        canvas.drawText(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date()), pad, h - 40f, footer)
        val brand = context.getString(R.string.app_name)
        canvas.drawText(brand, w - pad - footer.measureText(brand), h - 40f, footer)
        return bitmap
    }

    /** The allocation ring with its legend; hidden amounts leave only the percentages. */
    private fun donut(
        context: Context,
        canvas: Canvas,
        share: PortfolioShare,
        area: RectF,
        track: Int,
        textColor: Int,
        secondary: Int,
        locale: Locale,
        paint: (Float, Int, Typeface) -> Paint,
    ) {
        val namePaint = paint(28f, textColor, Typeface.create("sans-serif-medium", Typeface.NORMAL))
        val metaPaint = paint(24f, secondary, Typeface.DEFAULT)
        val legends = share.slices.map { slice ->
            val name = legendName(context, slice.key, locale)
            val percent = Fmt.percentValue(slice.percent.toDouble(), locale)
            val amount = slice.value?.let { Fmt.money(it.toDouble(), share.currency, locale = locale) }
            name to (if (amount != null) "$percent  ·  $amount" else percent)
        }
        // Reserve a measured legend column on the right so names and amounts are never clipped.
        val gap = 32f
        val textWidth = legends.maxOfOrNull { maxOf(namePaint.measureText(it.first), metaPaint.measureText(it.second)) } ?: 0f
        val legendWidth = (28f + textWidth).coerceAtMost(area.width() * 0.6f)
        val size = min(area.height(), area.width() - gap - legendWidth).coerceAtLeast(1f)
        val ring = RectF(area.left, area.top, area.left + size, area.top + size)
        val stroke = size * 0.13f
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.BUTT
        }
        val inset = stroke / 2f
        val arc = RectF(ring.left + inset, ring.top + inset, ring.right - inset, ring.bottom - inset)
        ringPaint.color = track
        canvas.drawOval(arc, ringPaint)
        var start = -90f
        share.slices.forEach { slice ->
            val sweep = slice.percent.toDouble() / 100.0 * 360.0
            if (sweep <= 0.0) return@forEach
            ringPaint.color = sliceColor(slice.colorIndex)
            canvas.drawArc(arc, start, sweep.toFloat(), false, ringPaint)
            start += sweep.toFloat()
        }
        // Total in the centre of the ring.
        val centerX = ring.centerX()
        val centerY = ring.centerY()
        val label = moneyOrMask(share.value, share.currency, hidden = share.hidden, locale = locale)
        val valuePaint = paint(34f, textColor, Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
        canvas.drawText(label, centerX - valuePaint.measureText(label) / 2f, centerY, valuePaint)

        // Legend to the right of the ring: name, percentage and the amount when it is shown.
        val legendLeft = ring.right + gap
        val lineHeight = 52f
        val top = ring.top + ((size - lineHeight * legends.size).coerceAtLeast(0f)) / 2f
        legends.forEachIndexed { index, (name, meta) ->
            val y = top + lineHeight * index
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sliceColor(share.slices[index].colorIndex) }
            canvas.drawOval(RectF(legendLeft, y - 16f, legendLeft + 16f, y), dot)
            canvas.drawText(name, legendLeft + 28f, y, namePaint)
            canvas.drawText(meta, legendLeft + 28f, y + 28f, metaPaint)
        }
    }

    private fun legendName(context: Context, key: String, locale: Locale): String = when (key) {
        PortfolioAnalytics.OTHER_KEY -> context.getString(R.string.portfolio_other)
        PortfolioAnalytics.UNKNOWN_KEY -> context.getString(R.string.portfolio_unknown)
        else -> key.removePrefix("^").uppercase(locale)
    }

    private fun changeText(
        amount: BigDecimal?,
        percent: BigDecimal?,
        currency: String,
        hidden: Boolean,
        locale: Locale,
    ): String {
        val percentText = Fmt.percent(percent?.toDouble(), locale = locale)
        if (amount == null) return percentText
        return moneyOrMask(amount, currency, hidden, locale, signed = true) + "  (" + percentText + ")"
    }

    private fun moneyOrMask(
        amount: BigDecimal?,
        currency: String,
        hidden: Boolean,
        locale: Locale,
        signed: Boolean = false,
    ): String = when {
        amount == null -> Fmt.UNAVAILABLE
        hidden -> Privacy.MASK
        else -> Fmt.money(amount.toDouble(), currency, signed = signed, locale = locale)
    }

    private fun trendColor(percent: BigDecimal?, up: Int, down: Int): Int = when (percent?.signum() ?: 0) {
        -1 -> down
        else -> up
    }

    private fun sliceColor(index: Int): Int = SLICE_COLORS[Math.floorMod(index, SLICE_COLORS.size)]

    /** The portfolio screen's allocation palette, so the shared card matches the app. */
    private val SLICE_COLORS = intArrayOf(
        0xFF0F6E6E.toInt(), 0xFF3A7BD5.toInt(), 0xFF8A5CF6.toInt(), 0xFFD97706.toInt(),
        0xFFC42B2F.toInt(), 0xFF12783A.toInt(), 0xFF0891B2.toInt(), 0xFFDB2777.toInt(),
        0xFF65A30D.toInt(), 0xFF7C3AED.toInt(), 0xFFEA580C.toInt(), 0xFF475569.toInt(),
    )
}
