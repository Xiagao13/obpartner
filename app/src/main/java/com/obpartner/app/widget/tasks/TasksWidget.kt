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
import androidx.glance.LocalSize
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
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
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
import com.obpartner.app.widget.core.WidgetSizeTier
import java.util.Date

object TasksWidgetKeys {
    val LAST_UPDATED_TS = longPreferencesKey("tasks_last_updated_ts")
}

/**
 * OBpartner 统一自适应桌面待办微件
 * - 严禁在微件内同步扫盘，只读高速磁盘/内存快照
 * - 勾选完成后写入 Glance DataStore 时间戳并定向刷新当前微件，保证 100% 即时重组
 */
class TasksWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = WidgetSizeTier.RESPONSIVE_MODE
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)
        val settings = storageManager.getSettings()
        val theme = ColorUtils.getWidgetTheme(settings.widgetTheme)

        provideContent {
            // 订阅 DataStore 变更，确保勾选完成时 45s 保活会话内立刻重读最新缓存
            @Suppress("UNUSED_VARIABLE")
            val versionTs = currentState<Preferences>()[TasksWidgetKeys.LAST_UPDATED_TS] ?: 0L
            val tasks = storageManager.getCachedTasksFast()
            val tier = WidgetSizeTier.from(LocalSize.current)

            val overdueTasks = tasks.filter { it.isOverdue && !it.isCompleted }
            val doingTasks = tasks.filter { !it.isOverdue && !it.isCompleted }
            val completedCount = tasks.count { it.isCompleted }

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }

            WidgetGlassShell(theme = theme, compact = tier == WidgetSizeTier.COMPACT) {
                // 顶部栏
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (tier == WidgetSizeTier.COMPACT) "待办" else "今日待办",
                        style = TextStyle(
                            color = ColorProvider(theme.headerText),
                            fontSize = if (tier == WidgetSizeTier.COMPACT) 12.sp else 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = " $completedCount/${tasks.size}",
                        style = TextStyle(
                            color = ColorProvider(theme.highlight),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Text(
                        text = if (tier == WidgetSizeTier.COMPACT) "↗" else "App ↗",
                        style = TextStyle(
                            color = ColorProvider(theme.accent),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = GlanceModifier.clickable(actionStartActivity(openAppIntent))
                    )
                }

                Spacer(modifier = GlanceModifier.height(4.dp))

                if (overdueTasks.isEmpty() && doingTasks.isEmpty()) {
                    Box(
                        modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (tasks.isNotEmpty()) "待办已全部搞定 🎉" else "请先在 App 刷新同步",
                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 10.5.sp),
                            maxLines = 1
                        )
                    }
                } else if (tier == WidgetSizeTier.COMPACT) {
                    val urgent = (overdueTasks + doingTasks).take(4)
                    LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                        items(urgent) { task ->
                            TaskItemRow(
                                task = task,
                                isOverdue = task.isOverdue,
                                theme = theme,
                                storageManager = storageManager,
                                compact = true
                            )
                        }
                    }
                } else {
                    LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                        if (overdueTasks.isNotEmpty()) {
                            item {
                                Text(
                                    text = "⚠️ 超期 (${overdueTasks.size})",
                                    style = TextStyle(
                                        color = ColorProvider(Color(0xFFFF5252)),
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1,
                                    modifier = GlanceModifier.padding(vertical = 1.dp)
                                )
                            }
                            items(overdueTasks) { task ->
                                TaskItemRow(task, isOverdue = true, theme = theme, storageManager = storageManager, compact = false)
                            }
                        }

                        if (doingTasks.isNotEmpty()) {
                            item {
                                Text(
                                    text = "📌 进行中 (${doingTasks.size})",
                                    style = TextStyle(
                                        color = ColorProvider(theme.highlight),
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1,
                                    modifier = GlanceModifier.padding(top = 2.dp, bottom = 1.dp)
                                )
                            }
                            items(doingTasks) { task ->
                                TaskItemRow(task, isOverdue = false, theme = theme, storageManager = storageManager, compact = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskItemRow(
    task: TaskItem,
    isOverdue: Boolean,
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
            .padding(horizontal = 6.dp, vertical = if (compact) 3.dp else 4.5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = GlanceModifier
                .size(if (compact) 18.dp else 20.dp)
                .background(if (theme.id == "light") Color(0x206366F1) else Color(0x33FFFFFF))
                .cornerRadius(4.dp)
                .clickable(
                    actionRunCallback<ToggleTaskAction>(
                        actionParametersOf(ToggleTaskAction.taskPathKey to task.path)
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
                text = task.name,
                style = TextStyle(
                    color = ColorProvider(if (isOverdue) Color(0xFFFF8A80) else theme.headerText),
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1
            )
            task.explicitEnd?.let { endTime ->
                Text(
                    text = "截止: ${CalendarUtils.formatDate(Date(endTime))}",
                    style = TextStyle(
                        color = ColorProvider(if (isOverdue) Color(0xFFFF5252) else theme.subText),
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
        TasksWidget().update(context, glanceId)
    }
}

class TasksWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TasksWidget()
}
