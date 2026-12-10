package com.obpartner.app.widget.calendar

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.obpartner.app.calendar.CalendarDisplayFormatter
import com.obpartner.app.calendar.CalendarUtils
import com.obpartner.app.calendar.ColorUtils
import com.obpartner.app.calendar.LunarHelper
import com.obpartner.app.calendar.WidgetThemeConfig
import com.obpartner.app.data.StorageManager
import com.obpartner.app.model.AppSettings
import com.obpartner.app.model.CalendarEvent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 桌面日历微件组件库 v1.3.0
 * 参考 Apple Calendar / Notion Calendar / Fantastical 视觉语言：
 * - 去除非今日列的厚重灰底框，改用通透留白画布 + 极细网格线 + 仅高亮今日
 * - 星期与日号分层排版（小字星期 + 粗体日号 + 今日圆标）
 * - 过去日程自动柔化降噪，当前与后续日程高亮突出，带圆点时间红线
 * - 零 LazyColumn，任意直接父容器 <= 8 个子节点
 */
object CalendarWidgetComponents {

    @Composable
    fun NavControls(
        widgetKind: String,
        theme: WidgetThemeConfig,
        compact: Boolean = false,
        tiny: Boolean = false,
        showTodayBtn: Boolean = true,
        stepDays: Int = 3
    ) {
        val btnW = when {
            tiny -> 26.dp
            compact -> 28.dp
            else -> 32.dp
        }
        val btnH = when {
            tiny -> 24.dp
            compact -> 26.dp
            else -> 28.dp
        }
        val fontSize = when {
            tiny -> 14.sp
            compact -> 15.sp
            else -> 16.sp
        }
        val todayFont = when {
            tiny -> 10.sp
            compact -> 11.sp
            else -> 11.5.sp
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            NavBtn("‹", "nav_prev", widgetKind, stepDays, theme.headerText, theme.pillBg, btnW, btnH, fontSize)
            if (showTodayBtn) {
                Spacer(modifier = GlanceModifier.width(3.dp))
                NavBtn("今", "reset_today", widgetKind, stepDays, theme.accent, theme.pillBg, btnW, btnH, todayFont)
            }
            Spacer(modifier = GlanceModifier.width(3.dp))
            NavBtn("›", "nav_next", widgetKind, stepDays, theme.headerText, theme.pillBg, btnW, btnH, fontSize)
        }
    }

