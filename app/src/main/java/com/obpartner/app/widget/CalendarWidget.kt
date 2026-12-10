package com.obpartner.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.*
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
import com.obpartner.app.calendar.LunarHelper
import com.obpartner.app.calendar.WidgetThemeConfig
import com.obpartner.app.data.StorageManager
import com.obpartner.app.model.CalendarEvent
import java.text.SimpleDateFormat
import java.util.*

/**
 * Glance DataStore 状态键（每个微件实例独立隔离，状态更新 100% 触发 Compose 即时重组）
 */
object CalendarWidgetStateKeys {
    val VIEW_MODE = stringPreferencesKey("view_mode")        // "day" | "week" | "month"
    val DAY_OFFSET = intPreferencesKey("day_offset")
    val WEEK_OFFSET = intPreferencesKey("week_offset")
    val MONTH_OFFSET = intPreferencesKey("month_offset")
    val SELECTED_DAY_TS = longPreferencesKey("selected_day_ts")
}

/**
 * 桌面日历微件交互回调 (Glance 官方 State + ActionParameters 方案)
 * - 彻底消灭 Android PendingIntent extras 碰撞覆盖
 * - 在 Glance 1.1.0 45 秒保活会话内 100% 触发即时重组
 * - 仅刷新被点击的当前微件实例，不阻塞主线程、不触发全库扫描
 */
class CalendarNavActionCallback : ActionCallback {
    companion object {
        val actionKey = ActionParameters.Key<String>("nav_action")
        val viewModeKey = ActionParameters.Key<String>("nav_view_mode")
        val dateTimestampKey = ActionParameters.Key<Long>("nav_date_timestamp")
        val widgetTypeKey = ActionParameters.Key<String>("widget_type")
    }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val action = parameters[actionKey] ?: return
        val widgetType = parameters[widgetTypeKey] ?: "2x3"

        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            val mutable = prefs.toMutablePreferences()
            val defaultMode = if (widgetType == "2x2") "day" else "week"
            val currentMode = prefs[CalendarWidgetStateKeys.VIEW_MODE] ?: defaultMode

            when (action) {
                "nav_prev" -> {
                    when (currentMode) {
                        "day" -> {
                            val cur = prefs[CalendarWidgetStateKeys.DAY_OFFSET] ?: 0
                            mutable[CalendarWidgetStateKeys.DAY_OFFSET] = cur - 1
                        }
                        "month" -> {
                            val cur = prefs[CalendarWidgetStateKeys.MONTH_OFFSET] ?: 0
                            mutable[CalendarWidgetStateKeys.MONTH_OFFSET] = cur - 1
                            mutable.remove(CalendarWidgetStateKeys.SELECTED_DAY_TS)
                        }
                        else -> {
                            val cur = prefs[CalendarWidgetStateKeys.WEEK_OFFSET] ?: 0
                            mutable[CalendarWidgetStateKeys.WEEK_OFFSET] = cur - 1
                            mutable.remove(CalendarWidgetStateKeys.SELECTED_DAY_TS)
                        }
                    }
                }
                "nav_next" -> {
                    when (currentMode) {
                        "day" -> {
                            val cur = prefs[CalendarWidgetStateKeys.DAY_OFFSET] ?: 0
                            mutable[CalendarWidgetStateKeys.DAY_OFFSET] = cur + 1
                        }
                        "month" -> {
                            val cur = prefs[CalendarWidgetStateKeys.MONTH_OFFSET] ?: 0
                            mutable[CalendarWidgetStateKeys.MONTH_OFFSET] = cur + 1
                            mutable.remove(CalendarWidgetStateKeys.SELECTED_DAY_TS)
                        }
                        else -> {
                            val cur = prefs[CalendarWidgetStateKeys.WEEK_OFFSET] ?: 0
                            mutable[CalendarWidgetStateKeys.WEEK_OFFSET] = cur + 1
                            mutable.remove(CalendarWidgetStateKeys.SELECTED_DAY_TS)
                        }
                    }
                }
                "reset_today" -> {
                    mutable[CalendarWidgetStateKeys.DAY_OFFSET] = 0
                    mutable[CalendarWidgetStateKeys.WEEK_OFFSET] = 0
                    mutable[CalendarWidgetStateKeys.MONTH_OFFSET] = 0
                    mutable.remove(CalendarWidgetStateKeys.SELECTED_DAY_TS)
                }
                "set_view" -> {
                    val targetMode = parameters[viewModeKey] ?: defaultMode
                    mutable[CalendarWidgetStateKeys.VIEW_MODE] = targetMode
                    mutable.remove(CalendarWidgetStateKeys.SELECTED_DAY_TS)
                }
                "select_day" -> {
                    val ts = parameters[dateTimestampKey] ?: 0L
                    if (ts > 0L) {
                        mutable[CalendarWidgetStateKeys.SELECTED_DAY_TS] = ts
                    } else {
                        mutable.remove(CalendarWidgetStateKeys.SELECTED_DAY_TS)
                    }
                }
            }
            mutable
        }

        // 仅定向刷新当前被操作的微件实例
        try {
            when (widgetType) {
                "3x2" -> CalendarWidget3x2().update(context, glanceId)
                "2x2" -> CalendarWidget2x2().update(context, glanceId)
                else -> CalendarWidget2x3().update(context, glanceId)
            }
        } catch (_: Exception) {
            // 兜底刷新
            try { CalendarWidget2x3().update(context, glanceId) } catch (_: Exception) {}
            try { CalendarWidget3x2().update(context, glanceId) } catch (_: Exception) {}
            try { CalendarWidget2x2().update(context, glanceId) } catch (_: Exception) {}
        }
    }
}

