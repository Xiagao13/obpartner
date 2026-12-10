package com.obpartner.app.widget.calendar

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color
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
import com.obpartner.app.calendar.CalendarUtils
import com.obpartner.app.calendar.ColorUtils
import com.obpartner.app.data.StorageManager
import com.obpartner.app.widget.core.WidgetGlassShell
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 1. 日历 2×2 · 今日卡（固定 2×2 布局：顶部日期+翻页，下方直接原生列 3 条具体日程与精确时间）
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
            val useUpcoming = state.dayEvents.isEmpty() && state.dayOffset == 0 && state.upcomingEvents.isNotEmpty()
            val list = if (useUpcoming) state.upcomingEvents else state.dayEvents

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
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = if (useUpcoming) "今日空闲 · 近期日程" else "${state.targetDayLunar.text} · ${state.dayEvents.size}项",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.sp),
                            maxLines = 1
                        )
                    }
                    CalendarWidgetComponents.NavControls(widgetKind = "2x2", theme = theme, compact = true)
                }

                Spacer(modifier = GlanceModifier.height(4.dp))

                CalendarWidgetComponents.EventListColumn(
                    events = list,
                    maxItems = 3,
                    theme = theme,
                    storageManager = storageManager,
                    settings = settings,
                    colorMap = colorMap,
                    showDate = useUpcoming,
                    showExtraFields = false,
                    compact = true,
                    emptyText = "当日无日程 🎉"
                )
            }
        }
    }
}

