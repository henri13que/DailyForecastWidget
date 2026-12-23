@file:Suppress("RestrictedApi")

package com.example.wuwidget.v2

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.collection.intSetOf
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import androidx.glance.material3.ColorProviders
import androidx.glance.unit.ColorProvider

data class WidgetColorPalette(
    val isLight: Boolean,
    val bg: ColorProvider,
    val primaryText: ColorProvider,
    val secondaryText: ColorProvider,
    val headerText: ColorProvider,
    val buttonBg: ColorProvider,
    val footerBg: ColorProvider,
    val activeTabBg: ColorProvider,
    val activeTabText: ColorProvider,
    val accent: ColorProvider,
    val sunAccent: ColorProvider,
    val precipText: ColorProvider,
    val snowText: ColorProvider,
    val alertBg: ColorProvider,
    val alertText: ColorProvider,
    val errorBg: ColorProvider,
    val errorText: ColorProvider
) {
    fun aqiColor(aqi: Int?): ColorProvider {
        val value = aqi ?: 0
        val color = if (isLight) {
            when {
                value <= 20 -> Color(0xFF15803D)
                value <= 40 -> Color(0xFFA16207)
                value <= 60 -> Color(0xFFC2410C)
                else -> Color(0xFFB91C1C)
            }
        } else {
            when {
                value <= 20 -> Color(0xFF4CAF50)
                value <= 40 -> Color(0xFFFFEB3B)
                value <= 60 -> Color(0xFFFF9800)
                else -> Color(0xFFF44336)
            }
        }
        return ColorProvider(color)
    }
}

object WidgetThemeSupport {

    fun isSystemDarkMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    fun isLightChartBackground(context: Context, theme: WidgetTheme): Boolean = when (theme) {
        WidgetTheme.LIGHT -> true
        WidgetTheme.MATERIAL_YOU -> !isSystemDarkMode(context)
        WidgetTheme.DARK, WidgetTheme.TRANSPARENT -> false
    }

    fun chartBackgroundColor(theme: WidgetTheme): Int? = when (theme) {
        WidgetTheme.LIGHT -> android.graphics.Color.parseColor("#F8FAFC")
        WidgetTheme.TRANSPARENT, WidgetTheme.MATERIAL_YOU -> null
        WidgetTheme.DARK -> android.graphics.Color.parseColor("#0F172A")
    }

    /**
     * Android 17 enforces strict RemoteViews bitmap memory ceilings (`mMaxWidgetBitmapMemory`).
     * Using RGB_565 (2 bytes/px) for opaque chart themes cuts IPC bitmap memory usage in half.
     */
    fun chartBitmapConfig(theme: WidgetTheme): Bitmap.Config = when (theme) {
        WidgetTheme.DARK, WidgetTheme.LIGHT -> Bitmap.Config.RGB_565
        WidgetTheme.TRANSPARENT, WidgetTheme.MATERIAL_YOU -> Bitmap.Config.ARGB_8888
    }

