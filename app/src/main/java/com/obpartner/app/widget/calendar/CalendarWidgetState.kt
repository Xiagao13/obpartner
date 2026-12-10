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
import com.obpartner.app.widget.core.WidgetSizeTier
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
 * 纯不可变 UI 状态快照，所有日期与过滤运算在此一次性完成，UI 层零计算
 */
data class CalendarWidgetUiState(
    val viewMode: String,
    val dayOffset: Int,
    val headerTitle: String,
    val headerSubtitle: String,
    val today: Date,
    val targetDay: Date,
    val targetDayLunar: LunarDetails,
    val targetMonthDate: Date,
    val weekDates: List<Date>,
    val monthCells: List<CalendarUtils.MonthCell>,
    val selectedDate: Date?,
    val dayEvents: List<CalendarEvent>,
    val weekEvents: List<CalendarEvent>,
    val monthEvents: List<CalendarEvent>,
    val selectedDayEvents: List<CalendarEvent>,
    val upcomingEvents: List<CalendarEvent>,
    val eventDayKeys: Set<String>
) {
    fun hasEventsOn(date: Date): Boolean = eventDayKeys.contains(dayKey(date))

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
        tier: WidgetSizeTier
    ): CalendarWidgetUiState {
        val defaultMode = if (tier == WidgetSizeTier.COMPACT) "day" else "week"
        val viewMode = prefs[CalendarWidgetKeys.VIEW_MODE] ?: defaultMode
        val dayOffset = prefs[CalendarWidgetKeys.DAY_OFFSET] ?: 0
        val weekOffset = prefs[CalendarWidgetKeys.WEEK_OFFSET] ?: 0
        val monthOffset = prefs[CalendarWidgetKeys.MONTH_OFFSET] ?: 0
        val selectedDayTs = prefs[CalendarWidgetKeys.SELECTED_DAY_TS] ?: 0L
        val selectedDate = if (selectedDayTs > 0L) Date(selectedDayTs) else null

        val today = Date()

        // O(N) 预构建有日程日期索引，避免月历 42 格重复遍历全部日程
        val eventDayKeys = HashSet<String>(events.size.coerceAtLeast(16))
        for (ev in events) {
            eventDayKeys.add(CalendarWidgetUiState.dayKey(Date(ev.start)))
        }

        // 目标单日
        val targetDay = Calendar.getInstance().apply {
            time = today
            add(Calendar.DAY_OF_YEAR, dayOffset)
        }.time
        val targetDayLunar = LunarHelper.getLunarDetails(targetDay)
        val dayEvents = events
            .filter { CalendarUtils.isSameDay(Date(it.start), targetDay) }
            .sortedBy { it.start }

        // 目标周
        val targetWeekDate = Calendar.getInstance().apply {
            time = today
            add(Calendar.WEEK_OF_YEAR, weekOffset)
        }.time
        val weekDates = CalendarUtils.getWeekDates(targetWeekDate, weekStartsOn)
        val weekStartTs = dayStartMillis(weekDates.first())
        val weekEndTs = dayEndMillis(weekDates.last())
        val weekEvents = events
            .filter { it.start in weekStartTs..weekEndTs }
            .sortedBy { it.start }

        // 目标月
        val targetMonthCal = Calendar.getInstance().apply {
            time = today
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, monthOffset)
        }
        val targetMonthDate = targetMonthCal.time
        val monthCells = CalendarUtils.generateMonthCells(targetMonthDate, weekStartsOn)
        val monthStartTs = dayStartMillis(targetMonthDate)
        val monthEndCal = Calendar.getInstance().apply {
            time = targetMonthDate
            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
        }
        val monthEndTs = dayEndMillis(monthEndCal.time)
        val monthEvents = events
            .filter { it.start in monthStartTs..monthEndTs }
            .sortedBy { it.start }

        val selectedDayEvents = if (selectedDate != null) {
            events
                .filter { CalendarUtils.isSameDay(Date(it.start), selectedDate) }
                .sortedBy { it.start }
        } else {
            emptyList()
        }

        val todayStartTs = dayStartMillis(today)
        val upcomingEvents = events
            .filter { it.end >= todayStartTs }
            .sortedBy { it.start }
            .take(10)

        val headerTitle = when (viewMode) {
            "day" -> {
                val fmt = SimpleDateFormat("M月d日 E", Locale.CHINESE).format(targetDay)
                if (dayOffset == 0 && !tier.isNarrow) "今天 $fmt" else fmt
            }
            "month" -> SimpleDateFormat(if (tier.isNarrow) "yy年M月" else "yyyy年 M月", Locale.CHINESE).format(targetMonthDate)
            else -> {
                val fmt = SimpleDateFormat("M.d", Locale.getDefault())
                val range = "${fmt.format(weekDates.first())}-${fmt.format(weekDates.last())}"
                when {
                    weekOffset == 0 && !tier.isNarrow -> "本周 ($range)"
                    weekOffset == 0 -> range
                    else -> "$range (${if (weekOffset > 0) "+${weekOffset}周" else "${weekOffset}周"})"
                }
            }
        }

        val headerSubtitle = when (viewMode) {
            "day" -> "${targetDayLunar.text} · ${dayEvents.size}项"
            "month" -> "当月 ${monthEvents.size} 项"
            else -> "本周 ${weekEvents.size} 项"
        }

        return CalendarWidgetUiState(
            viewMode = viewMode,
            dayOffset = dayOffset,
            headerTitle = headerTitle,
            headerSubtitle = headerSubtitle,
            today = today,
            targetDay = targetDay,
            targetDayLunar = targetDayLunar,
            targetMonthDate = targetMonthDate,
            weekDates = weekDates,
            monthCells = monthCells,
            selectedDate = selectedDate,
            dayEvents = dayEvents,
            weekEvents = weekEvents,
            monthEvents = monthEvents,
            selectedDayEvents = selectedDayEvents,
            upcomingEvents = upcomingEvents,
            eventDayKeys = eventDayKeys
        )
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
}

/**
 * 统一的日历微件交互回调：仅更新当前微件实例的 Glance DataStore 并定向重组
 */
class CalendarWidgetAction : ActionCallback {
    companion object {
        val actionKey = ActionParameters.Key<String>("cal_action")
        val viewModeKey = ActionParameters.Key<String>("cal_view_mode")
        val dateTsKey = ActionParameters.Key<Long>("cal_date_ts")
    }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val action = parameters[actionKey] ?: return

        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            val mutable = prefs.toMutablePreferences()
            val currentMode = prefs[CalendarWidgetKeys.VIEW_MODE] ?: "week"

            when (action) {
                "nav_prev" -> {
                    when (currentMode) {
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
                }
                "nav_next" -> {
                    when (currentMode) {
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
                }
                "reset_today" -> {
                    mutable[CalendarWidgetKeys.DAY_OFFSET] = 0
                    mutable[CalendarWidgetKeys.WEEK_OFFSET] = 0
                    mutable[CalendarWidgetKeys.MONTH_OFFSET] = 0
                    mutable.remove(CalendarWidgetKeys.SELECTED_DAY_TS)
                }
                "set_view" -> {
                    mutable[CalendarWidgetKeys.VIEW_MODE] = parameters[viewModeKey] ?: "week"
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

        CalendarWidget().update(context, glanceId)
    }
}
