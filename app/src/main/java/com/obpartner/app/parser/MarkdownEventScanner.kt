package com.obpartner.app.parser

import com.obpartner.app.calendar.CalendarUtils
import com.obpartner.app.model.AppSettings
import com.obpartner.app.model.BridgeSource
import com.obpartner.app.model.CalendarEvent
import com.obpartner.app.model.CalendarSchema
import java.util.Date
import java.util.regex.Pattern

/**
 * 日程事件提取器 (对齐 Freepace CalendarBlock 与 Protocol v1.1 规范)
 */
object MarkdownEventScanner {

    fun parseEvent(
        filePath: String,
        fileName: String,
        frontmatter: Map<String, Any>,
        settings: AppSettings,
        relativePath: String = "",
        schema: CalendarSchema? = null,
        source: BridgeSource? = null
    ): CalendarEvent? {
        val startProp = schema?.startTimeProp?.ifBlank { settings.startTimeProp } ?: settings.startTimeProp
        val endProp = schema?.endTimeProp?.ifBlank { settings.endTimeProp } ?: settings.endTimeProp
        val defaultDurationMillis = (schema?.defaultDurationMinutes ?: 60) * 60_000L
        val allDayThresholdHours = (schema?.allDayThresholdHours ?: 20).toDouble()
        val customDurationProp = schema?.durationProp?.trim() ?: ""

        // 1. 获取日期基准上下文 (优先从 date 字段，其次从文件名如 2026-05-01.md 提取)
        val dateContextStr = frontmatter["date"]?.toString()
            ?: frontmatter["event_date"]?.toString()
            ?: frontmatter["start_date"]?.toString()
            ?: frontmatter["day"]?.toString()
            ?: CalendarUtils.extractDateFromText(fileName)

        val baseDate = dateContextStr?.let { CalendarUtils.parseDate(it) }

        // 2. 提取开始时间原始值
        val startRaw = frontmatter[startProp]
            ?: frontmatter["start_time"]
            ?: frontmatter["startTime"]
            ?: frontmatter["课程开始时间"]
            ?: frontmatter["开始时间"]
            ?: frontmatter["上课时间"]
            ?: frontmatter["日程时间"]
            ?: frontmatter["会议时间"]
            ?: frontmatter["开始"]
            ?: frontmatter["start"]
            ?: frontmatter["time"]
            ?: frontmatter["event_date"]
            ?: frontmatter["start_date"]
            ?: frontmatter["date"]

        var startDate: Date? = null
        var rangeEndStr: String? = null

        if (startRaw != null) {
            if (startRaw is Date) {
                startDate = startRaw
            } else {
                val (startPart, endPart) = CalendarUtils.splitTimeRange(startRaw.toString())
                rangeEndStr = endPart

                startDate = CalendarUtils.parseDate(startPart)
                if (startDate == null) {
                    val refDate = baseDate ?: Date()
                    startDate = CalendarUtils.combineDateAndTime(refDate, startPart)
                }
            }
        } else if (baseDate != null && isLikelyEvent(frontmatter)) {
            startDate = baseDate
        }

        if (startDate == null) return null

        // 3. 提取并计算结束时间
        var endDate: Date? = null

        if (!rangeEndStr.isNullOrBlank()) {
            endDate = CalendarUtils.parseDate(rangeEndStr)
                ?: CalendarUtils.combineDateAndTime(startDate, rangeEndStr)
        }

        if (endDate == null) {
            val endRaw = frontmatter[endProp]
                ?: frontmatter["end_time"]
                ?: frontmatter["endTime"]
                ?: frontmatter["课程结束时间"]
                ?: frontmatter["结束时间"]
                ?: frontmatter["下课时间"]
                ?: frontmatter["结束"]
                ?: frontmatter["end"]
                ?: frontmatter["event_end"]
                ?: frontmatter["end_date"]
                ?: frontmatter["due_date"]

            if (endRaw != null) {
                endDate = if (endRaw is Date) {
                    endRaw
                } else {
                    CalendarUtils.parseDate(endRaw)
                        ?: CalendarUtils.combineDateAndTime(startDate, endRaw.toString())
                }
            }
        }

        // 若配置了 durationProp 或存在课时属性，推算结束时间
        if (endDate == null) {
            val durationRaw = if (customDurationProp.isNotBlank()) {
                frontmatter[customDurationProp]
            } else if (schema == null) {
                frontmatter["计费课时"]
                    ?: frontmatter["课时"]
                    ?: frontmatter["duration"]
                    ?: frontmatter["时长"]
            } else {
                null
            }

            if (durationRaw != null) {
                val durationNum = durationRaw.toString().trim().replace("\"", "").toDoubleOrNull()
                if (durationNum != null && durationNum > 0) {
                    val durationMillis = if (durationNum > 10) {
                        (durationNum * 60 * 1000L).toLong()
                    } else {
                        (durationNum * 3600 * 1000L).toLong()
                    }
                    endDate = Date(startDate.time + durationMillis)
                }
            }
        }

        if (endDate == null) {
            endDate = Date(startDate.time + defaultDurationMillis)
        }

        val isSameDay = CalendarUtils.isSameDay(startDate, endDate)
        val isCrossDay = !isSameDay
        val durationHours = (endDate.time - startDate.time).toDouble() / (1000 * 60 * 60)
        val isAllDay = durationHours >= allDayThresholdHours || isCrossDay

        // 4. 计算显示文本 displayText (严格对齐 Freepace CalendarBlock.tsx：默认不回退笔记文件名)
        val effectiveDisplayProp = source?.displayProp?.ifBlank { settings.displayProp } ?: settings.displayProp
        val effectiveDisplayFields = source?.displayFields?.takeIf { it.isNotEmpty() }
            ?: settings.displayFields.split(",", "，", ";", "；").map { it.trim() }.filter { it.isNotEmpty() }
        val baseTitle = frontmatter["title"]?.toString()?.takeIf { it.isNotBlank() }
            ?: fileName.removeSuffix(".md").removeSuffix(".markdown")

        val displayText = when {
            effectiveDisplayProp.equals("file.name", ignoreCase = true) -> baseTitle
            effectiveDisplayProp.isNotBlank() && !frontmatter[effectiveDisplayProp]?.toString().isNullOrBlank() ->
                frontmatter[effectiveDisplayProp].toString().trim()
            else -> {
                effectiveDisplayFields.firstNotNullOfOrNull { key ->
                    if (key.equals("file.name", ignoreCase = true)) {
                        baseTitle.takeIf { it.isNotBlank() }
                    } else {
                        frontmatter[key]?.toString()?.trim()?.takeIf { it.isNotBlank() }
                    }
                }.orEmpty()
            }
        }

        // 5. 计算色彩分类标识 colorValue
        val effectiveColorProp = source?.colorGroupProp?.ifBlank { settings.colorGroupProp } ?: settings.colorGroupProp
        val colorVal = if (effectiveColorProp.isNotBlank() && frontmatter[effectiveColorProp]?.toString()?.isNotBlank() == true) {
            frontmatter[effectiveColorProp].toString()
        } else {
            frontmatter["student"]?.toString()?.takeIf { it.isNotBlank() }
                ?: frontmatter["学生姓名"]?.toString()?.takeIf { it.isNotBlank() }
                ?: frontmatter["category"]?.toString()?.takeIf { it.isNotBlank() }
                ?: frontmatter["type"]?.toString()?.takeIf { it.isNotBlank() }
                ?: "default"
        }

        // 6. 保留扩展属性 (含来源元信息，供卡片按目录模板展示与通知过滤)
        val extraData = frontmatter.toMutableMap().apply {
            put("file.name", baseTitle)
            if (effectiveDisplayProp.isNotBlank()) {
                put("_display_prop", effectiveDisplayProp)
            }
            if (source != null) {
                put("_source_id", source.id)
                put("_notify", source.notify)
                if (source.displayFields.isNotEmpty()) {
                    put("_display_fields", source.displayFields.joinToString(","))
                }
                put("_show_content", source.showContent)
            }
        }

        return CalendarEvent(
            id = filePath,
            title = baseTitle,
            path = filePath,
            start = startDate.time,
            end = endDate.time,
            isAllDay = isAllDay,
            isCrossDay = isCrossDay,
            colorValue = colorVal,
            displayText = displayText,
            extraData = extraData,
            vaultRelativePath = relativePath
        )
    }