/**
 * 2. 日历 4×2 · 周/日横条（固定 4×2 布局：左侧大字日期与切换，右侧原生列 3 条具体日程与精确时间）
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
            val state = CalendarWidgetStateBuilder.build(prefs, events, settings.weekStartsOn, defaultMode = "day")
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            val isWeek = state.viewMode == "week"

            val panelDate = if (isWeek) state.today else state.targetDay
            val panelLunar = if (isWeek) state.todayLunar else state.targetDayLunar

            val useUpcoming = !isWeek && state.dayEvents.isEmpty() && state.dayOffset == 0 && state.upcomingEvents.isNotEmpty()
            val list = when {
                isWeek -> state.weekEvents
                useUpcoming -> state.upcomingEvents
                else -> state.dayEvents
            }

            WidgetGlassShell(theme = theme, compactPadding = false) {
                Row(
                    modifier = GlanceModifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左侧：大字日期 + 农历 + 翻页 + 日/周切换
                    Column(
                        modifier = GlanceModifier.width(96.dp).fillMaxHeight(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = GlanceModifier.clickable(actionStartActivity(openAppIntent))) {
                            Text(
                                text = SimpleDateFormat("d", Locale.getDefault()).format(panelDate),
                                style = TextStyle(color = ColorProvider(theme.dateNumText), fontSize = 26.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                            Text(
                                text = SimpleDateFormat("M月 EEEE", Locale.CHINESE).format(panelDate),
                                style = TextStyle(color = ColorProvider(theme.subText), fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1
                            )
                            Text(
                                text = "${panelLunar.text}${when (panelLunar.holidayStatus) { "work" -> " (班)"; "holiday" -> " (休)"; else -> "" }}",
                                style = TextStyle(
                                    color = ColorProvider(if (panelLunar.holidayStatus == "holiday") Color(0xFFFF5252) else theme.subText),
                                    fontSize = 8.sp
                                ),
                                maxLines = 1
                            )
                        }

                        Spacer(modifier = GlanceModifier.height(4.dp))

                        CalendarWidgetComponents.NavControls(widgetKind = "4x2", theme = theme, compact = true)

                        Spacer(modifier = GlanceModifier.height(3.dp))

                        CalendarWidgetComponents.ViewModeTabs(
                            modes = listOf("day" to "日", "week" to "周"),
                            activeMode = if (isWeek) "week" else "day",
                            widgetKind = "4x2",
                            theme = theme,
                            compact = true
                        )
                    }

                    Box(
                        modifier = GlanceModifier.width(1.dp).fillMaxHeight().background(theme.dividerColor)
                    ) {}
                    Spacer(modifier = GlanceModifier.width(8.dp))

                    // 右侧：具体日程与精确起止时间
                    Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                        val rightHeader = when {
                            isWeek -> {
                                val fmt = SimpleDateFormat("M.d", Locale.getDefault())
                                "本周 ${fmt.format(state.weekDates.first())}-${fmt.format(state.weekDates.last())} (${state.weekEvents.size})"
                            }
                            useUpcoming -> "今日无日程 · 近期安排 (${state.upcomingEvents.size})"
                            else -> "当日日程 (${state.dayEvents.size})"
                        }
                        Text(
                            text = rightHeader,
                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            modifier = GlanceModifier.padding(bottom = 2.dp)
                        )

                        CalendarWidgetComponents.EventListColumn(
                            events = list,
                            maxItems = 3,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            showDate = isWeek || useUpcoming,
                            showExtraFields = false,
                            compact = true,
                            emptyText = if (isWeek) "本周暂无日程 🎉" else "当日无日程 🎉"
                        )
                    }
                }
            }
        }
    }
}

/**
 * 3. 日历 4×4 · 完整视图（固定 4×4 布局：支持 日/周/月 完整视图，底部原生列 4 条具体日程与时间）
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
                    "本周 ${fmt.format(state.weekDates.first())}-${fmt.format(state.weekDates.last())}"
                }
                else -> SimpleDateFormat("yyyy年 M月", Locale.CHINESE).format(state.targetMonthDate)
            }
            val sub = when (state.viewMode) {
                "day" -> "${state.targetDayLunar.text} · 共 ${state.dayEvents.size} 项"
                "week" -> "本周共 ${state.weekEvents.size} 项日程"
                else -> "当月共 ${state.monthEvents.size} 项日程"
            }

            WidgetGlassShell(theme = theme, compactPadding = false) {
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
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = sub,
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.5.sp),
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

                Spacer(modifier = GlanceModifier.height(6.dp))

                when (state.viewMode) {
                    "day" -> {
                        val useUpcoming = state.dayEvents.isEmpty() && state.dayOffset == 0 && state.upcomingEvents.isNotEmpty()
                        if (useUpcoming) {
                            Text(
                                text = "今日无日程 · 近期安排",
                                style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                modifier = GlanceModifier.padding(bottom = 2.dp)
                            )
                        }
                        CalendarWidgetComponents.EventListColumn(
                            events = if (useUpcoming) state.upcomingEvents else state.dayEvents,
                            maxItems = 6,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            showDate = useUpcoming,
                            showExtraFields = settings.showContent,
                            compact = false,
                            emptyText = "当日无日程安排 🎉"
                        )
                    }

                    "week" -> {
                        CalendarWidgetComponents.WeekStrip(state = state, widgetKind = "4x4", theme = theme)
                        Spacer(modifier = GlanceModifier.height(6.dp))

                        val isFilteredDay = state.selectedDate != null
                        val list = if (isFilteredDay) state.selectedDayEvents else state.weekEvents

                        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (isFilteredDay) {
                                    "${SimpleDateFormat("M月d日 E", Locale.CHINESE).format(state.selectedDate!!)} 日程 (${list.size})"
                                } else {
                                    "本周日程 (${list.size})"
                                },
                                style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                modifier = GlanceModifier.defaultWeight()
                            )
                            if (isFilteredDay) {
                                Text(
                                    text = "看全周 ↩",
                                    style = TextStyle(color = ColorProvider(theme.accent), fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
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
                        }

                        Spacer(modifier = GlanceModifier.height(2.dp))

                        CalendarWidgetComponents.EventListColumn(
                            events = list,
                            maxItems = 5,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            showDate = !isFilteredDay,
                            showExtraFields = isFilteredDay && settings.showContent,
                            compact = false,
                            emptyText = if (isFilteredDay) "当日无日程安排 🎉" else "本周暂无日程安排 🎉"
                        )
                    }

                    else -> {
                        CalendarWidgetComponents.MonthGrid(
                            state = state,
                            weekStartsOn = settings.weekStartsOn,
                            widgetKind = "4x4",
                            theme = theme
                        )
                        Spacer(modifier = GlanceModifier.height(6.dp))

                        val hasSelected = state.selectedDate != null
                        val focusList = when {
                            hasSelected -> state.selectedDayEvents
                            state.monthOffset == 0 && state.todayEvents.isNotEmpty() -> state.todayEvents
                            else -> state.monthEvents
                        }
                        val showDateInRow = !hasSelected && !(state.monthOffset == 0 && state.todayEvents.isNotEmpty())
                        val sectionTitle = when {
                            hasSelected -> "${SimpleDateFormat("M月d日 E", Locale.CHINESE).format(state.selectedDate!!)} 日程 (${focusList.size})"
                            state.monthOffset == 0 && state.todayEvents.isNotEmpty() -> "今日日程 (${focusList.size})"
                            else -> "当月日程 (${focusList.size})"
                        }

                        Text(
                            text = sectionTitle,
                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            modifier = GlanceModifier.padding(bottom = 2.dp)
                        )

                        CalendarWidgetComponents.EventListColumn(
                            events = focusList,
                            maxItems = 3,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            showDate = showDateInRow,
                            showExtraFields = false,
                            compact = true,
                            emptyText = if (hasSelected) "当日无日程安排 🎉" else "当月暂无日程 🎉"
                        )
                    }
                }
            }
        }
    }
}

/**
 * 4. 日历 4×1 · 下一条日程提示条（固定 4×1 单行胶囊：日期 + 下一条具体日程标题与精确起止时间）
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
            val nextEvent = state.upcomingEvents.firstOrNull()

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

                    if (nextEvent == null) {
                        Text(
                            text = "近期暂无日程安排 🎉",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp),
                            maxLines = 1,
                            modifier = GlanceModifier
                                .defaultWeight()
                                .clickable(actionStartActivity(openAppIntent))
                        )
                    } else {
                        val openEvIntent = storageManager.createOpenObsidianIntent(nextEvent.path, nextEvent.vaultRelativePath)
                        val isTodayEv = CalendarUtils.isSameDay(Date(nextEvent.start), state.today)
                        val timeRange = if (nextEvent.isAllDay) "全天" else
                            "${CalendarUtils.formatTime(Date(nextEvent.start))}-${CalendarUtils.formatTime(Date(nextEvent.end))}"
                        val datePrefix = if (isTodayEv) "今天 " else "${SimpleDateFormat("M/d", Locale.getDefault()).format(Date(nextEvent.start))} "
                        val accentColor = ColorUtils.stringToColor(nextEvent.colorValue, isDark = theme.id != "light", mode = "border", colorMap = colorMap)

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
                                text = nextEvent.displayText.ifBlank { nextEvent.title },
                                style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                            Text(
                                text = "$datePrefix$timeRange",
                                style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1
                            )
                        }

                        if (state.upcomingEvents.size > 1) {
                            Text(
                                text = "+${state.upcomingEvents.size - 1}",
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
