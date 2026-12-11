package com.obpartner.app.widget.tasks

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.*
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.obpartner.app.MainActivity
import com.obpartner.app.calendar.CalendarUtils
import com.obpartner.app.calendar.ColorUtils
import com.obpartner.app.calendar.WidgetThemeConfig
import com.obpartner.app.data.StorageManager
import com.obpartner.app.model.TaskItem
import com.obpartner.app.widget.core.WidgetGlassShell
import com.obpartner.app.widget.core.WidgetRefreshManager
import com.obpartner.app.worker.VaultSyncWorker
import java.util.Date

object TasksWidgetKeys {
    val LAST_UPDATED_TS = longPreferencesKey("tasks_last_updated_ts")
}

/**
 * 1. 待办 2×2 · 速览（固定 2×2 布局：原生 Column 展示前 3 条紧急待办，一键勾选）
 */
class TasksWidget2x2 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)

        provideContent {
            val prefs = currentState<Preferences>()
            @Suppress("UNUSED_VARIABLE")
            val versionTs = prefs[TasksWidgetKeys.LAST_UPDATED_TS] ?: 0L
            @Suppress("UNUSED_VARIABLE")
            val refreshTick = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.REFRESH_TICK] ?: 0L
            val themeId = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.THEME_ID] ?: storageManager.getRawLocalSettings().widgetTheme
            val theme = ColorUtils.getWidgetTheme(themeId)
            val tasks = storageManager.getCachedTasksFast()
            val pending = tasks.filter { !it.isCompleted }.sortedWith(
                compareByDescending<TaskItem> { it.isOverdue }.thenBy { it.explicitEnd ?: Long.MAX_VALUE }
            )
            val completedCount = tasks.count { it.isCompleted }
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            WidgetGlassShell(theme = theme, compactPadding = true) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "待办",
                        style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Text(
                        text = " $completedCount/${tasks.size}",
                        style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Box(
                        modifier = GlanceModifier
                            .width(24.dp)
                            .height(22.dp)
                            .background(theme.pillBg)
                            .cornerRadius(6.dp)
                            .clickable(actionRunCallback<SyncTasksWidgetAction>()),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "↻",
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    Text(
                        text = "↗",
                        style = TextStyle(color = ColorProvider(theme.accent), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        modifier = GlanceModifier.clickable(actionStartActivity(openAppIntent))
                    )
                }

                Spacer(modifier = GlanceModifier.height(4.dp))

                if (pending.isEmpty()) {
                    Box(
                        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (tasks.isNotEmpty()) "全部搞定 🎉" else "暂无待办",
                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 10.5.sp),
                            maxLines = 1
                        )
                    }
                } else {
                    Column(modifier = GlanceModifier.fillMaxWidth()) {
                        for (task in pending.take(3)) {
                            TaskCardRow(
                                task = task,
                                widgetKind = "2x2",
                                theme = theme,
                                storageManager = storageManager,
                                compact = true
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 2. 待办 4×2 · 清单（固定 4×2 布局：原生 Column 展示前 4 条待办，超期标红置顶，一键勾选）
 */
class TasksWidget4x2 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)

        provideContent {
            val prefs = currentState<Preferences>()
            @Suppress("UNUSED_VARIABLE")
            val versionTs = prefs[TasksWidgetKeys.LAST_UPDATED_TS] ?: 0L
            @Suppress("UNUSED_VARIABLE")
            val refreshTick = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.REFRESH_TICK] ?: 0L
            val themeId = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.THEME_ID] ?: storageManager.getRawLocalSettings().widgetTheme
            val theme = ColorUtils.getWidgetTheme(themeId)
            val tasks = storageManager.getCachedTasksFast()
            val pending = tasks.filter { !it.isCompleted }.sortedWith(
                compareByDescending<TaskItem> { it.isOverdue }.thenBy { it.explicitEnd ?: Long.MAX_VALUE }
            )
            val overdueCount = pending.count { it.isOverdue }
            val completedCount = tasks.count { it.isCompleted }
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            WidgetGlassShell(theme = theme, compactPadding = false) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "今日待办",
                        style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Text(
                        text = if (overdueCount > 0) " $completedCount/${tasks.size} · 超期$overdueCount" else " $completedCount/${tasks.size}",
                        style = TextStyle(
                            color = ColorProvider(if (overdueCount > 0) Color(0xFFFF8A80) else theme.highlight),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Box(
                        modifier = GlanceModifier
                            .width(26.dp)
                            .height(24.dp)
                            .background(theme.pillBg)
                            .cornerRadius(6.dp)
                            .clickable(actionRunCallback<SyncTasksWidgetAction>()),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "↻",
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Text(
                        text = "App ↗",
                        style = TextStyle(color = ColorProvider(theme.accent), fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                        modifier = GlanceModifier.clickable(actionStartActivity(openAppIntent))
                    )
                }

                Spacer(modifier = GlanceModifier.height(4.dp))

                if (pending.isEmpty()) {
                    Box(
                        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (tasks.isNotEmpty()) "待办已全部搞定 🎉" else "请先在 App 刷新同步",
                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 11.sp),
                            maxLines = 1
                        )
                    }
                } else {
                    Column(modifier = GlanceModifier.fillMaxWidth()) {
                        for (task in pending.take(4)) {
                            TaskCardRow(
                                task = task,
                                widgetKind = "4x2",
                                theme = theme,
                                storageManager = storageManager,
                                compact = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskCardRow(
    task: TaskItem,
    widgetKind: String,
    theme: WidgetThemeConfig,
    storageManager: StorageManager,
    compact: Boolean
) {
    val openObsidianIntent = storageManager.createOpenObsidianIntent(task.path, task.vaultRelativePath)

    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(vertical = 1.5.dp)
            .background(theme.cardBg)
            .cornerRadius(6.dp)
            .padding(horizontal = 6.dp, vertical = if (compact) 3.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = GlanceModifier
                .size(if (compact) 18.dp else 20.dp)
                .background(if (!theme.isDark) Color(0x206366F1) else Color(0x33FFFFFF))
                .cornerRadius(4.dp)
                .clickable(
                    actionRunCallback<ToggleTaskAction>(
                        actionParametersOf(
                            ToggleTaskAction.taskPathKey to task.path,
                            ToggleTaskAction.widgetKindKey to widgetKind
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "○",
                style = TextStyle(color = ColorProvider(theme.subText), fontSize = if (compact) 10.sp else 11.sp),
                maxLines = 1
            )
        }

        Spacer(modifier = GlanceModifier.width(6.dp))

        Column(
            modifier = GlanceModifier
                .defaultWeight()
                .clickable(actionStartActivity(openObsidianIntent))
        ) {
            Text(
                text = if (task.isOverdue) "[超期] ${task.name}" else task.name,
                style = TextStyle(
                    color = ColorProvider(if (task.isOverdue) Color(0xFFFF8A80) else theme.headerText),
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1
            )
            task.explicitEnd?.let { endTime ->
                Text(
                    text = "截止: ${CalendarUtils.formatDate(Date(endTime))}",
                    style = TextStyle(
                        color = ColorProvider(if (task.isOverdue) Color(0xFFFF5252) else theme.subText),
                        fontSize = 8.5.sp
                    ),
                    maxLines = 1
                )
            }
        }

        Text(
            text = "↗",
            style = TextStyle(color = ColorProvider(theme.accent), fontSize = 10.sp),
            modifier = GlanceModifier.clickable(actionStartActivity(openObsidianIntent))
        )
    }
}

/**
 * 桌面待办一键勾选完成回调
 */
class ToggleTaskAction : ActionCallback {
    companion object {
        val taskPathKey = ActionParameters.Key<String>("task_path")
        val widgetKindKey = ActionParameters.Key<String>("task_widget_kind")
    }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val path = parameters[taskPathKey] ?: return
        val storageManager = StorageManager(context)
        storageManager.updateSingleTaskStatus(path, "Done")

        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                this[TasksWidgetKeys.LAST_UPDATED_TS] = System.currentTimeMillis()
            }
        }
        WidgetRefreshManager.refreshTasks(context)
    }
}

/**
 * 桌面待办一键后台同步回调（不开 App 即可增量扫描 Obsidian 并刷新全部组件）
 */
class SyncTasksWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        VaultSyncWorker.triggerImmediateSync(context)
    }
}

class TasksWidget2x2Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TasksWidget2x2()
}

class TasksWidget4x2Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TasksWidget4x2()
}
