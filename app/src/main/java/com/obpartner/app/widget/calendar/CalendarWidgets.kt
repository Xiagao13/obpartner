package com.obpartner.app.widget.calendar

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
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
import java.util.Calendar
import java.util.Locale

/**
 * 1. 日历 2×2 · 手机/平板自适应（多日时间轴 | 月视图）
 * - 手机 2×2：3天（昨/今/明）+ 当前时间相邻5小时窗口；月视图为干净圆点网格，点击展开当日日程
 * - 平板 2×2：自动扩为 5天（宽屏 7天）+ 10-12小时完整时间轴；月视图格内直接展示带时间日程条
 */
class CalendarWidget2x2 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)

        provideContent {
            val prefs = currentState<Preferences>()
            @Suppress("UNUSED_VARIABLE")
            val refreshTick = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.REFRESH_TICK] ?: 0L
            val settings = storageManager.getSettings()
            val themeId = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.THEME_ID] ?: settings.widgetTheme
            val theme = ColorUtils.getWidgetTheme(themeId)
            val events = storageManager.getCachedVaultFast()
            val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()

            val size = LocalSize.current
            val isTabletWidth = size.width >= 195.dp
            val isLargeHeight = size.height >= 185.dp
            // 手机 2×2 固定 3 天（昨/今/明），平板 2×2 固定 5 天（不跳 7 天，7 天留给 4×2 / 4×4）
            val dayCount = if (isTabletWidth) 5 else 3

            val rawState = CalendarWidgetStateBuilder.build(prefs, events, settings.weekStartsOn, defaultMode = "multi")
            val activeMode = if (rawState.viewMode == "month") "month" else "multi"
            val multiDates = rawState.getMultiDayDates(dayCount)
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            val title = if (activeMode == "month") {
                SimpleDateFormat("M月", Locale.CHINESE).format(rawState.targetMonthDate)
            } else {
                val fmt = SimpleDateFormat("M/d", Locale.getDefault())
                "${fmt.format(multiDates.first())}-${SimpleDateFormat("d", Locale.getDefault()).format(multiDates.last())}"
            }

            val multiLabel = "${dayCount}日"
            val useTightPad = !isTabletWidth || !isLargeHeight
            val outerInset = if (useTightPad) 12f else 16f
            val headerReserve = if (isLargeHeight) 30f else 26f
            val bodyHeightDp = (size.height.value - outerInset - headerReserve).coerceAtLeast(95f)

            WidgetGlassShell(
                theme = theme,
                compactPadding = !useTightPad,
                tightPadding = useTightPad
            ) {
                // 极简顶栏：◀ 日期(点按回今天) ▶  +  3日/5日 | 月
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CalendarWidgetComponents.NavControls(
                        widgetKind = "2x2",
                        theme = theme,
                        compact = isTabletWidth,
                        tiny = !isTabletWidth,
                        showTodayBtn = isTabletWidth,
                        stepDays = dayCount
                    )
                    Spacer(modifier = GlanceModifier.width(3.dp))
                    Text(
                        text = title,
                        style = TextStyle(
                            color = ColorProvider(theme.headerText),
                            fontSize = if (isTabletWidth) 10.5.sp else 9.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(
                                actionRunCallback<CalendarWidgetAction>(
                                    actionParametersOf(
                                        CalendarWidgetAction.actionKey to "reset_today",
                                        CalendarWidgetAction.widgetKindKey to "2x2"
                                    )
                                )
                            )
                    )
                    CalendarWidgetComponents.ViewModeTabs(
                        modes = listOf("multi" to multiLabel, "month" to "月"),
                        activeMode = activeMode,
                        widgetKind = "2x2",
                        theme = theme,
                        compact = isTabletWidth,
                        tiny = !isTabletWidth
                    )
                }

                Spacer(modifier = GlanceModifier.height(2.dp))

                if (activeMode == "month") {
                    val selected = rawState.selectedDate
                    if (selected != null && !isLargeHeight) {
                        // 手机 2×2 点击月历格后展开该日精确时间轴日程
                        Row(
                            modifier = GlanceModifier.fillMaxWidth().padding(bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${SimpleDateFormat("M/d E", Locale.CHINESE).format(selected)} (${rawState.selectedDayEvents.size})",
                                style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity(openAppIntent))
                            )
                            Box(
                                modifier = GlanceModifier
                                    .background(theme.cardBg)
                                    .cornerRadius(5.dp)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .clickable(
                                        actionRunCallback<CalendarWidgetAction>(
                                            actionParametersOf(
                                                CalendarWidgetAction.actionKey to "select_day",
                                                CalendarWidgetAction.dateTsKey to 0L,
                                                CalendarWidgetAction.widgetKindKey to "2x2"
                                            )
                                        )
                                    )
                            ) {
                                Text(
                                    text = "返回月历 ✕",
                                    style = TextStyle(color = ColorProvider(theme.accent), fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                    maxLines = 1
                                )
                            }
                        }
                        CalendarWidgetComponents.DayTimelineList(
                            events = rawState.selectedDayEvents,
                            maxItems = 3,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            showExtraFields = false,
                            compact = true,
                            emptyText = "当日无日程"
                        )
                    } else {
                        CalendarWidgetComponents.MonthCalendarGrid(
                            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                            state = rawState,
                            weekStartsOn = settings.weekStartsOn,
                            widgetKind = "2x2",
                            theme = theme,
                            settings = settings,
                            colorMap = colorMap,
                            maxPillsPerCell = if (isLargeHeight) (if (selected != null) 1 else 2) else 0,
                            compact = !isLargeHeight,
                            showLunar = isLargeHeight
                        )
                        if (selected != null && isLargeHeight) {
                            Spacer(modifier = GlanceModifier.height(3.dp))
                            Column(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .background(theme.cardBg)
                                    .cornerRadius(6.dp)
                                    .padding(horizontal = 5.dp, vertical = 3.dp)
                            ) {
                                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${SimpleDateFormat("M月d日 E", Locale.CHINESE).format(selected)} (${rawState.selectedDayEvents.size})",
                                        style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        modifier = GlanceModifier.defaultWeight()
                                    )
                                    Text(
                                        text = "收起 ✕",
                                        style = TextStyle(color = ColorProvider(theme.accent), fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                        modifier = GlanceModifier.clickable(
                                            actionRunCallback<CalendarWidgetAction>(
                                                actionParametersOf(
                                                    CalendarWidgetAction.actionKey to "select_day",
                                                    CalendarWidgetAction.dateTsKey to 0L,
                                                    CalendarWidgetAction.widgetKindKey to "2x2"
                                                )
                                            )
                                        )
                                    )
                                }
                                if (rawState.selectedDayEvents.isEmpty()) {
                                    Text(
                                        text = "当日无日程",
                                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.5.sp),
                                        maxLines = 1
                                    )
                                } else {
                                    for (ev in rawState.selectedDayEvents.take(2)) {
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
                } else {
                    CalendarWidgetComponents.TimeAxisCalendarGrid(
                        modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                        dates = multiDates,
                        bodyHeightDp = bodyHeightDp,
                        isLargeHeight = isLargeHeight,
                        hourShift = rawState.hourShift,
                        widgetKind = "2x2",
                        state = rawState,
                        theme = theme,
                        storageManager = storageManager,
                        settings = settings,
                        colorMap = colorMap,
                        showLunar = isLargeHeight && isTabletWidth,
                        isNarrowWidth = !isTabletWidth
                    )
                }
            }
        }
    }
}

