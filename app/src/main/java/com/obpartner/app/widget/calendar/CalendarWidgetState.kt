package com.obpartner.app.widget.calendar

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.obpartner.app.calendar.CalendarUtils
import com.obpartner.app.calendar.LunarHelper
import com.obpartner.app.model.CalendarEvent
import com.obpartner.app.model.LunarDetails
import com.obpartner.app.worker.VaultSyncWorker
import java.util.Calendar
import java.util.Date

/**
 * 日历微件 Glance DataStore 状态键（每个微件实例完全独立隔离）
 */
object CalendarWidgetKeys {
    val VIEW_MODE = stringPreferencesKey("view_mode") // "multi" | "day" | "week" | "month"
    val DAY_OFFSET = intPreferencesKey("day_offset")
    val WEEK_OFFSET = intPreferencesKey("week_offset")
    val MONTH_OFFSET = intPreferencesKey("month_offset")
    val MULTI_DAY_OFFSET = intPreferencesKey("multi_day_offset")
    val HOUR_SHIFT = intPreferencesKey("hour_shift")
    val SELECTED_DAY_TS = longPreferencesKey("selected_day_ts")
}

/**
 * 纯不可变日历微件状态快照，所有日期与按日分组索引在此一次性完成，UI 层零计算
 */
data class CalendarWidgetUiState(
    val viewMode: String,
    val dayOffset: Int,
    val weekOffset: Int,
    val monthOffset: Int,
    val multiDayOffset: Int,
    val hourShift: Int,
    val today: Date,
    val targetDay: Date,
    val targetDayLunar: LunarDetails,
    val todayLunar: LunarDetails,
    val targetMonthDate: Date,
    val weekDates: List<Date>,
    val monthCells: List<CalendarUtils.MonthCell>,
    val selectedDate: Date?,
    val dayEvents: List<CalendarEvent>,
    val todayEvents: List<CalendarEvent>,
    val weekEvents: List<CalendarEvent>,
    val monthEvents: List<CalendarEvent>,
    val selectedDayEvents: List<CalendarEvent>,
    val eventsByDayKey: Map<String, List<CalendarEvent>>
) {
    fun eventsOn(date: Date): List<CalendarEvent> = eventsByDayKey[dayKey(date)].orEmpty()

    fun hasEventsOn(date: Date): Boolean = eventsByDayKey.containsKey(dayKey(date))

    /**
     * 按屏幕宽度生成自适应多日列：
     * - 3天（手机 2×2）：昨 / 今 / 明（今天居中）
     * - 5天（平板 2×2）：昨 / 今 / 明 / 后 / 大后天
     * - 7天（大屏平板 2×2 或 4×2）：标准完整周
     */
    fun getMultiDayDates(dayCount: Int): List<Date> {
        if (dayCount >= 7) return weekDates
        val startOffset = multiDayOffset - 1
        return (0 until dayCount).map { i ->
            Calendar.getInstance().apply {
                time = today
                add(Calendar.DAY_OF_YEAR, startOffset + i)
            }.time
        }
    }

    companion object {
        fun dayKey(date: Date): String {
            val cal = Calendar.getInstance().apply { time = date }
            return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.MONTH)}-${cal.get(Calendar.DAY_OF_MONTH)}"
        }
    }
}

object CalendarWidgetStateBuilder {

    @Volatile
    private var cachedEventsRef: List<CalendarEvent>? = null
    @Volatile
    private var cachedEventsByDayKey: Map<String, List<CalendarEvent>> = emptyMap()

    private fun getOrBuildEventsIndex(events: List<CalendarEvent>): Map<String, List<CalendarEvent>> {
        if (events === cachedEventsRef) {
            return cachedEventsByDayKey
        }
        val grouped = HashMap<String, MutableList<CalendarEvent>>(events.size.coerceAtLeast(16))
        val cursorCal = Calendar.getInstance()
        val endCal = Calendar.getInstance()
        for (ev in events) {
            val effectiveEndMs = if (ev.end > ev.start) ev.end - 1L else ev.start
            cursorCal.timeInMillis = ev.start
            cursorCal.set(Calendar.HOUR_OF_DAY, 0)
            cursorCal.set(Calendar.MINUTE, 0)
            cursorCal.set(Calendar.SECOND, 0)
            cursorCal.set(Calendar.MILLISECOND, 0)

            endCal.timeInMillis = effectiveEndMs
            endCal.set(Calendar.HOUR_OF_DAY, 0)
            endCal.set(Calendar.MINUTE, 0)
            endCal.set(Calendar.SECOND, 0)
            endCal.set(Calendar.MILLISECOND, 0)

            var guard = 0
            while (!cursorCal.after(endCal) && guard < 60) {
                val key = "${cursorCal.get(Calendar.YEAR)}-${cursorCal.get(Calendar.MONTH)}-${cursorCal.get(Calendar.DAY_OF_MONTH)}"
                grouped.getOrPut(key) { mutableListOf() }.add(ev)
                cursorCal.add(Calendar.DAY_OF_YEAR, 1)
                guard++
            }
        }
        val built = grouped.mapValues { (_, list) -> list.sortedBy { it.start } }
        cachedEventsByDayKey = built
        cachedEventsRef = events
        return built
    }

