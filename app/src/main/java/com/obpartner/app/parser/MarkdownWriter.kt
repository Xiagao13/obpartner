package com.obpartner.app.parser

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.obpartner.app.model.BridgeConfig
import com.obpartner.app.model.HabitSchema
import com.obpartner.app.model.TaskSchema
import java.io.File

/**
 * Markdown 安全回写器 (对齐 Protocol v1.1)
 * - 同时支持本地 File 与 SAF content:// URI 读写
 * - 完整保留原文件 LF/CRLF 换行符与正文内容
 * - 任务三态联动维护 status / progress / completed_date / work_log
 * - 习惯打卡支持 record_note（独立记录笔记）与 work_log（多行 YAML / 行内数组）双模式
 * - 支持向 .obsidian/obpartner-inbox.jsonl 追加写入事件
 */
object MarkdownWriter {

    /**
     * 更新任务状态（协议 v1.1 三态联动：Done / Doing / Todo）
     */
    fun updateTaskStatus(
        context: Context,
        pathOrUri: String,
        newStatus: String,
        todayStr: String,
        schema: TaskSchema = TaskSchema()
    ): Boolean {
        val rawContent = readText(context, pathOrUri) ?: return false
        val updated = transformTaskFrontmatter(rawContent, newStatus, todayStr, schema) ?: return false
        return writeText(context, pathOrUri, updated)
    }

    /**
     * 兼容旧签名的重载方法
     */
    fun updateTaskStatus(file: File, newStatus: String): Boolean {
        if (!file.exists() || !file.canWrite()) return false
        val todayStr = com.obpartner.app.calendar.CalendarUtils.formatDate(java.util.Date())
        val updated = transformTaskFrontmatter(file.readText(), newStatus, todayStr, TaskSchema()) ?: return false
        file.writeText(updated)
        return true
    }

    /**
     * 习惯打卡 / 取消打卡（支持 Protocol v1.1 `record_note` 与 `work_log` 双模式，兼容本地与 SAF）
     */
    fun toggleHabitCheckIn(
        context: Context,
        habitPathOrUri: String,
        habitName: String,
        todayStr: String,
        checkIn: Boolean,
        schema: HabitSchema = HabitSchema(),
        vaultRoot: String = "",
        habitRelativePath: String = ""
    ): Boolean {
        return if (schema.mode == "record_note") {
            toggleHabitRecordNote(
                context = context,
                habitPathOrUri = habitPathOrUri,
                habitName = habitName,
                todayStr = todayStr,
                checkIn = checkIn,
                schema = schema,
                vaultRoot = vaultRoot,
                habitRelativePath = habitRelativePath
            )
        } else {
            val rawContent = readText(context, habitPathOrUri) ?: return false
            val updated = transformWorkLogFrontmatter(
                content = rawContent,
                propKey = schema.workLogProp,
                todayStr = todayStr,
                add = checkIn,
                format = schema.workLogFormat
            ) ?: return false
            writeText(context, habitPathOrUri, updated)
        }
    }

    /**
     * 兼容旧签名的重载方法
     */
    fun checkInHabit(file: File, todayStr: String): Boolean {
        if (!file.exists() || !file.canWrite()) return false
        val updated = transformWorkLogFrontmatter(file.readText(), "work_log", todayStr, add = true, format = "yaml_list")
            ?: return false
        file.writeText(updated)
        return true
    }

