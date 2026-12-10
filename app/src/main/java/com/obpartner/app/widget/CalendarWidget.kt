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
            val currentMode = prefs[CalendarWidgetStateKeys.VIEW_MODE] ?: "week"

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
                    val targetMode = parameters[viewModeKey] ?: "week"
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
        content: @Composable ColumnScope.() -> Unit
    ) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(theme.glassBorder)
                .cornerRadius(18.dp)
                .padding(1.dp)
        ) {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(theme.widgetBg)
                    .cornerRadius(17.dp)
                    .padding(8.dp),
                content = content
            )
        }
    }

    /**
     * 交互式工具栏头部：◀ 今 ▶ 翻页 + [日 | 周 | 月] 三态切换胶囊 + 打开 App
     * 放大触控热区，全部通过 actionRunCallback 传递独立 ActionParameters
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
        showViewSwitcher: Boolean = true
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showNavButtons) {
                Box(
                    modifier = GlanceModifier
                        .padding(horizontal = 1.dp)
                        .background(theme.cardBg)
                        .cornerRadius(6.dp)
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
                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        modifier = GlanceModifier.padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                }

                Box(
                    modifier = GlanceModifier
                        .padding(horizontal = 2.dp)
                        .background(theme.cardBg)
                        .cornerRadius(6.dp)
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
                        style = TextStyle(color = ColorProvider(theme.accent), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        modifier = GlanceModifier.padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                }

                Box(
                    modifier = GlanceModifier
                        .padding(horizontal = 1.dp)
                        .background(theme.cardBg)
                        .cornerRadius(6.dp)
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
                        style = TextStyle(color = ColorProvider(theme.subText), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        modifier = GlanceModifier.padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                }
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
                Row(
                    modifier = GlanceModifier
                        .background(theme.cardBg)
                        .cornerRadius(8.dp)
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("day" to "日", "week" to "周", "month" to "月").forEach { (modeKey, modeLabel) ->
                        val isActive = viewMode == modeKey
                        Box(
                            modifier = GlanceModifier
                                .background(if (isActive) theme.accent else Color.Transparent)
                                .cornerRadius(6.dp)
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
                                    fontSize = 11.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                                ),
                                modifier = GlanceModifier.padding(horizontal = 7.dp, vertical = 5.dp)
                            )
                        }
                    }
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
                        text = weekFmt.format(date),
                        style = TextStyle(
                            color = ColorProvider(if (isSelected || isToday) Color.White else theme.subText),
                            fontSize = 8.sp
                        )
                    )
                    Text(
                        text = dayFmt.format(date),
                        style = TextStyle(
                            color = ColorProvider(if (isSelected || isToday) Color.White else theme.headerText),
                            fontSize = 10.sp,
                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal
                        )
                    )
                    if (hasEvents) {
                        Text(
                            text = "•",
                            style = TextStyle(
                                color = ColorProvider(if (isSelected) Color.White else theme.highlight),
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    } else {
                        dateLunar.holidayStatus?.let { status ->
                            Text(
                                text = if (status == "work") "班" else "休",
                                style = TextStyle(
                                    color = ColorProvider(if (status == "work") theme.subText else Color(0xFFFF5252)),
                                    fontSize = 7.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        } ?: Spacer(modifier = GlanceModifier.height(8.dp))
                    }
                }
            }
        }
    }

    @Composable
    fun MonthViewGrid(
        cells: List<CalendarUtils.MonthCell>,
        weekStartsOn: String,
        selectedDate: Date?,
        events: List<CalendarEvent>,
        widgetType: String,
        theme: WidgetThemeConfig
    ) {
        Column(modifier = GlanceModifier.fillMaxWidth()) {
            val weekLabels = if (weekStartsOn.equals("sunday", ignoreCase = true)) {
                listOf("日", "一", "二", "三", "四", "五", "六")
            } else {
                listOf("一", "二", "三", "四", "五", "六", "日")
            }
            Row(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 2.dp)) {
                weekLabels.forEach { label ->
                    Box(modifier = GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }

            val dayFmt = SimpleDateFormat("d", Locale.getDefault())
            for (row in 0 until 6) {
                Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 1.dp)) {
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
                                else -> Color.Transparent
                            }
                            val textColor = when {
                                isSelected || isToday -> Color.White
                                cell.isCurrentMonth -> theme.headerText
                                else -> theme.subText.copy(alpha = 0.4f)
                            }

                            Box(
                                modifier = GlanceModifier
                                    .defaultWeight()
                                    .background(cellBg)
                                    .cornerRadius(3.dp)
                                    .padding(vertical = 3.dp)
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
                                    text = if (hasEvents) "${dayFmt.format(cell.date)}•" else dayFmt.format(cell.date),
                                    style = TextStyle(
                                        color = ColorProvider(if (hasEvents && !isToday && !isSelected) theme.highlight else textColor),
                                        fontSize = 9.sp,
                                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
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
                    )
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
 * 桌面日历微件 1 (2×3 竖版：支持 日 / 周 / 月 三态切换与独立微件状态)
 */