/**
 * 桌面日历微件公共组件与方法
 */
object CalendarWidgetShared {

    @Composable
    fun GlassContainer(
        theme: WidgetThemeConfig,
        compactPadding: Boolean = false,
        content: @Composable ColumnScope.() -> Unit
    ) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(theme.glassBorder)
                .cornerRadius(if (compactPadding) 14.dp else 18.dp)
                .padding(1.dp)
        ) {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(theme.widgetBg)
                    .cornerRadius(if (compactPadding) 13.dp else 17.dp)
                    .padding(if (compactPadding) 5.dp else 8.dp),
                content = content
            )
        }
    }

    /**
     * 响应式交互工具栏头部：
     * - 宽屏 (>= 210dp)：单行展示 `◀ 今 ▶` + 标题 + `[日|周|月]`
     * - 窄屏 (< 210dp，如 2×2 / 2×3 缩小后)：自动切换为紧凑双行布局，避免按钮与标题挤压重叠
     */
    @Composable
    fun NavHeader(
        title: String,
        subTitle: String = "",
        viewMode: String,
        widgetType: String,
        theme: WidgetThemeConfig,
        onOpenAppIntent: Intent,
        showNavButtons: Boolean = true,
        showViewSwitcher: Boolean = true,
        isNarrow: Boolean = false,
        isShort: Boolean = false
    ) {
        if (isNarrow) {
            Column(modifier = GlanceModifier.fillMaxWidth()) {
                // 第一行：标题 + [日|周|月] 切换胶囊
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = TextStyle(
                            color = ColorProvider(theme.headerText),
                            fontSize = if (isShort) 10.5.sp else 11.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity(onOpenAppIntent))
                    )
                    if (showViewSwitcher) {
                        Spacer(modifier = GlanceModifier.width(3.dp))
                        ViewModeCapsule(
                            viewMode = viewMode,
                            widgetType = widgetType,
                            theme = theme,
                            compact = true
                        )
                    }
                }

                // 第二行：◀ 今 ▶ + 精简副标题
                if (showNavButtons || (!isShort && subTitle.isNotBlank())) {
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showNavButtons) {
                            NavControlButtons(
                                widgetType = widgetType,
                                theme = theme,
                                compact = true
                            )
                            Spacer(modifier = GlanceModifier.width(4.dp))
                        }
                        if (subTitle.isNotBlank()) {
                            Text(
                                text = subTitle,
                                style = TextStyle(
                                    color = ColorProvider(theme.subText),
                                    fontSize = 8.sp
                                ),
                                maxLines = 1,
                                modifier = GlanceModifier.defaultWeight()
                            )
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showNavButtons) {
                    NavControlButtons(
                        widgetType = widgetType,
                        theme = theme,
                        compact = false
                    )
                    Spacer(modifier = GlanceModifier.width(4.dp))
                }

                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(actionStartActivity(onOpenAppIntent))
                ) {
                    Text(
                        text = title,
                        style = TextStyle(
                            color = ColorProvider(theme.headerText),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    if (subTitle.isNotBlank()) {
                        Text(
                            text = subTitle,
                            style = TextStyle(
                                color = ColorProvider(theme.subText),
                                fontSize = 8.5.sp
                            ),
                            maxLines = 1
                        )
                    }
                }

                if (showViewSwitcher) {
                    ViewModeCapsule(
                        viewMode = viewMode,
                        widgetType = widgetType,
                        theme = theme,
                        compact = false
                    )
                }
            }
        }
    }

    @Composable
    private fun NavControlButtons(
        widgetType: String,
        theme: WidgetThemeConfig,
        compact: Boolean
    ) {
        val hPad = if (compact) 5.dp else 7.dp
        val vPad = if (compact) 2.dp else 5.dp
        val fontSize = if (compact) 9.5.sp else 11.sp

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = GlanceModifier
                    .padding(horizontal = 1.dp)
                    .background(theme.cardBg)
                    .cornerRadius(5.dp)
                    .clickable(
                        actionRunCallback<CalendarNavActionCallback>(
                            actionParametersOf(
                                CalendarNavActionCallback.actionKey to "nav_prev",
                                CalendarNavActionCallback.widgetTypeKey to widgetType
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "◀",
                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = fontSize, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    modifier = GlanceModifier.padding(horizontal = hPad, vertical = vPad)
                )
            }

            Box(
                modifier = GlanceModifier
                    .padding(horizontal = 1.5.dp)
                    .background(theme.cardBg)
                    .cornerRadius(5.dp)
                    .clickable(
                        actionRunCallback<CalendarNavActionCallback>(
                            actionParametersOf(
                                CalendarNavActionCallback.actionKey to "reset_today",
                                CalendarNavActionCallback.widgetTypeKey to widgetType
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "今",
                    style = TextStyle(color = ColorProvider(theme.accent), fontSize = fontSize, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    modifier = GlanceModifier.padding(horizontal = hPad, vertical = vPad)
                )
            }

            Box(
                modifier = GlanceModifier
                    .padding(horizontal = 1.dp)
                    .background(theme.cardBg)
                    .cornerRadius(5.dp)
                    .clickable(
                        actionRunCallback<CalendarNavActionCallback>(
                            actionParametersOf(
                                CalendarNavActionCallback.actionKey to "nav_next",
                                CalendarNavActionCallback.widgetTypeKey to widgetType
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "▶",
                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = fontSize, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    modifier = GlanceModifier.padding(horizontal = hPad, vertical = vPad)
                )
            }
        }
    }

    @Composable
    private fun ViewModeCapsule(
        viewMode: String,
        widgetType: String,
        theme: WidgetThemeConfig,
        compact: Boolean
    ) {
        val hPad = if (compact) 4.5.dp else 7.dp
        val vPad = if (compact) 2.dp else 5.dp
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
                            actionRunCallback<CalendarNavActionCallback>(
                                actionParametersOf(
                                    CalendarNavActionCallback.actionKey to "set_view",
                                    CalendarNavActionCallback.viewModeKey to modeKey,
                                    CalendarNavActionCallback.widgetTypeKey to widgetType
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
    fun WeekdaysBar(
        weekDates: List<Date>,
        today: Date,
        selectedDate: Date?,
        events: List<CalendarEvent>,
        widgetType: String,
        theme: WidgetThemeConfig
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(theme.cardBg)
                .cornerRadius(6.dp)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val dayFmt = SimpleDateFormat("d", Locale.getDefault())
            val weekFmt = SimpleDateFormat("E", Locale.CHINESE)

            weekDates.forEach { date ->
                val isToday = CalendarUtils.isSameDay(date, today)
                val isSelected = selectedDate != null && CalendarUtils.isSameDay(date, selectedDate)
                val hasEvents = events.any { CalendarUtils.isSameDay(Date(it.start), date) }
                val dateLunar = LunarHelper.getLunarDetails(date)

                val highlightBg = when {
                    isSelected -> theme.accent
                    isToday -> theme.accent.copy(alpha = 0.45f)
                    else -> Color.Transparent
                }

                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .padding(horizontal = 1.dp, vertical = 2.dp)
                        .background(highlightBg)
                        .cornerRadius(4.dp)
                        .clickable(
                            actionRunCallback<CalendarNavActionCallback>(
                                actionParametersOf(
                                    CalendarNavActionCallback.actionKey to "select_day",
                                    CalendarNavActionCallback.dateTimestampKey to (if (isSelected) 0L else date.time),
                                    CalendarNavActionCallback.widgetTypeKey to widgetType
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
     * 自适应月历网格：
     * - 严格限制 maxLines = 1，窄屏模式下用高亮色/淡底色标记有日程日期，避免 "28•" 换行撑爆网格
     * - 若第 6 行全为下月日期则自动省略，节省宝贵的纵向高度
     */
    @Composable
    fun MonthViewGrid(
        cells: List<CalendarUtils.MonthCell>,
        weekStartsOn: String,
        selectedDate: Date?,
        events: List<CalendarEvent>,
        widgetType: String,
        theme: WidgetThemeConfig,
        compact: Boolean = false
    ) {
        val totalRows = if (cells.size >= 42 && cells.subList(35, 42).none { it.isCurrentMonth }) 5 else 6
        val rowVerticalPad = if (compact) 0.5.dp else 1.dp
        val cellVerticalPad = if (compact) 1.dp else 2.5.dp
        val headerFontSize = if (compact) 7.5.sp else 8.sp
        val dayFontSize = if (compact) 8.5.sp else 9.sp

        Column(modifier = GlanceModifier.fillMaxWidth()) {
            val weekLabels = if (weekStartsOn.equals("sunday", ignoreCase = true)) {
                listOf("日", "一", "二", "三", "四", "五", "六")
            } else {
                listOf("一", "二", "三", "四", "五", "六", "日")
            }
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

            val dayFmt = SimpleDateFormat("d", Locale.getDefault())
            for (row in 0 until totalRows) {
                Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = rowVerticalPad)) {
                    for (col in 0 until 7) {
                        val index = row * 7 + col
                        if (index < cells.size) {
                            val cell = cells[index]
                            val isToday = cell.isToday
                            val isSelected = selectedDate != null && CalendarUtils.isSameDay(cell.date, selectedDate)
                            val hasEvents = events.any { CalendarUtils.isSameDay(Date(it.start), cell.date) }

                            val cellBg = when {
                                isSelected -> theme.accent
                                isToday -> theme.accent.copy(alpha = 0.45f)
                                hasEvents && compact -> theme.highlight.copy(alpha = 0.18f)
                                else -> Color.Transparent
                            }
                            val textColor = when {
                                isSelected || isToday -> Color.White
                                hasEvents -> theme.highlight
                                cell.isCurrentMonth -> theme.headerText
                                else -> theme.subText.copy(alpha = 0.38f)
                            }

                            // 紧凑模式不拼接 "•"，彻底避免 "28•" 在窄列中折行挤压
                            val dayText = if (hasEvents && !compact) "${dayFmt.format(cell.date)}•" else dayFmt.format(cell.date)

                            Box(
                                modifier = GlanceModifier
                                    .defaultWeight()
                                    .padding(horizontal = 0.5.dp)
                                    .background(cellBg)
                                    .cornerRadius(3.dp)
                                    .padding(vertical = cellVerticalPad)
                                    .clickable(
                                        actionRunCallback<CalendarNavActionCallback>(
                                            actionParametersOf(
                                                CalendarNavActionCallback.actionKey to "select_day",
                                                CalendarNavActionCallback.dateTimestampKey to (if (isSelected) 0L else cell.date.time),
                                                CalendarNavActionCallback.widgetTypeKey to widgetType
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dayText,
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
    fun EventItemRow(
        event: CalendarEvent,
        theme: WidgetThemeConfig,
        storageManager: StorageManager,
        colorMap: Map<String, String> = emptyMap(),
        showExtraFields: Boolean = false,
        compact: Boolean = false
    ) {
        val openObsidianIntent = storageManager.createOpenObsidianIntent(event.path, event.vaultRelativePath)
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        val eventCal = Calendar.getInstance().apply { time = Date(event.start) }
        val isDiffYear = eventCal.get(Calendar.YEAR) != currentYear
        val dateFormatPattern = if (isDiffYear) "yyyy-MM-dd HH:mm" else "MM-dd HH:mm"
        val eventDateStr = SimpleDateFormat(dateFormatPattern, Locale.getDefault()).format(Date(event.start))
        val timeStr = if (event.isAllDay) "全天 ($eventDateStr)" else
            if (compact) (if (isDiffYear) "${eventCal.get(Calendar.YEAR)}-" else "") + SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(event.start))
            else "$eventDateStr - ${CalendarUtils.formatTime(Date(event.end))}"

        val isDarkTheme = theme.id != "light"
        val accentColor = ColorUtils.stringToColor(event.colorValue, isDark = isDarkTheme, mode = "border", colorMap = colorMap)
        val displayTitle = if (event.displayText.isNotBlank()) event.displayText else event.title

        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .background(theme.cardBg)
                .cornerRadius(6.dp)
                .padding(horizontal = 6.dp, vertical = if (compact) 3.dp else 5.dp)
                .clickable(actionStartActivity(openObsidianIntent)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = GlanceModifier
                    .width(3.5.dp)
                    .height(if (showExtraFields) 34.dp else if (compact) 20.dp else 24.dp)
                    .background(accentColor)
                    .cornerRadius(2.dp)
            ) {}

            Spacer(modifier = GlanceModifier.width(6.dp))

            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = displayTitle,
                    style = TextStyle(
                        color = ColorProvider(theme.headerText),
                        fontSize = if (compact) 11.sp else 12.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
                Text(
                    text = timeStr,
                    style = TextStyle(
                        color = ColorProvider(theme.subText),
                        fontSize = 9.sp
                    ),
                    maxLines = 1
                )

                if (showExtraFields) {
                    val settings = storageManager.getSettings()
                    val customFields = event.extraData["_display_fields"]?.toString()?.takeIf { it.isNotBlank() } ?: settings.displayFields
                    val fieldKeys = customFields.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    val extraText = fieldKeys.mapNotNull { key ->
                        val v = event.extraData[key]?.toString()
                        if (!v.isNullOrBlank() && v != displayTitle) "$key: $v" else null
                    }.joinToString("  •  ")

                    if (extraText.isNotBlank()) {
                        Text(
                            text = extraText,
                            style = TextStyle(
                                color = ColorProvider(theme.highlight),
                                fontSize = 9.sp
                            ),
                            maxLines = 1
                        )
                    }
                }
            }

            Text(
                text = "↗",
                style = TextStyle(
                    color = ColorProvider(theme.accent),
                    fontSize = 10.sp
                )
            )
        }
    }
}

/**
 * 桌面日历微件 1 (2×3 竖版，支持任意拉伸至 2×2 等尺寸：支持 日 / 周 / 月 三态切换)
 */
class CalendarWidget2x3 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)
        val events = storageManager.getCachedVaultFast()
        val settings = storageManager.getSettings()
        val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()
        val theme = ColorUtils.getWidgetTheme(settings.widgetTheme)

        provideContent {
            val size = LocalSize.current
            val isNarrow = size.width < 215.dp
            val isShort = size.height < 215.dp
            val isCompactMonth = isNarrow || isShort

            val prefs = currentState<Preferences>()
            val viewMode = prefs[CalendarWidgetStateKeys.VIEW_MODE] ?: "week"
            val dayOffset = prefs[CalendarWidgetStateKeys.DAY_OFFSET] ?: 0
            val weekOffset = prefs[CalendarWidgetStateKeys.WEEK_OFFSET] ?: 0
            val monthOffset = prefs[CalendarWidgetStateKeys.MONTH_OFFSET] ?: 0
            val selectedDayTs = prefs[CalendarWidgetStateKeys.SELECTED_DAY_TS] ?: 0L
            val selectedDate = if (selectedDayTs > 0L) Date(selectedDayTs) else null

            val today = Date()
            val mainIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            val targetDayDate = Calendar.getInstance().apply {
                time = today
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }.time
            val targetDayLunar = LunarHelper.getLunarDetails(targetDayDate)
            val singleDayEvents = events.filter { CalendarUtils.isSameDay(Date(it.start), targetDayDate) }.sortedBy { it.start }

            val targetWeekCal = Calendar.getInstance().apply {
                time = today
                add(Calendar.WEEK_OF_YEAR, weekOffset)
            }
            val weekDates = CalendarUtils.getWeekDates(targetWeekCal.time, settings.weekStartsOn)
            val weekStartTs = dayStartMillis(weekDates.first())
            val weekEndTs = dayEndMillis(weekDates.last())
            val weekEvents = events.filter { it.start in weekStartTs..weekEndTs }.sortedBy { it.start }

            val targetMonthCal = Calendar.getInstance().apply {
                time = today
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, monthOffset)
            }
            val monthCells = CalendarUtils.generateMonthCells(targetMonthCal.time, settings.weekStartsOn)
            val monthStartTs = dayStartMillis(targetMonthCal.time)
            val monthEndCal = Calendar.getInstance().apply {
                time = targetMonthCal.time
                set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
            }
            val monthEndTs = dayEndMillis(monthEndCal.time)
            val monthEventsCount = events.count { it.start in monthStartTs..monthEndTs }

            val selectedDayEvents = if (selectedDate != null) {
                events.filter { CalendarUtils.isSameDay(Date(it.start), selectedDate) }.sortedBy { it.start }
            } else emptyList()

            val headerTitle = when (viewMode) {
                "day" -> {
                    val fmt = SimpleDateFormat("M月d日 E", Locale.CHINESE).format(targetDayDate)
                    if (dayOffset == 0 && !isNarrow) "今天 $fmt" else fmt
                }
                "month" -> SimpleDateFormat(if (isNarrow) "yy年M月" else "yyyy年 M月", Locale.CHINESE).format(targetMonthCal.time)
                else -> {
                    val range = "${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.first())}-${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.last())}"
                    if (weekOffset == 0) (if (isNarrow) range else "本周 ($range)") else "$range (${if (weekOffset > 0) "+${weekOffset}周" else "${weekOffset}周"})"
                }
            }
            val headerSub = when (viewMode) {
                "day" -> "${targetDayLunar.text} · ${singleDayEvents.size}项"
                "month" -> "当月 ${monthEventsCount} 项"
                else -> "本周 ${weekEvents.size} 项"
            }

            CalendarWidgetShared.GlassContainer(theme = theme, compactPadding = isShort && isNarrow) {
                CalendarWidgetShared.NavHeader(
                    title = headerTitle,
                    subTitle = headerSub,
                    viewMode = viewMode,
                    widgetType = "2x3",
                    theme = theme,
                    onOpenAppIntent = mainIntent,
                    showNavButtons = true,
                    showViewSwitcher = true,
                    isNarrow = isNarrow,
                    isShort = isShort
                )

                Spacer(modifier = GlanceModifier.height(if (isShort) 2.dp else 4.dp))

                when (viewMode) {
                    "day" -> {
                        if (singleDayEvents.isEmpty()) {
                            Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "当日无日程安排 🎉",
                                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp)
                                )
                            }
                        } else {
                            LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                                items(singleDayEvents) { ev ->
                                    CalendarWidgetShared.EventItemRow(
                                        event = ev,
                                        theme = theme,
                                        storageManager = storageManager,
                                        colorMap = colorMap,
                                        showExtraFields = settings.showContent && !isShort,
                                        compact = isShort
                                    )
                                }
                            }
                        }
                    }

                    "month" -> {
                        CalendarWidgetShared.MonthViewGrid(
                            cells = monthCells,
                            weekStartsOn = settings.weekStartsOn,
                            selectedDate = selectedDate,
                            events = events,
                            widgetType = "2x3",
                            theme = theme,
                            compact = isCompactMonth
                        )

                        if (selectedDate != null) {
                            Spacer(modifier = GlanceModifier.height(if (isShort) 2.dp else 4.dp))
                            if (isShort) {
                                // 2×2 等矮屏尺寸：单行精简展示选中日首条日程，点击清除选中
                                val dateLabel = SimpleDateFormat("M/d", Locale.getDefault()).format(selectedDate)
                                val summaryText = if (selectedDayEvents.isEmpty()) {
                                    "$dateLabel 无日程"
                                } else {
                                    val firstTitle = selectedDayEvents.first().displayText.ifBlank { selectedDayEvents.first().title }
                                    if (selectedDayEvents.size > 1) "$dateLabel $firstTitle (+${selectedDayEvents.size - 1})" else "$dateLabel $firstTitle"
                                }
                                Row(
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .background(theme.cardBg)
                                        .cornerRadius(4.dp)
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                        .clickable(
                                            if (selectedDayEvents.isNotEmpty()) {
                                                actionStartActivity(
                                                    storageManager.createOpenObsidianIntent(
                                                        selectedDayEvents.first().path,
                                                        selectedDayEvents.first().vaultRelativePath
                                                    )
                                                )
                                            } else {
                                                actionRunCallback<CalendarNavActionCallback>(
                                                    actionParametersOf(
                                                        CalendarNavActionCallback.actionKey to "select_day",
                                                        CalendarNavActionCallback.dateTimestampKey to 0L,
                                                        CalendarNavActionCallback.widgetTypeKey to "2x3"
                                                    )
                                                )
                                            }
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = summaryText,
                                        style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        modifier = GlanceModifier.defaultWeight()
                                    )
                                }
                            } else {
                                Text(
                                    text = "${SimpleDateFormat("M月d日 E", Locale.CHINESE).format(selectedDate)} 日程 (${selectedDayEvents.size})",
                                    style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    maxLines = 1
                                )
                                if (selectedDayEvents.isEmpty()) {
                                    Text(
                                        text = "当日无日程安排 🎉",
                                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp),
                                        modifier = GlanceModifier.padding(vertical = 2.dp)
                                    )
                                } else {
                                    LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                                        items(selectedDayEvents) { ev ->
                                            CalendarWidgetShared.EventItemRow(
                                                event = ev,
                                                theme = theme,
                                                storageManager = storageManager,
                                                colorMap = colorMap,
                                                compact = true
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (!isShort) {
                            Spacer(modifier = GlanceModifier.height(4.dp))
                            Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "点击月历中任意日期查看当日日程",
                                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    else -> {
                        CalendarWidgetShared.WeekdaysBar(
                            weekDates = weekDates,
                            today = today,
                            selectedDate = selectedDate,
                            events = events,
                            widgetType = "2x3",
                            theme = theme
                        )

                        Spacer(modifier = GlanceModifier.height(4.dp))

                        if (selectedDate != null) {
                            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${SimpleDateFormat("M月d日 E", Locale.CHINESE).format(selectedDate)} · 日程 (${selectedDayEvents.size})",
                                    style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    modifier = GlanceModifier.defaultWeight()
                                )
                                Text(
                                    text = "全部 ↩",
                                    style = TextStyle(color = ColorProvider(theme.accent), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    modifier = GlanceModifier.clickable(
                                        actionRunCallback<CalendarNavActionCallback>(
                                            actionParametersOf(
                                                CalendarNavActionCallback.actionKey to "select_day",
                                                CalendarNavActionCallback.dateTimestampKey to 0L,
                                                CalendarNavActionCallback.widgetTypeKey to "2x3"
                                            )
                                        )
                                    )
                                )
                            }
                            Spacer(modifier = GlanceModifier.height(2.dp))
                            if (selectedDayEvents.isEmpty()) {
                                Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "当日无日程安排 🎉",
                                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp)
                                    )
                                }
                            } else {
                                LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                                    items(selectedDayEvents) { ev ->
                                        CalendarWidgetShared.EventItemRow(
                                            event = ev,
                                            theme = theme,
                                            storageManager = storageManager,
                                            colorMap = colorMap,
                                            compact = isShort
                                        )
                                    }
                                }
                            }
                        } else {
                            if (weekEvents.isEmpty()) {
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
                                    weekDates.forEach { dayDate ->
                                        val currentDayEvents = weekEvents.filter { CalendarUtils.isSameDay(Date(it.start), dayDate) }
                                        if (currentDayEvents.isNotEmpty()) {
                                            val isCurrentToday = CalendarUtils.isSameDay(dayDate, today)
                                            item {
                                                Text(
                                                    text = "${weekFmt.format(dayDate)} ${dayFmt.format(dayDate)}${if (isCurrentToday) " [今天]" else ""} (${currentDayEvents.size})",
                                                    style = TextStyle(
                                                        color = ColorProvider(if (isCurrentToday) theme.highlight else theme.subText),
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    maxLines = 1,
                                                    modifier = GlanceModifier.padding(top = 4.dp, bottom = 1.dp)
                                                )
                                            }
                                            items(currentDayEvents) { ev ->
                                                CalendarWidgetShared.EventItemRow(
                                                    event = ev,
                                                    theme = theme,
                                                    storageManager = storageManager,
                                                    colorMap = colorMap,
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
    }
}

/**
 * 桌面日历微件 2 (3×2 横版：支持 日 / 周 / 月 三态切换与自适应宽度)
 */
class CalendarWidget3x2 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)
        val events = storageManager.getCachedVaultFast()
        val settings = storageManager.getSettings()
        val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()
        val theme = ColorUtils.getWidgetTheme(settings.widgetTheme)

        provideContent {
            val size = LocalSize.current
            val isNarrow = size.width < 215.dp
            val isShort = size.height < 180.dp

            val prefs = currentState<Preferences>()
            val viewMode = prefs[CalendarWidgetStateKeys.VIEW_MODE] ?: "week"
            val dayOffset = prefs[CalendarWidgetStateKeys.DAY_OFFSET] ?: 0
            val weekOffset = prefs[CalendarWidgetStateKeys.WEEK_OFFSET] ?: 0
            val monthOffset = prefs[CalendarWidgetStateKeys.MONTH_OFFSET] ?: 0

            val today = Date()
            val mainIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            val targetDayDate = Calendar.getInstance().apply {
                time = today
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }.time
            val targetDayLunar = LunarHelper.getLunarDetails(targetDayDate)
            val singleDayEvents = events.filter { CalendarUtils.isSameDay(Date(it.start), targetDayDate) }.sortedBy { it.start }

            val targetWeekCal = Calendar.getInstance().apply {
                time = today
                add(Calendar.WEEK_OF_YEAR, weekOffset)
            }
            val weekDates = CalendarUtils.getWeekDates(targetWeekCal.time, settings.weekStartsOn)
            val weekStartTs = dayStartMillis(weekDates.first())
            val weekEndTs = dayEndMillis(weekDates.last())
            val weekEvents = events.filter { it.start in weekStartTs..weekEndTs }.sortedBy { it.start }
            val todayEvents = events.filter { CalendarUtils.isSameDay(Date(it.start), today) }.sortedBy { it.start }

            val targetMonthCal = Calendar.getInstance().apply {
                time = today
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, monthOffset)
            }
            val monthStartTs = dayStartMillis(targetMonthCal.time)
            val monthEndCal = Calendar.getInstance().apply {
                time = targetMonthCal.time
                set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
            }
            val monthEndTs = dayEndMillis(monthEndCal.time)
            val monthEvents = events.filter { it.start in monthStartTs..monthEndTs }.sortedBy { it.start }

            val headerTitle = when (viewMode) {
                "day" -> {
                    val fmt = SimpleDateFormat("M月d日 E", Locale.CHINESE).format(targetDayDate)
                    if (dayOffset == 0 && !isNarrow) "今天 $fmt" else fmt
                }
                "month" -> SimpleDateFormat(if (isNarrow) "yy年M月" else "yyyy年 M月", Locale.CHINESE).format(targetMonthCal.time)
                else -> {
                    val range = "${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.first())}-${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.last())}"
                    if (weekOffset == 0) (if (isNarrow) range else "本周 ($range)") else "$range (${if (weekOffset > 0) "+${weekOffset}周" else "${weekOffset}周"})"
                }
            }
            val headerSub = when (viewMode) {
                "day" -> "当日 ${singleDayEvents.size} 项"
                "month" -> "当月 ${monthEvents.size} 项"
                else -> "本周 ${weekEvents.size} 项"
            }

            CalendarWidgetShared.GlassContainer(theme = theme, compactPadding = isNarrow && isShort) {
                Column(modifier = GlanceModifier.fillMaxSize()) {
                    CalendarWidgetShared.NavHeader(
                        title = headerTitle,
                        subTitle = headerSub,
                        viewMode = viewMode,
                        widgetType = "3x2",
                        theme = theme,
                        onOpenAppIntent = mainIntent,
                        showNavButtons = true,
                        showViewSwitcher = true,
                        isNarrow = isNarrow,
                        isShort = isShort
                    )

                    Spacer(modifier = GlanceModifier.height(if (isShort) 2.dp else 4.dp))

                    val displayList = when (viewMode) {
                        "day" -> singleDayEvents
                        "month" -> monthEvents
                        else -> weekEvents
                    }

                    Row(
                        modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isNarrow) {
                            Column(
                                modifier = GlanceModifier.width(84.dp).fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                when (viewMode) {
                                    "month" -> {
                                        Text(
                                            text = SimpleDateFormat("M月", Locale.CHINESE).format(targetMonthCal.time),
                                            style = TextStyle(color = ColorProvider(theme.dateNumText), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                        )
                                        Text(
                                            text = SimpleDateFormat("yyyy", Locale.getDefault()).format(targetMonthCal.time),
                                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                        )
                                        Spacer(modifier = GlanceModifier.height(4.dp))
                                        Text(
                                            text = "全月 ${monthEvents.size} 项",
                                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp)
                                        )
                                    }
                                    "day" -> {
                                        Text(
                                            text = SimpleDateFormat("d", Locale.getDefault()).format(targetDayDate),
                                            style = TextStyle(color = ColorProvider(theme.dateNumText), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                                        )
                                        Text(
                                            text = SimpleDateFormat("M月 EEEE", Locale.CHINESE).format(targetDayDate),
                                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                        )
                                        Text(
                                            text = "${targetDayLunar.text} ${if (targetDayLunar.holidayStatus == "work") "(班)" else if (targetDayLunar.holidayStatus == "holiday") "(休)" else ""}",
                                            style = TextStyle(
                                                color = ColorProvider(if (targetDayLunar.holidayStatus == "holiday") Color(0xFFFF5252) else theme.subText),
                                                fontSize = 8.sp
                                            )
                                        )
                                        Spacer(modifier = GlanceModifier.height(2.dp))
                                        Text(
                                            text = "当日 ${singleDayEvents.size} 项",
                                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp)
                                        )
                                    }
                                    else -> {
                                        val todayLunar = LunarHelper.getLunarDetails(today)
                                        Text(
                                            text = SimpleDateFormat("d", Locale.getDefault()).format(today),
                                            style = TextStyle(color = ColorProvider(theme.dateNumText), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                                        )
                                        Text(
                                            text = SimpleDateFormat("M月 EEEE", Locale.CHINESE).format(today),
                                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                        )
                                        Text(
                                            text = "${todayLunar.text} ${if (todayLunar.holidayStatus == "work") "(班)" else if (todayLunar.holidayStatus == "holiday") "(休)" else ""}",
                                            style = TextStyle(
                                                color = ColorProvider(if (todayLunar.holidayStatus == "holiday") Color(0xFFFF5252) else theme.subText),
                                                fontSize = 8.sp
                                            )
                                        )
                                        Spacer(modifier = GlanceModifier.height(2.dp))
                                        Text(
                                            text = if (weekOffset == 0) "今日 ${todayEvents.size} 项" else "本周 ${weekEvents.size} 项",
                                            style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp)
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = GlanceModifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(theme.dividerColor)
                            ) {}

                            Spacer(modifier = GlanceModifier.width(6.dp))
                        }

                        Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                            if (displayList.isEmpty()) {
                                Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = if (events.isEmpty()) "请先在 App 刷新同步" else "当前无日程安排 🎉",
                                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp)
                                    )
                                }
                            } else {
                                LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                                    items(displayList) { ev ->
                                        CalendarWidgetShared.EventItemRow(
                                            event = ev,
                                            theme = theme,
                                            storageManager = storageManager,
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
 * 桌面日历微件 3 (2×2 方块精简版：支持 日 / 周 / 月 紧凑三态切换)
 */
class CalendarWidget2x2 : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val storageManager = StorageManager(context)
        val events = storageManager.getCachedVaultFast()
        val settings = storageManager.getSettings()
        val colorMap = storageManager.getActiveBridgeConfig()?.ui?.colorMap ?: emptyMap()
        val theme = ColorUtils.getWidgetTheme(settings.widgetTheme)

        provideContent {
            val size = LocalSize.current
            val isShort = size.height < 210.dp

            val prefs = currentState<Preferences>()
            val viewMode = prefs[CalendarWidgetStateKeys.VIEW_MODE] ?: "day"
            val dayOffset = prefs[CalendarWidgetStateKeys.DAY_OFFSET] ?: 0
            val weekOffset = prefs[CalendarWidgetStateKeys.WEEK_OFFSET] ?: 0
            val monthOffset = prefs[CalendarWidgetStateKeys.MONTH_OFFSET] ?: 0
            val selectedDayTs = prefs[CalendarWidgetStateKeys.SELECTED_DAY_TS] ?: 0L
            val selectedDate = if (selectedDayTs > 0L) Date(selectedDayTs) else null

            val today = Date()
            val targetDayDate = Calendar.getInstance().apply {
                time = today
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }.time
            val lunar = LunarHelper.getLunarDetails(targetDayDate)

            val targetWeekCal = Calendar.getInstance().apply {
                time = today
                add(Calendar.WEEK_OF_YEAR, weekOffset)
            }
            val weekDates = CalendarUtils.getWeekDates(targetWeekCal.time, settings.weekStartsOn)
            val weekEvents = events.filter { it.start in dayStartMillis(weekDates.first())..dayEndMillis(weekDates.last()) }.sortedBy { it.start }
            val dayEvents = events.filter { CalendarUtils.isSameDay(Date(it.start), targetDayDate) }.sortedBy { it.start }

            val targetMonthCal = Calendar.getInstance().apply {
                time = today
                set(Calendar.DAY_OF_MONTH, 1)
                add(Calendar.MONTH, monthOffset)
            }
            val monthCells = CalendarUtils.generateMonthCells(targetMonthCal.time, settings.weekStartsOn)
            val selectedDayEvents = if (selectedDate != null) {
                events.filter { CalendarUtils.isSameDay(Date(it.start), selectedDate) }.sortedBy { it.start }
            } else emptyList()

            val titleStr = when (viewMode) {
                "month" -> SimpleDateFormat("yy年M月", Locale.CHINESE).format(targetMonthCal.time)
                "week" -> "${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.first())}-${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.last())}"
                else -> SimpleDateFormat("M月d日 E", Locale.CHINESE).format(targetDayDate)
            }
            val subStr = when (viewMode) {
                "month" -> if (selectedDate != null) "${SimpleDateFormat("M/d", Locale.getDefault()).format(selectedDate)} (${selectedDayEvents.size})" else "月历"
                "week" -> "本周 ${weekEvents.size} 项"
                else -> "${lunar.text} · ${dayEvents.size}项"
            }

            val mainIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            CalendarWidgetShared.GlassContainer(theme = theme, compactPadding = true) {
                CalendarWidgetShared.NavHeader(
                    title = titleStr,
                    subTitle = subStr,
                    viewMode = viewMode,
                    widgetType = "2x2",
                    theme = theme,
                    onOpenAppIntent = mainIntent,
                    showNavButtons = true,
                    showViewSwitcher = true,
                    isNarrow = true,
                    isShort = isShort
                )

                Spacer(modifier = GlanceModifier.height(2.dp))

                if (viewMode == "month") {
                    CalendarWidgetShared.MonthViewGrid(
                        cells = monthCells,
                        weekStartsOn = settings.weekStartsOn,
                        selectedDate = selectedDate,
                        events = events,
                        widgetType = "2x2",
                        theme = theme,
                        compact = true
                    )
                } else {
                    val displayList = if (viewMode == "week") weekEvents else dayEvents
                    if (displayList.isEmpty()) {
                        Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "无日程安排 🎉",
                                style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp)
                            )
                        }
                    } else {
                        LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                            items(displayList.take(5)) { ev ->
                                CalendarWidgetShared.EventItemRow(
                                    event = ev,
                                    theme = theme,
                                    storageManager = storageManager,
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

private fun dayStartMillis(date: Date): Long = Calendar.getInstance().apply {
    time = date
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun dayEndMillis(date: Date): Long = Calendar.getInstance().apply {
    time = date
    set(Calendar.HOUR_OF_DAY, 23)
    set(Calendar.MINUTE, 59)
    set(Calendar.SECOND, 59)
    set(Calendar.MILLISECOND, 999)
}.timeInMillis

class CalendarWidget3x2Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CalendarWidget3x2()
}

class CalendarWidget2x3Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CalendarWidget2x3()
}

class CalendarWidget2x2Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CalendarWidget2x2()
}
