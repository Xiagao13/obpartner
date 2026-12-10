# OBpartner ↔ Obsidian 插件通信协议规范 (v1.0 草案)

本文档声明 **OBpartner (Android 辅助客户端)** 与 **Obsidian 插件 (如 Freepace)** 之间的本地优先（Local-First）通信形式。双方不依赖云端服务器，完全通过 **Vault 共享文件** 与 **Obsidian URI 协议** 完成配置同步、数据读取、安全回写与页面唤醒。

---

## 一、三层通信架构总览

| 通道 | 方向 | 载体 | 职责 |
| :--- | :--- | :--- | :--- |
| **1. 配置契约通道** | 插件 → OBpartner | `.obsidian/obpartner-bridge.json` | 插件导出库名、扫描目录、字段映射、配色表与视图偏好；OBpartner 只读消费，实现手机端零手工配置 |
| **2. 数据读写通道** | 双向 | Vault `.md` 文件 + 可选索引/收件箱 | OBpartner 按契约增量扫描 `.md`；手机端状态变更按规范回写 Frontmatter，复杂新建可走收件箱队列 |
| **3. 即时唤醒通道** | OBpartner → 插件 | `obsidian://open` / `obsidian://obpartner` | 从手机桌面微件、通知栏或 App 内一键跳回 Obsidian 对应笔记、指定行号或插件新建弹窗 |

---

## 二、通道 1：配置契约文件（`.obsidian/obpartner-bridge.json`）

Obsidian 插件在设置变更或启动时，自动向 Vault 根目录写入 `.obsidian/obpartner-bridge.json`。OBpartner 扫描时优先读取该文件（不再硬编码猜测插件私有 `data.json`）。

### 标准 JSON 结构

```json
{
  "protocolVersion": "1.0",
  "sourcePlugin": "freepace",
  "updatedAt": 1765334400000,
  "vault": {
    "name": "MyVault"
  },
  "sources": [
    {
      "id": "courses",
      "label": "课程日程",
      "folder": "01_Daily/日历",
      "recursive": true,
      "types": ["calendar"],
      "colorGroupProp": "student",
      "displayProp": "student",
      "displayFields": ["上课位置", "计价", "计费课时"],
      "showContent": true,
      "notify": true
    },
    {
      "id": "tasks",
      "label": "待办与习惯",
      "folder": "02_Tasks",
      "recursive": true,
      "types": ["task", "habit"],
      "notify": false
    }
  ],
  "schema": {
    "calendar": {
      "startTimeProp": "start_time",
      "endTimeProp": "end_time",
      "durationProp": "计费课时",
      "defaultDurationMinutes": 60,
      "parseBodyEvents": true,
      "bodySectionKeywords": ["日程", "安排", "schedule", "课程"]
    },
    "task": {
      "typeProp": "type",
      "allowedTypes": ["Task", "Project", "Event", "Idea"],
      "startDateProp": "start_date",
      "dueDateProp": "due_date",
      "statusProp": "status",
      "doneValues": ["Done", "已完成"],
      "todoValue": "Todo",
      "priorityProp": "priority"
    },
    "habit": {
      "typeValue": "Habit",
      "workLogProp": "work_log",
      "workLogFormat": "yaml_list"
    }
  },
  "ui": {
    "weekStartsOn": "monday",
    "defaultStartHour": 8,
    "defaultCalendarView": "week",
    "colorMap": {
      "数学": "#7C4DFF",
      "英语": "#10B981"
    }
  },
  "notifications": {
    "enabled": true,
    "advanceMinutes": 15
  }
}
```

### 字段约定说明
- **`protocolVersion`**：语义化主次版本号（如 `"1.0"`），OBpartner 对未知字段做宽容忽略，保证向前兼容。
- **`sources`**：支持多数据源 Profile，留空数组则扫描整个 Vault；每个目录可独立覆盖 `displayFields`、`colorGroupProp` 与 `notify`。
- **`schema.habit.workLogFormat`**：明确声明写回格式为 `"yaml_list"`（多行 `- "2026-12-10"`）还是 `"inline_array"`（`["2026-12-10"]`），防止双端格式冲突。
- **`ui.colorMap`**：可选固定颜色表，命中时双端严格同色，未命中时再走 `stringToColor` 哈希兜底。

---

## 三、通道 2：数据读取与安全回写规范

### 1. 读取策略（含可选轻量索引）
- **基础模式（直接扫描）**：OBpartner 根据 `sources` 和 `schema` 增量扫描 `.md`（对比 `lastModified + fileSize`），并跳过 `.obsidian`、`.git`、`.trash`。
- **加速模式（可选扩展 `.obsidian/obpartner-index.json`）**：当 Vault 笔记数超过 1000 篇时，Obsidian 插件可顺手导出近 60 天日程与未完成待办的轻量 JSON 索引，OBpartner 微件直接读取，冷启动耗时可压到 10ms 内。

### 2. 回写策略（手机端 → Vault）
- **简单状态回写（就地更新 Frontmatter）**：
  - 适用场景：任务完成/取消、习惯当日打卡。
  - 约束：必须保持原文件换行符（LF/CRLF）和正文内容 100% 不变；SAF 模式下通过 `ContentResolver` 安全写回；严格按 `schema` 中声明的键名与数组格式写入。
- **复杂操作回写（可选收件箱 `.obsidian/obpartner-inbox.jsonl`）**：
  - 适用场景：手机端快捷新建日程/待办（避免手机端硬拼复杂的 Obsidian/Templater 笔记模板）。
  - 格式：每行一条 JSON 事件（Append-Only，天然减少同步冲突）：
    ```json
    {"id":"req_1765334401","action":"create_task","title":"准备周报","dueDate":"2026-12-11","priority":"P1","createdAt":1765334401000}
    ```
  - 消费方式：Obsidian 插件监听该文件，按插件自身模板生成正式 `.md` 笔记后清理已处理行。

---

## 四、通道 3：URI 即时唤醒协议（OBpartner → Obsidian）

1. **基础打开（无需插件注册，100% 兜底可用）**：
   ```text
   obsidian://open?vault=<urlEncodedVaultName>&file=<urlEncodedRelativePath>
   ```
   - `file` 必须为相对 Vault 根目录的正斜杠路径（如 `01_Daily/日历/示例.md`），不带前导 `/` 和设备绝对路径。

2. **插件增强动作（需插件调用 `registerObsidianProtocolHandler("obpartner", ...)`）**：
   - 精准跳转指定行（适合日记正文日程）：
     ```text
     obsidian://obpartner?action=open&vault=<vault>&file=<relPath>&line=<lineNumber>
     ```
   - 从桌面微件一键呼起插件新建弹窗：
     ```text
     obsidian://obpartner?action=create&vault=<vault>&type=event&date=2026-12-10
     ```

---

## 五、优先级与冲突处理约定

1. **配置优先级**：用户手动覆盖（手机端特有项，如微件主题、透明度） > `.obsidian/obpartner-bridge.json`（插件同步项） > OBpartner 内置默认值。
2. **文件同步冲突防护**：
   - OBpartner **绝不修改** `.obsidian/obpartner-bridge.json`（单向只读）。
   - OBpartner 修改 `.md` 前检查文件最新内容，仅替换 Frontmatter 目标行，避免覆盖桌面端刚同步过来的正文。