class CalendarWidget2x3 : GlanceAppWidget() {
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
            val viewMode = prefs[CalendarWidgetStateKeys.VIEW_MODE] ?: "week"
            val dayOffset = prefs[CalendarWidgetStateKeys.DAY_OFFSET] ?: 0
            val weekOffset = prefs[CalendarWidgetStateKeys.WEEK_OFFSET] ?: 0
            val monthOffset = prefs[CalendarWidgetStateKeys.MONTH_OFFSET] ?: 0
            val selectedDayTs = prefs[CalendarWidgetStateKeys.SELECTED_DAY_TS] ?: 0L
            val selectedDate = if (selectedDayTs > 0L) Date(selectedDayTs) else null

            val today = Date()
            val mainIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            // 目标单日
            val targetDayDate = Calendar.getInstance().apply {
                time = today
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }.time
            val targetDayLunar = LunarHelper.getLunarDetails(targetDayDate)
            val singleDayEvents = events.filter { CalendarUtils.isSameDay(Date(it.start), targetDayDate) }.sortedBy { it.start }

            // 目标周
            val targetWeekCal = Calendar.getInstance().apply {
                time = today
                add(Calendar.WEEK_OF_YEAR, weekOffset)
            }
            val weekDates = CalendarUtils.getWeekDates(targetWeekCal.time, settings.weekStartsOn)
            val weekStartTs = dayStartMillis(weekDates.first())
            val weekEndTs = dayEndMillis(weekDates.last())
            val weekEvents = events.filter { it.start in weekStartTs..weekEndTs }.sortedBy { it.start }

