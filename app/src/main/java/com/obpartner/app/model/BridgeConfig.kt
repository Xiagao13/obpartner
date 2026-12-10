package com.obpartner.app.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * OBpartner ↔ Obsidian 插件通信协议配置模型 (Protocol v1.1)
 * 对应 Vault 根目录下的 `.obsidian/obpartner-bridge.json`
 */
data class BridgeConfig(
    val protocolVersion: String = "1.1",
    val sourcePlugin: String = "freepace",
    val sourceCanvases: List<String> = emptyList(),
    val updatedAt: Long = 0L,
    val vaultName: String = "",
    val sources: List<BridgeSource> = emptyList(),
    val schema: BridgeSchema = BridgeSchema(),
    val ui: BridgeUiConfig = BridgeUiConfig(),
    val notifications: BridgeNotificationConfig = BridgeNotificationConfig()
) {
    companion object {
        const val BRIDGE_FILE_NAME = "obpartner-bridge.json"
        const val INBOX_FILE_NAME = "obpartner-inbox.jsonl"

        fun parse(jsonText: String): BridgeConfig? {
            if (jsonText.isBlank()) return null
            return try {
                val root = JSONObject(jsonText)
                val vaultObj = root.optJSONObject("vault")
                val sourcesArr = root.optJSONArray("sources")
                val schemaObj = root.optJSONObject("schema")
                val uiObj = root.optJSONObject("ui")
                val notifObj = root.optJSONObject("notifications")

                BridgeConfig(
                    protocolVersion = root.optString("protocolVersion", "1.1"),
                    sourcePlugin = root.optString("sourcePlugin", "freepace"),
                    sourceCanvases = parseStringList(root.optJSONArray("sourceCanvases")),
                    updatedAt = root.optLong("updatedAt", 0L),
                    vaultName = vaultObj?.optString("name", "") ?: "",
                    sources = parseSources(sourcesArr),
                    schema = parseSchema(schemaObj),
                    ui = parseUi(uiObj),
                    notifications = parseNotifications(notifObj)
                )
            } catch (_: Exception) {
                null
            }
        }

        private fun parseStringList(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty()) list.add(item)
            }
            return list
        }

        private fun parseSources(arr: JSONArray?): List<BridgeSource> {
            if (arr == null) return emptyList()
            val list = mutableListOf<BridgeSource>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val filtersArr = obj.optJSONArray("filters")
                val filters = mutableListOf<BridgeFilter>()
                if (filtersArr != null) {
                    for (j in 0 until filtersArr.length()) {
                        val fObj = filtersArr.optJSONObject(j) ?: continue
                        filters.add(
                            BridgeFilter(
                                property = fObj.optString("property", "").trim(),
                                operator = fObj.optString("operator", "eq").trim().lowercase(),
                                value = if (fObj.isNull("value")) "" else fObj.optString("value", ""),
                                enabled = fObj.optBoolean("enabled", true)
                            )
                        )
                    }
                }
                val rawFolder = obj.optString("folder", "").replace("\\", "/").trim().removePrefix("/").removeSuffix("/")
                list.add(
                    BridgeSource(
                        id = obj.optString("id", "source_$i"),
                        label = obj.optString("label", rawFolder.ifBlank { "默认源" }),
                        folder = rawFolder,
                        recursive = obj.optBoolean("recursive", true),
                        types = parseStringList(obj.optJSONArray("types")).map { it.lowercase() }.ifEmpty { listOf("calendar", "task", "habit") },
                        newNoteFolder = obj.optString("newNoteFolder", rawFolder),
                        colorGroupProp = obj.optString("colorGroupProp", ""),
                        displayProp = obj.optString("displayProp", ""),
                        displayFields = parseStringList(obj.optJSONArray("displayFields")),
                        contentHeading = obj.optString("contentHeading", ""),
                        showContent = obj.optBoolean("showContent", true),
                        excludeTags = parseStringList(obj.optJSONArray("excludeTags")).map { it.removePrefix("#").lowercase() },
                        filterLogic = obj.optString("filterLogic", "and").lowercase(),
                        filters = filters,
                        notify = obj.optBoolean("notify", true)
                    )
                )
            }
            return list
        }

        private fun parseSchema(obj: JSONObject?): BridgeSchema {
            if (obj == null) return BridgeSchema()
            val calObj = obj.optJSONObject("calendar")
            val taskObj = obj.optJSONObject("task")
            val habitObj = obj.optJSONObject("habit")

            val calendar = if (calObj != null) {
                CalendarSchema(
                    startTimeProp = calObj.optString("startTimeProp", "start_time"),
                    endTimeProp = calObj.optString("endTimeProp", "end_time"),
                    defaultDurationMinutes = calObj.optInt("defaultDurationMinutes", 60).coerceAtLeast(15),
                    allDayThresholdHours = calObj.optInt("allDayThresholdHours", 20).coerceAtLeast(1),
                    durationProp = if (calObj.isNull("durationProp")) "" else calObj.optString("durationProp", ""),
                    parseBodyEvents = calObj.optBoolean("parseBodyEvents", false),
                    bodySectionKeywords = parseStringList(calObj.optJSONArray("bodySectionKeywords"))
                )
            } else CalendarSchema()

            val task = if (taskObj != null) {
                TaskSchema(
                    typeProp = taskObj.optString("typeProp", "type"),
                    allowedTypes = parseStringList(taskObj.optJSONArray("allowedTypes")).ifEmpty {
                        listOf("Project", "Event", "Idea", "Task")
                    },
                    startDateProp = taskObj.optString("startDateProp", "start_date"),
                    dueDateProp = taskObj.optString("dueDateProp", "due_date"),
                    eventStartDateProp = taskObj.optString("eventStartDateProp", "event_date"),
                    eventEndDateProp = taskObj.optString("eventEndDateProp", "end_date"),
                    statusProp = taskObj.optString("statusProp", "status"),
                    todoValue = taskObj.optString("todoValue", "Todo"),
                    doingValue = taskObj.optString("doingValue", "Doing"),
                    doneValues = parseStringList(taskObj.optJSONArray("doneValues")).ifEmpty { listOf("Done") },
                    priorityProp = taskObj.optString("priorityProp", "priority"),
                    progressProp = taskObj.optString("progressProp", "progress"),
                    completedDateProp = taskObj.optString("completedDateProp", "completed_date"),
                    workLogProp = taskObj.optString("workLogProp", "work_log"),
                    parentProp = taskObj.optString("parentProp", "parent")
                )
            } else TaskSchema()

            val habit = if (habitObj != null) {
                HabitSchema(
                    typeValue = habitObj.optString("typeValue", "Habit"),
                    mode = habitObj.optString("mode", "record_note").lowercase(),
                    recordTypeValue = habitObj.optString("recordTypeValue", "HabitRecord"),
                    recordSubfolder = habitObj.optString("recordSubfolder", "习惯打卡按天记录"),
                    recordFileNamePattern = habitObj.optString("recordFileNamePattern", "{habitName}-{date}.md"),
                    recordParentProp = habitObj.optString("recordParentProp", "parent"),
                    recordDateProp = habitObj.optString("recordDateProp", "date"),
                    workLogProp = habitObj.optString("workLogProp", "work_log"),
                    workLogFormat = habitObj.optString("workLogFormat", "yaml_list").lowercase()
                )
            } else HabitSchema()

            return BridgeSchema(calendar = calendar, task = task, habit = habit)
        }

        private fun parseUi(obj: JSONObject?): BridgeUiConfig {
            if (obj == null) return BridgeUiConfig()
            val colorMap = mutableMapOf<String, String>()
            val cmObj = obj.optJSONObject("colorMap")
            if (cmObj != null) {
                val keys = cmObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = cmObj.optString(k, "").trim()
                    if (k.isNotBlank() && v.isNotBlank()) {
                        colorMap[k] = v
                    }
                }
            }
            return BridgeUiConfig(
                weekStartsOn = obj.optString("weekStartsOn", "monday"),
                defaultStartHour = obj.optInt("defaultStartHour", 8).coerceIn(0, 23),
                defaultCalendarView = obj.optString("defaultCalendarView", "week"),
                colorMap = colorMap
            )
        }

        private fun parseNotifications(obj: JSONObject?): BridgeNotificationConfig {
            if (obj == null) return BridgeNotificationConfig()
            return BridgeNotificationConfig(
                enabled = obj.optBoolean("enabled", true),
                advanceMinutes = obj.optInt("advanceMinutes", 15).coerceAtLeast(0)
            )
        }
    }
}

