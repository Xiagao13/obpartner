package com.obpartner.app.calendar

import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * 颜色生成与主题感知工具类 (1:1 复刻 Freepace stringToColor 算法 + 12 套精选桌面微件美学主题)
 */
object ColorUtils {

    fun stringToColor(
        str: String,
        isDark: Boolean = true,
        mode: String = "bg",
        colorMap: Map<String, String> = emptyMap()
    ): Color {
        if (str.isBlank() || str.equals("default", ignoreCase = true)) {
            return when (mode) {
                "text" -> if (isDark) Color(0xFFECEFF1) else Color(0xFF263238)
                "border" -> if (isDark) Color(0x70FFFFFF) else Color(0x55000000)
                else -> if (isDark) Color(0xFF2E2F45) else Color(0xFFEDE7F6)
            }
        }

        val resolvedInput = colorMap[str]?.takeIf { it.isNotBlank() } ?: str

        if (resolvedInput.startsWith("#") && (resolvedInput.length == 7 || resolvedInput.length == 9)) {
            try {
                val parsed = Color(android.graphics.Color.parseColor(resolvedInput))
                return when (mode) {
                    "text" -> if (isDark) Color(
                        red = (parsed.red * 0.40f + 0.60f).coerceIn(0f, 1f),
                        green = (parsed.green * 0.40f + 0.60f).coerceIn(0f, 1f),
                        blue = (parsed.blue * 0.40f + 0.60f).coerceIn(0f, 1f),
                        alpha = 1f
                    ) else Color(
                        red = (parsed.red * 0.58f).coerceIn(0f, 1f),
                        green = (parsed.green * 0.58f).coerceIn(0f, 1f),
                        blue = (parsed.blue * 0.58f).coerceIn(0f, 1f),
                        alpha = 1f
                    )
                    "border" -> parsed
                    else -> parsed.copy(alpha = if (isDark) 0.28f else 0.16f)
                }
            } catch (_: Exception) {
            }
        }

        var hash = 0
        for (ch in str) {
            hash = ch.code + ((hash shl 5) - hash)
        }
        val h = (abs(hash) % 360).toFloat()

        return when (mode) {
            "text" -> {
                val s = 0.68f
                val l = if (isDark) 0.88f else 0.30f
                hslToColor(h, s, l)
            }
            "border" -> {
                val s = 0.62f
                val l = if (isDark) 0.58f else 0.46f
                hslToColor(h, s, l)
            }
            else -> {
                val s = 0.58f
                val l = if (isDark) 0.22f else 0.92f
                hslToColor(h, s, l)
            }
        }
    }

    private fun hslToColor(h: Float, s: Float, l: Float): Color {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f

        val (rPrime, gPrime, bPrime) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        return Color(
            red = (rPrime + m).coerceIn(0f, 1f),
            green = (gPrime + m).coerceIn(0f, 1f),
            blue = (bPrime + m).coerceIn(0f, 1f),
            alpha = 1f
        )
    }

    /**
     * 12 套精选桌面微件视觉风格（参考 Apple Calendar / Notion Calendar / Fantastical / Swiss / Nothing / Linear）
     */
    fun allWidgetThemes(): List<WidgetThemeConfig> = listOf(
        getWidgetTheme("glass"),
        getWidgetTheme("transparent"),
        getWidgetTheme("minimal_light"),
        getWidgetTheme("paper"),
        getWidgetTheme("swiss"),
        getWidgetTheme("morandi"),
        getWidgetTheme("midnight"),
        getWidgetTheme("nothing"),
        getWidgetTheme("dark"),
        getWidgetTheme("forest"),
        getWidgetTheme("sunset"),
        getWidgetTheme("amoled")
    )

