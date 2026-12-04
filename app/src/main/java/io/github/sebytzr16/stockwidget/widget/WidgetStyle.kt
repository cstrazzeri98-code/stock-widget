package io.github.sebytzr16.stockwidget.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.sebytzr16.stockwidget.R
import io.github.sebytzr16.stockwidget.core.Settings
import io.github.sebytzr16.stockwidget.core.WidgetTheme
import io.github.sebytzr16.stockwidget.core.widget.WidgetAppearance
import io.github.sebytzr16.stockwidget.core.widget.WidgetDensity
import io.github.sebytzr16.stockwidget.core.widget.keepsResourceTextColor
import io.github.sebytzr16.stockwidget.core.widget.readableWidgetText
import io.github.sebytzr16.stockwidget.core.widget.widgetSurfaceColor
import kotlin.math.roundToInt

internal class WidgetStyle(
    private val context: Context,
    private val appearance: WidgetAppearance,
    settings: Settings,
) {
    private data class Palette(val text: Int, val secondary: Int, val divider: Int, val up: Int, val down: Int)

    private val light = Palette(0xFF141615.toInt(), 0xFF575C5A.toInt(), 0x14000000, 0xFF12783A.toInt(), 0xFFC42B2F.toInt())
    private val dark = Palette(0xFFECEEED.toInt(), 0xFFA6ACA9.toInt(), 0x1FFFFFFF, 0xFF45C97A.toInt(), 0xFFF2706F.toInt())
    private val systemDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val system = appearance.theme == WidgetTheme.SYSTEM
    private val palette = when (appearance.theme) {
        WidgetTheme.SYSTEM -> if (systemDark) dark else light
        WidgetTheme.LIGHT -> light
        WidgetTheme.DARK, WidgetTheme.BLACK -> dark
    }
    private val dynamic = settings.dynamicColor && Build.VERSION.SDK_INT >= 31
    private val backgroundResource = when (appearance.theme) {
        WidgetTheme.LIGHT -> R.drawable.widget_bg_light
        WidgetTheme.DARK -> R.drawable.widget_bg_dark
        WidgetTheme.BLACK -> R.drawable.widget_bg_black_forced
        WidgetTheme.SYSTEM -> when {
            settings.pureBlack -> R.drawable.widget_bg_black
            dynamic -> R.drawable.widget_bg_dynamic
            else -> R.drawable.widget_bg
        }
    }
    private val themeSurface = when (appearance.theme) {
        WidgetTheme.LIGHT -> 0xFFFFFFFF.toInt()
        WidgetTheme.DARK -> 0xFF1C1F1E.toInt()
        WidgetTheme.BLACK -> 0xFF000000.toInt()
        WidgetTheme.SYSTEM -> context.getColor(when {
            settings.pureBlack -> R.color.widget_bg_black
            dynamic -> R.color.widget_bg_dynamic
            else -> R.color.widget_bg
        })
    }
    private val customSurface = appearance.backgroundArgb != null || appearance.opacity != 100 ||
        appearance.cornerRadiusDp != WidgetAppearance.DEFAULT_CORNER_RADIUS_DP
    /** Opaque: a translucent pick is composited over the theme surface, never over the wallpaper. */
    private val surface = widgetSurfaceColor(appearance.backgroundArgb, appearance.opacity, themeSurface)
    private val customColors = appearance.backgroundArgb != null || appearance.textArgb != null || appearance.opacity != 100
    private val scale = appearance.textScale.takeIf { it.isFinite() }
        ?.coerceIn(WidgetAppearance.MIN_TEXT_SCALE, WidgetAppearance.MAX_TEXT_SCALE) ?: 1f
    val compact = appearance.density == WidgetDensity.COMPACT

    fun text(views: RemoteViews, id: Int, sp: Float, secondary: Boolean = false, trend: Boolean? = null, autoSize: Boolean = false) {
        fun color(p: Palette): Int = when (trend) {
            true -> p.up
            false -> p.down
            null -> if (secondary) p.secondary else p.text
        }
        when {
            customColors -> {
                val desired = appearance.textArgb ?: color(palette)
                views.setTextColor(id, readableWidgetText(desired, surface, palette.text))
            }
            keepsResourceTextColor(appearance.theme, customColors, Build.VERSION.SDK_INT, trend) -> Unit
            system && Build.VERSION.SDK_INT >= 31 -> views.setColorInt(id, "setTextColor", color(light), color(dark))
            system && trend != null -> views.setTextColor(id, if (trend) ChartBitmap.UP else ChartBitmap.DOWN)
            else -> views.setTextColor(id, color(palette))
        }
        if (!autoSize) views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sp * scale)
    }

    fun value(views: RemoteViews, id: Int, value: String?, autoSizeMultiplier: Float? = null) {
        val multiplier = autoSizeMultiplier?.times(scale) ?: 1f
        val text = if (value != null && multiplier != 1f) SpannableString(value).apply {
            setSpan(RelativeSizeSpan(multiplier), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else value
        views.setTextViewText(id, text)
        views.setViewVisibility(id, if (value == null) View.GONE else View.VISIBLE)
    }

    fun padding(views: RemoteViews, id: Int, left: Int, top: Int, right: Int, bottom: Int) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        views.setViewPadding(id, dp(left), dp(top), dp(right), dp(bottom))
    }

    fun divider(views: RemoteViews) {
        // A SYSTEM widget keeps @color/widget_divider so the launcher's day/night variant follows the theme.
        if (!system || customColors) views.setInt(R.id.divider, "setBackgroundColor", palette.divider)
    }

    fun refreshIcon(views: RemoteViews) {
        // The icon is tinted by @color/widget_text2, which has a night variant; a baked tint would not update.
        if (system && !customColors) return
        val color = if (customColors) readableWidgetText(appearance.textArgb ?: palette.secondary, surface, palette.text)
        else palette.secondary
        views.setInt(R.id.list_refresh, "setColorFilter", color)
    }

    fun background(views: RemoteViews, widthDp: Int, heightDp: Int, kind: WidgetKind) {
        views.setInt(android.R.id.background, "setBackgroundResource", if (customSurface) android.R.color.transparent else backgroundResource)
        views.setViewVisibility(R.id.widget_surface, if (customSurface) View.VISIBLE else View.GONE)
        if (customSurface) {
            val scale = minOf(context.resources.displayMetrics.density, 480f / maxOf(widthDp, heightDp, 1))
            val width = (widthDp * scale).roundToInt().coerceAtLeast(1)
            val height = (heightDp * scale).roundToInt().coerceAtLeast(1)
            val radius = (appearance.cornerRadiusDp.coerceAtLeast(0) * scale).coerceAtMost(minOf(width, height) / 2f)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = surface })
            views.setImageViewBitmap(R.id.widget_surface, bitmap)
        }
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        when {
            kind == WidgetKind.SINGLE && (widthDp < 150 || compact) -> padding(views, R.id.widget_body, 8, 2, 8, 2)
            kind == WidgetKind.TILE && compact -> padding(views, R.id.widget_body, 6, 1, 6, 1)
            kind == WidgetKind.TILE -> Unit
            compact && kind == WidgetKind.STRIP -> padding(views, R.id.widget_body, 4, 0, 4, 0)
            compact -> padding(views, R.id.widget_body, 8, 4, 8, 4)
            kind == WidgetKind.STRIP -> padding(views, R.id.widget_body, if (rtl) 10 else 6, 0, if (rtl) 6 else 10, 0)
            kind == WidgetKind.LIST -> padding(views, R.id.widget_body, if (rtl) 6 else 16, 6, if (rtl) 16 else 6, 6)
            else -> padding(views, R.id.widget_body, 14, 14, 14, 14)
        }
    }
}