data class BridgeSource(
    val id: String = "default",
    val label: String = "",
    val folder: String = "",
    val recursive: Boolean = true,
    val types: List<String> = listOf("calendar", "task", "habit"),
    val newNoteFolder: String = "",
    val colorGroupProp: String = "",
    val displayProp: String = "",
    val displayFields: List<String> = emptyList(),
    val contentHeading: String = "",
    val showContent: Boolean = true,
    val excludeTags: List<String> = emptyList(),
    val filterLogic: String = "and",
    val filters: List<BridgeFilter> = emptyList(),
    val notify: Boolean = true
) {
    fun supportsCalendar(): Boolean = types.contains("calendar")
    fun supportsTask(): Boolean = types.contains("task")
    fun supportsHabit(): Boolean = types.contains("habit")

    /**
     * 判断笔记 Frontmatter 是否通过当前数据源的 excludeTags 与 filters 筛选
     */
    fun matches(frontmatter: Map<String, Any>): Boolean {
        if (excludeTags.isNotEmpty()) {
            val rawTags = frontmatter["tags"] ?: frontmatter["tag"]
            val noteTags = when (rawTags) {
                is List<*> -> rawTags.mapNotNull { it?.toString()?.removePrefix("#")?.trim()?.lowercase() }
                is String -> rawTags.split(",", " ").map { it.removePrefix("#").trim().lowercase() }.filter { it.isNotEmpty() }
                else -> emptyList()
            }
            if (noteTags.any { it in excludeTags }) return false
        }

        val activeFilters = filters.filter { it.enabled && it.property.isNotBlank() }
        if (activeFilters.isEmpty()) return true

        val results = activeFilters.map { filter -> evaluateFilter(filter, frontmatter) }
        return if (filterLogic == "or") results.any { it } else results.all { it }
    }

    private fun evaluateFilter(filter: BridgeFilter, frontmatter: Map<String, Any>): Boolean {
        val rawVal = frontmatter[filter.property]
        val strVal = when (rawVal) {
            null -> ""
            is List<*> -> rawVal.joinToString(",") { it?.toString() ?: "" }
            else -> rawVal.toString().trim()
        }
        val exists = rawVal != null && strVal.isNotBlank()
        val target = filter.value.trim()

        return when (filter.operator) {
            "exists" -> exists
            "not_exists" -> !exists
            "eq" -> strVal.equals(target, ignoreCase = true)
            "neq" -> !strVal.equals(target, ignoreCase = true)
            "contains" -> strVal.contains(target, ignoreCase = true)
            "not_contains" -> !strVal.contains(target, ignoreCase = true)
            "gt", "gte", "lt", "lte" -> {
                val n1 = strVal.toDoubleOrNull()
                val n2 = target.toDoubleOrNull()
                if (n1 != null && n2 != null) {
                    when (filter.operator) {
                        "gt" -> n1 > n2
                        "gte" -> n1 >= n2
                        "lt" -> n1 < n2
                        else -> n1 <= n2
                    }
                } else {
                    val cmp = strVal.compareTo(target)
                    when (filter.operator) {
                        "gt" -> cmp > 0
                        "gte" -> cmp >= 0
                        "lt" -> cmp < 0
                        else -> cmp <= 0
                    }
                }
            }
            else -> true
        }
    }
}

