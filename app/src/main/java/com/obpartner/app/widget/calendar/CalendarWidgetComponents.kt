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
import com.obpartner.app.calendar.WidgetThemeConfig
import com.obpartner.app.data.StorageManager
import com.obpartner.app.model.AppSettings
import com.obpartner.app.model.CalendarEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 桌面日历微件组件库（真正的日/周/月历网格与时间轴视图）
 * 全部使用原生 Column / Row 静态渲染（零 LazyColumn，且每个容器子节点 <= 8，杜绝国产桌面塌陷空白与 RemoteViews 上限异常）
 */
object CalendarWidgetComponents {

    @Composable
    fun NavControls(
        widgetKind: String,
        theme: WidgetThemeConfig,
        compact: Boolean = false
    ) {
        val hPad = if (compact) 4.dp else 6.dp
        val vPad = if (compact) 2.dp else 3.5.dp
        val fontSize = if (compact) 9.sp else 10.5.sp

        Row(verticalAlignment = Alignment.CenterVertically) {
            NavBtn("◀", "nav_prev", widgetKind, theme.subText, theme.cardBg, hPad, vPad, fontSize)
            Spacer(modifier = GlanceModifier.width(2.dp))
            NavBtn("今", "reset_today", widgetKind, theme.accent, theme.cardBg, hPad, vPad, fontSize)
            Spacer(modifier = GlanceModifier.width(2.dp))
            NavBtn("▶", "nav_next", widgetKind, theme.subText, theme.cardBg, hPad, vPad, fontSize)
        }
    }

