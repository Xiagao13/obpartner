package com.obpartner.app.widget.calendar

import android.content.Context
import android.content.Intent
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Spacer
import androidx.glance.layout.height
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.obpartner.app.MainActivity
import com.obpartner.app.calendar.ColorUtils
import com.obpartner.app.data.StorageManager
import com.obpartner.app.widget.core.WidgetGlassShell
import com.obpartner.app.widget.core.WidgetSizeTier

/**
 * OBpartner 统一自适应桌面日历微件
 * 支持任意拉伸（2×2 / 3×2 / 2×3 / 4×3+）并自动匹配最佳版式，支持 日 / 周 / 月 三态切换
 */
class CalendarWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = WidgetSizeTier.RESPONSIVE_MODE
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)
        val events = storageManager.getCachedVaultFast()
        val settings = storageManager.getSettings()
        val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()
        val theme = ColorUtils.getWidgetTheme(settings.widgetTheme)

        provideContent {
            val tier = WidgetSizeTier.from(LocalSize.current)
            val prefs = currentState<Preferences>()
            val state = CalendarWidgetStateBuilder.build(
                prefs = prefs,
                events = events,
                weekStartsOn = settings.weekStartsOn,
                tier = tier
            )
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }

            WidgetGlassShell(theme = theme, compact = tier == WidgetSizeTier.COMPACT) {
                CalendarWidgetViews.Header(
                    state = state,
                    tier = tier,
                    theme = theme,
                    openAppIntent = openAppIntent
                )

                Spacer(modifier = GlanceModifier.height(if (tier.isShort) 2.dp else 4.dp))

                with(CalendarWidgetViews) {
                    when (tier) {
                        WidgetSizeTier.COMPACT -> CompactBody(
                            state = state,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap
                        )
                        WidgetSizeTier.WIDE -> WideBody(
                            state = state,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap
                        )
                        WidgetSizeTier.TALL, WidgetSizeTier.LARGE -> TallOrLargeBody(
                            state = state,
                            tier = tier,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap
                        )
                    }
                }
            }
        }
    }
}

class CalendarWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CalendarWidget()
}
