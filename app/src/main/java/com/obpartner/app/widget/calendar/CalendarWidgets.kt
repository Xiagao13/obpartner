package com.obpartner.app.widget.calendar

import android.content.Context
import android.content.Intent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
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
import com.obpartner.app.calendar.CalendarDisplayFormatter
import com.obpartner.app.calendar.ColorUtils
import com.obpartner.app.data.StorageManager
import com.obpartner.app.widget.core.WidgetGlassShell
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 1. 日历 2×2 · 日视图（固定 2×2：严格展示目标日当天的时间轴日程，不抓取其他天）
 */
class CalendarWidget2x2 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)
        val events = storageManager.getCachedVaultFast()
        val settings = storageManager.getSettings()
        val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()
        val theme = ColorUtils.getWidgetTheme(settings.widgetTheme)

        provideContent {
            val prefs = currentState<Preferences>()
            val state = CalendarWidgetStateBuilder.build(prefs, events, settings.weekStartsOn, defaultMode = "day")
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            val dateTitle = SimpleDateFormat("M月d日 E", Locale.CHINESE).format(state.targetDay)

            WidgetGlassShell(theme = theme, compactPadding = true) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity(openAppIntent))
                    ) {
                        Text(
                            text = dateTitle,
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = "${state.targetDayLunar.text} · ${state.dayEvents.size}项",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.sp),
                            maxLines = 1
                        )
                    }
                    CalendarWidgetComponents.NavControls(widgetKind = "2x2", theme = theme, compact = true)
                }

                Spacer(modifier = GlanceModifier.height(4.dp))

                CalendarWidgetComponents.DayTimelineList(
                    events = state.dayEvents,
                    maxItems = 3,
                    theme = theme,
                    storageManager = storageManager,
                    settings = settings,
                    colorMap = colorMap,
                    showExtraFields = false,
                    compact = true,
                    emptyText = "当日无日程"
                )
            }
        }
    }
}

/**
 * 2. 日历 4×2 · 周/日横板视图（固定 4×2：默认真正的 7 列周历网格，可切换为单日时间轴）
 */
class CalendarWidget4x2 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)
        val events = storageManager.getCachedVaultFast()
        val settings = storageManager.getSettings()
        val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()
        val theme = ColorUtils.getWidgetTheme(settings.widgetTheme)

        provideContent {
            val prefs = currentState<Preferences>()
            val state = CalendarWidgetStateBuilder.build(prefs, events, settings.weekStartsOn, defaultMode = "week")
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            val isDay = state.viewMode == "day"

            val title = if (isDay) {
                SimpleDateFormat("M月d日 E", Locale.CHINESE).format(state.targetDay)
            } else {
                val fmt = SimpleDateFormat("M.d", Locale.getDefault())
                "${fmt.format(state.weekDates.first())} - ${fmt.format(state.weekDates.last())}"
            }

            WidgetGlassShell(theme = theme, compactPadding = true) {
                // 顶栏：翻页 + 日期范围 + 日/周切换
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CalendarWidgetComponents.NavControls(widgetKind = "4x2", theme = theme, compact = true)
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Text(
                        text = title,
                        style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity(openAppIntent))
                    )
                    CalendarWidgetComponents.ViewModeTabs(
                        modes = listOf("day" to "日", "week" to "周"),
                        activeMode = if (isDay) "day" else "week",
                        widgetKind = "4x2",
                        theme = theme,
                        compact = true
                    )
                }

                Spacer(modifier = GlanceModifier.height(4.dp))

                if (isDay) {
                    CalendarWidgetComponents.DayTimelineList(
                        events = state.dayEvents,
                        maxItems = 3,
                        theme = theme,
                        storageManager = storageManager,
                        settings = settings,
                        colorMap = colorMap,
                        showExtraFields = settings.showContent,
                        compact = true,
                        emptyText = "当日无日程"
                    )
                } else {
                    CalendarWidgetComponents.WeekCalendarGrid(
                        modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                        state = state,
                        theme = theme,
                        storageManager = storageManager,
                        settings = settings,
                        colorMap = colorMap,
                        maxEventsPerDay = 2,
                        compact = true
                    )
                }
            }
        }
    }
}

