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
import java.util.Calendar
import java.util.Date

/**
 * 日历微件 Glance DataStore 状态键（每个微件实例完全独立隔离）
 */
object CalendarWidgetKeys {
    val VIEW_MODE = stringPreferencesKey("view_mode") // "day" | "week" | "month"
    val DAY_OFFSET = intPreferencesKey("day_offset")
    val WEEK_OFFSET = intPreferencesKey("week_offset")
    val MONTH_OFFSET = intPreferencesKey("month_offset")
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

    companion object {
        fun dayKey(date: Date): String {
            val cal = Calendar.getInstance().apply { time = date }
            return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.MONTH)}-${cal.get(Calendar.DAY_OF_MONTH)}"
        }
    }
}

object CalendarWidgetStateBuilder {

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
        val selectedDayTs = prefs[CalendarWidgetKeys.SELECTED_DAY_TS] ?: 0L
        val selectedDate = if (selectedDayTs > 0L) Date(selectedDayTs) else null

        val today = Date()

        // 按日期建立 O(1) 分组索引（每格按开始时间升序），供真正月历网格与7列周历网格直接渲染
        val grouped = HashMap<String, MutableList<CalendarEvent>>(events.size.coerceAtLeast(16))
        for (ev in events) {
            val key = CalendarWidgetUiState.dayKey(Date(ev.start))
            grouped.getOrPut(key) { mutableListOf() }.add(ev)
        }
        val eventsByDayKey = grouped.mapValues { (_, list) -> list.sortedBy { it.start } }

        val targetDay = Calendar.getInstance().apply {
            time = today
            add(Calendar.DAY_OF_YEAR, dayOffset)
        }.time
        val targetDayLunar = LunarHelper.getLunarDetails(targetDay)
        val todayLunar = if (dayOffset == 0) targetDayLunar else LunarHelper.getLunarDetails(today)

        val dayEvents = eventsByDayKey[CalendarWidgetUiState.dayKey(targetDay)].orEmpty()
        val todayEvents = eventsByDayKey[CalendarWidgetUiState.dayKey(today)].orEmpty()

        val targetWeekDate = Calendar.getInstance().apply {
            time = today
            add(Calendar.WEEK_OF_YEAR, weekOffset)
        }.time
        val weekDates = CalendarUtils.getWeekDates(targetWeekDate, weekStartsOn)
        val weekEvents = weekDates.flatMap { eventsByDayKey[CalendarWidgetUiState.dayKey(it)].orEmpty() }

        val targetMonthCal = Calendar.getInstance().apply {
            time = today
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, monthOffset)
        }
        val targetMonthDate = targetMonthCal.time
        val monthCells = CalendarUtils.generateMonthCells(targetMonthDate, weekStartsOn)
        val monthEvents = monthCells
            .filter { it.isCurrentMonth }
            .flatMap { eventsByDayKey[CalendarWidgetUiState.dayKey(it.date)].orEmpty() }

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
    }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val action = parameters[actionKey] ?: return
        val widgetKind = parameters[widgetKindKey] ?: "4x4"
        val defaultMode = when (widgetKind) {
            "2x2" -> "day"
            "4x2" -> "week"
            else -> "month"
        }

        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            val mutable = prefs.toMutablePreferences()
            val currentMode = prefs[CalendarWidgetKeys.VIEW_MODE] ?: defaultMode

            when (action) {
                "nav_prev" -> when (currentMode) {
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
                    mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                }
                "set_view" -> {
                    mutable[CalendarWidgetKeys.VIEW_MODE] = parameters[viewModeKey] ?: defaultMode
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

        try {
            when (widgetKind) {
                "2x2" -> CalendarWidget2x2().update(context, glanceId)
                "4x2" -> CalendarWidget4x2().update(context, glanceId)
                "4x1" -> CalendarWidget4x1().update(context, glanceId)
                else -> CalendarWidget4x4().update(context, glanceId)
            }
        } catch (_: Exception) {}
    }
}