    @Composable
    private fun NavBtn(
        label: String,
        action: String,
        widgetKind: String,
        textColor: Color,
        bgColor: Color,
        hPad: androidx.compose.ui.unit.Dp,
        vPad: androidx.compose.ui.unit.Dp,
        fontSize: androidx.compose.ui.unit.TextUnit
    ) {
        Box(
            modifier = GlanceModifier
                .background(bgColor)
                .cornerRadius(5.dp)
                .clickable(
                    actionRunCallback<CalendarWidgetAction>(
                        actionParametersOf(
                            CalendarWidgetAction.actionKey to action,
                            CalendarWidgetAction.widgetKindKey to widgetKind
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = TextStyle(color = ColorProvider(textColor), fontSize = fontSize, fontWeight = FontWeight.Bold),
                maxLines = 1,
                modifier = GlanceModifier.padding(horizontal = hPad, vertical = vPad)
            )
        }
    }

    @Composable
    fun ViewModeTabs(
        modes: List<Pair<String, String>>,
        activeMode: String,
        widgetKind: String,
        theme: WidgetThemeConfig,
        compact: Boolean = false
    ) {
        val hPad = if (compact) 4.5.dp else 6.5.dp
        val vPad = if (compact) 2.dp else 3.5.dp
        val fontSize = if (compact) 9.sp else 10.5.sp

        Row(
            modifier = GlanceModifier
                .background(theme.cardBg)
                .cornerRadius(6.dp)
                .padding(1.5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            modes.forEach { (modeKey, modeLabel) ->
                val isActive = activeMode == modeKey
                Box(
                    modifier = GlanceModifier
                        .background(if (isActive) theme.accent else Color.Transparent)
                        .cornerRadius(4.5.dp)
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
                            color = ColorProvider(if (isActive) Color.White else theme.subText),
                            fontSize = fontSize,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.padding(horizontal = hPad, vertical = vPad)
                    )
                }
            }
        }
    }

    /**
     * 日视图时间轴卡片：左侧精确时间（起止时间）+ 彩色色条 + 右侧约定展示内容（默认不显示文件名）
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
            isDark = theme.id != "light",
            mode = "border",
            colorMap = colorMap
        )
        val startStr = if (event.isAllDay) "全天" else CalendarUtils.formatTime(Date(event.start))
        val endStr = if (event.isAllDay) "" else CalendarUtils.formatTime(Date(event.end))

        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(vertical = 1.5.dp)
                .background(theme.cardBg)
                .cornerRadius(6.dp)
                .padding(horizontal = 6.dp, vertical = if (compact) 3.dp else 4.5.dp)
                .clickable(actionStartActivity(openIntent)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧时间列
            Column(
                modifier = GlanceModifier.width(if (compact) 34.dp else 38.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = startStr,
                    style = TextStyle(
                        color = ColorProvider(theme.highlight),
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
                            fontSize = if (compact) 7.5.sp else 8.sp
                        ),
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = GlanceModifier.width(5.dp))

            // 彩色日程色条
            Box(
                modifier = GlanceModifier
                    .width(3.dp)
                    .height(if (showExtraFields && formatted.detailLines.isNotEmpty()) 28.dp else if (compact) 20.dp else 24.dp)
                    .background(accentColor)
                    .cornerRadius(2.dp)
            ) {}

            Spacer(modifier = GlanceModifier.width(6.dp))

            // 右侧约定展示内容（不显示文件名）
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = formatted.primaryContent,
                    style = TextStyle(
                        color = ColorProvider(theme.headerText),
                        fontSize = if (compact) 10.sp else 11.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
                if (showExtraFields && formatted.detailLines.isNotEmpty()) {
                    Text(
                        text = formatted.detailLines.joinToString(" · "),
                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.5.sp),
                        maxLines = 1
                    )
                }
            }
        }
    }

    /**
     * 真正的日视图时间轴列表：严格只展示目标日期当天的日程，绝不乱抓其他天的未来日程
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
                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.5.sp),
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
                    text = "+${events.size - maxItems} 项更多日程",
                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.padding(top = 2.dp)
                )
            }
        }
    }

    /**
     * 真正的 7 列并排周视图网格（一~日 7 列，每列内部直接展示当天的时间 + 约定内容色块，点击色块直达 Obsidian）
     */
    @Composable
    fun WeekCalendarGrid(
        modifier: GlanceModifier,
        state: CalendarWidgetUiState,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>,
        maxEventsPerDay: Int = 4,
        compact: Boolean = false
    ) {
        val dayFmt = SimpleDateFormat("d", Locale.getDefault())
        val weekFmt = SimpleDateFormat("E", Locale.CHINESE)
        val isDark = theme.id != "light"

        Row(modifier = modifier) {
            state.weekDates.forEach { date ->
                val isToday = CalendarUtils.isSameDay(date, state.today)
                val dayEvents = state.eventsOn(date)
                val colBg = if (isToday) theme.accent.copy(alpha = 0.14f) else theme.cardBg.copy(alpha = 0.45f)

                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .fillMaxHeight()
                        .padding(horizontal = 1.dp)
                        .background(colBg)
                        .cornerRadius(5.dp)
                        .padding(horizontal = 1.5.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 列头：星期 + 日期数字
                    Column(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .background(if (isToday) theme.accent else Color.Transparent)
                            .cornerRadius(4.dp)
                            .padding(vertical = 1.5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = weekFmt.format(date).replace("周", ""),
                            style = TextStyle(
                                color = ColorProvider(if (isToday) Color.White else theme.subText),
                                fontSize = if (compact) 7.5.sp else 8.sp
                            ),
                            maxLines = 1
                        )
                        Text(
                            text = dayFmt.format(date),
                            style = TextStyle(
                                color = ColorProvider(if (isToday) Color.White else theme.headerText),
                                fontSize = if (compact) 9.sp else 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }

                    // 分隔细线
                    Box(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .height(0.5.dp)
                            .background(theme.dividerColor)
                    ) {}

                    // 当天具体日程块（直接落在对应星期列内）
                    val visible = dayEvents.take(maxEventsPerDay)
                    for (ev in visible) {
                        val openIntent = storageManager.createOpenObsidianIntent(ev.path, ev.vaultRelativePath)
                        val formatted = CalendarDisplayFormatter.format(ev, settings)
                        val borderColor = ColorUtils.stringToColor(ev.colorValue, isDark = isDark, mode = "border", colorMap = colorMap)
                        val pillBg = borderColor.copy(alpha = if (isDark) 0.28f else 0.18f)

                        Column(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp)
                                .background(pillBg)
                                .cornerRadius(3.dp)
                                .padding(horizontal = 2.dp, vertical = if (compact) 1.dp else 2.dp)
                                .clickable(actionStartActivity(openIntent))
                        ) {
                            Text(
                                text = formatted.startTime,
                                style = TextStyle(
                                    color = ColorProvider(borderColor),
                                    fontSize = if (compact) 6.5.sp else 7.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                            Text(
                                text = formatted.primaryContent,
                                style = TextStyle(
                                    color = ColorProvider(theme.headerText),
                                    fontSize = if (compact) 7.5.sp else 8.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                maxLines = 1
                            )
                        }
                    }

                    if (dayEvents.size > maxEventsPerDay) {
                        Text(
                            text = "+${dayEvents.size - maxEventsPerDay}",
                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 7.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    /**
     * 真正的 7×5/6 月历网格：每个日期格内直接绘制日期数字 + 彩色日程标签（约定内容），还原真实月视图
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
        maxPillsPerCell: Int = 2
    ) {
        val cells = state.monthCells
        val totalRows = if (cells.size >= 42 && cells.subList(35, 42).none { it.isCurrentMonth }) 5 else 6
        val weekLabels = if (weekStartsOn.equals("sunday", ignoreCase = true)) {
            listOf("日", "一", "二", "三", "四", "五", "六")
        } else {
            listOf("一", "二", "三", "四", "五", "六", "日")
        }
        val dayFmt = SimpleDateFormat("d", Locale.getDefault())
        val isDark = theme.id != "light"

        Column(modifier = modifier) {
            // 星期标题行
            Row(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 2.dp)) {
                weekLabels.forEach { label ->
                    Box(modifier = GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                    }
                }
            }

            // 5 或 6 行日期格（铺满整个网格高度，每格内直接显示彩色日程条）
            for (row in 0 until totalRows) {
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                        .padding(vertical = 0.5.dp)
                ) {
                    for (col in 0 until 7) {
                        val idx = row * 7 + col
                        if (idx < cells.size) {
                            val cell = cells[idx]
                            val isToday = cell.isToday
                            val isSelected = state.selectedDate != null && CalendarUtils.isSameDay(cell.date, state.selectedDate)
                            val dayEvents = state.eventsOn(cell.date)

                            val cellBg = when {
                                isSelected -> theme.accent.copy(alpha = 0.28f)
                                isToday -> theme.accent.copy(alpha = 0.14f)
                                else -> theme.cardBg.copy(alpha = if (cell.isCurrentMonth) 0.40f else 0.15f)
                            }
                            val numColor = when {
                                isToday || isSelected -> Color.White
                                cell.isCurrentMonth -> theme.headerText
                                else -> theme.subText.copy(alpha = 0.35f)
                            }

                            Column(
                                modifier = GlanceModifier
                                    .defaultWeight()
                                    .fillMaxHeight()
                                    .padding(horizontal = 0.5.dp)
                                    .background(cellBg)
                                    .cornerRadius(3.5.dp)
                                    .padding(horizontal = 1.dp, vertical = 1.dp)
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
                                // 日期数字
                                Box(
                                    modifier = GlanceModifier
                                        .background(if (isToday || isSelected) theme.accent else Color.Transparent)
                                        .cornerRadius(6.dp)
                                        .padding(horizontal = 3.dp, vertical = 0.5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = dayFmt.format(cell.date),
                                        style = TextStyle(
                                            color = ColorProvider(numColor),
                                            fontSize = 8.sp,
                                            fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal
                                        ),
                                        maxLines = 1
                                    )
                                }

                                // 格内直接绘制彩色日程标签（约定展示内容，不显示文件名）
                                val visiblePills = dayEvents.take(maxPillsPerCell)
                                for (ev in visiblePills) {
                                    val formatted = CalendarDisplayFormatter.format(ev, settings)
                                    val borderColor = ColorUtils.stringToColor(ev.colorValue, isDark = isDark, mode = "border", colorMap = colorMap)
                                    val pillBg = borderColor.copy(alpha = if (isDark) 0.32f else 0.22f)

                                    Box(
                                        modifier = GlanceModifier
                                            .fillMaxWidth()
                                            .padding(top = 1.dp)
                                            .background(pillBg)
                                            .cornerRadius(2.dp)
                                            .padding(horizontal = 1.5.dp, vertical = 0.5.dp)
                                    ) {
                                        Text(
                                            text = formatted.primaryContent,
                                            style = TextStyle(
                                                color = ColorProvider(theme.headerText),
                                                fontSize = 6.5.sp,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            maxLines = 1
                                        )
                                    }
                                }

                                if (dayEvents.size > maxPillsPerCell) {
                                    Text(
                                        text = "+${dayEvents.size - maxPillsPerCell}",
                                        style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 6.5.sp, fontWeight = FontWeight.Bold),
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
