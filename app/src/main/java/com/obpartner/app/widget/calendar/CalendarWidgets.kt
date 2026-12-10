package com.obpartner.app.widget.calendar

import android.content.Context
import android.content.Intent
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
            val outerInset = if (isLargeHeight) 16f else 12f
            val headerReserve = if (isLargeHeight) 30f else 26f
            val bodyHeightDp = (size.height.value - outerInset - headerReserve).coerceAtLeast(95f)

            WidgetGlassShell(
                theme = theme,
                compactPadding = isLargeHeight,
                tightPadding = !isLargeHeight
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
                        showLunar = isLargeHeight && isTabletWidth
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
 * 4. 日历 4×1 · 今日日程条（单行胶囊：今天日期 + 当前/下一条日程时间与约定内容）
 */
class CalendarWidget4x1 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single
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
                        val accentColor = ColorUtils.stringToColor(focusEvent.colorValue, isDark = theme.isDark, mode = "border", colorMap = colorMap)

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
                                text = formatted.compactInline.ifBlank { formatted.timeRange },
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