            // 目标月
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
                    if (dayOffset == 0) "今天 $fmt" else fmt
                }
                "month" -> SimpleDateFormat("yyyy年 M月", Locale.CHINESE).format(targetMonthCal.time)
                else -> {
                    val range = "${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.first())}-${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.last())}"
                    if (weekOffset == 0) "本周 ($range)" else "$range (${if (weekOffset > 0) "+${weekOffset}周" else "${weekOffset}周"})"
                }
            }
            val headerSub = when (viewMode) {
                "day" -> "${targetDayLunar.text} · 共 ${singleDayEvents.size} 项"
                "month" -> "当月共 ${monthEventsCount} 项日程"
                else -> "本周共 ${weekEvents.size} 项日程"
            }

            CalendarWidgetShared.GlassContainer(theme = theme) {
                CalendarWidgetShared.NavHeader(
                    title = headerTitle,
                    subTitle = headerSub,
                    viewMode = viewMode,
                    widgetType = "2x3",
                    theme = theme,
                    onOpenAppIntent = mainIntent,
                    showNavButtons = true,
                    showViewSwitcher = true
                )

                Spacer(modifier = GlanceModifier.height(4.dp))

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
                                        showExtraFields = settings.showContent,
                                        compact = false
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
                            theme = theme
                        )

                        Spacer(modifier = GlanceModifier.height(4.dp))

                        if (selectedDate != null) {
                            Text(
                                text = "${SimpleDateFormat("M月d日 E", Locale.CHINESE).format(selectedDate)} 日程 (${selectedDayEvents.size})",
                                style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
                        } else {
                            Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "点击月历中任意日期查看当日日程",
                                    style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp)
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
                                            compact = false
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
 * 桌面日历微件 2 (3×2 横版：支持 日 / 周 / 月 三态切换与独立微件状态)
 */
class CalendarWidget3x2 : GlanceAppWidget() {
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
                    if (dayOffset == 0) "今天 $fmt" else fmt
                }
                "month" -> SimpleDateFormat("yyyy年 M月", Locale.CHINESE).format(targetMonthCal.time)
                else -> {
                    val range = "${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.first())}-${SimpleDateFormat("M.d", Locale.getDefault()).format(weekDates.last())}"
                    if (weekOffset == 0) "本周 ($range)" else "$range (${if (weekOffset > 0) "+${weekOffset}周" else "${weekOffset}周"})"
                }
            }
            val headerSub = when (viewMode) {
                "day" -> "当日共 ${singleDayEvents.size} 项"
                "month" -> "当月共 ${monthEvents.size} 项"
                else -> "本周共 ${weekEvents.size} 项"
            }

            CalendarWidgetShared.GlassContainer(theme = theme) {
                Column(modifier = GlanceModifier.fillMaxSize()) {
                    CalendarWidgetShared.NavHeader(
                        title = headerTitle,
                        subTitle = headerSub,
                        viewMode = viewMode,
                        widgetType = "3x2",
                        theme = theme,
                        onOpenAppIntent = mainIntent,
                        showNavButtons = true,
                        showViewSwitcher = true
                    )

                    Spacer(modifier = GlanceModifier.height(4.dp))

                    Row(
                        modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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

                        val displayList = when (viewMode) {
                            "day" -> singleDayEvents
                            "month" -> monthEvents
                            else -> weekEvents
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
 * 桌面日历微件 3 (2×2 方块精简版：支持日/周切换与独立微件状态)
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
            val viewMode = prefs[CalendarWidgetStateKeys.VIEW_MODE] ?: "day"
            val dayOffset = prefs[CalendarWidgetStateKeys.DAY_OFFSET] ?: 0
            val weekOffset = prefs[CalendarWidgetStateKeys.WEEK_OFFSET] ?: 0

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

            val dayStr = SimpleDateFormat("M月d日 E", Locale.CHINESE).format(targetDayDate)
            val mainIntent = Intent(context, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }

            CalendarWidgetShared.GlassContainer(theme = theme) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity(mainIntent))
                    ) {
                        Text(
                            text = dayStr,
                            style = TextStyle(color = ColorProvider(theme.headerText), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = lunar.text,
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 9.sp),
                            maxLines = 1
                        )
                    }

                    // ◀
                    Box(
                        modifier = GlanceModifier
                            .background(theme.cardBg)
                            .cornerRadius(4.dp)
                            .clickable(
                                actionRunCallback<CalendarNavActionCallback>(
                                    actionParametersOf(
                                        CalendarNavActionCallback.actionKey to "nav_prev",
                                        CalendarNavActionCallback.widgetTypeKey to "2x2"
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "◀",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            modifier = GlanceModifier.padding(horizontal = 5.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(2.dp))

                    // 日/周 一键切换
                    val nextMode = if (viewMode == "day") "week" else "day"
                    Box(
                        modifier = GlanceModifier
                            .background(theme.accent)
                            .cornerRadius(4.dp)
                            .clickable(
                                actionRunCallback<CalendarNavActionCallback>(
                                    actionParametersOf(
                                        CalendarNavActionCallback.actionKey to "set_view",
                                        CalendarNavActionCallback.viewModeKey to nextMode,
                                        CalendarNavActionCallback.widgetTypeKey to "2x2"
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (viewMode == "day") "日" else "周",
                            style = TextStyle(color = ColorProvider(Color.White), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            modifier = GlanceModifier.padding(horizontal = 5.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(2.dp))

                    // ▶
                    Box(
                        modifier = GlanceModifier
                            .background(theme.cardBg)
                            .cornerRadius(4.dp)
                            .clickable(
                                actionRunCallback<CalendarNavActionCallback>(
                                    actionParametersOf(
                                        CalendarNavActionCallback.actionKey to "nav_next",
                                        CalendarNavActionCallback.widgetTypeKey to "2x2"
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "▶",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            modifier = GlanceModifier.padding(horizontal = 5.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = GlanceModifier.height(4.dp))

                val displayList = if (viewMode == "week") weekEvents else dayEvents
                Text(
                    text = if (viewMode == "week") "本周 (${weekEvents.size})" else "当日 (${dayEvents.size})",
                    style = TextStyle(color = ColorProvider(theme.highlight), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                )

                if (displayList.isEmpty()) {
                    Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "无日程安排 🎉",
                            style = TextStyle(color = ColorProvider(theme.subText), fontSize = 10.sp)
                        )
                    }
                } else {
                    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                        items(displayList.take(4)) { ev ->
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
