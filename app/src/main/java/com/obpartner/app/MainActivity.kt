package com.obpartner.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import com.obpartner.app.data.StorageManager
import com.obpartner.app.model.CalendarEvent
import com.obpartner.app.model.HabitItem
import com.obpartner.app.model.TaskItem
import com.obpartner.app.notification.NotificationHelper
import com.obpartner.app.ui.calendar.DayViewScreen
import com.obpartner.app.ui.calendar.MonthViewScreen
import com.obpartner.app.ui.calendar.WeekViewScreen
import com.obpartner.app.ui.settings.SettingsScreen
import com.obpartner.app.ui.tasks.TodayTasksScreen
import com.obpartner.app.ui.theme.OBpartnerTheme
import com.obpartner.app.widget.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 主界面 Activity
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            OBpartnerTheme {
                MainAppScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val storageManager = remember { StorageManager(context) }
    val notificationHelper = remember { NotificationHelper(context) }
    val coroutineScope = rememberCoroutineScope()

    var settings by remember { mutableStateOf(storageManager.getSettings()) }
    var bridgeConfig by remember { mutableStateOf(storageManager.getActiveBridgeConfig()) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0: 日历, 1: 待办, 2: 设置
    var calendarSubView by remember {
        mutableStateOf(bridgeConfig?.ui?.defaultCalendarView?.ifBlank { "week" } ?: "week")
    }

    var events by remember { mutableStateOf(storageManager.getCachedVaultFast()) }
    var tasks by remember { mutableStateOf(storageManager.getCachedTasksFast()) }
    var habits by remember { mutableStateOf<List<HabitItem>>(StorageManager.cachedHabits ?: emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var scanSummary by remember { mutableStateOf(StorageManager.lastScanSummary) }
    var scanJob by remember { mutableStateOf<Job?>(null) }

    fun refreshData(showFeedback: Boolean = false) {
        scanJob?.cancel()
        scanJob = coroutineScope.launch {
            isLoading = true
            try {
                val (e, t, h) = withContext(Dispatchers.IO) {
                    storageManager.scanVault()
                }
                val latestBridge = storageManager.getActiveBridgeConfig()
                settings = storageManager.getSettings()
                bridgeConfig = latestBridge
                events = e
                tasks = t
                habits = h
                scanSummary = StorageManager.lastScanSummary

                if (showFeedback && scanSummary.isNotBlank()) {
                    Toast.makeText(context, scanSummary, Toast.LENGTH_SHORT).show()
                }

                // 自动为未来日程注册闹钟提醒 (遵循 Bridge v1.1 通知开关与提前分钟数)
                if (latestBridge?.notifications?.enabled != false) {
                    val advanceMinutes = latestBridge?.notifications?.advanceMinutes ?: 0
                    withContext(Dispatchers.IO) {
                        e.forEach { event ->
                            try {
                                notificationHelper.scheduleEventAlarm(event, advanceMinutes)
                            } catch (_: Exception) {}
                        }
                    }
                }

                // 同步刷新桌面微件展示最新数据
                withContext(Dispatchers.IO) {
                    try { CalendarWidget3x2().updateAll(context) } catch (_: Exception) {}
                    try { CalendarWidget2x3().updateAll(context) } catch (_: Exception) {}
                    try { CalendarWidget2x2().updateAll(context) } catch (_: Exception) {}
                    try { TodayTasksWidget3x2().updateAll(context) } catch (_: Exception) {}
                    try { TodayTasksWidget2x2().updateAll(context) } catch (_: Exception) {}
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errText = "扫描异常：${e.message ?: "请检查存储权限与目录配置"}"
                StorageManager.lastScanSummary = errText
                scanSummary = errText
                if (showFeedback) {
                    Toast.makeText(context, errText, Toast.LENGTH_LONG).show()
                }
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshData(showFeedback = false)
    }

    val openEventInObsidian: (CalendarEvent) -> Unit = { ev ->
        try {
            val intent = storageManager.createOpenObsidianIntent(ev.path, ev.vaultRelativePath)
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (selectedTab == 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = calendarSubView == "day",
                                onClick = { calendarSubView = "day" },
                                label = { Text("日", fontSize = 12.sp) }
                            )
                            FilterChip(
                                selected = calendarSubView == "week",
                                onClick = { calendarSubView = "week" },
                                label = { Text("周", fontSize = 12.sp) }
                            )
                            FilterChip(
                                selected = calendarSubView == "month",
                                onClick = { calendarSubView = "month" },
                                label = { Text("月", fontSize = 12.sp) }
                            )
                        }
                    } else if (selectedTab == 1) {
                        Text("今日待办", fontSize = 18.sp)
                    } else {
                        Text("系统设置", fontSize = 18.sp)
                    }
                },
                actions = {
                    IconButton(onClick = { refreshData(showFeedback = true) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新扫描")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                    label = { Text("日历") },
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Default.List, contentDescription = null) },
                    label = { Text("待办") },
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("设置") },
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 }
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            when (selectedTab) {
                0 -> {
                    when (calendarSubView) {
                        "day" -> DayViewScreen(
                            events = events,
                            settings = settings,
                            onEventClick = openEventInObsidian
                        )
                        "week" -> WeekViewScreen(
                            events = events,
                            settings = settings,
                            onEventClick = openEventInObsidian
                        )
                        "month" -> MonthViewScreen(
                            events = events,
                            settings = settings,
                            onEventClick = openEventInObsidian
                        )
                    }
                }
                1 -> {
                    TodayTasksScreen(
                        tasks = tasks,
                        habits = habits,
                        onTaskUpdated = {
                            tasks = storageManager.getCachedTasksFast()
                            habits = StorageManager.cachedHabits ?: habits
                        }
                    )
                }
                2 -> {
                    SettingsScreen(
                        scanSummary = scanSummary,
                        isScanning = isLoading,
                        onSettingsSaved = {
                            settings = storageManager.getSettings()
                            bridgeConfig = storageManager.getActiveBridgeConfig()
                            refreshData(showFeedback = true)
                        }
                    )
                }
            }
        }
    }
}
