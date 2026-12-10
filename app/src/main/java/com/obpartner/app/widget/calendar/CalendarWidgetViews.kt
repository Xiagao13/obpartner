package com.obpartner.app.widget.calendar

import android.content.Intent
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
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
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
import com.obpartner.app.widget.core.WidgetSizeTier
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 日历微件响应式 UI 视图层（无业务逻辑，纯状态渲染）
 */
object CalendarWidgetViews {

    @Composable
    fun Header(
        state: CalendarWidgetUiState,
        tier: WidgetSizeTier,
        theme: WidgetThemeConfig,
        openAppIntent: Intent
    ) {
        if (tier.isNarrow) {
            Column(modifier = GlanceModifier.fillMaxWidth()) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.headerTitle,
                        style = TextStyle(
                            color = ColorProvider(theme.headerText),
                            fontSize = if (tier.isShort) 10.5.sp else 11.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity(openAppIntent))
                    )
                    Spacer(modifier = GlanceModifier.width(3.dp))
                    ViewModeSwitcher(viewMode = state.viewMode, theme = theme, compact = true)
                }

                Spacer(modifier = GlanceModifier.height(2.dp))

                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NavControls(theme = theme, compact = true)
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    Text(
                        text = state.headerSubtitle,
                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.sp),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight()
                    )
                }
            }
        } else {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NavControls(theme = theme, compact = false)
                Spacer(modifier = GlanceModifier.width(4.dp))

                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(actionStartActivity(openAppIntent))
                ) {
                    Text(
                        text = state.headerTitle,
                        style = TextStyle(
                            color = ColorProvider(theme.headerText),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = state.headerSubtitle,
                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.5.sp),
                        maxLines = 1
                    )
                }

                ViewModeSwitcher(viewMode = state.viewMode, theme = theme, compact = false)
            }
        }
    }

    @Composable
    private fun NavControls(theme: WidgetThemeConfig, compact: Boolean) {
        val hPad = if (compact) 5.dp else 7.dp
        val vPad = if (compact) 2.dp else 4.dp
        val fontSize = if (compact) 9.5.sp else 11.sp

        Row(verticalAlignment = Alignment.CenterVertically) {
            NavChip("◀", "nav_prev", theme.subText, theme.cardBg, hPad, vPad, fontSize)
            Spacer(modifier = GlanceModifier.width(2.dp))
            NavChip("今", "reset_today", theme.accent, theme.cardBg, hPad, vPad, fontSize)
            Spacer(modifier = GlanceModifier.width(2.dp))
            NavChip("▶", "nav_next", theme.subText, theme.cardBg, hPad, vPad, fontSize)
        }
    }

    @Composable
    private fun NavChip(
        label: String,
        action: String,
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
                        actionParametersOf(CalendarWidgetAction.actionKey to action)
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
    private fun ViewModeSwitcher(viewMode: String, theme: WidgetThemeConfig, compact: Boolean) {
        val hPad = if (compact) 4.5.dp else 7.dp
        val vPad = if (compact) 2.dp else 4.dp
        val fontSize = if (compact) 9.5.sp else 11.sp

        Row(
            modifier = GlanceModifier
                .background(theme.cardBg)
                .cornerRadius(if (compact) 6.dp else 8.dp)
                .padding(1.5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("day" to "日", "week" to "周", "month" to "月").forEach { (modeKey, modeLabel) ->
                val isActive = viewMode == modeKey
                Box(
                    modifier = GlanceModifier
                        .background(if (isActive) theme.accent else Color.Transparent)
                        .cornerRadius(5.dp)
                        .clickable(
                            actionRunCallback<CalendarWidgetAction>(
                                actionParametersOf(
                                    CalendarWidgetAction.actionKey to "set_view",
                                    CalendarWidgetAction.viewModeKey to modeKey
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

    @Composable
    fun WeekStrip(
        state: CalendarWidgetUiState,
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
                                    CalendarWidgetAction.dateTsKey to (if (isSelected) 0L else date.time)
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

    /**
     * 自适应月历网格：严格单行、按需 5/6 行裁剪、绝不挤压换行
     */
    @Composable
    fun MonthGrid(
        state: CalendarWidgetUiState,
        weekStartsOn: String,
        theme: WidgetThemeConfig,
        compact: Boolean
    ) {
        val cells = state.monthCells
        val totalRows = if (cells.size >= 42 && cells.subList(35, 42).none { it.isCurrentMonth }) 5 else 6
        val rowVPad = if (compact) 0.5.dp else 1.dp
        val cellVPad = if (compact) 1.dp else 2.5.dp
        val headerFontSize = if (compact) 7.5.sp else 8.sp
        val dayFontSize = if (compact) 8.5.sp else 9.5.sp

        val weekLabels = if (weekStartsOn.equals("sunday", ignoreCase = true)) {
            listOf("日", "一", "二", "三", "四", "五", "六")
        } else {
            listOf("一", "二", "三", "四", "五", "六", "日")
        }
        val dayFmt = SimpleDateFormat("d", Locale.getDefault())

        Column(modifier = GlanceModifier.fillMaxWidth()) {
            Row(modifier = GlanceModifier.fillMaxWidth().padding(bottom = if (compact) 1.dp else 2.dp)) {
                weekLabels.forEach { label ->
                    Box(modifier = GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = headerFontSize, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                    }
                }
            }

            for (row in 0 until totalRows) {
                Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = rowVPad)) {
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
                                hasEvents -> theme.highlight.copy(alpha = 0.18f)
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
                                    .cornerRadius(3.dp)
                                    .padding(vertical = cellVPad)
                                    .clickable(
                                        actionRunCallback<CalendarWidgetAction>(
                                            actionParametersOf(
                                                CalendarWidgetAction.actionKey to "select_day",
                                                CalendarWidgetAction.dateTsKey to (if (isSelected) 0L else cell.date.time)
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dayFmt.format(cell.date),
                                    style = TextStyle(
                                        color = ColorProvider(textColor),
                                        fontSize = dayFontSize,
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

    @Composable
    fun EventRow(
        event: CalendarEvent,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>,
        showExtraFields: Boolean,
        compact: Boolean
    ) {
        val openIntent = storageManager.createOpenObsidianIntent(event.path, event.vaultRelativePath)
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        val eventCal = Calendar.getInstance().apply { time = Date(event.start) }
        val isDiffYear = eventCal.get(Calendar.YEAR) != currentYear
        val datePattern = if (isDiffYear) "yyyy-MM-dd HH:mm" else "MM-dd HH:mm"
        val startText = SimpleDateFormat(datePattern, Locale.getDefault()).format(Date(event.start))
        val timeText = when {
            event.isAllDay -> "全天 ($startText)"
            compact -> startText
            else -> "$startText - ${CalendarUtils.formatTime(Date(event.end))}"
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
                .padding(horizontal = 6.dp, vertical = if (compact) 3.dp else 5.dp)
                .clickable(actionStartActivity(openIntent)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = GlanceModifier
                    .width(3.5.dp)
                    .height(if (showExtraFields) 32.dp else if (compact) 18.dp else 22.dp)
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
                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.5.sp),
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
                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 8.5.sp),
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
     * 3×2 / 4×2 横版宽屏主体：左侧日期/迷你月历看板 + 右侧日程流
     */
    @Composable
    fun ColumnScope.WideBody(
        state: CalendarWidgetUiState,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.viewMode == "month") {
                Box(modifier = GlanceModifier.width(126.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    MonthGrid(state = state, weekStartsOn = settings.weekStartsOn, theme = theme, compact = true)
                }
            } else {
                val panelDate = if (state.viewMode == "day") state.targetDay else state.today
                val panelLunar = if (state.viewMode == "day") state.targetDayLunar else LunarHelper.getLunarDetails(state.today)
                val panelCountText = if (state.viewMode == "day") "当日 ${state.dayEvents.size} 项" else "本周 ${state.weekEvents.size} 项"

                Column(
                    modifier = GlanceModifier.width(82.dp).fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(
                        text = panelCountText,
                        style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 8.5.sp),
                        maxLines = 1
                    )
                }
            }

            Box(
                modifier = GlanceModifier.width(1.dp).fillMaxHeight().background(theme.dividerColor)
            ) {}
            Spacer(modifier = GlanceModifier.width(6.dp))

            val list = when (state.viewMode) {
                "day" -> state.dayEvents
                "month" -> if (state.selectedDate != null) state.selectedDayEvents else state.monthEvents
                else -> state.weekEvents
            }

            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                if (list.isEmpty()) {
                    Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "暂无日程安排 🎉",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.5.sp),
                            maxLines = 1
                        )
                    }
                } else {
                    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                        items(list) { ev ->
                            EventRow(ev, theme, storageManager, settings, colorMap, showExtraFields = false, compact = true)
                        }
                    }
                }
            }
        }
    }

    /**
     * 2×2 方形紧凑主体：空间极致克制，绝不溢出挤压
     */
    @Composable
    fun ColumnScope.CompactBody(
        state: CalendarWidgetUiState,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>
    ) {
        if (state.viewMode == "month") {
            MonthGrid(state = state, weekStartsOn = settings.weekStartsOn, theme = theme, compact = true)
            if (state.selectedDate != null) {
                Spacer(modifier = GlanceModifier.height(2.dp))
                val dateLabel = SimpleDateFormat("M/d", Locale.getDefault()).format(state.selectedDate)
                val first = state.selectedDayEvents.firstOrNull()
                val summary = if (first == null) {
                    "$dateLabel 无日程"
                } else {
                    val t = first.displayText.ifBlank { first.title }
                    if (state.selectedDayEvents.size > 1) "$dateLabel $t (+${state.selectedDayEvents.size - 1})" else "$dateLabel $t"
                }
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .background(theme.cardBg)
                        .cornerRadius(4.dp)
                        .padding(horizontal = 4.dp, vertical = 1.5.dp)
                        .clickable(
                            if (first != null) {
                                actionStartActivity(storageManager.createOpenObsidianIntent(first.path, first.vaultRelativePath))
                            } else {
                                actionRunCallback<CalendarWidgetAction>(
                                    actionParametersOf(
                                        CalendarWidgetAction.actionKey to "select_day",
                                        CalendarWidgetAction.dateTsKey to 0L
                                    )
                                )
                            }
                        )
                ) {
                    Text(
                        text = summary,
                        style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                }
            }
        } else {
            val list = if (state.viewMode == "week") state.weekEvents else state.dayEvents
            if (list.isEmpty()) {
                Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "无日程安排 🎉",
                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp),
                        maxLines = 1
                    )
                }
            } else {
                LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                    items(list.take(5)) { ev ->
                        EventRow(ev, theme, storageManager, settings, colorMap, showExtraFields = false, compact = true)
                    }
                }
            }
        }
    }

    /**
     * 2×3 / 4×3 竖版与大屏完整主体
     */
    @Composable
    fun ColumnScope.TallOrLargeBody(
        state: CalendarWidgetUiState,
        tier: WidgetSizeTier,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        settings: AppSettings,
        colorMap: Map<String, String>
    ) {
        when (state.viewMode) {
            "day" -> {
                if (state.dayEvents.isEmpty()) {
                    Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "当日无日程安排 🎉",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp)
                        )
                    }
                } else {
                    LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                        items(state.dayEvents) { ev ->
                            EventRow(ev, theme, storageManager, settings, colorMap, showExtraFields = settings.showContent, compact = false)
                        }
                    }
                }
            }

            "month" -> {
                MonthGrid(state = state, weekStartsOn = settings.weekStartsOn, theme = theme, compact = tier == WidgetSizeTier.TALL)
                Spacer(modifier = GlanceModifier.height(4.dp))
                val targetList = if (state.selectedDate != null) state.selectedDayEvents else state.monthEvents
                val sectionTitle = if (state.selectedDate != null) {
                    "${SimpleDateFormat("M月d日 E", Locale.CHINESE).format(state.selectedDate)} (${state.selectedDayEvents.size})"
                } else {
                    "当月日程 (${state.monthEvents.size})"
                }
                Text(
                    text = sectionTitle,
                    style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                if (targetList.isEmpty()) {
                    Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "无日程安排 🎉",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp)
                        )
                    }
                } else {
                    LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                        items(targetList) { ev ->
                            EventRow(ev, theme, storageManager, settings, colorMap, showExtraFields = false, compact = true)
                        }
                    }
                }
            }

            else -> {
                WeekStrip(state = state, theme = theme)
                Spacer(modifier = GlanceModifier.height(4.dp))

                if (state.selectedDate != null) {
                    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${SimpleDateFormat("M月d日 E", Locale.CHINESE).format(state.selectedDate)} (${state.selectedDayEvents.size})",
                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight()
                        )
                        Text(
                            text = "全部 ↩",
                            style = TextStyle(color = ColorProvider(theme.accent), fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                            modifier = GlanceModifier.clickable(
                                actionRunCallback<CalendarWidgetAction>(
                                    actionParametersOf(
                                        CalendarWidgetAction.actionKey to "select_day",
                                        CalendarWidgetAction.dateTsKey to 0L
                                    )
                                )
                            )
                        )
                    }
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    if (state.selectedDayEvents.isEmpty()) {
                        Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "当日无日程安排 🎉",
                                style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.5.sp)
                            )
                        }
                    } else {
                        LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                            items(state.selectedDayEvents) { ev ->
                                EventRow(ev, theme, storageManager, settings, colorMap, showExtraFields = false, compact = false)
                            }
                        }
                    }
                } else if (state.weekEvents.isEmpty()) {
                    Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "本周暂无日程安排 🎉",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp)
                        )
                    }
                } else {
                    val weekFmt = SimpleDateFormat("E", Locale.CHINESE)
                    val dayFmt = SimpleDateFormat("MM-dd", Locale.getDefault())
                    LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                        state.weekDates.forEach { dayDate ->
                            val dayList = state.weekEvents.filter { CalendarUtils.isSameDay(Date(it.start), dayDate) }
                            if (dayList.isNotEmpty()) {
                                val isToday = CalendarUtils.isSameDay(dayDate, state.today)
                                item {
                                    Text(
                                        text = "${weekFmt.format(dayDate)} ${dayFmt.format(dayDate)}${if (isToday) " [今天]" else ""} (${dayList.size})",
                                        style = TextStyle(
                                            color = ColorProvider(if (isToday) theme.highlight else theme.subText),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        maxLines = 1,
                                        modifier = GlanceModifier.padding(top = 3.dp, bottom = 1.dp)
                                    )
                                }
                                items(dayList) { ev ->
                                    EventRow(ev, theme, storageManager, settings, colorMap, showExtraFields = false, compact = true)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