    fun getWidgetTheme(themeName: String?): WidgetThemeConfig {
        return when (themeName?.lowercase()) {
            "transparent" -> WidgetThemeConfig(
                id = "transparent",
                name = "无界全透",
                subtitle = "轻纱浮字 · 融于壁纸",
                isDark = true,
                widgetBg = Color(0x36080C16),
                cardBg = Color(0x4A182238),
                pillBg = Color(0x42FFFFFF),
                headerText = Color(0xFFFFFFFF),
                subText = Color(0xFFD8E1F0),
                dateNumText = Color(0xFFFFFFFF),
                accent = Color(0xFF60A5FA),
                highlight = Color(0xFF34D399),
                nowLineColor = Color(0xFFFF453A),
                glassBorder = Color(0x30FFFFFF),
                dividerColor = Color(0x28FFFFFF),
                gridLineColor = Color(0x20FFFFFF),
                todayColumnBg = Color(0x1660A5FA),
                outerRadiusDp = 20
            )
            "minimal_light" -> WidgetThemeConfig(
                id = "minimal_light",
                name = "苹果瓷白",
                subtitle = "iOS 原生 · 经典红标",
                isDark = false,
                widgetBg = Color(0xEBFFFFFF),
                cardBg = Color(0xFFF3F4F6),
                pillBg = Color(0xFFECEEF2),
                headerText = Color(0xFF111827),
                subText = Color(0xFF6B7280),
                dateNumText = Color(0xFF111827),
                accent = Color(0xFFFF3B30),
                highlight = Color(0xFF007AFF),
                nowLineColor = Color(0xFFFF3B30),
                glassBorder = Color(0x45D1D5DB),
                dividerColor = Color(0x18000000),
                gridLineColor = Color(0x12000000),
                todayColumnBg = Color(0x0AFF3B30),
                outerRadiusDp = 22
            )
            "paper" -> WidgetThemeConfig(
                id = "paper",
                name = "手账米纸",
                subtitle = "Moleskine 暖纸 · 护眼",
                isDark = false,
                widgetBg = Color(0xF2FAF6EE),
                cardBg = Color(0xFFF1E9DA),
                pillBg = Color(0xFFEBE1CE),
                headerText = Color(0xFF2B2218),
                subText = Color(0xFF7D6E5B),
                dateNumText = Color(0xFF2B2218),
                accent = Color(0xFFC86432),
                highlight = Color(0xFF3C7A57),
                nowLineColor = Color(0xFFC86432),
                glassBorder = Color(0x50C8B89E),
                dividerColor = Color(0x205A4A36),
                gridLineColor = Color(0x165A4A36),
                todayColumnBg = Color(0x10C86432),
                outerRadiusDp = 18
            )
            "swiss" -> WidgetThemeConfig(
                id = "swiss",
                name = "瑞士包豪斯",
                subtitle = "极简红黑 · 建筑网格",
                isDark = false,
                widgetBg = Color(0xF7F7F7F5),
                cardBg = Color(0xFFECECE8),
                pillBg = Color(0xFFE5E5E0),
                headerText = Color(0xFF111111),
                subText = Color(0xFF666660),
                dateNumText = Color(0xFF111111),
                accent = Color(0xFFE12D1C),
                highlight = Color(0xFF111111),
                nowLineColor = Color(0xFFE12D1C),
                glassBorder = Color(0x38000000),
                dividerColor = Color(0x22000000),
                gridLineColor = Color(0x18000000),
                todayColumnBg = Color(0x0CE12D1C),
                outerRadiusDp = 14
            )
            "morandi" -> WidgetThemeConfig(
                id = "morandi",
                name = "莫兰迪雾蓝",
                subtitle = "低饱和灰蓝 · 温柔耐看",
                isDark = false,
                widgetBg = Color(0xEBEDF2F5),
                cardBg = Color(0xFFE0E8EE),
                pillBg = Color(0xFFD7E1E8),
                headerText = Color(0xFF263440),
                subText = Color(0xFF647787),
                dateNumText = Color(0xFF263440),
                accent = Color(0xFF5B7C99),
                highlight = Color(0xFFB5726D),
                nowLineColor = Color(0xFFB5726D),
                glassBorder = Color(0x55B8C8D4),
                dividerColor = Color(0x1C263440),
                gridLineColor = Color(0x14263440),
                todayColumnBg = Color(0x125B7C99),
                outerRadiusDp = 20
            )
            "light" -> WidgetThemeConfig(
                id = "light",
                name = "晨曦透白",
                subtitle = "浅灰磨砂 · 靛蓝高亮",
                isDark = false,
                widgetBg = Color(0xD9F8FAFC),
                cardBg = Color(0xE6EEF2F6),
                pillBg = Color(0xFFE2E8F0),
                headerText = Color(0xFF0F172A),
                subText = Color(0xFF64748B),
                dateNumText = Color(0xFF1E293B),
                accent = Color(0xFF6366F1),
                highlight = Color(0xFF0D9488),
                nowLineColor = Color(0xFFEF4444),
                glassBorder = Color(0x45CBD5E1),
                dividerColor = Color(0x1C000000),
                gridLineColor = Color(0x12000000),
                todayColumnBg = Color(0x0E6366F1),
                outerRadiusDp = 20
            )
            "midnight" -> WidgetThemeConfig(
                id = "midnight",
                name = "Linear 午夜",
                subtitle = "深海靛蓝 · 冰蓝电光",
                isDark = true,
                widgetBg = Color(0xDC0B1324),
                cardBg = Color(0x70162440),
                pillBg = Color(0x2838BDF8),
                headerText = Color(0xFFF0F6FF),
                subText = Color(0xFF8CA0BC),
                dateNumText = Color(0xFFF0F6FF),
                accent = Color(0xFF38BDF8),
                highlight = Color(0xFF5EEAD4),
                nowLineColor = Color(0xFFFB7185),
                glassBorder = Color(0x3B38BDF8),
                dividerColor = Color(0x2294A3B8),
                gridLineColor = Color(0x1894A3B8),
                todayColumnBg = Color(0x1438BDF8),
                outerRadiusDp = 20
            )
            "nothing" -> WidgetThemeConfig(
                id = "nothing",
                name = "Nothing 极客",
                subtitle = "黑白高对比 · 标志赤红",
                isDark = true,
                widgetBg = Color(0xF0121316),
                cardBg = Color(0xFF1E2025),
                pillBg = Color(0xFF26282E),
                headerText = Color(0xFFF7F7F7),
                subText = Color(0xFF9A9DA6),
                dateNumText = Color(0xFFFFFFFF),
                accent = Color(0xFFD71921),
                highlight = Color(0xFFFFFFFF),
                nowLineColor = Color(0xFFD71921),
                glassBorder = Color(0x36FFFFFF),
                dividerColor = Color(0x24FFFFFF),
                gridLineColor = Color(0x1AFFFFFF),
                todayColumnBg = Color(0x12D71921),
                outerRadiusDp = 16
            )
            "forest" -> WidgetThemeConfig(
                id = "forest",
                name = "京都抹茶",
                subtitle = "深松墨绿 · 鼠尾草金",
                isDark = true,
                widgetBg = Color(0xD80D1D18),
                cardBg = Color(0x6E19352C),
                pillBg = Color(0x2834D399),
                headerText = Color(0xFFECFDF5),
                subText = Color(0xFF9BB2A7),
                dateNumText = Color(0xFFECFDF5),
                accent = Color(0xFF34D399),
                highlight = Color(0xFFFBBF24),
                nowLineColor = Color(0xFFF59E0B),
                glassBorder = Color(0x3434D399),
                dividerColor = Color(0x20FFFFFF),
                gridLineColor = Color(0x16FFFFFF),
                todayColumnBg = Color(0x1434D399),
                outerRadiusDp = 20
            )
            "sunset" -> WidgetThemeConfig(
                id = "sunset",
                name = "落日陶土",
                subtitle = "暗暖酒棕 · 珊瑚琥珀",
                isDark = true,
                widgetBg = Color(0xD8211318),
                cardBg = Color(0x6E3B2129),
                pillBg = Color(0x2AFB7185),
                headerText = Color(0xFFFFF1F2),
                subText = Color(0xFFD7A8B0),
                dateNumText = Color(0xFFFFF1F2),
                accent = Color(0xFFFB7185),
                highlight = Color(0xFFF59E0B),
                nowLineColor = Color(0xFFFB7185),
                glassBorder = Color(0x3AFB7185),
                dividerColor = Color(0x22FFFFFF),
                gridLineColor = Color(0x16FFFFFF),
                todayColumnBg = Color(0x14FB7185),
                outerRadiusDp = 20
            )
            "dark" -> WidgetThemeConfig(
                id = "dark",
                name = "Obsidian 紫晶",
                subtitle = "经典深炭 · 紫罗兰韵",
                isDark = true,
                widgetBg = Color(0xF0181822),
                cardBg = Color(0xFF252636),
                pillBg = Color(0xFF2D2E42),
                headerText = Color(0xFFF8FAFC),
                subText = Color(0xFFA3ACC2),
                dateNumText = Color(0xFFFFFFFF),
                accent = Color(0xFFA78BFA),
                highlight = Color(0xFF5EEAD4),
                nowLineColor = Color(0xFFFB7185),
                glassBorder = Color(0x26FFFFFF),
                dividerColor = Color(0x1EFFFFFF),
                gridLineColor = Color(0x15FFFFFF),
                todayColumnBg = Color(0x14A78BFA),
                outerRadiusDp = 18
            )
            "amoled" -> WidgetThemeConfig(
                id = "amoled",
                name = "纯粹极黑",
                subtitle = "OLED 纯黑 · 极致省电",
                isDark = true,
                widgetBg = Color(0xFF000000),
                cardBg = Color(0xFF14141B),
                pillBg = Color(0xFF1E1E28),
                headerText = Color(0xFFFFFFFF),
                subText = Color(0xFF9898A6),
                dateNumText = Color(0xFFFFFFFF),
                accent = Color(0xFFBB86FC),
                highlight = Color(0xFF03DAC6),
                nowLineColor = Color(0xFFFF453A),
                glassBorder = Color(0x2CFFFFFF),
                dividerColor = Color(0x22FFFFFF),
                gridLineColor = Color(0x18FFFFFF),
                todayColumnBg = Color(0x14BB86FC),
                outerRadiusDp = 18
            )
            else -> WidgetThemeConfig(
                id = "glass",
                name = "液态玻璃",
                subtitle = "暗晶磨砂 · 紫晶极光",
                isDark = true,
                widgetBg = Color(0x9E101626),
                cardBg = Color(0x4D25304A),
                pillBg = Color(0x2EFFFFFF),
                headerText = Color(0xFFFFFFFF),
                subText = Color(0xFFA8B6CE),
                dateNumText = Color(0xFFFFFFFF),
                accent = Color(0xFF8B5CF6),
                highlight = Color(0xFF10B981),
                nowLineColor = Color(0xFFFF453A),
                glassBorder = Color(0x47FFFFFF),
                dividerColor = Color(0x22FFFFFF),
                gridLineColor = Color(0x18FFFFFF),
                todayColumnBg = Color(0x148B5CF6),
                outerRadiusDp = 20
            )
        }
    }
}

/**
 * 桌面微件配色与视觉质感参数模型
 */
data class WidgetThemeConfig(
    val id: String,
    val name: String,
    val subtitle: String = "",
    val isDark: Boolean = true,
    val widgetBg: Color,
    val cardBg: Color,
    val pillBg: Color = cardBg,
    val headerText: Color,
    val subText: Color,
    val dateNumText: Color,
    val accent: Color,
    val highlight: Color,
    val nowLineColor: Color = Color(0xFFFF3B30),
    val glassBorder: Color,
    val dividerColor: Color,
    val gridLineColor: Color = dividerColor,
    val todayColumnBg: Color = accent.copy(alpha = 0.08f),
    val outerRadiusDp: Int = 18
)