    @Composable
    private fun NavBtn(
        label: String,
        action: String,
        widgetKind: String,
        stepDays: Int,
        textColor: Color,
        bgColor: Color,
        btnW: androidx.compose.ui.unit.Dp,
        btnH: androidx.compose.ui.unit.Dp,
        fontSize: androidx.compose.ui.unit.TextUnit
    ) {
        Box(
            modifier = GlanceModifier
                .width(btnW)
                .height(btnH)
                .background(bgColor)
                .cornerRadius(8.dp)
                .clickable(
                    actionRunCallback<CalendarWidgetAction>(
                        actionParametersOf(
                            CalendarWidgetAction.actionKey to action,
                            CalendarWidgetAction.widgetKindKey to widgetKind,
                            CalendarWidgetAction.stepDaysKey to stepDays
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = TextStyle(color = ColorProvider(textColor), fontSize = fontSize, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
        }
    }

    @Composable
    fun ViewModeTabs(
        modes: List<Pair<String, String>>,
        activeMode: String,
        widgetKind: String,
        theme: WidgetThemeConfig,
        compact: Boolean = false,
        tiny: Boolean = false
    ) {
        val hPad = when {
            tiny -> 7.dp
            compact -> 9.dp
            else -> 11.dp
        }
        val tabH = when {
            tiny -> 24.dp
            compact -> 26.dp
            else -> 28.dp
        }
        val fontSize = when {
            tiny -> 10.sp
            compact -> 11.sp
            else -> 12.sp
        }

        Row(
            modifier = GlanceModifier
                .background(theme.pillBg)
                .cornerRadius(8.dp)
                .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            modes.forEach { (modeKey, modeLabel) ->
                val isActive = activeMode == modeKey
                Box(
                    modifier = GlanceModifier
                        .height(tabH)
                        .background(if (isActive) theme.accent else Color.Transparent)
                        .cornerRadius(6.dp)
                        .padding(horizontal = hPad)
                        .clickable(
                            actionRunCallback<CalendarWidgetAction>(
                                actionParametersOf(
                                    CalendarWidgetAction.actionKey to "set_view",
                                    CalendarWidgetAction.viewModeKey to modeKey,
                                    CalendarWidgetAction.widgetKindKey to widgetKind
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = modeLabel,
                        style = TextStyle(
                            color = ColorProvider(if (isActive) Color.White else theme.headerText.copy(alpha = 0.85f)),
                            fontSize = fontSize,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }

    /**
     * 日视图时间轴卡片：左侧精确起止时间 + 圆角彩色竖条 + 右侧约定展示内容（无文件名兜底）
     */
    @Composable
    fun DayTimelineCard(
        event: CalendarEvent,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>,
        showExtraFields: Boolean = false,
        compact: Boolean = false
    ) {
        val openIntent = storageManager.createOpenObsidianIntent(event.path, event.vaultRelativePath)
        val formatted = CalendarDisplayFormatter.format(event, settings)
        val accentColor = ColorUtils.stringToColor(
            event.colorValue,
            isDark = theme.isDark,
            mode = "border",
            colorMap = colorMap
        )
        val tintBg = accentColor.copy(alpha = if (theme.isDark) 0.18f else 0.12f)
        val startStr = if (event.isAllDay) "全天" else CalendarUtils.formatTime(Date(event.start))
        val endStr = if (event.isAllDay) "" else CalendarUtils.formatTime(Date(event.end))

        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .background(tintBg)
                .cornerRadius(8.dp)
                .padding(horizontal = 6.dp, vertical = if (compact) 3.5.dp else 5.dp)
                .clickable(actionStartActivity(openIntent)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = GlanceModifier.width(if (compact) 32.dp else 36.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = startStr,
                    style = TextStyle(
                        color = ColorProvider(theme.headerText),
                        fontSize = if (compact) 8.5.sp else 9.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
                if (endStr.isNotEmpty()) {
                    Text(
                        text = endStr,
                        style = TextStyle(
                            color = ColorProvider(theme.subText),
                            fontSize = if (compact) 7.sp else 8.sp
                        ),
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = GlanceModifier.width(5.dp))

            Box(
                modifier = GlanceModifier
                    .width(3.dp)
                    .height(if (showExtraFields && formatted.detailLines.isNotEmpty()) 26.dp else if (compact) 18.dp else 22.dp)
                    .background(accentColor)
                    .cornerRadius(2.dp)
            ) {}

            Spacer(modifier = GlanceModifier.width(6.dp))

            Column(modifier = GlanceModifier.defaultWeight()) {
                val mainText = formatted.primaryContent.ifBlank { formatted.timeRange }
                Text(
                    text = mainText,
                    style = TextStyle(
                        color = ColorProvider(theme.headerText),
                        fontSize = if (compact) 9.5.sp else 11.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
                if (showExtraFields && formatted.detailLines.isNotEmpty()) {
                    Text(
                        text = formatted.detailLines.joinToString(" · "),
                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = if (compact) 7.5.sp else 8.5.sp),
                        maxLines = 1
                    )
                }
            }
        }
    }

    /**
     * 真正的日视图时间轴列表：严格只展示目标日期当天的日程
     */
    @Composable
    fun DayTimelineList(
        events: List<CalendarEvent>,
        maxItems: Int,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>,
        showExtraFields: Boolean = false,
        compact: Boolean = false,
        emptyText: String = "当日无日程"
    ) {
        if (events.isEmpty()) {
            Box(
                modifier = GlanceModifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = emptyText,
                    style = TextStyle(color = ColorProvider(theme.subText.copy(alpha = 0.75f)), fontSize = if (compact) 9.5.sp else 10.5.sp),
                    maxLines = 1
                )
            }
            return
        }

        Column(modifier = GlanceModifier.fillMaxWidth()) {
            val visible = events.take(maxItems)
            for (ev in visible) {
                DayTimelineCard(
                    event = ev,
                    theme = theme,
                    storageManager = storageManager,
                    settings = settings,
                    colorMap = colorMap,
                    showExtraFields = showExtraFields,
                    compact = compact
                )
            }
            if (events.size > maxItems) {
                Text(
                    text = "+${events.size - maxItems} 项更多",
                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.padding(top = 2.dp, start = 4.dp)
                )
            }
        }
    }

    /**
     * 手机/平板自适应真时间轴多日视图（Notion Calendar / Apple Calendar 视觉规范）
     */
    @Composable
    fun TimeAxisCalendarGrid(
        modifier: GlanceModifier,
        dates: List<Date>,
        bodyHeightDp: Float,
        isLargeHeight: Boolean,
        hourShift: Int,
        widgetKind: String,
        state: CalendarWidgetUiState,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>,
        showLunar: Boolean = false,
        isNarrowWidth: Boolean = false
    ) {
        val dayFmt = SimpleDateFormat("d", Locale.getDefault())
        val weekFmt = SimpleDateFormat("E", Locale.CHINESE)
        val isDark = theme.isDark
        val isCompact = !isLargeHeight || isNarrowWidth || dates.size >= 7
        val axisWidth = when {
            isNarrowWidth -> 13.dp
            dates.size >= 7 && !isLargeHeight -> 15.dp
            isCompact -> 16.dp
            else -> 20.dp
        }

        val allDayByDate = dates.map { d -> state.eventsOn(d).filter { it.isAllDay } }
        val timedByDate = dates.map { d -> state.eventsOn(d).filter { !it.isAllDay } }
        val hasAllDay = allDayByDate.any { it.isNotEmpty() }

        val headerHeightDp = if (showLunar) 32f else 24f
        val allDayHeightDp = if (hasAllDay) 16f else 0f
        val footerHeightDp = if (isCompact) 22f else 24f
        val availableGridHeight = (bodyHeightDp - headerHeightDp - allDayHeightDp - footerHeightDp).coerceAtLeast(65f)

        val nowMs = state.today.time
        val nowCal = Calendar.getInstance().apply { time = state.today }
        val nowHour = nowCal.get(Calendar.HOUR_OF_DAY)
        val nowMinuteOfDay = nowHour * 60 + nowCal.get(Calendar.MINUTE)

        val windowSpan = when {
            !isLargeHeight -> 5
            availableGridHeight >= 150f -> 12
            else -> 10
        }

        val defaultBaseStart = if (!isLargeHeight) {
            (nowHour - 1).coerceIn(0, 24 - windowSpan)
        } else {
            val allStartHours = timedByDate.flatten().map { ev ->
                Calendar.getInstance().apply { timeInMillis = ev.start }.get(Calendar.HOUR_OF_DAY)
            }
            val minEvHour = allStartHours.minOrNull()
            val maxEvHour = allStartHours.maxOrNull()
            when {
                minEvHour != null && minEvHour < 8 -> minEvHour.coerceIn(0, 24 - windowSpan)
                maxEvHour != null && maxEvHour >= 8 + windowSpan && (minEvHour ?: 8) >= 10 ->
                    (maxEvHour - windowSpan + 1).coerceIn(8, 24 - windowSpan)
                else -> 8
            }
        }

        val startHour = (defaultBaseStart + hourShift).coerceIn(0, 24 - windowSpan)
        val endHour = startHour + windowSpan
        val windowStartMin = startHour * 60
        val windowEndMin = endHour * 60
        val hourHeightDp = (availableGridHeight / windowSpan).coerceIn(12f, 48f)
        val totalGridHeightDp = hourHeightDp * windowSpan

        var earlierCount = 0
        var laterCount = 0
        for (list in timedByDate) {
            for (ev in list) {
                val (sMin, eMin) = eventMinutesOfDay(ev)
                if (eMin <= windowStartMin) earlierCount++
                else if (sMin >= windowEndMin) laterCount++
            }
        }

        Column(modifier = modifier) {
            // 1. 苹果/Notion 风格通透双层列头（无厚重灰底，仅今日戴强调色圆标）
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = GlanceModifier.width(axisWidth), contentAlignment = Alignment.Center) {}
                dates.forEach { date ->
                    val isToday = CalendarUtils.isSameDay(date, state.today)
                    val wLabel = weekFmt.format(date).replace("周", "")
                    val dLabel = dayFmt.format(date)

                    Column(
                        modifier = GlanceModifier.defaultWeight(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = wLabel,
                            style = TextStyle(
                                color = ColorProvider(if (isToday) theme.accent else theme.subText),
                                fontSize = if (isCompact) 7.sp else 7.5.sp,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                        Box(
                            modifier = GlanceModifier
                                .background(if (isToday) theme.accent else Color.Transparent)
                                .cornerRadius(10.dp)
                                .padding(horizontal = if (isToday) 5.dp else 2.dp, vertical = 0.5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = dLabel,
                                style = TextStyle(
                                    color = ColorProvider(if (isToday) Color.White else theme.headerText),
                                    fontSize = if (isCompact) 9.sp else 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                        }
                        if (showLunar) {
                            val lunar = LunarHelper.getLunarDetails(date)
                            val lunarColor = when (lunar.holidayStatus) {
                                "holiday" -> Color(0xFF10B981)
                                "work" -> Color(0xFFEF4444)
                                else -> theme.subText.copy(alpha = 0.78f)
                            }
                            Text(
                                text = lunar.text,
                                style = TextStyle(color = ColorProvider(lunarColor), fontSize = 6.5.sp),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // 极细顶部分割线
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(theme.dividerColor)
            ) {}

            // 2. 可选全天/跨天日程条（有才显示，不占小时轴）
            if (hasAllDay) {
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(vertical = 1.5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = GlanceModifier.width(axisWidth), contentAlignment = Alignment.Center) {
                        Text(
                            text = "全",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 6.5.sp, fontWeight = FontWeight.Medium),
                            maxLines = 1
                        )
                    }
                    dates.forEachIndexed { idx, _ ->
                        val items = allDayByDate[idx]
                        Box(
                            modifier = GlanceModifier
                                .defaultWeight()
                                .padding(horizontal = 1.dp)
                        ) {
                            if (items.isNotEmpty()) {
                                val first = items.first()
                                val openIntent = storageManager.createOpenObsidianIntent(first.path, first.vaultRelativePath)
                                val formatted = CalendarDisplayFormatter.format(first, settings)
                                val accent = ColorUtils.stringToColor(first.colorValue, isDark = isDark, mode = "border", colorMap = colorMap)
                                val label = formatted.primaryContent.ifBlank { "全天" }
                                val display = if (items.size > 1) "$label +${items.size - 1}" else label
                                Box(
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .background(accent.copy(alpha = if (isDark) 0.34f else 0.20f))
                                        .cornerRadius(4.dp)
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                        .clickable(actionStartActivity(openIntent))
                                ) {
                                    Text(
                                        text = display,
                                        style = TextStyle(
                                            color = ColorProvider(theme.headerText),
                                            fontSize = 6.5.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. 通透网格时间轴主体（defaultWeight 等权铺满全部上下高度，零底部留白）
            val hourList = (startHour until endHour).toList()
            val hourChunks = hourList.chunked(6)

            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
            ) {
                // 左侧极简小时刻度列（窄屏极限瘦身至 13dp，把横向空间让给日程列）
                Column(
                    modifier = GlanceModifier
                        .width(axisWidth)
                        .fillMaxHeight()
                        .padding(end = if (isNarrowWidth) 1.dp else 2.dp)
                ) {
                    hourChunks.forEach { chunk ->
                        Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                            chunk.forEach { h ->
                                Box(
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .defaultWeight(),
                                    contentAlignment = Alignment.TopEnd
                                ) {
                                    Text(
                                        text = if (isNarrowWidth) h.toString() else String.format(Locale.getDefault(), "%02d", h),
                                        style = TextStyle(
                                            color = ColorProvider(theme.subText.copy(alpha = 0.65f)),
                                            fontSize = if (isNarrowWidth) 6.sp else if (isCompact) 6.5.sp else 7.sp
                                        ),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // 各天时间列（非今日全透明画布，仅今日带轻柔底色；带极细竖向参考线）
                dates.forEachIndexed { idx, date ->
                    val isToday = CalendarUtils.isSameDay(date, state.today)
                    val colBg = if (isToday) theme.todayColumnBg else Color.Transparent

                    val visibleEvents = timedByDate[idx]
                        .filter { ev ->
                            val (sMin, eMin) = eventMinutesOfDay(ev)
                            eMin > windowStartMin && sMin < windowEndMin
                        }
                        .take(6)

                    Box(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxHeight()
                            .background(colBg)
                    ) {
                        // Child 0: 极细横向小时线 + 左侧竖向细线
                        Row(modifier = GlanceModifier.fillMaxSize()) {
                            Box(
                                modifier = GlanceModifier
                                    .width(0.5.dp)
                                    .fillMaxHeight()
                                    .background(theme.gridLineColor)
                            ) {}
                            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                                hourChunks.forEach { chunk ->
                                    Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                                        chunk.forEach { _ ->
                                            Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                                                Box(
                                                    modifier = GlanceModifier
                                                        .fillMaxWidth()
                                                        .height(0.5.dp)
                                                        .background(theme.gridLineColor)
                                                ) {}
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Child 1..6: Cron / Fantastical 风格精细日程块（已结束日程柔和降噪）
                        visibleEvents.forEach { ev ->
                            val (rawStartMin, rawEndMin) = eventMinutesOfDay(ev)
                            val clampedStart = rawStartMin.coerceIn(windowStartMin, windowEndMin - 15)
                            val clampedEnd = rawEndMin.coerceIn(clampedStart + 25, windowEndMin)

                            val topDp = ((clampedStart - windowStartMin) / 60f) * hourHeightDp
                            val rawHeightDp = ((clampedEnd - clampedStart) / 60f) * hourHeightDp
                            val maxAvail = (totalGridHeightDp - topDp).coerceAtLeast(13f)
                            val blockHeightDp = rawHeightDp.coerceAtLeast(14f).coerceAtMost(maxAvail)

                            val isPast = ev.end < nowMs
                            val openIntent = storageManager.createOpenObsidianIntent(ev.path, ev.vaultRelativePath)
                            val formatted = CalendarDisplayFormatter.format(ev, settings)
                            val baseAccent = ColorUtils.stringToColor(ev.colorValue, isDark = isDark, mode = "border", colorMap = colorMap)
                            val borderColor = if (isPast) baseAccent.copy(alpha = 0.55f) else baseAccent
                            val cardTint = baseAccent.copy(
                                alpha = when {
                                    isPast && isDark -> 0.18f
                                    isPast && !isDark -> 0.11f
                                    isDark -> 0.34f
                                    else -> 0.20f
                                }
                            )
                            val baseText = if (isDark) theme.headerText else ColorUtils.stringToColor(ev.colorValue, isDark = false, mode = "text", colorMap = colorMap)
                            val textColor = if (isPast) baseText.copy(alpha = 0.65f) else baseText

                            Column(modifier = GlanceModifier.fillMaxWidth()) {
                                if (topDp > 0.5f) {
                                    Spacer(modifier = GlanceModifier.height(topDp.dp))
                                }
                                Row(
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .height(blockHeightDp.dp)
                                        .padding(start = if (isNarrowWidth) 1.dp else 1.5.dp, end = if (isNarrowWidth) 0.5.dp else 1.dp, top = 0.5.dp, bottom = 0.5.dp)
                                        .background(cardTint)
                                        .cornerRadius(4.5.dp)
                                        .clickable(actionStartActivity(openIntent))
                                ) {
                                    Box(
                                        modifier = GlanceModifier
                                            .width(if (isNarrowWidth) 2.dp else 2.5.dp)
                                            .fillMaxHeight()
                                            .background(borderColor)
                                            .cornerRadius(1.5.dp)
                                    ) {}
                                    Column(
                                        modifier = GlanceModifier
                                            .defaultWeight()
                                            .fillMaxHeight()
                                            .padding(horizontal = if (isNarrowWidth) 1.5.dp else 2.5.dp, vertical = 1.dp)
                                    ) {
                                        val showTwoLines = blockHeightDp >= 21f && formatted.primaryContent.isNotBlank()
                                        if (showTwoLines) {
                                            Text(
                                                text = if (!isCompact && blockHeightDp >= 28f) formatted.timeRange else formatted.startTime,
                                                style = TextStyle(
                                                    color = ColorProvider(borderColor),
                                                    fontSize = if (isCompact) 6.sp else 6.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                maxLines = 1
                                            )
                                            Text(
                                                text = formatted.primaryContent,
                                                style = TextStyle(
                                                    color = ColorProvider(textColor),
                                                    fontSize = if (isCompact) 7.sp else 8.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                maxLines = if (blockHeightDp >= 34f) 2 else 1
                                            )
                                        } else {
                                            val singleLine = if (formatted.primaryContent.isNotBlank()) {
                                                "${formatted.startTime} ${formatted.primaryContent}"
                                            } else {
                                                formatted.timeRange
                                            }
                                            Text(
                                                text = singleLine,
                                                style = TextStyle(
                                                    color = ColorProvider(textColor),
                                                    fontSize = if (isCompact) 6.5.sp else 7.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Child 7 (可选): Apple/Notion 风格带左侧圆点的当前时间线
                        if (isToday && nowMinuteOfDay in windowStartMin..windowEndMin) {
                            val nowTopDp = (((nowMinuteOfDay - windowStartMin) / 60f) * hourHeightDp - 2f).coerceAtLeast(0f)
                            Column(modifier = GlanceModifier.fillMaxWidth()) {
                                if (nowTopDp > 0.5f) {
                                    Spacer(modifier = GlanceModifier.height(nowTopDp.dp))
                                }
                                Row(
                                    modifier = GlanceModifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = GlanceModifier
                                            .size(4.5.dp)
                                            .background(theme.nowLineColor)
                                            .cornerRadius(3.dp)
                                    ) {}
                                    Box(
                                        modifier = GlanceModifier
                                            .defaultWeight()
                                            .height(1.5.dp)
                                            .background(theme.nowLineColor)
                                    ) {}
                                }
                            }
                        }
                    }
                }
            }

            // 4. 底部极简大触控时段条：⌃ 更早(N) | 08:00 – 20:00（点按复原） | 更晚(N) ⌄
            val footH = if (isCompact) 22.dp else 24.dp
            val sideBtnW = if (isNarrowWidth) 34.dp else 44.dp
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val earlierText = if (earlierCount > 0) "⌃ $earlierCount" else "⌃"
                val laterText = if (laterCount > 0) "$laterCount ⌄" else "⌄"
                val rangeLabel = if (isNarrowWidth) {
                    String.format(Locale.getDefault(), "%02d–%02d时", startHour, endHour)
                } else {
                    String.format(Locale.getDefault(), "%02d:00 – %02d:00", startHour, endHour)
                }

                Box(
                    modifier = GlanceModifier
                        .width(sideBtnW)
                        .height(footH)
                        .background(if (earlierCount > 0) theme.highlight.copy(alpha = 0.22f) else theme.pillBg)
                        .cornerRadius(6.dp)
                        .clickable(
                            actionRunCallback<CalendarWidgetAction>(
                                actionParametersOf(
                                    CalendarWidgetAction.actionKey to "time_up",
                                    CalendarWidgetAction.widgetKindKey to widgetKind
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = earlierText,
                        style = TextStyle(
                            color = ColorProvider(if (earlierCount > 0) theme.highlight else theme.headerText.copy(alpha = 0.8f)),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }

                Box(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .height(footH)
                        .clickable(
                            actionRunCallback<CalendarWidgetAction>(
                                actionParametersOf(
                                    CalendarWidgetAction.actionKey to "time_reset",
                                    CalendarWidgetAction.widgetKindKey to widgetKind
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = rangeLabel,
                        style = TextStyle(
                            color = ColorProvider(if (hourShift != 0) theme.accent else theme.subText),
                            fontSize = 8.5.sp,
                            fontWeight = if (hourShift != 0) FontWeight.Bold else FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }

                Box(
                    modifier = GlanceModifier
                        .width(sideBtnW)
                        .height(footH)
                        .background(if (laterCount > 0) theme.highlight.copy(alpha = 0.22f) else theme.pillBg)
                        .cornerRadius(6.dp)
                        .clickable(
                            actionRunCallback<CalendarWidgetAction>(
                                actionParametersOf(
                                    CalendarWidgetAction.actionKey to "time_down",
                                    CalendarWidgetAction.widgetKindKey to widgetKind
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = laterText,
                        style = TextStyle(
                            color = ColorProvider(if (laterCount > 0) theme.highlight else theme.headerText.copy(alpha = 0.8f)),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }

    private fun eventMinutesOfDay(ev: CalendarEvent): Pair<Int, Int> {
        val sCal = Calendar.getInstance().apply { timeInMillis = ev.start }
        val sMin = sCal.get(Calendar.HOUR_OF_DAY) * 60 + sCal.get(Calendar.MINUTE)
        val eCal = Calendar.getInstance().apply { timeInMillis = ev.end }
        val rawEnd = eCal.get(Calendar.HOUR_OF_DAY) * 60 + eCal.get(Calendar.MINUTE)
        val eMin = when {
            ev.end <= ev.start -> (sMin + 60).coerceAtMost(24 * 60)
            !CalendarUtils.isSameDay(Date(ev.start), Date(ev.end)) -> 24 * 60
            rawEnd <= sMin -> (sMin + 30).coerceAtMost(24 * 60)
            else -> rawEnd
        }
        return sMin to eMin
    }

    /**
     * 通透苹果/Fantastical 风格 7×5/6 月历网格（去除满屏灰格，仅用细线与今日圆标）
     */
    @Composable
    fun MonthCalendarGrid(
        modifier: GlanceModifier,
        state: CalendarWidgetUiState,
        weekStartsOn: String,
        widgetKind: String,
        theme: WidgetThemeConfig,
        settings: AppSettings,
        colorMap: Map<String, String>,
        maxPillsPerCell: Int = 2,
        compact: Boolean = false,
        showLunar: Boolean = false
    ) {
        val cells = state.monthCells
        val totalRows = if (cells.size >= 42 && cells.subList(35, 42).none { it.isCurrentMonth }) 5 else 6
        val weekLabels = if (weekStartsOn.equals("sunday", ignoreCase = true)) {
            listOf("日", "一", "二", "三", "四", "五", "六")
        } else {
            listOf("一", "二", "三", "四", "五", "六", "日")
        }
        val dayFmt = SimpleDateFormat("d", Locale.getDefault())
        val isDark = theme.isDark

        Column(modifier = modifier) {
            Row(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 2.dp)) {
                weekLabels.forEach { label ->
                    val isWeekend = label == "六" || label == "日"
                    Box(modifier = GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = TextStyle(
                                color = ColorProvider(if (isWeekend) theme.subText.copy(alpha = 0.7f) else theme.subText),
                                fontSize = if (compact) 7.5.sp else 8.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                }
            }

            for (row in 0 until totalRows) {
                Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                    Box(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(theme.gridLineColor)
                    ) {}
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .defaultWeight()
                            .padding(vertical = 1.dp)
                    ) {
                        for (col in 0 until 7) {
                            val idx = row * 7 + col
                            if (idx < cells.size) {
                                val cell = cells[idx]
                                val isToday = cell.isToday
                                val isSelected = state.selectedDate != null && CalendarUtils.isSameDay(cell.date, state.selectedDate)
                                val dayEvents = state.eventsOn(cell.date)

                                val cellBg = when {
                                    isSelected -> theme.accent.copy(alpha = 0.18f)
                                    isToday -> theme.todayColumnBg
                                    else -> Color.Transparent
                                }
                                val numColor = when {
                                    isToday || isSelected -> Color.White
                                    cell.isCurrentMonth -> theme.headerText
                                    else -> theme.subText.copy(alpha = 0.30f)
                                }

                                Column(
                                    modifier = GlanceModifier
                                        .defaultWeight()
                                        .fillMaxHeight()
                                        .padding(horizontal = 0.5.dp)
                                        .background(cellBg)
                                        .cornerRadius(5.dp)
                                        .padding(horizontal = 0.5.dp, vertical = 1.dp)
                                        .clickable(
                                            actionRunCallback<CalendarWidgetAction>(
                                                actionParametersOf(
                                                    CalendarWidgetAction.actionKey to "select_day",
                                                    CalendarWidgetAction.dateTsKey to (if (isSelected) 0L else cell.date.time),
                                                    CalendarWidgetAction.widgetKindKey to widgetKind
                                                )
                                            )
                                        ),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            modifier = GlanceModifier
                                                .background(if (isToday || isSelected) theme.accent else Color.Transparent)
                                                .cornerRadius(8.dp)
                                                .padding(horizontal = if (isToday || isSelected) 4.dp else 1.5.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = dayFmt.format(cell.date),
                                                style = TextStyle(
                                                    color = ColorProvider(numColor),
                                                    fontSize = if (compact) 8.sp else 8.5.sp,
                                                    fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium
                                                ),
                                                maxLines = 1
                                            )
                                        }
                                        if (showLunar && cell.isCurrentMonth) {
                                            val lunar = LunarHelper.getLunarDetails(cell.date)
                                            val badge = when (lunar.holidayStatus) {
                                                "holiday" -> "休"
                                                "work" -> "班"
                                                else -> ""
                                            }
                                            if (badge.isNotEmpty()) {
                                                Text(
                                                    text = badge,
                                                    style = TextStyle(
                                                        color = ColorProvider(if (badge == "休") Color(0xFF10B981) else Color(0xFFEF4444)),
                                                        fontSize = 6.sp,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    maxLines = 1,
                                                    modifier = GlanceModifier.padding(start = 1.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (maxPillsPerCell <= 0) {
                                        if (dayEvents.isNotEmpty()) {
                                            Row(
                                                modifier = GlanceModifier.padding(top = 2.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                dayEvents.take(3).forEach { ev ->
                                                    val dotColor = ColorUtils.stringToColor(
                                                        ev.colorValue,
                                                        isDark = isDark,
                                                        mode = "border",
                                                        colorMap = colorMap
                                                    )
                                                    Box(
                                                        modifier = GlanceModifier
                                                            .padding(horizontal = 1.dp)
                                                            .size(4.dp)
                                                            .background(dotColor)
                                                            .cornerRadius(2.dp)
                                                    ) {}
                                                }
                                            }
                                        }
                                    } else {
                                        val visiblePills = dayEvents.take(maxPillsPerCell)
                                        for (ev in visiblePills) {
                                            val formatted = CalendarDisplayFormatter.format(ev, settings)
                                            val borderColor = ColorUtils.stringToColor(ev.colorValue, isDark = isDark, mode = "border", colorMap = colorMap)
                                            val pillBg = borderColor.copy(alpha = if (isDark) 0.34f else 0.20f)
                                            val pillLabel = when {
                                                ev.isAllDay -> formatted.primaryContent.ifBlank { "全天" }
                                                formatted.primaryContent.isNotBlank() -> "${formatted.startTime} ${formatted.primaryContent}"
                                                else -> formatted.startTime
                                            }

                                            Box(
                                                modifier = GlanceModifier
                                                    .fillMaxWidth()
                                                    .padding(top = 1.dp)
                                                    .background(pillBg)
                                                    .cornerRadius(2.5.dp)
                                                    .padding(horizontal = 1.5.dp)
                                            ) {
                                                Text(
                                                    text = pillLabel,
                                                    style = TextStyle(
                                                        color = ColorProvider(theme.headerText),
                                                        fontSize = if (compact) 5.5.sp else 6.5.sp,
                                                        fontWeight = FontWeight.Medium
                                                    ),
                                                    maxLines = 1
                                                )
                                            }
                                        }

                                        if (dayEvents.size > maxPillsPerCell) {
                                            Text(
                                                text = "+${dayEvents.size - maxPillsPerCell}",
                                                style = TextStyle(
                                                    color = ColorProvider(theme.subText),
                                                    fontSize = if (compact) 5.5.sp else 6.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                maxLines = 1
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
}
