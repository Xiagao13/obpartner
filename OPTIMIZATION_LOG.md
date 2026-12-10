# OBpartner 问题记录与优化路线图

> 记录日期：2026-12-10

---

## 一、已确认核心问题

### 问题 1：界面体验（UI/UX）与插件配置体系待进化
- **应用内主题割裂**：`WeekViewScreen.kt`、`DayViewScreen.kt`、`MonthViewScreen.kt` 中日程卡片颜色硬编码 `isDark = true`，时间文字硬编码 `Color.White`，在系统浅色模式下与 Material 3 动态主题割裂。
- **日历导航与交互不完整**：
  - 顶栏缺少当前年月标题与一键「回到今天」按钮；日视图与月视图缺少与周视图一致的 `HorizontalPager` 左右横滑手势。
  - 月视图未渲染跨天事件长条；周视图手机竖屏 7 列并排在日程重叠时文字过小，缺少 3 日视图与时间轴缩放。
  - 点击日程存在**重复触发跳转 Obsidian** 的 Bug（视图内部与 `MainActivity.kt` 回调各调用了一次 `startActivity`），且缺少轻量详情 BottomSheet 预览层。
- **插件配置门槛高、未与 Freepace 自动联动**：
  - `SettingsScreen.kt` 为 500+ 行单页长表单，需手工输入 10+ 个路径与 Frontmatter 键名；`StorageManager.kt` 忽略了 `.obsidian` 目录，未读取 `.obsidian/plugins/freepace/data.json` 实现一键同步。
  - `AppSettings.kt` 与 `MarkdownTaskScanner.kt` 硬编码了个人向默认字段（`student`、`上课位置`、`计价`）及固定的任务类型/状态，缺少插件预设模板、字段自动发现（下拉点选）以及按目录区分卡片模板的 Profile 机制。

### 问题 2：桌面微件日/周/月切换大多数时候失灵
- **根因 A — `PendingIntent` 碰撞覆盖（`CalendarWidget.kt`）**：
  - `createSetViewIntent` 对「周」和「月」共用同一个 `ACTION_SET_VIEW`，`createSelectDayIntent` 对周条 7 天与月历 42 格共用同一个 `ACTION_SELECT_DAY`，均只靠 `putExtra` 区分。
  - Android `Intent.filterEquals()` 忽略 `extras`，导致后渲染按钮的 `PendingIntent` 覆写前面按钮的参数（点「周」发出的仍是 `"month"`，点任意日期发出的都是最后一个格子）。
- **根因 B — Glance 1.1.0 会话保活导致不触发重组**：
  - `CalendarWidget2x3` / `CalendarWidget3x2` 在 `provideContent {}` 外部读取 `SharedPreferences`。Glance 1.1.0 的 `AppWidgetSession` 存活约 45 秒，期间调用 `updateAll()` 不会重跑 `provideGlance()` 顶部代码，导致点击后界面无变化；仅在会话超时销毁后偶尔生效一次。
- **叠加问题**：顶栏切换器缺少「日」入口；按钮热区偏小（约 `22dp`）；多微件共用 `global_` 全局键互相牵连；`CalendarActionReceiver.onReceive` 串行全量刷新 3 类微件且冷启动空缓存时会同步触发 `scanVault()`，易触发广播 10 秒超时。
- **根治方案**：改用 Glance 官方 `PreferencesGlanceStateDefinition` + `currentState<Preferences>()`（在 `provideContent` 内订阅状态）+ `updateAppWidgetState`；动作统一用 `actionRunCallback` 或为广播 `Intent` 绑定唯一 `data` URI；补齐「日/周/月」三态并放大热区至 `32~36dp`。

---

## 二、深度排查发现的其他高价值优化空间

