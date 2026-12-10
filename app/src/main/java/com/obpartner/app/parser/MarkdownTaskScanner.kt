package com.obpartner.app.parser

import com.obpartner.app.calendar.CalendarUtils
import com.obpartner.app.model.AppSettings
import com.obpartner.app.model.HabitItem
import com.obpartner.app.model.HabitSchema
import com.obpartner.app.model.TaskItem
import com.obpartner.app.model.TaskSchema
import java.util.Calendar

/**
 * 任务与习惯提取器 (对齐 Freepace TaskBlock 与 Protocol v1.1 规范)
 */
object MarkdownTaskScanner {

    fun parseTask(
        filePath: String,
        fileName: String,
        frontmatter: Map<String, Any>,
        settings: AppSettings,
        todayMidnight: Long,
        relativePath: String = "",
        schema: TaskSchema? = null
    ): TaskItem? {
        val typeProp = schema?.typeProp ?: "type"
        val type = frontmatter[typeProp]?.toString() ?: return null
        val allowedTypes = schema?.allowedTypes ?: listOf("Project", "Event", "Idea", "Task")
        if (!allowedTypes.any { it.equals(type, ignoreCase = true) }) return null

        val name = fileName.removeSuffix(".md").removeSuffix(".markdown")
        val statusProp = schema?.statusProp ?: "status"
        val priorityProp = schema?.priorityProp ?: "priority"
        val parentProp = schema?.parentProp ?: "parent"
        val progressProp = schema?.progressProp ?: "progress"
        val workLogProp = schema?.workLogProp ?: "work_log"

        val rawStatus = frontmatter[statusProp]?.toString()?.trim()?.ifBlank { null } ?: (schema?.todoValue ?: "Todo")
        val isDone = schema?.isDoneStatus(rawStatus) ?: rawStatus.equals("Done", ignoreCase = true)
        val normalizedStatus = if (isDone) "Done" else rawStatus
        val priority = frontmatter[priorityProp]?.toString()?.trim()?.ifBlank { "P2" } ?: "P2"

        // 提取父任务 WikiLink: [[ParentName|Alias]] -> ParentName
        val parentRaw = frontmatter[parentProp]?.toString()
        val parentId = parseWikiLinkTarget(parentRaw)

        // 提取起止时间 (Event 类型支持 event_date / end_date)
        val startKey = schema?.startDateProp ?: settings.taskStartKey
        val dueKey = schema?.dueDateProp ?: settings.taskEndKey
        val eventStartKey = schema?.eventStartDateProp ?: "event_date"
        val eventEndKey = schema?.eventEndDateProp ?: "end_date"

        val startRaw = if (type.equals("Event", ignoreCase = true)) {
            frontmatter[eventStartKey] ?: frontmatter[startKey] ?: frontmatter["date"]
        } else {
            frontmatter[startKey] ?: frontmatter["start_date"] ?: frontmatter["date"]
        }

        val endRaw = if (type.equals("Event", ignoreCase = true)) {
            frontmatter[eventEndKey] ?: frontmatter[dueKey] ?: frontmatter["due_date"]
        } else {
            frontmatter[dueKey] ?: frontmatter["due_date"] ?: frontmatter["end_date"]
        }

        val explicitStart = startRaw?.let { CalendarUtils.parseDate(it.toString())?.time }
        val explicitEnd = endRaw?.let { CalendarUtils.parseDate(it.toString())?.time }

        val isOverdue = explicitEnd != null && explicitEnd < todayMidnight && !isDone

        val workLogList = parseDateStringList(frontmatter[workLogProp])
        val tagsList = when (val t = frontmatter["tags"] ?: frontmatter["tag"]) {
            is List<*> -> t.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }
            is String -> t.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }

        val manualProgress = frontmatter[progressProp]?.toString()?.toIntOrNull() ?: 0

