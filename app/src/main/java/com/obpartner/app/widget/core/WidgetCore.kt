package com.obpartner.app.widget.core

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import com.obpartner.app.calendar.WidgetThemeConfig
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
        tightPadding -> 14.dp
        compactPadding -> 14.dp
        else -> 18.dp
    }
    val innerRadius = when {
        tightPadding -> 13.dp
        compactPadding -> 13.dp
        else -> 17.dp
    }
    val innerPad = when {
        tightPadding -> 5.dp
        compactPadding -> 7.dp
        else -> 9.dp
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
 */
object WidgetRefreshManager {

    suspend fun refreshCalendar(context: Context) {
        try { CalendarWidget2x2().updateAll(context) } catch (_: Exception) {}
        try { CalendarWidget4x1().updateAll(context) } catch (_: Exception) {}
        try { CalendarWidget4x2().updateAll(context) } catch (_: Exception) {}
        try { CalendarWidget4x4().updateAll(context) } catch (_: Exception) {}
    }

    suspend fun refreshTasks(context: Context) {
        try { TasksWidget2x2().updateAll(context) } catch (_: Exception) {}
        try { TasksWidget4x2().updateAll(context) } catch (_: Exception) {}
    }

    suspend fun refreshAll(context: Context) {
        refreshCalendar(context)
        refreshTasks(context)
    }

    fun refreshAllAsync(context: Context) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            refreshAll(appContext)
        }
    }

    fun refreshTasksAsync(context: Context) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            refreshTasks(appContext)
        }
    }
}