/**
 * 2. 日历 4×2 · 主打 7 列完整周时间轴（支持 日 / 周 / 月 切换，手机 5 小时窗口，平板 10-12 小时完整时间轴）
 */
class CalendarWidget4x2 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)

        provideContent {
            val prefs = currentState<Preferences>()
            @Suppress("UNUSED_VARIABLE")
            val refreshTick = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.REFRESH_TICK] ?: 0L
            val settings = storageManager.getSettings()
            val themeId = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.THEME_ID] ?: settings.widgetTheme
            val theme = ColorUtils.getWidgetTheme(themeId)
            val events = storageManager.getCachedVaultFast()
            val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()

            val size = LocalSize.current
            val isLargeHeight = size.height >= 185.dp
            val state = CalendarWidgetStateBuilder.build(prefs, events, settings.weekStartsOn, defaultMode = "week")
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            val title = when (state.viewMode) {
                "day" -> SimpleDateFormat("M月d日 E", Locale.CHINESE).format(state.targetDay)
                "month" -> SimpleDateFormat("yyyy年 M月", Locale.CHINESE).format(state.targetMonthDate)
                else -> {
                    val fmt = SimpleDateFormat("M.d", Locale.getDefault())
                    "${fmt.format(state.weekDates.first())} - ${fmt.format(state.weekDates.last())}"
                }
            }

            val bodyHeightDp = (size.height.value - (if (isLargeHeight) 16f else 12f) - 30f).coerceAtLeast(95f)

            WidgetGlassShell(
                theme = theme,
                compactPadding = isLargeHeight,
                tightPadding = !isLargeHeight
            ) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CalendarWidgetComponents.NavControls(widgetKind = "4x2", theme = theme, compact = true, stepDays = 7)
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Text(
                        text = title,
                        style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity(openAppIntent))
                    )
                    Box(
                        modifier = GlanceModifier
                            .width(26.dp)
                            .height(26.dp)
                            .background(theme.pillBg)
                            .cornerRadius(8.dp)
                            .clickable(
                                actionRunCallback<CalendarWidgetAction>(
                                    actionParametersOf(
                                        CalendarWidgetAction.actionKey to "sync_vault",
                                        CalendarWidgetAction.widgetKindKey to "4x2"
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "↻",
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    CalendarWidgetComponents.ViewModeTabs(
                        modes = listOf("day" to "日", "week" to "周", "month" to "月"),
                        activeMode = state.viewMode,
                        widgetKind = "4x2",
                        theme = theme,
                        compact = true
                    )
                }

                Spacer(modifier = GlanceModifier.height(3.dp))

                when (state.viewMode) {
                    "day" -> {
                        CalendarWidgetComponents.DayTimelineList(
                            events = state.dayEvents,
                            maxItems = if (isLargeHeight) 6 else 3,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            showExtraFields = settings.showContent,
                            compact = !isLargeHeight,
                            emptyText = "当日无日程"
                        )
                    }

                    "month" -> {
                        val focusDate = state.selectedDate ?: state.today
                        val focusEvents = if (state.selectedDate != null) state.selectedDayEvents else state.todayEvents

                        Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                            CalendarWidgetComponents.MonthCalendarGrid(
                                modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                                state = state,
                                weekStartsOn = settings.weekStartsOn,
                                widgetKind = "4x2",
                                theme = theme,
                                settings = settings,
                                colorMap = colorMap,
                                maxPillsPerCell = 0,
                                compact = true,
                                showLunar = false
                            )
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Box(modifier = GlanceModifier.width(1.dp).fillMaxHeight().background(theme.dividerColor)) {}
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                                Text(
                                    text = "${SimpleDateFormat("M/d E", Locale.CHINESE).format(focusDate)} (${focusEvents.size})",
                                    style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    modifier = GlanceModifier.padding(bottom = 2.dp)
                                )
                                CalendarWidgetComponents.DayTimelineList(
                                    events = focusEvents,
                                    maxItems = if (isLargeHeight) 5 else 3,
                                    theme = theme,
                                    storageManager = storageManager,
                                    settings = settings,
                                    colorMap = colorMap,
                                    showExtraFields = isLargeHeight && settings.showContent,
                                    compact = true,
                                    emptyText = "当日无日程"
                                )
                            }
                        }
                    }

                    else -> {
                        CalendarWidgetComponents.TimeAxisCalendarGrid(
                            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                            dates = state.weekDates,
                            bodyHeightDp = bodyHeightDp,
                            isLargeHeight = isLargeHeight,
                            hourShift = state.hourShift,
                            widgetKind = "4x2",
                            state = state,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            showLunar = isLargeHeight
                        )
                    }
                }
            }
        }
    }
}

