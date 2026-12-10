package com.obpartner.app.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import com.obpartner.app.widget.core.WidgetRefreshManager
import com.obpartner.app.calendar.CalendarUtils
import com.obpartner.app.model.AppSettings
import com.obpartner.app.model.BridgeConfig
import com.obpartner.app.model.BridgeSource
import com.obpartner.app.model.CalendarEvent
import com.obpartner.app.model.HabitItem
import com.obpartner.app.model.HabitSchema
import com.obpartner.app.model.TaskItem
import com.obpartner.app.model.TaskSchema
import com.obpartner.app.parser.FrontmatterScanner
import com.obpartner.app.parser.MarkdownEventScanner
import com.obpartner.app.parser.MarkdownTaskScanner
import com.obpartner.app.parser.MarkdownWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Date

/**
 * 本地存储与 Obsidian 插件 Bridge v1.1 联动管理器
 * Storage and Obsidian Bridge v1.1 Interoperability Manager
 */
class StorageManager(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("obpartner_prefs", Context.MODE_PRIVATE)

    data class FileCacheEntry(
        val lastModified: Long,
        val fileSize: Long,
        val sourceSignature: String,
        val events: List<CalendarEvent>,
        val tasks: List<TaskItem>,
        val habits: List<HabitItem>,
        val habitRecord: Pair<String, String>? = null
    )

    companion object {
        @Volatile
        var cachedEvents: List<CalendarEvent>? = null
        @Volatile
        var cachedTasks: List<TaskItem>? = null
        @Volatile
        var cachedHabits: List<HabitItem>? = null
        @Volatile
        var cachedBridgeConfig: BridgeConfig? = null
        @Volatile
        var cachedSettings: AppSettings? = null
        @Volatile
        var lastScanTimestamp: Long = 0L
        @Volatile
        var lastScanSummary: String = ""

        private const val CACHE_VALIDITY_MS = 5 * 60 * 1000L
        private const val MAX_BODY_READ_BYTES = 512L * 1024L

        val fileCache = java.util.concurrent.ConcurrentHashMap<String, FileCacheEntry>()

        fun invalidateCache() {
            cachedEvents = null
            cachedTasks = null
            cachedHabits = null
            cachedBridgeConfig = null
            cachedSettings = null
            lastScanTimestamp = 0L
            fileCache.clear()
        }

        /**
         * 将 SAF `content://.../tree/primary:...` URI 尝试还原为本地物理目录。
         * 当用户已授予所有文件访问权限时，直接走原生 File I/O，扫描速度比 SAF DocumentFile 快 50~100 倍。
         */
        fun resolveSafUriToLocalDir(uriStr: String): File? {
            if (uriStr.isBlank()) return null
            if (!uriStr.startsWith("content://")) {
                val f = File(uriStr)
                return if (f.exists() && f.isDirectory && f.canRead()) f else null
            }
            return try {
                val decoded = Uri.decode(uriStr)
                val primarySubPath = when {
                    decoded.contains("tree/primary:") -> decoded.substringAfter("tree/primary:")
                    decoded.contains("document/primary:") -> decoded.substringAfter("document/primary:")
                    decoded.contains("primary:") -> decoded.substringAfter("primary:")
                    else -> return null
                }.substringBefore("/document/").trim().removePrefix("/").removeSuffix("/")

                val localDir = if (primarySubPath.isBlank()) {
                    File("/storage/emulated/0")
                } else {
                    File("/storage/emulated/0/$primarySubPath")
                }
                if (localDir.exists() && localDir.isDirectory && localDir.canRead()) {
                    // 确认 listFiles 不会因权限缺失返回 null
                    if (localDir.listFiles() != null) localDir else null
                } else null
            } catch (_: Exception) {
                null
            }
        }

        private fun shouldIgnoreDirectory(dirName: String): Boolean {
            val lower = dirName.lowercase()
            return lower == ".obsidian" ||
                    lower == ".git" ||
                    lower == ".trash" ||
                    lower == "node_modules" ||
                    lower == ".smart-env" ||
                    lower == ".canvas" ||
                    lower.startsWith(".trash")
        }
    }

    /**
     * 获取当前生效的 Bridge v1.1 契约配置 (内存优先 -> 磁盘缓存)
     */
    fun getActiveBridgeConfig(): BridgeConfig? {
        cachedBridgeConfig?.let { return it }
        val raw = prefs.getString("bridge_config_json", null) ?: return null
        val parsed = BridgeConfig.parse(raw)
        if (parsed != null) {
            cachedBridgeConfig = parsed
        }
        return parsed
    }

    /**
     * 从 Vault 根目录读取 `.obsidian/obpartner-bridge.json` (优先本地物理路径直读，兜底 SAF)
     */
    fun loadBridgeConfigFromVault(vaultRoot: String): BridgeConfig? {
        if (vaultRoot.isBlank()) return null
        val localDir = resolveSafUriToLocalDir(vaultRoot)
        val jsonText = try {
            if (localDir != null) {
                val bridgeFile = File(File(localDir, ".obsidian"), BridgeConfig.BRIDGE_FILE_NAME)
                if (bridgeFile.exists() && bridgeFile.isFile && bridgeFile.canRead()) {
                    bridgeFile.readText(Charsets.UTF_8)
                } else null
            } else if (vaultRoot.startsWith("content://")) {
                val treeUri = Uri.parse(vaultRoot)
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val obsidianDocId = findChildDocumentId(treeUri, rootDocId, ".obsidian", wantDir = true)
                val bridgeDocId = if (obsidianDocId != null) {
                    findChildDocumentId(treeUri, obsidianDocId, BridgeConfig.BRIDGE_FILE_NAME, wantDir = false)
                } else null
                if (bridgeDocId != null) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, bridgeDocId)
                    context.contentResolver.openInputStream(docUri)?.use { stream ->
                        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    }
                } else null
            } else {
                val bridgeFile = File(File(vaultRoot, ".obsidian"), BridgeConfig.BRIDGE_FILE_NAME)
                if (bridgeFile.exists() && bridgeFile.isFile && bridgeFile.canRead()) {
                    bridgeFile.readText(Charsets.UTF_8)
                } else null
            }
        } catch (_: Exception) {
            null
        }

        if (jsonText.isNullOrBlank()) {
            cachedBridgeConfig = null
            cachedSettings = null
            prefs.edit().remove("bridge_config_json").apply()
            return null
        }

        val parsed = BridgeConfig.parse(jsonText)
        if (parsed != null) {
            cachedBridgeConfig = parsed
            cachedSettings = null
            prefs.edit().putString("bridge_config_json", jsonText).apply()
        }
        return parsed
    }

    /**
     * 将解析出的日程与待办快照持久化到磁盘。
     * 按时间窗口（近 14 天至未来 90 天）优先保留，彻底修复旧版 `take(300)` 截断今天与未来日程的 Bug。
     */
    fun saveDiskSnapshot(events: List<CalendarEvent>, tasks: List<TaskItem>? = null) {
        try {
            val now = System.currentTimeMillis()
            val windowStart = now - 14L * 24 * 3600 * 1000L
            val windowEnd = now + 90L * 24 * 3600 * 1000L

            val priorityEvents = events.filter { it.end >= windowStart && it.start <= windowEnd }
            val otherEvents = events.filter { it.end < windowStart || it.start > windowEnd }
                .sortedBy { kotlin.math.abs(it.start - now) }
            val snapshotEvents = (priorityEvents + otherEvents).take(400).sortedBy { it.start }

            val arr = JSONArray()
            for (ev in snapshotEvents) {
                val obj = JSONObject().apply {
                    put("id", ev.id)
                    put("title", ev.title)
                    put("path", ev.path)
                    put("start", ev.start)
                    put("end", ev.end)
                    put("isAllDay", ev.isAllDay)
                    put("isCrossDay", ev.isCrossDay)
                    put("colorValue", ev.colorValue)
                    put("displayText", ev.displayText)
                    put("vaultRelativePath", ev.vaultRelativePath)
                    if (ev.extraData.isNotEmpty()) {
                        val extraJson = JSONObject()
                        for ((k, v) in ev.extraData) {
                            extraJson.put(k, v.toString())
                        }
                        put("extraData", extraJson)
                    }
                }
                arr.put(obj)
            }
            val editor = prefs.edit().putString("disk_cache_events", arr.toString())

            val tasksToSave = tasks ?: cachedTasks
            if (tasksToSave != null) {
                val sortedTasks = tasksToSave.sortedWith(
                    compareBy<TaskItem> { it.isCompleted }
                        .thenByDescending { it.isOverdue }
                        .thenBy { it.explicitEnd ?: Long.MAX_VALUE }
                ).take(300)
                val tArr = JSONArray()
                for (t in sortedTasks) {
                    val tObj = JSONObject().apply {
                        put("id", t.id)
                        put("name", t.name)
                        put("path", t.path)
                        put("type", t.type)
                        put("status", t.status)
                        put("priority", t.priority)
                        put("isOverdue", t.isOverdue)
                        if (t.explicitStart != null) put("explicitStart", t.explicitStart)
                        if (t.explicitEnd != null) put("explicitEnd", t.explicitEnd)
                        put("vaultRelativePath", t.vaultRelativePath)
                    }
                    tArr.put(tObj)
                }
                editor.putString("disk_cache_tasks", tArr.toString())
            }
            editor.apply()
        } catch (_: Exception) {}
    }

    private fun loadDiskSnapshot(): List<CalendarEvent> {
        try {
            val raw = prefs.getString("disk_cache_events", null) ?: return emptyList()
            val arr = JSONArray(raw)
            val list = mutableListOf<CalendarEvent>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val extraMap = mutableMapOf<String, Any>()
                if (obj.has("extraData")) {
                    val extraObj = obj.getJSONObject("extraData")
                    val keys = extraObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        extraMap[k] = extraObj.optString(k)
                    }
                }
                list.add(
                    CalendarEvent(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        path = obj.optString("path"),
                        start = obj.optLong("start"),
                        end = obj.optLong("end"),
                        isAllDay = obj.optBoolean("isAllDay", false),
                        isCrossDay = obj.optBoolean("isCrossDay", false),
                        colorValue = obj.optString("colorValue", "default"),
                        displayText = obj.optString("displayText", ""),
                        extraData = extraMap,
                        vaultRelativePath = obj.optString("vaultRelativePath", "")
                    )
                )
            }
            return list
        } catch (_: Exception) {
            return emptyList()
        }
    }

    private fun loadDiskTasksSnapshot(): List<TaskItem> {
        try {
            val raw = prefs.getString("disk_cache_tasks", null) ?: return emptyList()
            val arr = JSONArray(raw)
            val list = mutableListOf<TaskItem>()
            val todayCal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val todayMidnight = todayCal.timeInMillis

            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val status = obj.optString("status", "Todo")
                val explicitEnd = if (obj.has("explicitEnd")) obj.optLong("explicitEnd") else null
                val isOverdue = explicitEnd != null && explicitEnd < todayMidnight && !status.equals("Done", ignoreCase = true)
                list.add(
                    TaskItem(
                        id = obj.optString("id"),
                        name = obj.optString("name", obj.optString("title", "")),
                        path = obj.optString("path"),
                        type = obj.optString("type", "Task"),
                        status = status,
                        priority = obj.optString("priority", "P2"),
                        explicitStart = if (obj.has("explicitStart")) obj.optLong("explicitStart") else null,
                        explicitEnd = explicitEnd,
                        isOverdue = isOverdue,
                        vaultRelativePath = obj.optString("vaultRelativePath", "")
                    )
                )
            }
            return list
        } catch (_: Exception) {
            return emptyList()
        }
    }

    fun getCachedVaultFast(): List<CalendarEvent> {
        cachedEvents?.let { return it }
        val disk = loadDiskSnapshot()
        if (disk.isNotEmpty()) {
            cachedEvents = disk
            return disk
        }
        return emptyList()
    }

    fun getCachedTasksFast(): List<TaskItem> {
        cachedTasks?.let { return it }
        val disk = loadDiskTasksSnapshot()
        if (disk.isNotEmpty()) {
            cachedTasks = disk
            return disk
        }
        return emptyList()
    }

    /**
     * 快速增量更新单项任务状态 (兼容本地 File 与 SAF URI，按 Protocol v1.1 联动维护 progress/completed_date/work_log)
     */
    fun updateSingleTaskStatus(taskPath: String, newStatus: String): Boolean {
        val bridge = getActiveBridgeConfig()
        val taskSchema = bridge?.schema?.task ?: TaskSchema()
        val todayStr = CalendarUtils.formatDate(Date())

        val success = MarkdownWriter.updateTaskStatus(
            context = context,
            pathOrUri = taskPath,
            newStatus = newStatus,
            todayStr = todayStr,
            schema = taskSchema
        )

        if (success) {
            val currentTasks = cachedTasks ?: loadDiskTasksSnapshot()
            val updatedTasks = currentTasks.map {
                if (it.path == taskPath) {
                    val isDone = taskSchema.isDoneStatus(newStatus)
                    it.copy(
                        status = if (isDone) "Done" else newStatus,
                        isOverdue = if (isDone) false else it.isOverdue
                    )
                } else it
            }
            cachedTasks = updatedTasks
            fileCache.remove(taskPath)
            saveDiskSnapshot(cachedEvents ?: loadDiskSnapshot(), updatedTasks)
            notifyTasksWidgetsUpdate()
        }
        return success
    }

    /**
     * 习惯打卡 / 取消打卡 (按 Protocol v1.1 `record_note` 或 `work_log` 模式执行，兼容本地与 SAF)
     */
    fun toggleHabitCheckIn(habit: HabitItem, todayStr: String): Boolean {
        val bridge = getActiveBridgeConfig()
        val habitSchema = bridge?.schema?.habit ?: HabitSchema()
        val settings = getSettings()
        val checkIn = !habit.isDoneToday

        val success = MarkdownWriter.toggleHabitCheckIn(
            context = context,
            habitPathOrUri = habit.path,
            habitName = habit.name,
            todayStr = todayStr,
            checkIn = checkIn,
            schema = habitSchema,
            vaultRoot = settings.getEffectiveVaultPath(),
            habitRelativePath = habit.vaultRelativePath
        )

        if (success) {
            val currentHabits = cachedHabits ?: emptyList()
            val updatedHabits = currentHabits.map { item ->
                if (item.path == habit.path) {
                    val nextHistory = if (checkIn) {
                        (item.history + todayStr).distinct().sorted()
                    } else {
                        item.history.filter { it != todayStr }
                    }
                    item.copy(
                        isDoneToday = checkIn,
                        history = nextHistory,
                        streak = MarkdownTaskScanner.calculateStreak(nextHistory, todayStr)
                    )
                } else item
            }
            cachedHabits = updatedHabits
            fileCache.remove(habit.path)
        }
        return success
    }

    fun notifyTasksWidgetsUpdate() {
        WidgetRefreshManager.refreshTasksAsync(context)
    }

    fun getSettings(): AppSettings {
        cachedSettings?.let { return it }
        val raw = AppSettings(
            obsidianVaultName = prefs.getString("obsidian_vault", "") ?: "",
            vaultPath = prefs.getString("vault_path", "") ?: "",
            dataFolders = prefs.getString("data_folders", "") ?: "",
            folderPath = prefs.getString("folder_path", "") ?: "",
            weekStartsOn = prefs.getString("week_starts_on", "monday") ?: "monday",
            defaultStartHour = prefs.getInt("default_start_hour", 8),
            startTimeProp = prefs.getString("start_time_prop", "start_time") ?: "start_time",
            endTimeProp = prefs.getString("end_time_prop", "end_time") ?: "end_time",
            taskStartKey = prefs.getString("task_start_key", "start_date") ?: "start_date",
            taskEndKey = prefs.getString("task_end_key", "due_date") ?: "due_date",
            colorGroupProp = prefs.getString("color_group_prop", "student") ?: "student",
            displayProp = prefs.getString("display_prop", "") ?: "",
            displayFields = prefs.getString("display_fields", "student, 上课位置, 计价") ?: "student, 上课位置, 计价",
            showContent = prefs.getBoolean("show_content", true),
            widgetTheme = prefs.getString("widget_theme", "glass") ?: "glass"
        )

        val bridge = getActiveBridgeConfig()
        val resolved = if (bridge == null) {
            raw
        } else {
            val primaryCalSource = bridge.sources.firstOrNull { it.supportsCalendar() }
            raw.copy(
                obsidianVaultName = bridge.vaultName.ifBlank { raw.obsidianVaultName },
                weekStartsOn = bridge.ui.weekStartsOn.ifBlank { raw.weekStartsOn },
                defaultStartHour = bridge.ui.defaultStartHour,
                startTimeProp = bridge.schema.calendar.startTimeProp.ifBlank { raw.startTimeProp },
                endTimeProp = bridge.schema.calendar.endTimeProp.ifBlank { raw.endTimeProp },
                taskStartKey = bridge.schema.task.startDateProp.ifBlank { raw.taskStartKey },
                taskEndKey = bridge.schema.task.dueDateProp.ifBlank { raw.taskEndKey },
                colorGroupProp = primaryCalSource?.colorGroupProp?.ifBlank { raw.colorGroupProp } ?: raw.colorGroupProp,
                displayProp = primaryCalSource?.displayProp?.ifBlank { raw.displayProp } ?: raw.displayProp,
                displayFields = primaryCalSource?.displayFields?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: raw.displayFields,
                showContent = primaryCalSource?.showContent ?: raw.showContent
            )
        }
        cachedSettings = resolved
        return resolved
    }

    fun getRawLocalSettings(): AppSettings {
        return AppSettings(
            obsidianVaultName = prefs.getString("obsidian_vault", "") ?: "",
            vaultPath = prefs.getString("vault_path", "") ?: "",
            dataFolders = prefs.getString("data_folders", "") ?: "",
            folderPath = prefs.getString("folder_path", "") ?: "",
            weekStartsOn = prefs.getString("week_starts_on", "monday") ?: "monday",
            defaultStartHour = prefs.getInt("default_start_hour", 8),
            startTimeProp = prefs.getString("start_time_prop", "start_time") ?: "start_time",
            endTimeProp = prefs.getString("end_time_prop", "end_time") ?: "end_time",
            taskStartKey = prefs.getString("task_start_key", "start_date") ?: "start_date",
            taskEndKey = prefs.getString("task_end_key", "due_date") ?: "due_date",
            colorGroupProp = prefs.getString("color_group_prop", "student") ?: "student",
            displayProp = prefs.getString("display_prop", "") ?: "",
            displayFields = prefs.getString("display_fields", "student, 上课位置, 计价") ?: "student, 上课位置, 计价",
            showContent = prefs.getBoolean("show_content", true),
            widgetTheme = prefs.getString("widget_theme", "glass") ?: "glass"
        )
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().apply {
            putString("obsidian_vault", settings.obsidianVaultName)
            putString("vault_path", settings.vaultPath)
            putString("data_folders", settings.dataFolders)
            putString("folder_path", settings.folderPath)
            putString("week_starts_on", settings.weekStartsOn)
            putInt("default_start_hour", settings.defaultStartHour)
            putString("start_time_prop", settings.startTimeProp)
            putString("end_time_prop", settings.endTimeProp)
            putString("task_start_key", settings.taskStartKey)
            putString("task_end_key", settings.taskEndKey)
            putString("color_group_prop", settings.colorGroupProp)
            putString("display_prop", settings.displayProp)
            putString("display_fields", settings.displayFields)
            putBoolean("show_content", settings.showContent)
            putString("widget_theme", settings.widgetTheme)
            commit()
        }
        invalidateCache()
    }

    fun saveWidgetThemeOnly(themeId: String) {
        prefs.edit().putString("widget_theme", themeId).commit()
        cachedSettings = null
    }

    fun getCachedVault(forceRefresh: Boolean = false): Triple<List<CalendarEvent>, List<TaskItem>, List<HabitItem>> {
        val now = System.currentTimeMillis()
        val events = cachedEvents
        val tasks = cachedTasks
        val habits = cachedHabits
        if (!forceRefresh && events != null && tasks != null && habits != null && (now - lastScanTimestamp < CACHE_VALIDITY_MS)) {
            return Triple(events, tasks, habits)
        }
        return scanVault()
    }

    /**
     * 规范化极速扫描 Obsidian 库：
     * 1. 优先将 SAF `primary:` URI 映射为本地 File 直读（毫秒级扫描，彻底避免 DocumentFile 逐文件 IPC 卡死）
     * 2. 若无所有文件访问权限而必须走 SAF，使用 DocumentsContract 单次批量查询 Cursor（每目录仅 1 次 IPC）
     * 3. 自动探测 `.obsidian/obpartner-bridge.json` (Protocol v1.1) 并按 `sources[]` 精准扫描
     */
    fun scanVault(): Triple<List<CalendarEvent>, List<TaskItem>, List<HabitItem>> {
        val scanStartMs = System.currentTimeMillis()
        val rawSettings = getRawLocalSettings()
        val vaultRoot = rawSettings.getEffectiveVaultPath()

        val bridge = if (vaultRoot.isNotBlank()) loadBridgeConfigFromVault(vaultRoot) else null
        val settings = getSettings()
        val dataFolderList = settings.getDataFolderList()

        val events = mutableListOf<CalendarEvent>()
        val tasks = mutableListOf<TaskItem>()
        val habits = mutableListOf<HabitItem>()
        val habitRecordsByName = mutableMapOf<String, MutableList<String>>()

        val todayDate = Date()
        val todayStr = CalendarUtils.formatDate(todayDate)
        val cal = Calendar.getInstance().apply {
            time = todayDate
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayMidnight = cal.timeInMillis

        var scannedFilesCount = 0
        var accessModeTag = "未配置目录"
        var diagnosticNote = ""

        if (vaultRoot.isNotBlank()) {
            val useBridgeSources = bridge != null && bridge.sources.isNotEmpty()
            val resolvedLocalRoot = resolveSafUriToLocalDir(vaultRoot)

            if (resolvedLocalRoot != null) {
                accessModeTag = if (vaultRoot.startsWith("content://")) "本地极速通道" else "本地路径"
                try {
                    if (useBridgeSources) {
                        for (source in bridge!!.sources) {
                            val targetPair = if (source.folder.isBlank()) {
                                Pair(resolvedLocalRoot, "")
                            } else {
                                findLocalSubDir(resolvedLocalRoot, source.folder)
                            }
                            if (targetPair != null && targetPair.first.exists() && targetPair.first.isDirectory) {
                                scanLocalDir(
                                    dir = targetPair.first,
                                    vaultRoot = resolvedLocalRoot,
                                    settings = settings,
                                    bridge = bridge,
                                    source = source,
                                    recursive = source.recursive,
                                    todayMidnight = todayMidnight,
                                    todayStr = todayStr,
                                    events = events,
                                    tasks = tasks,
                                    habits = habits,
                                    habitRecordsByName = habitRecordsByName,
                                    fallbackRelativeParent = targetPair.second
                                ) { scannedFilesCount++ }
                            }
                        }
                    } else if (dataFolderList.isNotEmpty()) {
                        var matchedAnySub = false
                        for (folderItem in dataFolderList) {
                            val resolvedSub = resolveSafUriToLocalDir(folderItem)
                            val found = if (resolvedSub != null) {
                                val rel = resolvedSub.relativeToOrNull(resolvedLocalRoot)?.path?.replace("\\", "/")?.removePrefix("/")
                                    ?: extractVaultRelativePath(resolvedSub.absolutePath, settings)
                                Pair(resolvedSub, rel)
                            } else {
                                findLocalSubDir(resolvedLocalRoot, folderItem)
                            }
                            if (found != null && found.first.exists() && found.first.isDirectory) {
                                matchedAnySub = true
                                scanLocalDir(found.first, resolvedLocalRoot, settings, bridge, null, true, todayMidnight, todayStr, events, tasks, habits, habitRecordsByName, fallbackRelativeParent = found.second) {
                                    scannedFilesCount++
                                }
                            }
                        }
                        if (!matchedAnySub) {
                            diagnosticNote = "（未在库中找到子目录：${dataFolderList.joinToString(", ")}）"
                        }
                    } else {
                        scanLocalDir(resolvedLocalRoot, resolvedLocalRoot, settings, bridge, null, true, todayMidnight, todayStr, events, tasks, habits, habitRecordsByName) {
                            scannedFilesCount++
                        }
                    }
                } catch (e: Exception) {
                    diagnosticNote = "（读取异常：${e.message ?: "未知错误"}）"
                }
            } else if (vaultRoot.startsWith("content://")) {
                accessModeTag = "SAF高速通道"
                try {
                    val treeUri = Uri.parse(vaultRoot)
                    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                    if (useBridgeSources) {
                        for (source in bridge!!.sources) {
                            val targetPair = if (source.folder.isBlank()) {
                                Pair(rootDocId, "")
                            } else {
                                findSubDocumentIdFast(treeUri, rootDocId, source.folder)
                            }
                            if (targetPair != null) {
                                scanDocumentTreeFast(
                                    treeUri = treeUri,
                                    parentDocId = targetPair.first,
                                    settings = settings,
                                    bridge = bridge,
                                    source = source,
                                    recursive = source.recursive,
                                    todayMidnight = todayMidnight,
                                    todayStr = todayStr,
                                    events = events,
                                    tasks = tasks,
                                    habits = habits,
                                    habitRecordsByName = habitRecordsByName,
                                    relativeParent = targetPair.second
                                ) { scannedFilesCount++ }
                            }
                        }
                    } else if (dataFolderList.isNotEmpty()) {
                        var matchedAnySub = false
                        for (folderItem in dataFolderList) {
                            val resolvedLocalSub = resolveSafUriToLocalDir(folderItem)
                            if (resolvedLocalSub != null) {
                                matchedAnySub = true
                                val relParent = extractVaultRelativePath(resolvedLocalSub.absolutePath, settings)
                                scanLocalDir(resolvedLocalSub, resolvedLocalSub.parentFile ?: resolvedLocalSub, settings, bridge, null, true, todayMidnight, todayStr, events, tasks, habits, habitRecordsByName, fallbackRelativeParent = relParent) {
                                    scannedFilesCount++
                                }
                                continue
                            }
                            if (folderItem.startsWith("content://")) {
                                try {
                                    val subTreeUri = Uri.parse(folderItem)
                                    val subDocId = DocumentsContract.getTreeDocumentId(subTreeUri)
                                    val subName = Uri.decode(subDocId).substringAfterLast("/").substringAfterLast(":")
                                    matchedAnySub = true
                                    scanDocumentTreeFast(subTreeUri, subDocId, settings, bridge, null, true, todayMidnight, todayStr, events, tasks, habits, habitRecordsByName, subName) {
                                        scannedFilesCount++
                                    }
                                    continue
                                } catch (_: Exception) {}
                            }
                            val relSubPath = if (folderItem.startsWith("/storage/") || folderItem.startsWith("/sdcard/")) {
                                extractVaultRelativePath(folderItem, settings)
                            } else folderItem
                            val found = findSubDocumentIdFast(treeUri, rootDocId, relSubPath)
                            if (found != null) {
                                matchedAnySub = true
                                scanDocumentTreeFast(treeUri, found.first, settings, bridge, null, true, todayMidnight, todayStr, events, tasks, habits, habitRecordsByName, found.second) {
                                    scannedFilesCount++
                                }
                            }
                        }
                        if (!matchedAnySub) {
                            diagnosticNote = "（未找到子目录：${dataFolderList.joinToString(", ")}）"
                        }
                    } else {
                        scanDocumentTreeFast(treeUri, rootDocId, settings, bridge, null, true, todayMidnight, todayStr, events, tasks, habits, habitRecordsByName, "") {
                            scannedFilesCount++
                        }
                    }
                } catch (e: SecurityException) {
                    diagnosticNote = "（SAF 授权已失效，请在设置中重新选取目录或授予所有文件访问权限）"
                } catch (e: Exception) {
                    diagnosticNote = "（SAF 读取失败：${e.message ?: "未知错误"}）"
                }
            } else {
                accessModeTag = "路径不可读"
                diagnosticNote = "（目录不存在或无读取权限，请先授予所有文件访问权限或重新选取）"
            }
        } else {
            accessModeTag = "默认扫描"
            val candidateFolders = listOf(
                "/storage/emulated/0/Documents/Obsidian",
                "/storage/emulated/0/Obsidian",
                "/sdcard/Documents/Obsidian",
                "/sdcard/Obsidian"
            )
            for (fPath in candidateFolders) {
                val dir = File(fPath)
                if (dir.exists() && dir.isDirectory && dir.canRead()) {
                    scanLocalDir(dir, dir, settings, bridge, null, true, todayMidnight, todayStr, events, tasks, habits, habitRecordsByName) {
                        scannedFilesCount++
                    }
                }
            }
        }

        val mergedHabits = habits.distinctBy { it.id }.map { h ->
            val records = habitRecordsByName[h.name] ?: emptyList()
            MarkdownTaskScanner.recomputeHabitWithRecords(h, records, todayStr)
        }

        val distinctEvents = events.distinctBy { "${it.title}_${it.start}_${it.end}_${it.vaultRelativePath}" }.sortedBy { it.start }
        val distinctTasks = tasks.distinctBy { it.id }

        cachedEvents = distinctEvents
        cachedTasks = distinctTasks
        cachedHabits = mergedHabits
        lastScanTimestamp = System.currentTimeMillis()
        saveDiskSnapshot(distinctEvents, distinctTasks)

        val elapsedMs = (System.currentTimeMillis() - scanStartMs).coerceAtLeast(1L)
        val modeLabel = if (bridge != null) {
            "Bridge v${bridge.protocolVersion} · $accessModeTag"
        } else if (dataFolderList.isNotEmpty()) {
            "${dataFolderList.joinToString(", ")} · $accessModeTag"
        } else {
            "整个库 · $accessModeTag"
        }
        lastScanSummary = "扫描完成 [$modeLabel，${elapsedMs}ms]：$scannedFilesCount 篇笔记，${distinctEvents.size} 个日程，${distinctTasks.size} 个待办，${mergedHabits.size} 个习惯$diagnosticNote"

        return Triple(distinctEvents, distinctTasks, mergedHabits)
    }

    private fun processParsedMarkdown(
        path: String,
        fileName: String,
        relPath: String,
        fm: Map<String, Any>,
        body: String,
        settings: AppSettings,
        bridge: BridgeConfig?,
        source: BridgeSource?,
        todayMidnight: Long,
        todayStr: String
    ): FileCacheEntry {
        val fEvents = mutableListOf<CalendarEvent>()
        val fTasks = mutableListOf<TaskItem>()
        val fHabits = mutableListOf<HabitItem>()
        var habitRecord: Pair<String, String>? = null

        val calSchema = bridge?.schema?.calendar
        val taskSchema = bridge?.schema?.task
        val habitSchema = bridge?.schema?.habit ?: HabitSchema()

        if (fm.isNotEmpty() && (source == null || source.supportsHabit())) {
            habitRecord = MarkdownTaskScanner.parseHabitRecord(fileName, fm, habitSchema)
        }

        val passesSourceFilter = source?.matches(fm) ?: true
        if (passesSourceFilter) {
            if (fm.isNotEmpty()) {
                if (source == null || source.supportsCalendar()) {
                    MarkdownEventScanner.parseEvent(
                        filePath = path,
                        fileName = fileName,
                        frontmatter = fm,
                        settings = settings,
                        relativePath = relPath,
                        schema = calSchema,
                        source = source
                    )?.let { fEvents.add(it) }
                }
                if (source == null || source.supportsTask()) {
                    MarkdownTaskScanner.parseTask(
                        filePath = path,
                        fileName = fileName,
                        frontmatter = fm,
                        settings = settings,
                        todayMidnight = todayMidnight,
                        relativePath = relPath,
                        schema = taskSchema
                    )?.let { fTasks.add(it) }
                }
                if (source == null || source.supportsHabit()) {
                    MarkdownTaskScanner.parseHabit(
                        filePath = path,
                        fileName = fileName,
                        frontmatter = fm,
                        todayStr = todayStr,
                        relativePath = relPath,
                        schema = habitSchema
                    )?.let { fHabits.add(it) }
                }
            }
            if (body.isNotBlank() && (source == null || source.supportsCalendar())) {
                val bodyEvents = MarkdownEventScanner.parseBodyEvents(
                    filePath = path,
                    fileName = fileName,
                    bodyContent = body,
                    frontmatter = fm,
                    settings = settings,
                    relativePath = relPath,
                    schema = calSchema
                )
                fEvents.addAll(bodyEvents)
            }
        }

        return FileCacheEntry(
            lastModified = 0L,
            fileSize = 0L,
            sourceSignature = source?.id ?: "default",
            events = fEvents,
            tasks = fTasks,
            habits = fHabits,
            habitRecord = habitRecord
        )
    }

    private fun scanLocalDir(
        dir: File,
        vaultRoot: File,
        settings: AppSettings,
        bridge: BridgeConfig?,
        source: BridgeSource?,
        recursive: Boolean,
        todayMidnight: Long,
        todayStr: String,
        events: MutableList<CalendarEvent>,
        tasks: MutableList<TaskItem>,
        habits: MutableList<HabitItem>,
        habitRecordsByName: MutableMap<String, MutableList<String>>,
        fallbackRelativeParent: String = "",
        onFileScanned: () -> Unit
    ) {
        val fileSequence = if (recursive) {
            dir.walkTopDown().onEnter { d -> !shouldIgnoreDirectory(d.name) }
        } else {
            (dir.listFiles()?.asSequence() ?: emptySequence())
        }

        val sourceSig = "${source?.id ?: "default"}_${bridge?.updatedAt ?: 0L}"
        val needBodyEvents = (bridge?.schema?.calendar?.parseBodyEvents ?: true) && (source == null || source.supportsCalendar())

        fileSequence
            .filter { it.isFile && (it.extension.equals("md", ignoreCase = true) || it.extension.equals("markdown", ignoreCase = true)) }
            .forEach { file ->
                onFileScanned()
                try {
                    val lm = file.lastModified()
                    val sz = file.length()
                    val cacheKey = "${file.absolutePath}::$sourceSig"
                    val cachedEntry = fileCache[cacheKey]
                    if (cachedEntry != null && cachedEntry.lastModified == lm && cachedEntry.fileSize == sz) {
                        events.addAll(cachedEntry.events)
                        tasks.addAll(cachedEntry.tasks)
                        habits.addAll(cachedEntry.habits)
                        cachedEntry.habitRecord?.let { (hName, hDate) ->
                            habitRecordsByName.getOrPut(hName) { mutableListOf() }.add(hDate)
                        }
                        return@forEach
                    }

                    val computedRel = file.relativeToOrNull(vaultRoot)?.path?.replace("\\", "/")?.removePrefix("/")
                    val relPath = if (!computedRel.isNullOrBlank() && !computedRel.startsWith("..")) {
                        computedRel
                    } else if (fallbackRelativeParent.isNotBlank()) {
                        val subRel = file.relativeToOrNull(dir)?.path?.replace("\\", "/")?.removePrefix("/") ?: file.name
                        if (subRel.isBlank() || subRel == file.name) {
                            if (fallbackRelativeParent.endsWith(file.name)) fallbackRelativeParent else "$fallbackRelativeParent/${file.name}"
                        } else {
                            "$fallbackRelativeParent/$subRel"
                        }
                    } else {
                        extractVaultRelativePath(file.absolutePath, settings)
                    }

                    val (fm, body) = if (!needBodyEvents || sz > MAX_BODY_READ_BYTES) {
                        FileInputStream(file).use { stream ->
                            Pair(FrontmatterScanner.scanFrontmatter(stream), "")
                        }
                    } else {
                        FrontmatterScanner.extractFrontmatterAndBody(file.readText())
                    }

                    val entry = processParsedMarkdown(
                        path = file.absolutePath,
                        fileName = file.name,
                        relPath = relPath,
                        fm = fm,
                        body = body,
                        settings = settings,
                        bridge = bridge,
                        source = source,
                        todayMidnight = todayMidnight,
                        todayStr = todayStr
                    ).copy(lastModified = lm, fileSize = sz, sourceSignature = sourceSig)

                    fileCache[cacheKey] = entry
                    events.addAll(entry.events)
                    tasks.addAll(entry.tasks)
                    habits.addAll(entry.habits)
                    entry.habitRecord?.let { (hName, hDate) ->
                        habitRecordsByName.getOrPut(hName) { mutableListOf() }.add(hDate)
                    }
                } catch (_: Exception) {}
            }
    }

    /**
     * 高性能 SAF 扫描：每个目录仅发起 1 次 DocumentsContract.query 批量获取所有子项元数据，
     * 彻底消除 DocumentFile 逐文件 5~6 次 Binder IPC 导致的卡顿与无限加载。
     */
    private fun scanDocumentTreeFast(
        treeUri: Uri,
        parentDocId: String,
        settings: AppSettings,
        bridge: BridgeConfig?,
        source: BridgeSource?,
        recursive: Boolean,
        todayMidnight: Long,
        todayStr: String,
        events: MutableList<CalendarEvent>,
        tasks: MutableList<TaskItem>,
        habits: MutableList<HabitItem>,
        habitRecordsByName: MutableMap<String, MutableList<String>>,
        relativeParent: String,
        onFileScanned: () -> Unit
    ) {
        val sourceSig = "${source?.id ?: "default"}_${bridge?.updatedAt ?: 0L}"
        val needBodyEvents = (bridge?.schema?.calendar?.parseBodyEvents ?: true) && (source == null || source.supportsCalendar())
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE
        )

        val subDirs = mutableListOf<Pair<String, String>>()

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val lmIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

            while (cursor.moveToNext()) {
                val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                val docName = if (nameIdx >= 0) cursor.getString(nameIdx) else continue
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR

                if (isDir) {
                    if (recursive && !shouldIgnoreDirectory(docName)) {
                        val nextRel = if (relativeParent.isBlank()) docName else "$relativeParent/$docName"
                        subDirs.add(Pair(docId, nextRel))
                    }
                } else if (docName.endsWith(".md", ignoreCase = true) || docName.endsWith(".markdown", ignoreCase = true)) {
                    onFileScanned()
                    try {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val path = docUri.toString()
                        val lm = if (lmIdx >= 0) cursor.getLong(lmIdx) else 0L
                        val sz = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                        val cacheKey = "$path::$sourceSig"
                        val cachedEntry = fileCache[cacheKey]
                        if (cachedEntry != null && cachedEntry.lastModified == lm && cachedEntry.fileSize == sz) {
                            events.addAll(cachedEntry.events)
                            tasks.addAll(cachedEntry.tasks)
                            habits.addAll(cachedEntry.habits)
                            cachedEntry.habitRecord?.let { (hName, hDate) ->
                                habitRecordsByName.getOrPut(hName) { mutableListOf() }.add(hDate)
                            }
                            continue
                        }

                        val relPath = if (relativeParent.isBlank()) docName else "$relativeParent/$docName"
                        context.contentResolver.openInputStream(docUri)?.use { stream ->
                            val (fm, body) = if (!needBodyEvents || sz > MAX_BODY_READ_BYTES) {
                                Pair(FrontmatterScanner.scanFrontmatter(stream), "")
                            } else {
                                val text = stream.bufferedReader().use { it.readText() }
                                FrontmatterScanner.extractFrontmatterAndBody(text)
                            }

                            val entry = processParsedMarkdown(
                                path = path,
                                fileName = docName,
                                relPath = relPath,
                                fm = fm,
                                body = body,
                                settings = settings,
                                bridge = bridge,
                                source = source,
                                todayMidnight = todayMidnight,
                                todayStr = todayStr
                            ).copy(lastModified = lm, fileSize = sz, sourceSignature = sourceSig)

                            fileCache[cacheKey] = entry
                            events.addAll(entry.events)
                            tasks.addAll(entry.tasks)
                            habits.addAll(entry.habits)
                            entry.habitRecord?.let { (hName, hDate) ->
                                habitRecordsByName.getOrPut(hName) { mutableListOf() }.add(hDate)
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        }

        for ((subDocId, subRel) in subDirs) {
            scanDocumentTreeFast(
                treeUri = treeUri,
                parentDocId = subDocId,
                settings = settings,
                bridge = bridge,
                source = source,
                recursive = true,
                todayMidnight = todayMidnight,
                todayStr = todayStr,
                events = events,
                tasks = tasks,
                habits = habits,
                habitRecordsByName = habitRecordsByName,
                relativeParent = subRel,
                onFileScanned = onFileScanned
            )
        }
    }

    private fun findChildDocumentId(treeUri: Uri, parentDocId: String, targetName: String, wantDir: Boolean): String? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    if (isDir == wantDir && name.equals(targetName, ignoreCase = true)) {
                        return if (idIdx >= 0) cursor.getString(idIdx) else null
                    }
                }
            }
        } catch (_: Exception) {}
        return null
    }

    private fun findSubDocumentIdFast(treeUri: Uri, rootDocId: String, subPath: String): Pair<String, String>? {
        val cleanSubPath = subPath.replace("\\", "/").trim().removePrefix("/").removeSuffix("/")
        if (cleanSubPath.isBlank()) return Pair(rootDocId, "")

        val parts = cleanSubPath.split("/").map { it.trim() }.filter { it.isNotEmpty() }
        var currentDocId: String? = rootDocId
        for (part in parts) {
            currentDocId = currentDocId?.let { findChildDocumentId(treeUri, it, part, wantDir = true) }
            if (currentDocId == null) break
        }
        if (currentDocId != null) {
            return Pair(currentDocId, cleanSubPath)
        }

        val targetName = parts.last()
        return findSubDocumentIdDeep(treeUri, rootDocId, targetName, currentRelPath = "", maxDepth = 3)
    }

    private fun findSubDocumentIdDeep(
        treeUri: Uri,
        parentDocId: String,
        targetName: String,
        currentRelPath: String,
        maxDepth: Int
    ): Pair<String, String>? {
        if (maxDepth <= 0) return null
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val childDirs = mutableListOf<Pair<String, String>>()
        try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
                    if (mime != DocumentsContract.Document.MIME_TYPE_DIR) continue
                    val fName = if (nameIdx >= 0) cursor.getString(nameIdx) else continue
                    if (shouldIgnoreDirectory(fName)) continue
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val rel = if (currentRelPath.isBlank()) fName else "$currentRelPath/$fName"
                    if (fName.equals(targetName, ignoreCase = true)) {
                        return Pair(docId, rel)
                    }
                    childDirs.add(Pair(docId, rel))
                }
            }
        } catch (_: Exception) {
            return null
        }

        for ((childId, childRel) in childDirs) {
            val found = findSubDocumentIdDeep(treeUri, childId, targetName, childRel, maxDepth - 1)
            if (found != null) return found
        }
        return null
    }

    private fun findLocalSubDir(rootDir: File, folderPath: String): Pair<File, String>? {
        val cleanPath = folderPath.replace("\\", "/").trim()
        if (cleanPath.startsWith("/storage/") || cleanPath.startsWith("/sdcard/") || File(cleanPath).isAbsolute) {
            val f = File(cleanPath)
            if (f.exists() && f.isDirectory) {
                val rel = f.relativeToOrNull(rootDir)?.path?.replace("\\", "/")?.removePrefix("/") ?: f.name
                return Pair(f, rel)
            }
        }

        val cleanRel = cleanPath.removePrefix("/").removeSuffix("/")
        val target = File(rootDir, cleanRel)
        if (target.exists() && target.isDirectory) {
            return Pair(target, cleanRel)
        }

        val targetName = cleanRel.substringAfterLast("/")
        val deepFound = findLocalDirDeep(rootDir, targetName, maxDepth = 3)
        if (deepFound != null) {
            val rel = deepFound.relativeToOrNull(rootDir)?.path?.replace("\\", "/")?.removePrefix("/") ?: deepFound.name
            return Pair(deepFound, rel)
        }

        return null
    }

    private fun findLocalDirDeep(dir: File, targetName: String, maxDepth: Int): File? {
        if (maxDepth <= 0) return null
        val subDirs = dir.listFiles { f -> f.isDirectory && !shouldIgnoreDirectory(f.name) } ?: return null
        for (sub in subDirs) {
            if (sub.name.equals(targetName, ignoreCase = true)) {
                return sub
            }
            val found = findLocalDirDeep(sub, targetName, maxDepth - 1)
            if (found != null) return found
        }
        return null
    }

    /**
     * 生成呼起 Obsidian 并直接打开指定笔记的标准 Intent
     */
    fun createOpenObsidianIntent(filePath: String, relativePathInVault: String? = null): Intent {
        val settings = getSettings()
        var vaultName = settings.obsidianVaultName.trim()
        val cleanPath = filePath.substringBefore("#").trim()

        var targetRelativePath = (relativePathInVault?.trim() ?: "").replace("\\", "/").removePrefix("/")
        if (targetRelativePath.isBlank()) {
            targetRelativePath = extractVaultRelativePath(cleanPath, settings)
        }
        targetRelativePath = targetRelativePath.replace("\\", "/").removePrefix("/")

        if (vaultName.isNotBlank() && targetRelativePath.startsWith("$vaultName/")) {
            targetRelativePath = targetRelativePath.substringAfter("$vaultName/").removePrefix("/")
        }
        if (vaultName.isBlank()) {
            vaultName = guessVaultName(cleanPath, settings)
        }

        val uri = if (vaultName.isNotBlank() && targetRelativePath.isNotBlank()) {
            val encodedVault = URLEncoder.encode(vaultName, StandardCharsets.UTF_8.toString()).replace("+", "%20")
            val encodedFile = URLEncoder.encode(targetRelativePath, StandardCharsets.UTF_8.toString()).replace("+", "%20")
            Uri.parse("obsidian://open?vault=$encodedVault&file=$encodedFile")
        } else if (vaultName.isNotBlank()) {
            val encodedVault = URLEncoder.encode(vaultName, StandardCharsets.UTF_8.toString()).replace("+", "%20")
            Uri.parse("obsidian://open?vault=$encodedVault")
        } else {
            val onlyFileName = File(cleanPath).name
            val encodedFile = URLEncoder.encode(onlyFileName, StandardCharsets.UTF_8.toString()).replace("+", "%20")
            Uri.parse("obsidian://open?file=$encodedFile")
        }

        return try {
            Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } catch (_: Exception) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(cleanPath), "text/markdown")
                setPackage("md.obsidian")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    /**
     * 生成 Protocol v1.1 插件增强唤醒 Intent (obsidian://obpartner?action=...)
     */
    fun createBridgeActionIntent(
        action: String,
        extraParams: Map<String, String> = emptyMap()
    ): Intent {
        val vaultName = getSettings().obsidianVaultName.trim()
        val builder = Uri.Builder()
            .scheme("obsidian")
            .authority("obpartner")
            .appendQueryParameter("action", action)
        if (vaultName.isNotBlank()) {
            builder.appendQueryParameter("vault", vaultName)
        }
        for ((k, v) in extraParams) {
            if (v.isNotBlank()) builder.appendQueryParameter(k, v)
        }
        return Intent(Intent.ACTION_VIEW, builder.build()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun extractVaultRelativePath(cleanPath: String, settings: AppSettings): String {
        val vaultRoot = settings.getEffectiveVaultPath()
        val vaultName = settings.obsidianVaultName.trim()

        if (cleanPath.startsWith("content://")) {
            val decoded = Uri.decode(cleanPath)
            if (vaultName.isNotBlank() && decoded.contains("$vaultName/")) {
                return decoded.substringAfter("$vaultName/").removePrefix("/")
            }
            if (decoded.contains("Obsidian/")) {
                val afterObsidian = decoded.substringAfter("Obsidian/")
                return afterObsidian.substringAfter("/").removePrefix("/")
            }
            return Uri.parse(cleanPath).lastPathSegment?.substringAfterLast(":")?.substringAfterLast("/") ?: File(cleanPath).name
        }

        if (vaultRoot.isNotBlank() && cleanPath.startsWith(vaultRoot)) {
            return cleanPath.removePrefix(vaultRoot).removePrefix("/")
        }
        val resolvedRoot = resolveSafUriToLocalDir(vaultRoot)
        if (resolvedRoot != null && cleanPath.startsWith(resolvedRoot.absolutePath)) {
            return cleanPath.removePrefix(resolvedRoot.absolutePath).removePrefix("/")
        }
        if (vaultName.isNotBlank() && cleanPath.contains("/$vaultName/")) {
            return cleanPath.substringAfter("/$vaultName/").removePrefix("/")
        }

        val fileObj = File(cleanPath)
        var curr = fileObj.parentFile
        while (curr != null && curr.name.isNotBlank()) {
            if (File(curr, ".obsidian").exists()) {
                return fileObj.relativeToOrNull(curr)?.path?.replace("\\", "/")?.removePrefix("/") ?: fileObj.name
            }
            curr = curr.parentFile
        }

        return fileObj.name
    }

    private fun guessVaultName(cleanPath: String, settings: AppSettings): String {
        val vaultRoot = settings.getEffectiveVaultPath()
        if (vaultRoot.isNotBlank()) {
            return if (vaultRoot.startsWith("content://")) {
                val decoded = Uri.decode(vaultRoot)
                decoded.substringAfterLast("/").substringAfterLast(":")
            } else {
                File(vaultRoot).name
            }
        }
        val fileObj = File(cleanPath)
        var curr = fileObj.parentFile
        while (curr != null && curr.name.isNotBlank()) {
            if (File(curr, ".obsidian").exists()) {
                return curr.name
            }
            curr = curr.parentFile
        }
        return ""
    }
}