    /**
     * 追加一条 JSON 事件到 `.obsidian/obpartner-inbox.jsonl`
     */
    fun appendInboxEvent(context: Context, vaultRoot: String, jsonLine: String): Boolean {
        if (vaultRoot.isBlank() || jsonLine.isBlank()) return false
        val cleanLine = jsonLine.replace("\r", "").replace("\n", "") + "\n"
        return try {
            if (vaultRoot.startsWith("content://")) {
                val rootDoc = DocumentFile.fromTreeUri(context, Uri.parse(vaultRoot)) ?: return false
                val obsidianDir = rootDoc.findFile(".obsidian") ?: rootDoc.createDirectory(".obsidian") ?: return false
                val inboxDoc = obsidianDir.findFile(BridgeConfig.INBOX_FILE_NAME)
                    ?: obsidianDir.createFile("application/octet-stream", BridgeConfig.INBOX_FILE_NAME)
                    ?: return false
                context.contentResolver.openOutputStream(inboxDoc.uri, "wa")?.use { out ->
                    out.write(cleanLine.toByteArray(Charsets.UTF_8))
                }
                true
            } else {
                val obsidianDir = File(vaultRoot, ".obsidian")
                if (!obsidianDir.exists()) obsidianDir.mkdirs()
                val inboxFile = File(obsidianDir, BridgeConfig.INBOX_FILE_NAME)
                inboxFile.appendText(cleanLine, Charsets.UTF_8)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    // ================= 内部 Frontmatter 精准变换逻辑 =================

    private fun transformTaskFrontmatter(
        content: String,
        newStatus: String,
        todayStr: String,
        schema: TaskSchema
    ): String? {
        val lineSep = if (content.contains("\r\n")) "\r\n" else "\n"
        val normalized = content.replace("\r\n", "\n")
        if (!normalized.startsWith("---\n")) return null
        val closingIdx = normalized.indexOf("\n---", startIndex = 3)
        if (closingIdx == -1) return null

        var fmBody = normalized.substring(4, closingIdx)
        val rest = normalized.substring(closingIdx) // 以 "\n---" 开头

        val isDone = schema.isDoneStatus(newStatus)
        val isDoing = newStatus.equals(schema.doingValue, ignoreCase = true)

        // 1. status
        fmBody = setScalarProperty(fmBody, schema.statusProp, newStatus)

        // 2. progress
        if (isDone) {
            fmBody = setScalarProperty(fmBody, schema.progressProp, "100")
        } else if (isDoing) {
            val currentProgress = extractScalarProperty(fmBody, schema.progressProp)?.toIntOrNull() ?: 0
            if (currentProgress < 10) {
                fmBody = setScalarProperty(fmBody, schema.progressProp, "10")
            }
        } else {
            fmBody = setScalarProperty(fmBody, schema.progressProp, "0")
        }

        // 3. completed_date
        if (isDone) {
            fmBody = setScalarProperty(fmBody, schema.completedDateProp, todayStr)
        } else {
            fmBody = setScalarProperty(fmBody, schema.completedDateProp, "")
        }

        // 4. work_log
        fmBody = updateWorkLogInFmBody(
            fmBody = fmBody,
            propKey = schema.workLogProp,
            todayStr = todayStr,
            add = isDone || isDoing,
            format = "yaml_list"
        )

        val rebuilt = "---\n$fmBody$rest"
        return if (lineSep == "\r\n") rebuilt.replace("\n", "\r\n") else rebuilt
    }

    private fun transformWorkLogFrontmatter(
        content: String,
        propKey: String,
        todayStr: String,
        add: Boolean,
        format: String
    ): String? {
        val lineSep = if (content.contains("\r\n")) "\r\n" else "\n"
        val normalized = content.replace("\r\n", "\n")
        if (!normalized.startsWith("---\n")) return null
        val closingIdx = normalized.indexOf("\n---", startIndex = 3)
        if (closingIdx == -1) return null

        val fmBody = normalized.substring(4, closingIdx)
        val rest = normalized.substring(closingIdx)

        val updatedFm = updateWorkLogInFmBody(fmBody, propKey, todayStr, add, format)
        val rebuilt = "---\n$updatedFm$rest"
        return if (lineSep == "\r\n") rebuilt.replace("\n", "\r\n") else rebuilt
    }

    private fun extractScalarProperty(fmBody: String, key: String): String? {
        val regex = Regex("(?m)^${Regex.escape(key)}:\\s*(.*)$")
        return regex.find(fmBody)?.groupValues?.getOrNull(1)?.trim()?.trim('"', '\'')
    }

    private fun setScalarProperty(fmBody: String, key: String, value: String): String {
        val regex = Regex("(?m)^${Regex.escape(key)}:\\s*.*$")
        val replacement = if (value.isBlank()) "$key:" else "$key: $value"
        return if (regex.containsMatchIn(fmBody)) {
            fmBody.replace(regex, Regex.escapeReplacement(replacement))
        } else {
            if (fmBody.isBlank()) replacement else "$fmBody\n$replacement"
        }
    }

    private fun updateWorkLogInFmBody(
        fmBody: String,
        propKey: String,
        todayStr: String,
        add: Boolean,
        format: String
    ): String {
        val lines = fmBody.split("\n").toMutableList()
        val keyPrefix = "$propKey:"
        val keyIndex = lines.indexOfFirst { it.trimStart().startsWith(keyPrefix) && !it.startsWith(" ") && !it.startsWith("\t") }

        val existingDates = mutableListOf<String>()
        var blockEndIndex = keyIndex

        if (keyIndex != -1) {
            val inlineRest = lines[keyIndex].substringAfter(keyPrefix).trim()
            if (inlineRest.startsWith("[") && inlineRest.endsWith("]")) {
                inlineRest.removePrefix("[").removeSuffix("]")
                    .split(",")
                    .map { it.trim().trim('"', '\'') }
                    .filter { it.isNotEmpty() }
                    .forEach { existingDates.add(it) }
            } else {
                var i = keyIndex + 1
                while (i < lines.size) {
                    val l = lines[i]
                    val trimmed = l.trim()
                    if ((l.startsWith(" ") || l.startsWith("\t")) && trimmed.startsWith("- ")) {
                        val item = trimmed.removePrefix("- ").trim().trim('"', '\'')
                        if (item.isNotEmpty()) existingDates.add(item)
                        blockEndIndex = i
                        i++
                    } else if (trimmed.isEmpty()) {
                        break
                    } else {
                        break
                    }
                }
            }
        }

        val updatedDates = existingDates.toMutableSet()
        if (add) updatedDates.add(todayStr) else updatedDates.remove(todayStr)
        val sortedDates = updatedDates.sorted()

        val replacementLines = if (format == "inline_array") {
            val joined = sortedDates.joinToString(", ") { "\"$it\"" }
            listOf("$propKey: [$joined]")
        } else {
            if (sortedDates.isEmpty()) {
                listOf("$propKey: []")
            } else {
                listOf("$propKey:") + sortedDates.map { "  - $it" }
            }
        }

        if (keyIndex != -1) {
            for (idx in blockEndIndex downTo keyIndex) {
                lines.removeAt(idx)
            }
            lines.addAll(keyIndex, replacementLines)
        } else if (add) {
            lines.addAll(replacementLines)
        }

        return lines.joinToString("\n")
    }

    // ================= HabitRecord 独立记录笔记读写 =================

    private fun toggleHabitRecordNote(
        context: Context,
        habitPathOrUri: String,
        habitName: String,
        todayStr: String,
        checkIn: Boolean,
        schema: HabitSchema,
        vaultRoot: String,
        habitRelativePath: String
    ): Boolean {
        val recordFileName = schema.recordFileNamePattern
            .replace("{habitName}", habitName)
            .replace("{date}", todayStr)
            .let { if (it.endsWith(".md")) it else "$it.md" }

        val recordContent = buildString {
            append("---\n")
            append("type: ${schema.recordTypeValue}\n")
            append("${schema.recordParentProp}: [[$habitName]]\n")
            append("${schema.recordDateProp}: $todayStr\n")
            append("---\n")
            append("✅ $todayStr 打卡记录：$habitName\n")
        }

        return try {
            if (!habitPathOrUri.startsWith("content://")) {
                val habitFile = File(habitPathOrUri)
                val parentDir = habitFile.parentFile ?: return false
                val subDir = if (schema.recordSubfolder.isNotBlank()) File(parentDir, schema.recordSubfolder) else parentDir
                val targetFile = File(subDir, recordFileName)
                if (checkIn) {
                    if (!subDir.exists()) subDir.mkdirs()
                    targetFile.writeText(recordContent, Charsets.UTF_8)
                    true
                } else {
                    if (targetFile.exists()) targetFile.delete() else true
                }
            } else if (vaultRoot.startsWith("content://")) {
                val rootDoc = DocumentFile.fromTreeUri(context, Uri.parse(vaultRoot)) ?: return false
                val relParent = habitRelativePath.replace("\\", "/").substringBeforeLast("/", "")
                var currentDir: DocumentFile = rootDoc
                if (relParent.isNotBlank()) {
                    for (seg in relParent.split("/").filter { it.isNotBlank() }) {
                        val next = currentDir.findFile(seg) ?: if (checkIn) currentDir.createDirectory(seg) else null
                        if (next == null || !next.isDirectory) return false
                        currentDir = next
                    }
                }
                if (schema.recordSubfolder.isNotBlank()) {
                    for (seg in schema.recordSubfolder.split("/").filter { it.isNotBlank() }) {
                        val next = currentDir.findFile(seg) ?: if (checkIn) currentDir.createDirectory(seg) else null
                        if (next == null || !next.isDirectory) return false
                        currentDir = next
                    }
                }
                val existing = currentDir.findFile(recordFileName)
                if (checkIn) {
                    val doc = existing ?: currentDir.createFile("text/markdown", recordFileName.removeSuffix(".md")) ?: return false
                    context.contentResolver.openOutputStream(doc.uri, "wt")?.use { out ->
                        out.write(recordContent.toByteArray(Charsets.UTF_8))
                    }
                    true
                } else {
                    existing?.delete() ?: true
                }
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    // ================= 本地 & SAF 统一文本读写 =================

    private fun readText(context: Context, pathOrUri: String): String? {
        return try {
            if (pathOrUri.startsWith("content://")) {
                context.contentResolver.openInputStream(Uri.parse(pathOrUri))?.use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
            } else {
                val file = File(pathOrUri)
                if (file.exists() && file.canRead()) file.readText(Charsets.UTF_8) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeText(context: Context, pathOrUri: String, content: String): Boolean {
        return try {
            if (pathOrUri.startsWith("content://")) {
                context.contentResolver.openOutputStream(Uri.parse(pathOrUri), "wt")?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
                true
            } else {
                val file = File(pathOrUri)
                if (file.exists() && file.canWrite()) {
                    file.writeText(content, Charsets.UTF_8)
                    true
                } else {
                    false
                }
            }
        } catch (_: Exception) {
            false
        }
    }
}
