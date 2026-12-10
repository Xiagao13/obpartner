package com.obpartner.app.calendar

import com.obpartner.app.model.AppSettings
import com.obpartner.app.model.CalendarEvent
import java.util.Date

/**
 * 统一的日程展示内容格式化器（对齐 Freepace CalendarBlock.tsx 渲染规范）
 * 核心规则：
 * 1. 默认不显示笔记文件名（file.name），仅当用户在 displayFields 中显式配置 file.name，或所有约定字段均为空时才兜底。
 * 2. 扩展字段直接展示字段值（如 "张三"、"钢琴房"），不附加 "key:" 前缀，保持与 Freepace 一致且紧凑。
 */
object CalendarDisplayFormatter {

    data class FormattedEventDisplay(
        val timeRange: String,
        val startTime: String,
        val primaryContent: String,
        val detailLines: List<String>,
        val compactInline: String
    )

    fun format(event: CalendarEvent, settings: AppSettings): FormattedEventDisplay {
        val startTime = if (event.isAllDay) "全天" else CalendarUtils.formatTime(Date(event.start))
        val timeRange = if (event.isAllDay) {
            "全天"
        } else {
            "${CalendarUtils.formatTime(Date(event.start))}-${CalendarUtils.formatTime(Date(event.end))}"
        }

        val isBodySchedule = event.extraData["source"]?.toString() == "body_schedule"
        if (isBodySchedule) {
            val content = event.displayText.ifBlank { event.title }
            return FormattedEventDisplay(
                timeRange = timeRange,
                startTime = startTime,
                primaryContent = content,
                detailLines = emptyList(),
                compactInline = content
            )
        }

        val fileName = event.extraData["file.name"]?.toString()?.trim().orEmpty()
        val configuredDisplayProp = event.extraData["_display_prop"]?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: settings.displayProp.trim()

        val configuredFieldsRaw = event.extraData["_display_fields"]?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: settings.displayFields

        val fieldKeys = configuredFieldsRaw
            .split(",", "，", ";", "；")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val values = mutableListOf<String>()
        val seenValues = LinkedHashSet<String>()

        // 1. 若显式配置了 displayProp，优先作为主标题
        if (configuredDisplayProp.isNotEmpty()) {
            val v = event.extraData[configuredDisplayProp]?.toString()?.trim()
            if (!v.isNullOrBlank() && seenValues.add(v)) {
                values.add(v)
            }
        }

        // 2. 按顺序提取配置的 displayFields 值（不带 key: 前缀，对齐 CalendarBlock.tsx）
        for (key in fieldKeys) {
            if (key.equals("file.name", ignoreCase = true)) {
                if (fileName.isNotBlank() && seenValues.add(fileName)) {
                    values.add(fileName)
                }
                continue
            }
            val v = event.extraData[key]?.toString()?.trim()
            if (!v.isNullOrBlank() && seenValues.add(v)) {
                values.add(v)
            }
        }

        // 3. 若扫描阶段已有非文件名的 displayText，补充进去
        val scannedDisplay = event.displayText.trim()
        if (values.isEmpty() && scannedDisplay.isNotEmpty() && scannedDisplay != fileName) {
            if (seenValues.add(scannedDisplay)) {
                values.add(scannedDisplay)
            }
        }

        // 4. 兜底：若所有约定字段均缺失，回退到 title 避免卡片空白
        val primaryContent = if (values.isNotEmpty()) {
            values.first()
        } else {
            event.title.ifBlank { scannedDisplay }
        }

        val showExtra = event.extraData["_show_content"]?.toString()?.toBooleanStrictOrNull()
            ?: settings.showContent

        val detailLines = if (showExtra && values.size > 1) {
            values.drop(1)
        } else {
            emptyList()
        }

        val compactInline = if (values.isNotEmpty()) {
            values.take(2).joinToString(" · ")
        } else {
            primaryContent
        }

        return FormattedEventDisplay(
            timeRange = timeRange,
            startTime = startTime,
            primaryContent = primaryContent,
            detailLines = detailLines,
            compactInline = compactInline
        )
    }
}