data class BridgeFilter(
    val property: String,
    val operator: String,
    val value: String = "",
    val enabled: Boolean = true
)

data class BridgeSchema(
    val calendar: CalendarSchema = CalendarSchema(),
    val task: TaskSchema = TaskSchema(),
    val habit: HabitSchema = HabitSchema()
)

data class CalendarSchema(
    val startTimeProp: String = "start_time",
    val endTimeProp: String = "end_time",
    val defaultDurationMinutes: Int = 60,
    val allDayThresholdHours: Int = 20,
    val durationProp: String = "",
    val parseBodyEvents: Boolean = false,
    val bodySectionKeywords: List<String> = emptyList()
)

data class TaskSchema(
    val typeProp: String = "type",
    val allowedTypes: List<String> = listOf("Project", "Event", "Idea", "Task"),
    val startDateProp: String = "start_date",
    val dueDateProp: String = "due_date",
    val eventStartDateProp: String = "event_date",
    val eventEndDateProp: String = "end_date",
    val statusProp: String = "status",
    val todoValue: String = "Todo",
    val doingValue: String = "Doing",
    val doneValues: List<String> = listOf("Done"),
    val priorityProp: String = "priority",
    val progressProp: String = "progress",
    val completedDateProp: String = "completed_date",
    val workLogProp: String = "work_log",
    val parentProp: String = "parent"
) {
    fun isDoneStatus(status: String): Boolean = doneValues.any { it.equals(status, ignoreCase = true) }
}

data class HabitSchema(
    val typeValue: String = "Habit",
    val mode: String = "record_note",
    val recordTypeValue: String = "HabitRecord",
    val recordSubfolder: String = "习惯打卡按天记录",
    val recordFileNamePattern: String = "{habitName}-{date}.md",
    val recordParentProp: String = "parent",
    val recordDateProp: String = "date",
    val workLogProp: String = "work_log",
    val workLogFormat: String = "yaml_list"
)

data class BridgeUiConfig(
    val weekStartsOn: String = "monday",
    val defaultStartHour: Int = 8,
    val defaultCalendarView: String = "week",
    val colorMap: Map<String, String> = emptyMap()
)

data class BridgeNotificationConfig(
    val enabled: Boolean = true,
    val advanceMinutes: Int = 15
)