/**
 * 3. 日历 4×4 · 完整日/周/月视图（格内带时间日程月历、7列完整时间轴周历、单日时间轴）
 */
class CalendarWidget4x4 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)

        provideContent {
            val prefs = currentState<Preferences>()
            @Suppress("UNUSED_VARIABLE")
            val refreshTick = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.REFRESH_TICK] ?: 0L
            val settings = storageManager.getSettings()
            val themeId = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.THEME_ID] ?: settings.widgetTheme
            val theme = ColorUtils.getWidgetTheme(themeId)
            val events = storageManager.getCachedVaultFast()
            val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()

            val size = LocalSize.current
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

            val bodyHeightDp = (size.height.value - 16f - 34f).coerceAtLeast(180f)

            WidgetGlassShell(theme = theme, compactPadding = true) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CalendarWidgetComponents.NavControls(widgetKind = "4x4", theme = theme, compact = false, stepDays = 7)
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
                    Box(
                        modifier = GlanceModifier
                            .width(28.dp)
                            .height(28.dp)
                            .background(theme.pillBg)
                            .cornerRadius(8.dp)
                            .clickable(
                                actionRunCallback<CalendarWidgetAction>(
                                    actionParametersOf(
                                        CalendarWidgetAction.actionKey to "sync_vault",
                                        CalendarWidgetAction.widgetKindKey to "4x4"
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "↻",
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 14.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    CalendarWidgetComponents.ViewModeTabs(
                        modes = listOf("day" to "日", "week" to "周", "month" to "月"),
                        activeMode = state.viewMode,
                        widgetKind = "4x4",
                        theme = theme,
                        compact = false
                    )
                }

                Spacer(modifier = GlanceModifier.height(4.dp))

                when (state.viewMode) {
                    "day" -> {
                        CalendarWidgetComponents.DayTimelineList(
                            events = state.dayEvents,
                            maxItems = 7,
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
                        CalendarWidgetComponents.TimeAxisCalendarGrid(
                            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                            dates = state.weekDates,
                            bodyHeightDp = bodyHeightDp,
                            isLargeHeight = true,
                            hourShift = state.hourShift,
                            widgetKind = "4x4",
                            state = state,
                            theme = theme,
                            storageManager = storageManager,
                            settings = settings,
                            colorMap = colorMap,
                            showLunar = true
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
                            maxPillsPerCell = if (hasSelected) 1 else 2,
                            compact = false,
                            showLunar = true
                        )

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
 * 4. 日历 1×2 · 竖向今日卡（瑞士撕页日历头 + 垂直日程雷达 + 底部全宽今/明日一键切换）
 * - 手机 1×2：大号日期 + 农历/休班 + 1~2条即将开始的日程 + 底部全宽「明日 ›」大热区切换
 * - 平板/增高 1×2：自动扩为最多 3 条日程并展示完整起止时间
 */
class CalendarWidget1x2 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)

        provideContent {
            val prefs = currentState<Preferences>()
            @Suppress("UNUSED_VARIABLE")
            val refreshTick = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.REFRESH_TICK] ?: 0L
            val settings = storageManager.getSettings()
            val themeId = prefs[com.obpartner.app.widget.core.WidgetGlobalKeys.THEME_ID] ?: settings.widgetTheme
            val theme = ColorUtils.getWidgetTheme(themeId)
            val events = storageManager.getCachedVaultFast()
            val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()

            val size = LocalSize.current
            val isTall = size.height >= 185.dp
            val isWide = size.width >= 90.dp
            val state = CalendarWidgetStateBuilder.build(prefs, events, settings.weekStartsOn, defaultMode = "day")
            val openAppIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            val isToday = state.dayOffset == 0
            val nowMs = state.today.time
            val tomorrowDate = Calendar.getInstance().apply {
                time = state.today
                add(Calendar.DAY_OF_YEAR, 1)
            }.time
            val tomorrowEvents = state.eventsOn(tomorrowDate)

            val upcomingToday = if (isToday) state.dayEvents.filter { it.end >= nowMs } else state.dayEvents
            val allDoneToday = isToday && state.dayEvents.isNotEmpty() && upcomingToday.isEmpty()
            val displaySource = if (allDoneToday) state.dayEvents.takeLast(1) else upcomingToday
            val maxItems = if (isTall) 3 else 2
            val displayEvents = displaySource.take(maxItems)
            val remainingCount = (displaySource.size - displayEvents.size).coerceAtLeast(0)

            val topLabel = when {
                isToday -> SimpleDateFormat(if (isWide) "M月 E" else "E", Locale.CHINESE).format(state.targetDay)
                state.dayOffset == 1 -> "明日"
                else -> SimpleDateFormat("M/d E", Locale.CHINESE).format(state.targetDay)
            }
            val dayNumText = SimpleDateFormat("d", Locale.getDefault()).format(state.targetDay)
            val holidayStatus = state.targetDayLunar.holidayStatus

            WidgetGlassShell(theme = theme, compactPadding = isTall, tightPadding = !isTall) {
                // 1. 顶部：极简撕页日历头（点按打开 App）
                Column(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionStartActivity(openAppIntent)),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = topLabel,
                            style = TextStyle(
                                color = ColorProvider(if (isToday) theme.accent else theme.highlight),
                                fontSize = if (isWide) 9.5.sp else 8.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        if (holidayStatus == "holiday" || holidayStatus == "work") {
                            Spacer(modifier = GlanceModifier.width(3.dp))
                            Text(
                                text = if (holidayStatus == "holiday") "休" else "班",
                                style = TextStyle(
                                    color = ColorProvider(if (holidayStatus == "holiday") Color(0xFF10B981) else Color(0xFFEF4444)),
                                    fontSize = 7.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                        }
                    }
                    Text(
                        text = dayNumText,
                        style = TextStyle(
                            color = ColorProvider(theme.dateNumText),
                            fontSize = if (isWide) 26.sp else 23.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = state.targetDayLunar.text,
                        style = TextStyle(
                            color = ColorProvider(theme.subText),
                            fontSize = if (isWide) 8.5.sp else 7.5.sp
                        ),
                        maxLines = 1
                    )
                }

                Spacer(modifier = GlanceModifier.height(4.dp))
                Box(modifier = GlanceModifier.fillMaxWidth().height(0.5.dp).background(theme.dividerColor)) {}
                Spacer(modifier = GlanceModifier.height(4.dp))

                // 2. 中部：垂直聚焦日程流（撑满剩余高度，不留空）
                Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                    if (displayEvents.isEmpty()) {
                        Column(
                            modifier = GlanceModifier
                                .fillMaxSize()
                                .clickable(actionStartActivity(openAppIntent)),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (isToday) "今日清闲" else "无日程",
                                style = TextStyle(color = ColorProvider(theme.subText), fontSize = 9.sp),
                                maxLines = 1
                            )
                            if (isToday && tomorrowEvents.isNotEmpty()) {
                                Spacer(modifier = GlanceModifier.height(2.dp))
                                Text(
                                    text = "明 ${tomorrowEvents.size} 项",
                                    style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                    maxLines = 1
                                )
                            }
                        }
                    } else {
                        for (ev in displayEvents) {
                            val isPast = isToday && ev.end < nowMs && !ev.isAllDay
                            val formatted = CalendarDisplayFormatter.format(ev, settings)
                            val rawAccent = ColorUtils.stringToColor(ev.colorValue, isDark = theme.isDark, mode = "border", colorMap = colorMap)
                            val accentColor = if (isPast) rawAccent.copy(alpha = 0.40f) else rawAccent
                            val timeColor = if (isPast) theme.subText.copy(alpha = 0.55f) else theme.highlight
                            val titleColor = if (isPast) theme.subText.copy(alpha = 0.65f) else theme.headerText
                            val openEvIntent = storageManager.createOpenObsidianIntent(ev.path, ev.vaultRelativePath)

                            Row(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                                    .clickable(actionStartActivity(openEvIntent)),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = GlanceModifier
                                        .width(2.5.dp)
                                        .height(if (displayEvents.size == 1 && !isTall) 26.dp else 20.dp)
                                        .background(accentColor)
                                        .cornerRadius(1.5.dp)
                                ) {}
                                Spacer(modifier = GlanceModifier.width(4.dp))
                                Column(modifier = GlanceModifier.defaultWeight()) {
                                    Text(
                                        text = if (isWide) formatted.timeRange else formatted.startTime,
                                        style = TextStyle(
                                            color = ColorProvider(timeColor),
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        maxLines = 1
                                    )
                                    if (formatted.compactInline.isNotBlank()) {
                                        Text(
                                            text = formatted.compactInline,
                                            style = TextStyle(
                                                color = ColorProvider(titleColor),
                                                fontSize = if (isWide) 9.5.sp else 8.5.sp,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            maxLines = if (displayEvents.size == 1) 2 else 1
                                        )
                                    }
                                }
                            }
                        }
                        if (allDoneToday) {
                            Text(
                                text = "今日已清",
                                style = TextStyle(color = ColorProvider(theme.subText.copy(alpha = 0.75f)), fontSize = 7.5.sp),
                                maxLines = 1,
                                modifier = GlanceModifier.padding(top = 2.dp)
                            )
                        } else if (remainingCount > 0) {
                            Text(
                                text = "+$remainingCount 项",
                                style = TextStyle(color = ColorProvider(theme.accent), fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                modifier = GlanceModifier.padding(top = 1.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = GlanceModifier.height(3.dp))

                // 3. 底部：全宽大热区「明日 › / ‹ 回今日」切换胶囊
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .height(if (isTall) 24.dp else 22.dp)
                        .background(theme.pillBg)
                        .cornerRadius(6.dp)
                        .clickable(
                            actionRunCallback<CalendarWidgetAction>(
                                actionParametersOf(
                                    CalendarWidgetAction.actionKey to if (isToday) "nav_next" else "reset_today",
                                    CalendarWidgetAction.widgetKindKey to "1x2",
                                    CalendarWidgetAction.stepDaysKey to 1
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isToday) {
                            if (tomorrowEvents.isNotEmpty()) "明日(${tomorrowEvents.size}) ›" else "明日 ›"
                        } else {
                            "‹ 回今日"
                        },
                        style = TextStyle(
                            color = ColorProvider(if (isToday) theme.subText else theme.accent),
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

class CalendarWidget1x2Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CalendarWidget1x2()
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