        return TaskItem(
            id = filePath,
            name = name,
            path = filePath,
            type = type,
            parentId = parentId,
            status = normalizedStatus,
            priority = priority,
            manualProgress = manualProgress,
            explicitStart = explicitStart,
            explicitEnd = explicitEnd,
            isOverdue = isOverdue,
            workLog = workLogList,
            tags = tagsList,
            vaultRelativePath = relativePath
        )
    }

    /**
     * 解析 HabitRecord 独立打卡记录笔记 (Protocol v1.1 `mode: "record_note"`)
     * 返回 Pair(习惯名, YYYY-MM-DD)
     */
    fun parseHabitRecord(
        fileName: String,
        frontmatter: Map<String, Any>,
        schema: HabitSchema = HabitSchema()
    ): Pair<String, String>? {
        val type = frontmatter["type"]?.toString() ?: return null
        if (!type.equals(schema.recordTypeValue, ignoreCase = true)) return null

        val parentName = parseWikiLinkTarget(frontmatter[schema.recordParentProp]?.toString())
            ?: fileName.removeSuffix(".md").substringBeforeLast("-").substringBeforeLast("-").substringBeforeLast("-")
                .takeIf { it.isNotBlank() }
            ?: return null

        val dateRaw = frontmatter[schema.recordDateProp]?.toString()?.trim()
            ?: CalendarUtils.extractDateFromText(fileName)
            ?: return null

        val normalizedDate = dateRaw.take(10)
        if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(normalizedDate)) return null
        return Pair(parentName, normalizedDate)
    }

    fun parseHabit(
        filePath: String,
        fileName: String,
        frontmatter: Map<String, Any>,
        todayStr: String,
        relativePath: String = "",
        schema: HabitSchema = HabitSchema(),
        extraRecordDates: List<String> = emptyList()
    ): HabitItem? {
        val type = frontmatter["type"]?.toString() ?: return null
        if (!type.equals(schema.typeValue, ignoreCase = true)) return null

        val name = fileName.removeSuffix(".md").removeSuffix(".markdown")
        val workLogList = parseDateStringList(frontmatter[schema.workLogProp])
        val mergedHistory = (workLogList + extraRecordDates).distinct().sorted()

        val isDoneToday = mergedHistory.contains(todayStr)
        val streak = calculateStreak(mergedHistory, todayStr)

        return HabitItem(
            id = filePath,
            name = name,
            path = filePath,
            isDoneToday = isDoneToday,
            streak = streak,
            history = mergedHistory,
            vaultRelativePath = relativePath
        )
    }

    fun recomputeHabitWithRecords(
        habit: HabitItem,
        extraRecordDates: List<String>,
        todayStr: String
    ): HabitItem {
        if (extraRecordDates.isEmpty()) return habit
        val merged = (habit.history + extraRecordDates).distinct().sorted()
        return habit.copy(
            isDoneToday = merged.contains(todayStr),
            streak = calculateStreak(merged, todayStr),
            history = merged
        )
    }

    private fun parseWikiLinkTarget(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return raw.replace("[", "")
            .replace("]", "")
            .split("|")
            .firstOrNull()
            ?.substringAfterLast("/")
            ?.removeSuffix(".md")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun parseDateStringList(raw: Any?): List<String> {
        return when (raw) {
            is List<*> -> raw.mapNotNull { it?.toString()?.trim()?.take(10) }.filter { it.isNotEmpty() }
            is String -> raw.removePrefix("[").removeSuffix("]")
                .split(",")
                .map { it.trim().trim('"', '\'').take(10) }
                .filter { it.isNotEmpty() }
            else -> emptyList()
        }
    }

    fun calculateStreak(workLog: List<String>, todayStr: String): Int {
        if (workLog.isEmpty()) return 0
        val sortedDates = workLog.distinct().sortedDescending()
        var streak = 0
        val cal = Calendar.getInstance()

        if (sortedDates.contains(todayStr)) {
            streak++
            cal.add(Calendar.DAY_OF_YEAR, -1)
        } else {
            cal.add(Calendar.DAY_OF_YEAR, -1)
            val yesterdayStr = CalendarUtils.formatDate(cal.time)
            if (sortedDates.contains(yesterdayStr)) {
                streak++
                cal.add(Calendar.DAY_OF_YEAR, -1)
            } else {
                return 0
            }
        }

        while (true) {
            val dateStr = CalendarUtils.formatDate(cal.time)
            if (sortedDates.contains(dateStr)) {
                streak++
                cal.add(Calendar.DAY_OF_YEAR, -1)
            } else {
                break
            }
        }
        return streak
    }
}