### 1. SAF 模式下待办勾选与习惯打卡失效 + 回写兼容性隐患
- **SAF 写入失效**：`StorageManager.updateSingleTaskStatus()` 与 `TodayTasksScreen.kt` 习惯打卡均直接构造 `File(path)` 判断 `file.exists()`。当用户通过 SAF 选择目录时，`path` 为 `content://` URI，`File.exists()` 恒为 `false`，导致勾选待办和打卡静默失败。应补充 `ContentResolver.openOutputStream(uri)` 写入分支。
- **YAML 语法与换行符兼容**：`MarkdownWriter.kt` 中 `checkInHabit` 仅匹配行内数组 `work_log: [...]`，无法识别 Obsidian 常见的多行 YAML 列表格式；`updateTaskStatus` 使用 `\n---` 替换，遇到 Windows 同步过来的 `\r\n`（CRLF）文件会匹配失败。

### 2. 磁盘缓存截断 Bug 与后台自动同步缺失
- **前 300 条截断会丢弃今天与未来日程**：`StorageManager.saveDiskSnapshot()` 对已按 `start` 升序排列的 `events` 执行 `events.take(300)` 存入 `SharedPreferences`。当库内历史日程超过 300 条时，**快照里全是过期旧日程，今天和未来的日程会被截断丢失**，导致桌面微件重启后显示为空。应按“近 7 天至未来 60 天”窗口过滤，或直接启用已引入的 **Room 数据库**替代 `SharedPreferences` 大 JSON。
- **缺少后台增量同步**：依赖里已引入 `WorkManager`，但 `OBpartnerApp.kt` 尚未注册周期性后台任务。外部同步（Qsync / Syncthing / Obsidian Sync）更新笔记后，微件和闹钟不会自动刷新。

### 3. 闹钟与系统通知系统的 3 处可靠性缺陷
- **手机重启后闹钟全部丢失**：`AndroidManifest.xml` 为 `AlarmReceiver` 注册了 `BOOT_COMPLETED`，但 `AlarmReceiver.onReceive()` 未处理开机广播，重启后所有未来提醒失效。
- **同文件多日程闹钟互相覆盖**：`NotificationHelper.scheduleEventAlarm()` 与 `notify()` 使用 `event.path.hashCode()` 作为 `requestCode` 和通知 ID。当一篇日记正文包含多条日程时，后一条会覆盖前一条的闹钟，应改为 `event.id.hashCode()`。
- **Android 13+ 通知权限未动态申请**：`targetSdk = 35`，但代码未请求 `POST_NOTIFICATIONS` 运行时权限，新装设备默认拦截通知；且缺少提前提醒时间配置与旧闹钟取消逻辑。

### 4. 解析精度与 APK 体积优化
- **正文日程误识别与大文件内存开销**：`StorageManager` 目前对每篇 `.md` 全文 `readText()`；且 `MarkdownEventScanner.parseBodyEvents()` 中的 `rangePattern` 在非日程区块（甚至代码块、引用块）只要命中 `HH:mm-HH:mm` 就会误抓为日程，应支持按开关启用正文扫描并跳过代码块。
- **清理冗余依赖与开启代码压缩**：`app/build.gradle.kts` 引入了未使用的 `material-icons-extended`、`Room`、`Navigation Compose` 且未开启 `isMinifyEnabled = true`，导致 APK 体积高达 ~19.3 MB；清理未用依赖并启用 R8 后包体可缩减 60% 以上。

---

## 三、推荐迭代优先级

| 优先级 | 任务内容 |
| :--- | :--- |
| **P0** | 修复桌面微件日/周/月切换失灵（`PreferencesGlanceStateDefinition` + 消除 `PendingIntent` 碰撞）；修复 `take(300)` 截断未来日程；修复日历点击重复跳转 |
| **P1** | 修复 SAF 模式下待办勾选/习惯打卡回写；补齐 `BOOT_COMPLETED` 重建闹钟 + `event.id.hashCode()` + `POST_NOTIFICATIONS` 权限；实现读取 `.obsidian/plugins/freepace/data.json` 一键同步 |
| **P2** | 重构分组式设置页与字段自动发现；适配浅色/深色主题与日历「今」按钮/横滑手势/详情 BottomSheet；接入 `WorkManager` 后台定时增量同步 |
| **P3** | 多目录独立 Profile 规则；App 内快捷新建写回 Markdown；清理 `material-icons-extended` 等冗余依赖并开启 R8 瘦身 |