    fun dynamicColorProviders(context: Context) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ColorProviders(
            light = dynamicLightColorScheme(context),
            dark = dynamicDarkColorScheme(context)
        )
    } else {
        ColorProviders(
            light = lightColorScheme(),
            dark = darkColorScheme()
        )
    }

    @Composable
    fun WithWidgetTheme(
        context: Context,
        theme: WidgetTheme,
        content: @Composable (WidgetColorPalette) -> Unit
    ) {
        if (theme == WidgetTheme.MATERIAL_YOU) {
            val isLight = !isSystemDarkMode(context)
            GlanceTheme(colors = dynamicColorProviders(context)) {
                val colors = GlanceTheme.colors
                content(
                    WidgetColorPalette(
                        isLight = isLight,
                        bg = colors.surface,
                        primaryText = colors.onSurface,
                        secondaryText = colors.onSurfaceVariant,
                        headerText = colors.primary,
                        buttonBg = colors.surfaceVariant,
                        footerBg = colors.surfaceVariant,
                        activeTabBg = colors.primaryContainer,
                        activeTabText = colors.onPrimaryContainer,
                        accent = colors.primary,
                        sunAccent = ColorProvider(if (isLight) Color(0xFFD97706) else Color(0xFFFFEB3B)),
                        precipText = ColorProvider(if (isLight) Color(0xFF0284C7) else Color(0xFF29B6F6)),
                        snowText = ColorProvider(if (isLight) Color(0xFF0369A1) else Color(0xFF4FC3F7)),
                        alertBg = colors.tertiaryContainer,
                        alertText = colors.onTertiaryContainer,
                        errorBg = colors.errorContainer,
                        errorText = colors.onErrorContainer
                    )
                )
            }
        } else {
            val palette = when (theme) {
                WidgetTheme.LIGHT -> WidgetColorPalette(
                    isLight = true,
                    bg = ColorProvider(Color(0xFFF8FAFC)),
                    primaryText = ColorProvider(Color(0xFF0F172A)),
                    secondaryText = ColorProvider(Color(0xFF475569)),
                    headerText = ColorProvider(Color(0xFF334155)),
                    buttonBg = ColorProvider(Color(0xFFE2E8F0)),
                    footerBg = ColorProvider(Color(0xFFE2E8F0)),
                    activeTabBg = ColorProvider(Color(0xFF0369A1)),
                    activeTabText = ColorProvider(Color(0xFFFFFFFF)),
                    accent = ColorProvider(Color(0xFF0369A1)),
                    sunAccent = ColorProvider(Color(0xFFD97706)),
                    precipText = ColorProvider(Color(0xFF0284C7)),
                    snowText = ColorProvider(Color(0xFF0369A1)),
                    alertBg = ColorProvider(Color(0xFFFEF3C7)),
                    alertText = ColorProvider(Color(0xFF92400E)),
                    errorBg = ColorProvider(Color(0xFFFEE2E2)),
                    errorText = ColorProvider(Color(0xFF991B1B))
                )
                WidgetTheme.TRANSPARENT -> WidgetColorPalette(
                    isLight = false,
                    bg = ColorProvider(Color(0x88000000)),
                    primaryText = ColorProvider(Color(0xFFFFFFFF)),
                    secondaryText = ColorProvider(Color(0xFFCCCCCC)),
                    headerText = ColorProvider(Color(0xFFE0E0E0)),
                    buttonBg = ColorProvider(Color(0x66263746)),
                    footerBg = ColorProvider(Color(0x66202830)),
                    activeTabBg = ColorProvider(Color(0xFF1565C0)),
                    activeTabText = ColorProvider(Color(0xFFFFFFFF)),
                    accent = ColorProvider(Color(0xFF4FC3F7)),
                    sunAccent = ColorProvider(Color(0xFFFFEB3B)),
                    precipText = ColorProvider(Color(0xFF29B6F6)),
                    snowText = ColorProvider(Color(0xFF4FC3F7)),
                    alertBg = ColorProvider(Color(0xAA3E2723)),
                    alertText = ColorProvider(Color(0xFFFFCC80)),
                    errorBg = ColorProvider(Color(0xAA263746)),
                    errorText = ColorProvider(Color(0xFFFFB74D))
                )
                else -> WidgetColorPalette(
                    isLight = false,
                    bg = ColorProvider(Color(0xFF0F172A)),
                    primaryText = ColorProvider(Color(0xFFFFFFFF)),
                    secondaryText = ColorProvider(Color(0xFF94A3B8)),
                    headerText = ColorProvider(Color(0xFFB0BEC5)),
                    buttonBg = ColorProvider(Color(0xFF263746)),
                    footerBg = ColorProvider(Color(0xFF202830)),
                    activeTabBg = ColorProvider(Color(0xFF1565C0)),
                    activeTabText = ColorProvider(Color(0xFFFFFFFF)),
                    accent = ColorProvider(Color(0xFF4FC3F7)),
                    sunAccent = ColorProvider(Color(0xFFFFEB3B)),
                    precipText = ColorProvider(Color(0xFF29B6F6)),
                    snowText = ColorProvider(Color(0xFF4FC3F7)),
                    alertBg = ColorProvider(Color(0xFF3E2723)),
                    alertText = ColorProvider(Color(0xFFFFCC80)),
                    errorBg = ColorProvider(Color(0xFF263746)),
                    errorText = ColorProvider(Color(0xFFFFB74D))
                )
            }
            content(palette)
        }
    }
}