/**
 * 3. 日历 4×4 · 完整日/周/月视图（固定 4×4：真正的格内日程月历、真正的 7 列周历、严格单日时间轴）
 */
class CalendarWidget4x4 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)
        val events = storageManager.getCachedVaultFast()
        val settings = storageManager.getSettings()
        val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()
        val theme = ColorUtils.getWidgetTheme(settings.widgetTheme)

        provideContent {
            val prefs = currentState<Preferences>()
            val state = CalendarWidgetStateBuilder.build(prefs, events, settings.weekStartsOn, defaultMode = "month")
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            val title = when (state.viewMode) {
                "day" -> SimpleDateFormat("M月d日 E", Locale.CHINESE).format(state.targetDay)
                "week" -> {
                    val fmt = SimpleDateFormat("M.d", Locale.getDefault())
                    "${fmt.format(state.weekDates.first())} - ${fmt.format(state.weekDates.last())}"
                }
                else -> SimpleDateFormat("yyyy年 M月", Locale.CHINESE).format(state.targetMonthDate)
            }
            val sub = when (state.viewMode) {
                "day" -> "${state.targetDayLunar.text} · ${state.dayEvents.size}项"
                "week" -> "本周 ${state.weekEvents.size} 项"
                else -> "本月 ${state.monthEvents.size} 项"
            }

            WidgetGlassShell(theme = theme, compactPadding = true) {
                // 顶栏
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CalendarWidgetComponents.NavControls(widgetKind = "4x4", theme = theme, compact = false)
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity(openAppIntent))
                    ) {
                        Text(
                            text = title,
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = sub,
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.sp),
                            maxLines = 1
                        )
                    }
                    CalendarWidgetComponents.ViewModeTabs(
                        modes = listOf("day" to "日", "week" to "周", "month" to "月"),
                        activeMode = state.viewMode,
                        widgetKind = "4x4",
                        theme = theme,
                        compact = false
                    )
                }

                Spacer(modifier = GlanceModifier.height(5.dp))

                when (state.viewMode) {
                    "day" -> {
                        CalendarWidgetComponents.DayTimelineList(
                            events = state.dayEvents,
                            maxItems = 6,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            showExtraFields = settings.showContent,
                            compact = false,
                            emptyText = "当日无日程"
                        )
                    }

                    "week" -> {
                        CalendarWidgetComponents.WeekCalendarGrid(
                            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                            state = state,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            maxEventsPerDay = 4,
                            compact = false
                        )
                    }

                    else -> {
                        val hasSelected = state.selectedDate != null
                        CalendarWidgetComponents.MonthCalendarGrid(
                            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                            state = state,
                            weekStartsOn = settings.weekStartsOn,
                            widgetKind = "4x4",
                            theme = theme,
                            settings = settings,
                            colorMap = colorMap,
                            maxPillsPerCell = if (hasSelected) 1 else 2
                        )

                        // 点击某天格子时，底部浮出该日详细日程条（可点 ✕ 收起恢复满屏月历）
                        if (hasSelected) {
                            Spacer(modifier = GlanceModifier.height(4.dp))
                            Column(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .background(theme.cardBg)
                                    .cornerRadius(6.dp)
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = GlanceModifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${SimpleDateFormat("M月d日 E", Locale.CHINESE).format(state.selectedDate!!)} (${state.selectedDayEvents.size})",
                                        style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        modifier = GlanceModifier.defaultWeight()
                                    )
                                    Text(
                                        text = "收起 ✕",
                                        style = TextStyle(color = ColorProvider(theme.accent), fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                                        modifier = GlanceModifier.clickable(
                                            actionRunCallback<CalendarWidgetAction>(
                                                actionParametersOf(
                                                    CalendarWidgetAction.actionKey to "select_day",
                                                    CalendarWidgetAction.dateTsKey to 0L,
                                                    CalendarWidgetAction.widgetKindKey to "4x4"
                                                )
                                            )
                                        )
                                    )
                                }
                                if (state.selectedDayEvents.isEmpty()) {
                                    Text(
                                        text = "当日无日程",
                                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 9.sp),
                                        maxLines = 1,
                                        modifier = GlanceModifier.padding(top = 2.dp)
                                    )
                                } else {
                                    for (ev in state.selectedDayEvents.take(2)) {
                                        CalendarWidgetComponents.DayTimelineCard(
                                            event = ev,
                                            theme = theme,
                                            storageManager = storageManager,
                                            settings = settings,
                                            colorMap = colorMap,
                                            showExtraFields = false,
                                            compact = true
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 4. 日历 4×1 · 今日日程条（固定 4×1 单行胶囊：严格显示今天日期 + 今天当前/下一条日程时间与约定内容）
 */
class CalendarWidget4x1 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)
        val events = storageManager.getCachedVaultFast()
        val settings = storageManager.getSettings()
        val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()
        val theme = ColorUtils.getWidgetTheme(settings.widgetTheme)

        provideContent {
            val prefs = currentState<Preferences>()
            val state = CalendarWidgetStateBuilder.build(prefs, events, settings.weekStartsOn, defaultMode = "day")
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            val nowMs = state.today.time
            val focusEvent = state.todayEvents.firstOrNull { it.end >= nowMs } ?: state.todayEvents.firstOrNull()

            WidgetGlassShell(theme = theme, compactPadding = true) {
                Row(
                    modifier = GlanceModifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = GlanceModifier
                            .width(64.dp)
                            .clickable(actionStartActivity(openAppIntent))
                    ) {
                        Text(
                            text = SimpleDateFormat("M/d E", Locale.CHINESE).format(state.today),
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = state.todayLunar.text,
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.5.sp),
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = GlanceModifier.width(1.dp).height(26.dp).background(theme.dividerColor)
                    ) {}
                    Spacer(modifier = GlanceModifier.width(8.dp))

                    if (focusEvent == null) {
                        Text(
                            text = "今日无日程",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp),
                            maxLines = 1,
                            modifier = GlanceModifier
                                .defaultWeight()
                                .clickable(actionStartActivity(openAppIntent))
                        )
                    } else {
                        val openEvIntent = storageManager.createOpenObsidianIntent(focusEvent.path, focusEvent.vaultRelativePath)
                        val formatted = CalendarDisplayFormatter.format(focusEvent, settings)
                        val accentColor = ColorUtils.stringToColor(focusEvent.colorValue, isDark = theme.id != "light", mode = "border", colorMap = colorMap)

                        Box(
                            modifier = GlanceModifier
                                .width(3.5.dp)
                                .height(26.dp)
                                .background(accentColor)
                                .cornerRadius(2.dp)
                        ) {}
                        Spacer(modifier = GlanceModifier.width(6.dp))

                        Column(
                            modifier = GlanceModifier
                                .defaultWeight()
                                .clickable(actionStartActivity(openEvIntent))
                        ) {
                            Text(
                                text = formatted.timeRange,
                                style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                            Text(
                                text = formatted.compactInline,
                                style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                        }

                        if (state.todayEvents.size > 1) {
                            Text(
                                text = "+${state.todayEvents.size - 1}",
                                style = TextStyle(color = ColorProvider(theme.accent), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                modifier = GlanceModifier.padding(start = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

class CalendarWidget2x2Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CalendarWidget2x2()
}

class CalendarWidget4x2Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CalendarWidget4x2()
}

class CalendarWidget4x4Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CalendarWidget4x4()
}

class CalendarWidget4x1Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CalendarWidget4x1()
}
