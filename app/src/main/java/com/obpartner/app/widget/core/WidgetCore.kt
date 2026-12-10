package com.obpartner.app.widget.core

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.obpartner.app.calendar.WidgetThemeConfig
import com.obpartner.app.data.StorageManager
import com.obpartner.app.widget.calendar.CalendarWidget2x2
import com.obpartner.app.widget.calendar.CalendarWidget4x1
import com.obpartner.app.widget.calendar.CalendarWidget4x2
import com.obpartner.app.widget.calendar.CalendarWidget4x4
import com.obpartner.app.widget.tasks.TasksWidget2x2
import com.obpartner.app.widget.tasks.TasksWidget4x2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 全局微件状态键：用于强制触发存活 Glance Session 毫秒级重组（修复换肤/刷新延迟）
 */
object WidgetGlobalKeys {
    val THEME_ID = stringPreferencesKey("global_widget_theme")
    val REFRESH_TICK = longPreferencesKey("global_refresh_tick")
}

/**
 * 统一的毛玻璃/多主题微件外层容器
 */
@Composable
fun WidgetGlassShell(
    theme: WidgetThemeConfig,
    compactPadding: Boolean = false,
    tightPadding: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val outerRadius = when {
        tightPadding -> (theme.outerRadiusDp - 2).coerceAtLeast(12).dp
        compactPadding -> theme.outerRadiusDp.dp
        else -> (theme.outerRadiusDp + 2).dp
    }
    val innerRadius = (outerRadius.value - 1f).coerceAtLeast(11f).dp
    val innerPad = when {
        tightPadding -> 6.dp
        compactPadding -> 8.dp
        else -> 10.dp
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(theme.glassBorder)
            .cornerRadius(outerRadius)
            .padding(1.dp)
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(theme.widgetBg)
                .cornerRadius(innerRadius)
                .padding(innerPad),
            content = content
        )
    }
}

/**
 * 桌面微件统一刷新管理器（全项目唯一刷新入口）
 * 通过向每个存活微件实例写入 THEME_ID + REFRESH_TICK 强制触发即时重组，杜绝 45 秒会话缓存延迟
 */
object WidgetRefreshManager {

    private suspend inline fun <reified T : GlanceAppWidget> forceUpdateWidgets(
        context: Context,
        widget: T,
        themeId: String,
        tick: Long
    ) {
        try {
            val manager = GlanceAppWidgetManager(context)
            val ids = manager.getGlanceIds(T::class.java)
            for (glanceId in ids) {
                try {
                    updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                        prefs.toMutablePreferences().apply {
                            this[WidgetGlobalKeys.THEME_ID] = themeId
                            this[WidgetGlobalKeys.REFRESH_TICK] = tick
                        }
                    }
                    widget.update(context, glanceId)
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    suspend fun refreshCalendar(context: Context) {
        val themeId = StorageManager(context).getRawLocalSettings().widgetTheme
        val tick = System.currentTimeMillis()
        forceUpdateWidgets(context, CalendarWidget2x2(), themeId, tick)
        forceUpdateWidgets(context, CalendarWidget4x1(), themeId, tick)
        forceUpdateWidgets(context, CalendarWidget4x2(), themeId, tick)
        forceUpdateWidgets(context, CalendarWidget4x4(), themeId, tick)
    }

    suspend fun refreshTasks(context: Context) {
        val themeId = StorageManager(context).getRawLocalSettings().widgetTheme
        val tick = System.currentTimeMillis()
        forceUpdateWidgets(context, TasksWidget2x2(), themeId, tick)
        forceUpdateWidgets(context, TasksWidget4x2(), themeId, tick)
    }

    suspend fun refreshAll(context: Context) {
        refreshCalendar(context)
        refreshTasks(context)
    }

    fun refreshAllAsync(context: Context) {
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            refreshAll(appCtx)
        }
    }

    fun refreshTasksAsync(context: Context) {
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            refreshTasks(appCtx)
        }
    }
}
