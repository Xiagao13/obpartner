package com.obpartner.app.calendar

import com.obpartner.app.model.AppSettings
import com.obpartner.app.model.CalendarEvent
import java.util.Date

/**
 * 统一的日程展示内容格式化器（App 内日/周/月视图与桌面小组件共用）
 * 核心规则：默认不展示笔记文件名，仅展示时间与用户约定的展示字段（displayProp / displayFields）。
 * 仅当事件属于正文行内日程，或所有约定字段均无值时，才回退到 event.title 避免空白卡片。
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

        val values = mutableListOf<Pair<String, String>>()
        val seenValues = LinkedHashSet<String>()

        // 1. 优先读取显式指定的 displayProp（如 student）
        if (configuredDisplayProp.isNotEmpty()) {
            val v = event.extraData[configuredDisplayProp]?.toString()?.trim()
            if (!v.isNullOrBlank() && seenValues.add(v)) {
                values.add(configuredDisplayProp to v)
            }
        }

        // 2. 读取配置的 displayFields（默认 student, 上课位置, 计价）
        for (key in fieldKeys) {
            // 默认不把 file.name 当成展示字段，除非用户显式写了 file.name
            if (key.equals("file.name", ignoreCase = true)) {
                if (fileName.isNotBlank() && seenValues.add(fileName)) {
                    values.add(key to fileName)
                }
                continue
            }
            val v = event.extraData[key]?.toString()?.trim()
            if (!v.isNullOrBlank() && seenValues.add(v)) {
                values.add(key to v)
            }
        }

        // 3. 若 displayText 在扫描阶段已被 Bridge 显式解析为非文件名内容，则纳入
        val scannedDisplay = event.displayText.trim()
        if (values.isEmpty() && scannedDisplay.isNotEmpty() && scannedDisplay != fileName) {
            if (seenValues.add(scannedDisplay)) {
                values.add("" to scannedDisplay)
            }
        }

        // 4. 组装主内容与详情行（若所有约定字段均缺失，仅在最后兜底回退到 title 防止空白）
        val primaryContent = if (values.isNotEmpty()) {
            values.first().second
        } else {
            event.title.ifBlank { scannedDisplay }
        }

        val showExtra = event.extraData["_show_content"]?.toString()?.toBooleanStrictOrNull()
            ?: settings.showContent

        val detailLines = if (showExtra && values.size > 1) {
            values.drop(1).map { (k, v) ->
                if (k.isNotEmpty()) "$k: $v" else v
            }
        } else {
            emptyList()
        }

        val compactInline = if (values.isNotEmpty()) {
            values.take(2).joinToString(" · ") { it.second }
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