    /**
     * 从 Markdown 正文提取日程事件 (跳过代码块防止误识别，按 schema.parseBodyEvents 控制)
     */
    fun parseBodyEvents(
        filePath: String,
        fileName: String,
        bodyContent: String,
        frontmatter: Map<String, Any>,
        settings: AppSettings,
        relativePath: String = "",
        schema: CalendarSchema? = null
    ): List<CalendarEvent> {
        if (schema != null && !schema.parseBodyEvents) return emptyList()
        if (bodyContent.isBlank()) return emptyList()

        val dateContextStr = frontmatter["date"]?.toString()
            ?: frontmatter["event_date"]?.toString()
            ?: frontmatter["day"]?.toString()
            ?: CalendarUtils.extractDateFromText(fileName)

        val baseDate = dateContextStr?.let { CalendarUtils.parseDate(it) } ?: Date()
        val keywords = schema?.bodySectionKeywords?.takeIf { it.isNotEmpty() }
            ?: listOf("日程", "安排", "schedule", "课程", "计划", "timeline")
        val defaultDurationMillis = (schema?.defaultDurationMinutes ?: 60) * 60_000L

        val results = mutableListOf<CalendarEvent>()
        val lines = bodyContent.lines()
        var insideScheduleSection = false
        var insideCodeBlock = false

        val rangePattern = Pattern.compile("(?:^|[-*+]\\s+(?:\\[[ xX/]\\]\\s+)?)(?:\\d{4}-\\d{2}-\\d{2}\\s+)?(\\d{1,2}:\\d{2})\\s*(?:-|~|至|到)\\s*(\\d{1,2}:\\d{2})\\s*(.*)$")
        val singlePattern = Pattern.compile("(?:^|[-*+]\\s+(?:\\[[ xX/]\\]\\s+)?)(?:\\d{4}-\\d{2}-\\d{2}\\s+)?(\\d{1,2}:\\d{2})\\s+(.*)$")

        for ((lineIndex, rawLine) in lines.withIndex()) {
            val line = rawLine.trim()
            if (line.startsWith("```")) {
                insideCodeBlock = !insideCodeBlock
                continue
            }
            if (insideCodeBlock || line.isBlank()) continue

            if (line.startsWith("#")) {
                val headerLower = line.lowercase()
                insideScheduleSection = keywords.any { headerLower.contains(it.lowercase()) }
                continue
            }

            val rangeMatcher = rangePattern.matcher(line)
            if (rangeMatcher.find()) {
                val startStr = rangeMatcher.group(1) ?: continue
                val endStr = rangeMatcher.group(2) ?: continue
                val desc = rangeMatcher.group(3)?.trim() ?: ""

                val start = CalendarUtils.combineDateAndTime(baseDate, startStr) ?: continue
                var end = CalendarUtils.combineDateAndTime(baseDate, endStr) ?: Date(start.time + defaultDurationMillis)
                if (end.before(start)) {
                    end = Date(end.time + 24 * 3600000L)
                }

                val cleanTitle = desc.replace(Regex("^[-*+\\s]+"), "").ifBlank {
                    fileName.removeSuffix(".md").removeSuffix(".markdown")
                }

                results.add(
                    CalendarEvent(
                        id = "$filePath#line_$lineIndex",
                        title = cleanTitle,
                        path = filePath,
                        start = start.time,
                        end = end.time,
                        isAllDay = false,
                        isCrossDay = !CalendarUtils.isSameDay(start, end),
                        colorValue = cleanTitle,
                        displayText = cleanTitle,
                        extraData = mapOf(
                            "file.name" to fileName.removeSuffix(".md").removeSuffix(".markdown"),
                            "source" to "body_schedule"
                        ),
                        vaultRelativePath = relativePath
                    )
                )
                continue
            }

            if (insideScheduleSection) {
                val singleMatcher = singlePattern.matcher(line)
                if (singleMatcher.find()) {
                    val startStr = singleMatcher.group(1) ?: continue
                    val desc = singleMatcher.group(2)?.trim() ?: ""

                    val start = CalendarUtils.combineDateAndTime(baseDate, startStr) ?: continue
                    val end = Date(start.time + defaultDurationMillis)

                    val cleanTitle = desc.replace(Regex("^[-*+\\s]+"), "").ifBlank {
                        fileName.removeSuffix(".md").removeSuffix(".markdown")
                    }

                    results.add(
                        CalendarEvent(
                            id = "$filePath#line_$lineIndex",
                            title = cleanTitle,
                            path = filePath,
                            start = start.time,
                            end = end.time,
                            isAllDay = false,
                            isCrossDay = false,
                            colorValue = cleanTitle,
                            displayText = cleanTitle,
                            extraData = mapOf(
                                "file.name" to fileName.removeSuffix(".md").removeSuffix(".markdown"),
                                "source" to "body_schedule"
                            ),
                            vaultRelativePath = relativePath
                        )
                    )
                }
            }
        }

        return results
    }

    private fun isLikelyEvent(frontmatter: Map<String, Any>): Boolean {
        val type = frontmatter["type"]?.toString()
        if (type.equals("Event", ignoreCase = true) || type.equals("日程", ignoreCase = true) || type.equals("预定课程", ignoreCase = true)) {
            return true
        }
        val tags = frontmatter["tags"]?.toString() ?: ""
        return tags.contains("event", ignoreCase = true) || tags.contains("日程", ignoreCase = true)
    }
}