object WidgetUpdater {
    suspend fun updateAll(context: Context) {
        try {
            WuGlanceWidget().updateAll(context)
        } catch (e: Exception) {
            Log.w("WidgetUpdater", "Failed updating WuGlanceWidget", e)
        }
        try {
            WuCompactWidget().updateAll(context)
        } catch (e: Exception) {
            Log.w("WidgetUpdater", "Failed updating WuCompactWidget", e)
        }
        try {
            WuExpandedWidget().updateAll(context)
        } catch (e: Exception) {
            Log.w("WidgetUpdater", "Failed updating WuExpandedWidget", e)
        }
    }
}

/**
 * Manages Android 15–17 generated widget previews via Jetpack Glance 1.2.0 `setWidgetPreviews`,
 * respecting system rate limits (~2 updates/hour).
 */
object WidgetPreviewManager {
    private const val TAG = "WidgetPreviewManager"
    private const val MIN_PREVIEW_REFRESH_INTERVAL_MS = 45L * 60L * 1000L // 45 minutes

    suspend fun refreshPreviewsIfNeeded(context: Context, force: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return

        val now = System.currentTimeMillis()
        if (!force) {
            val lastSync = WeatherStorageV2.readLastPreviewSyncMs(context)
            if (now - lastSync < MIN_PREVIEW_REFRESH_INTERVAL_MS) return
        }

        val manager = GlanceAppWidgetManager(context)
        val homeAndKeyguard = intSetOf(
            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
            AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
        )
        val homeOnly = intSetOf(AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)

        var anySucceeded = false
        try {
            val res = manager.setWidgetPreviews(WuWidgetReceiverV2::class, homeAndKeyguard)
            if (res == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) anySucceeded = true
        } catch (e: Exception) {
            Log.w(TAG, "Standard widget preview update skipped", e)
        }
        try {
            val res = manager.setWidgetPreviews(WuCompactWidgetReceiver::class, homeAndKeyguard)
            if (res == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) anySucceeded = true
        } catch (e: Exception) {
            Log.w(TAG, "Compact widget preview update skipped", e)
        }
        try {
            val res = manager.setWidgetPreviews(WuExpandedWidgetReceiver::class, homeOnly)
            if (res == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) anySucceeded = true
        } catch (e: Exception) {
            Log.w(TAG, "Expanded widget preview update skipped", e)
        }

        if (anySucceeded) {
            WeatherStorageV2.recordPreviewSyncMs(context, now)
        }
    }

    suspend fun <T : GlanceAppWidgetReceiver> requestPin(
        context: Context,
        receiverClass: Class<T>,
        previewWidget: GlanceAppWidget,
        previewSize: DpSize
    ): Boolean {
        return try {
            GlanceAppWidgetManager(context).requestPinGlanceAppWidget(
                receiver = receiverClass,
                preview = previewWidget,
                previewSize = previewSize
            )
        } catch (e: Exception) {
            Log.w(TAG, "Pin widget request failed for ${receiverClass.simpleName}", e)
            false
        }
    }

    val STANDARD_PREVIEW_SIZE = DpSize(320.dp, 150.dp)
    val COMPACT_PREVIEW_SIZE = DpSize(250.dp, 68.dp)
    val EXPANDED_PREVIEW_SIZE = DpSize(340.dp, 250.dp)
}