    fun build(
        prefs: Preferences,
        events: List<CalendarEvent>,
        weekStartsOn: String,
        defaultMode: String
    ): CalendarWidgetUiState {
        val viewMode = prefs[CalendarWidgetKeys.VIEW_MODE] ?: defaultMode
        val dayOffset = prefs[CalendarWidgetKeys.DAY_OFFSET] ?: 0
        val weekOffset = prefs[CalendarWidgetKeys.WEEK_OFFSET] ?: 0
        val monthOffset = prefs[CalendarWidgetKeys.MONTH_OFFSET] ?: 0
        val multiDayOffset = prefs[CalendarWidgetKeys.MULTI_DAY_OFFSET] ?: 0
        val hourShift = prefs[CalendarWidgetKeys.HOUR_SHIFT] ?: 0
        val selectedDayTs = prefs[CalendarWidgetKeys.SELECTED_DAY_TS] ?: 0L
        val selectedDate = if (selectedDayTs > 0L) Date(selectedDayTs) else null

        val today = Date()

        // O(1) 复用内存日历分组索引，切换按钮/翻页/切视图时零重复扫描
        val eventsByDayKey = getOrBuildEventsIndex(events)

        val targetDay = if (dayOffset == 0) {
            today
        } else {
            Calendar.getInstance().apply {
                time = today
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }.time
        }
        val targetDayLunar = LunarHelper.getLunarDetails(targetDay)
        val todayLunar = if (dayOffset == 0) targetDayLunar else LunarHelper.getLunarDetails(today)

        val dayEvents = eventsByDayKey[CalendarWidgetUiState.dayKey(targetDay)].orEmpty()
        val todayEvents = if (dayOffset == 0) dayEvents else eventsByDayKey[CalendarWidgetUiState.dayKey(today)].orEmpty()

        // 按当前视图按需构建周/月数据结构，非对应视图零冗余计算
        val needWeek = viewMode == "week" || viewMode == "multi"
        val weekDates = if (needWeek) {
            val targetWeekDate = if (weekOffset == 0) {
                today
            } else {
                Calendar.getInstance().apply {
                    time = today
                    add(Calendar.WEEK_OF_YEAR, weekOffset)
                }.time
            }
            CalendarUtils.getWeekDates(targetWeekDate, weekStartsOn)
        } else {
            emptyList()
        }
        val weekEvents = if (viewMode == "week") {
            weekDates.flatMap { eventsByDayKey[CalendarWidgetUiState.dayKey(it)].orEmpty() }
        } else {
            emptyList()
        }

        val targetMonthDate = Calendar.getInstance().apply {
            time = today
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, monthOffset)
        }.time
        val monthCells = if (viewMode == "month") {
            CalendarUtils.generateMonthCells(targetMonthDate, weekStartsOn)
        } else {
            emptyList()
        }
        val monthEvents = if (viewMode == "month") {
            monthCells
                .filter { it.isCurrentMonth }
                .flatMap { eventsByDayKey[CalendarWidgetUiState.dayKey(it.date)].orEmpty() }
        } else {
            emptyList()
        }

        val selectedDayEvents = if (selectedDate != null) {
            eventsByDayKey[CalendarWidgetUiState.dayKey(selectedDate)].orEmpty()
        } else {
            emptyList()
        }

        return CalendarWidgetUiState(
            viewMode = viewMode,
            dayOffset = dayOffset,
            weekOffset = weekOffset,
            monthOffset = monthOffset,
            multiDayOffset = multiDayOffset,
            hourShift = hourShift,
            today = today,
            targetDay = targetDay,
            targetDayLunar = targetDayLunar,
            todayLunar = todayLunar,
            targetMonthDate = targetMonthDate,
            weekDates = weekDates,
            monthCells = monthCells,
            selectedDate = selectedDate,
            dayEvents = dayEvents,
            todayEvents = todayEvents,
            weekEvents = weekEvents,
            monthEvents = monthEvents,
            selectedDayEvents = selectedDayEvents,
            eventsByDayKey = eventsByDayKey
        )
    }
}

/**
 * 统一的日历微件交互回调：只更新当前被点击的微件实例，不触发全库扫描
 */
class CalendarWidgetAction : ActionCallback {
    companion object {
        val actionKey = ActionParameters.Key<String>("cal_action")
        val viewModeKey = ActionParameters.Key<String>("cal_view_mode")
        val dateTsKey = ActionParameters.Key<Long>("cal_date_ts")
        val widgetKindKey = ActionParameters.Key<String>("cal_widget_kind")
        val stepDaysKey = ActionParameters.Key<Int>("cal_step_days")
    }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val action = parameters[actionKey] ?: return
        val widgetKind = parameters[widgetKindKey] ?: "4x4"
        val stepDays = parameters[stepDaysKey] ?: 3

