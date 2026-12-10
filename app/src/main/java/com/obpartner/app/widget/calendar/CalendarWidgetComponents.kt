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
import com.obpartner.app.calendar.CalendarUtils
import com.obpartner.app.calendar.ColorUtils
import com.obpartner.app.calendar.LunarHelper
import com.obpartner.app.calendar.WidgetThemeConfig
import com.obpartner.app.data.StorageManager
import com.obpartner.app.model.AppSettings
import com.obpartner.app.model.CalendarEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 桌面日历微件原子组件库
 * 全部使用原生 Column / Row 静态渲染（彻底弃用 LazyColumn，杜绝国产桌面 ListView 塌陷空白 Bug）
 */
object CalendarWidgetComponents {

    @Composable
    fun NavControls(
        widgetKind: String,
        theme: WidgetThemeConfig,
        compact: Boolean = false
    ) {
        val hPad = if (compact) 5.dp else 7.dp
        val vPad = if (compact) 2.dp else 4.dp
        val fontSize = if (compact) 9.5.sp else 11.sp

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
        val hPad = if (compact) 5.dp else 7.dp
        val vPad = if (compact) 2.dp else 4.dp
        val fontSize = if (compact) 9.5.sp else 11.sp

        Row(
            modifier = GlanceModifier
                .background(theme.cardBg)
                .cornerRadius(7.dp)
                .padding(1.5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            modes.forEach { (modeKey, modeLabel) ->
                val isActive = activeMode == modeKey
                Box(
                    modifier = GlanceModifier
                        .background(if (isActive) theme.accent else Color.Transparent)
                        .cornerRadius(5.dp)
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
     * 单条日程卡片（原生 Row 渲染）：始终清晰展示具体日程标题 + 精确起止时间
     */
    @Composable
    fun EventCard(
        event: CalendarEvent,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>,
        showDate: Boolean = false,
        showExtraFields: Boolean = false,
        compact: Boolean = false
    ) {
        val openIntent = storageManager.createOpenObsidianIntent(event.path, event.vaultRelativePath)
        val datePrefix = SimpleDateFormat("M/d", Locale.getDefault()).format(Date(event.start))
        val timeRange = "${CalendarUtils.formatTime(Date(event.start))}-${CalendarUtils.formatTime(Date(event.end))}"
        val timeText = when {
            event.isAllDay && showDate -> "$datePrefix 全天"
            event.isAllDay -> "全天"
            showDate -> "$datePrefix $timeRange"
            else -> timeRange
        }

        val accentColor = ColorUtils.stringToColor(
            event.colorValue,
            isDark = theme.id != "light",
            mode = "border",
            colorMap = colorMap
        )
        val titleText = event.displayText.ifBlank { event.title }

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
            Box(
                modifier = GlanceModifier
                    .width(3.5.dp)
                    .height(if (showExtraFields) 30.dp else if (compact) 20.dp else 24.dp)
                    .background(accentColor)
                    .cornerRadius(2.dp)
            ) {}

            Spacer(modifier = GlanceModifier.width(6.dp))

            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = titleText,
                    style = TextStyle(
                        color = ColorProvider(theme.headerText),
                        fontSize = if (compact) 10.5.sp else 11.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
                Text(
                    text = timeText,
                    style = TextStyle(
                        color = ColorProvider(theme.highlight),
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
                if (showExtraFields) {
                    val customFields = event.extraData["_display_fields"]?.toString()?.takeIf { it.isNotBlank() }
                        ?: settings.displayFields
                    val extraText = customFields.split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .mapNotNull { key ->
                            val v = event.extraData[key]?.toString()
                            if (!v.isNullOrBlank() && v != titleText) "$key: $v" else null
                        }
                        .joinToString(" • ")
                    if (extraText.isNotBlank()) {
                        Text(
                            text = extraText,
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.5.sp),
                            maxLines = 1
                        )
                    }
                }
            }

            Text(
                text = "↗",
                style = TextStyle(color = ColorProvider(theme.accent), fontSize = 10.sp)
            )
        }
    }

    /**
     * 原生 Column 静态日程列表（彻底替代 LazyColumn，100% 稳定渲染）
     */
    @Composable
    fun EventListColumn(
        events: List<CalendarEvent>,
        maxItems: Int,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>,
        showDate: Boolean = false,
        showExtraFields: Boolean = false,
        compact: Boolean = false,
        emptyText: String = "暂无日程安排 🎉"
    ) {
        if (events.isEmpty()) {
            Box(
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 10.dp),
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
                EventCard(
                    event = ev,
                    theme = theme,
                    storageManager = storageManager,
                    settings = settings,
                    colorMap = colorMap,
                    showDate = showDate,
                    showExtraFields = showExtraFields,
                    compact = compact
                )
            }
            if (events.size > maxItems) {
                Text(
                    text = "还有 ${events.size - maxItems} 项日程，点标题进入 App 查看",
                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.padding(top = 2.dp)
                )
            }
        }
    }

    @Composable
    fun WeekStrip(
        state: CalendarWidgetUiState,
        widgetKind: String,
        theme: WidgetThemeConfig
    ) {
        val dayFmt = SimpleDateFormat("d", Locale.getDefault())
        val weekFmt = SimpleDateFormat("E", Locale.CHINESE)

        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(theme.cardBg)
                .cornerRadius(6.dp)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            state.weekDates.forEach { date ->
                val isToday = CalendarUtils.isSameDay(date, state.today)
                val isSelected = state.selectedDate != null && CalendarUtils.isSameDay(date, state.selectedDate)
                val hasEvents = state.hasEventsOn(date)
                val dateLunar = LunarHelper.getLunarDetails(date)

                val bg = when {
                    isSelected -> theme.accent
                    isToday -> theme.accent.copy(alpha = 0.45f)
                    else -> Color.Transparent
                }

                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .padding(horizontal = 1.dp, vertical = 2.dp)
                        .background(bg)
                        .cornerRadius(4.dp)
                        .clickable(
                            actionRunCallback<CalendarWidgetAction>(
                                actionParametersOf(
                                    CalendarWidgetAction.actionKey to "select_day",
                                    CalendarWidgetAction.dateTsKey to (if (isSelected) 0L else date.time),
                                    CalendarWidgetAction.widgetKindKey to widgetKind
                                )
                            )
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = weekFmt.format(date).replace("周", ""),
                        style = TextStyle(
                            color = ColorProvider(if (isSelected || isToday) Color.White else theme.subText),
                            fontSize = 8.sp
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = dayFmt.format(date),
                        style = TextStyle(
                            color = ColorProvider(if (isSelected || isToday) Color.White else theme.headerText),
                            fontSize = 10.sp,
                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal
                        ),
                        maxLines = 1
                    )
                    if (hasEvents) {
                        Text(
                            text = "•",
                            style = TextStyle(
                                color = ColorProvider(if (isSelected) Color.White else theme.highlight),
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    } else {
                        dateLunar.holidayStatus?.let { status ->
                            Text(
                                text = if (status == "work") "班" else "休",
                                style = TextStyle(
                                    color = ColorProvider(if (status == "work") theme.subText else Color(0xFFFF5252)),
                                    fontSize = 7.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                        } ?: Spacer(modifier = GlanceModifier.height(8.dp))
                    }
                }
            }
        }
    }

    @Composable
    fun MonthGrid(
        state: CalendarWidgetUiState,
        weekStartsOn: String,
        widgetKind: String,
        theme: WidgetThemeConfig
    ) {
        val cells = state.monthCells
        val totalRows = if (cells.size >= 42 && cells.subList(35, 42).none { it.isCurrentMonth }) 5 else 6
        val weekLabels = if (weekStartsOn.equals("sunday", ignoreCase = true)) {
            listOf("日", "一", "二", "三", "四", "五", "六")
        } else {
            listOf("一", "二", "三", "四", "五", "六", "日")
        }
        val dayFmt = SimpleDateFormat("d", Locale.getDefault())

        Column(modifier = GlanceModifier.fillMaxWidth()) {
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

            for (row in 0 until totalRows) {
                Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 1.dp)) {
                    for (col in 0 until 7) {
                        val idx = row * 7 + col
                        if (idx < cells.size) {
                            val cell = cells[idx]
                            val isToday = cell.isToday
                            val isSelected = state.selectedDate != null && CalendarUtils.isSameDay(cell.date, state.selectedDate)
                            val hasEvents = state.hasEventsOn(cell.date)

                            val cellBg = when {
                                isSelected -> theme.accent
                                isToday -> theme.accent.copy(alpha = 0.45f)
                                hasEvents -> theme.highlight.copy(alpha = 0.20f)
                                else -> Color.Transparent
                            }
                            val textColor = when {
                                isSelected || isToday -> Color.White
                                hasEvents -> theme.highlight
                                cell.isCurrentMonth -> theme.headerText
                                else -> theme.subText.copy(alpha = 0.35f)
                            }

                            Box(
                                modifier = GlanceModifier
                                    .defaultWeight()
                                    .padding(horizontal = 0.5.dp)
                                    .background(cellBg)
                                    .cornerRadius(4.dp)
                                    .padding(vertical = 2.dp)
                                    .clickable(
                                        actionRunCallback<CalendarWidgetAction>(
                                            actionParametersOf(
                                                CalendarWidgetAction.actionKey to "select_day",
                                                CalendarWidgetAction.dateTsKey to (if (isSelected) 0L else cell.date.time),
                                                CalendarWidgetAction.widgetKindKey to widgetKind
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dayFmt.format(cell.date),
                                    style = TextStyle(
                                        color = ColorProvider(textColor),
                                        fontSize = 9.5.sp,
                                        fontWeight = if (isToday || isSelected || hasEvents) FontWeight.Bold else FontWeight.Normal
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