        if (action == "sync_vault") {
            VaultSyncWorker.triggerImmediateSync(context)
            return
        }
        val defaultMode = when (widgetKind) {
            "1x2" -> "day"
            "2x2" -> "multi"
            "4x2" -> "week"
            else -> "month"
        }

        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            val mutable = prefs.toMutablePreferences()
            val currentMode = prefs[CalendarWidgetKeys.VIEW_MODE] ?: defaultMode

            when (action) {
                "nav_prev" -> when (currentMode) {
                    "multi" -> {
                        if (stepDays >= 7) {
                            mutable[CalendarWidgetKeys.WEEK_OFFSET] = (prefs[CalendarWidgetKeys.WEEK_OFFSET] ?: 0) - 1
                        } else {
                            mutable[CalendarWidgetKeys.MULTI_DAY_OFFSET] = (prefs[CalendarWidgetKeys.MULTI_DAY_OFFSET] ?: 0) - stepDays
                        }
                        mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                    }
                    "day" -> mutable[CalendarWidgetKeys.DAY_OFFSET] = (prefs[CalendarWidgetKeys.DAY_OFFSET] ?: 0) - 1
                    "month" -> {
                        mutable[CalendarWidgetKeys.MONTH_OFFSET] = (prefs[CalendarWidgetKeys.MONTH_OFFSET] ?: 0) - 1
                        mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                    }
                    else -> {
                        mutable[CalendarWidgetKeys.WEEK_OFFSET] = (prefs[CalendarWidgetKeys.WEEK_OFFSET] ?: 0) - 1
                        mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                    }
                }
                "nav_next" -> when (currentMode) {
                    "multi" -> {
                        if (stepDays >= 7) {
                            mutable[CalendarWidgetKeys.WEEK_OFFSET] = (prefs[CalendarWidgetKeys.WEEK_OFFSET] ?: 0) + 1
                        } else {
                            mutable[CalendarWidgetKeys.MULTI_DAY_OFFSET] = (prefs[CalendarWidgetKeys.MULTI_DAY_OFFSET] ?: 0) + stepDays
                        }
                        mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                    }
                    "day" -> mutable[CalendarWidgetKeys.DAY_OFFSET] = (prefs[CalendarWidgetKeys.DAY_OFFSET] ?: 0) + 1
                    "month" -> {
                        mutable[CalendarWidgetKeys.MONTH_OFFSET] = (prefs[CalendarWidgetKeys.MONTH_OFFSET] ?: 0) + 1
                        mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                    }
                    else -> {
                        mutable[CalendarWidgetKeys.WEEK_OFFSET] = (prefs[CalendarWidgetKeys.WEEK_OFFSET] ?: 0) + 1
                        mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                    }
                }
                "reset_today" -> {
                    mutable[CalendarWidgetKeys.DAY_OFFSET] = 0
                    mutable[CalendarWidgetKeys.WEEK_OFFSET] = 0
                    mutable[CalendarWidgetKeys.MONTH_OFFSET] = 0
                    mutable[CalendarWidgetKeys.MULTI_DAY_OFFSET] = 0
                    mutable[CalendarWidgetKeys.HOUR_SHIFT] = 0
                    mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                }
                "time_up" -> {
                    val cur = prefs[CalendarWidgetKeys.HOUR_SHIFT] ?: 0
                    mutable[CalendarWidgetKeys.HOUR_SHIFT] = (cur - 4).coerceAtLeast(-20)
                }
                "time_down" -> {
                    val cur = prefs[CalendarWidgetKeys.HOUR_SHIFT] ?: 0
                    mutable[CalendarWidgetKeys.HOUR_SHIFT] = (cur + 4).coerceAtMost(20)
                }
                "time_reset" -> {
                    mutable[CalendarWidgetKeys.HOUR_SHIFT] = 0
                }
                "set_view" -> {
                    mutable[CalendarWidgetKeys.VIEW_MODE] = parameters[viewModeKey] ?: defaultMode
                    mutable[CalendarWidgetKeys.HOUR_SHIFT] = 0
                    mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                }
                "select_day" -> {
                    val ts = parameters[dateTsKey] ?: 0L
                    if (ts > 0L) {
                        mutable[CalendarWidgetKeys.SELECTED_DAY_TS] = ts
                    } else {
                        mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                    }
                }
            }
            mutable
        }

        if (action == "reset_today") {
            VaultSyncWorker.triggerImmediateSync(context)
        }

        try {
            when (widgetKind) {
                "1x2" -> CalendarWidget1x2().update(context, glanceId)
                "2x2" -> CalendarWidget2x2().update(context, glanceId)
                "4x2" -> CalendarWidget4x2().update(context, glanceId)
                else -> CalendarWidget4x4().update(context, glanceId)
            }
        } catch (_: Exception) {}
    }
}
