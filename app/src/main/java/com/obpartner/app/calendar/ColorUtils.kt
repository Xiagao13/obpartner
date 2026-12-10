package com.obpartner.app.calendar

import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * 颜色生成与主题感知工具类 (1:1 复刻 Freepace stringToColor 算法)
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
                "border" -> if (isDark) Color(0x66FFFFFF) else Color(0x55000000)
                else -> if (isDark) Color(0xFF2E2F45) else Color(0xFFEDE7F6)
            }
        }

        val resolvedInput = colorMap[str]?.takeIf { it.isNotBlank() } ?: str

        if (resolvedInput.startsWith("#") && (resolvedInput.length == 7 || resolvedInput.length == 9)) {
            try {
                val parsed = Color(android.graphics.Color.parseColor(resolvedInput))
                return when (mode) {
                    "text" -> if (isDark) Color(
                        red = (parsed.red * 0.45f + 0.55f).coerceIn(0f, 1f),
                        green = (parsed.green * 0.45f + 0.55f).coerceIn(0f, 1f),
                        blue = (parsed.blue * 0.45f + 0.55f).coerceIn(0f, 1f),
                        alpha = 1f
                    ) else Color(
                        red = (parsed.red * 0.65f).coerceIn(0f, 1f),
                        green = (parsed.green * 0.65f).coerceIn(0f, 1f),
                        blue = (parsed.blue * 0.65f).coerceIn(0f, 1f),
                        alpha = 1f
                    )
                    "border" -> parsed
                    else -> parsed.copy(alpha = if (isDark) 0.25f else 0.16f)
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
                val s = 0.65f
                val l = if (isDark) 0.85f else 0.35f
                hslToColor(h, s, l)
            }
            "border" -> {
                val s = 0.55f
                val l = if (isDark) 0.55f else 0.48f
                hslToColor(h, s, l)
            }
            else -> {
                val s = 0.55f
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
     * 全部 10 套桌面微件视觉主题（覆盖暗透、极简全透、浅透、手账纸感、自然色系）
     */
    fun allWidgetThemes(): List<WidgetThemeConfig> = listOf(
        getWidgetTheme("glass"),
        getWidgetTheme("transparent"),
        getWidgetTheme("paper"),
        getWidgetTheme("minimal_light"),
        getWidgetTheme("light"),
        getWidgetTheme("midnight"),
        getWidgetTheme("forest"),
        getWidgetTheme("sunset"),
        getWidgetTheme("dark"),
        getWidgetTheme("amoled")
    )

    fun getWidgetTheme(themeName: String?): WidgetThemeConfig {
        return when (themeName?.lowercase()) {
            "transparent" -> WidgetThemeConfig(
                id = "transparent",
                name = "极简全透",
                subtitle = "轻纱浮字 · 适配壁纸",
                isDark = true,
                widgetBg = Color(0x380A0E1A),
                cardBg = Color(0x4D182034),
                headerText = Color(0xFFFFFFFF),
                subText = Color(0xFFD0D8E8),
                dateNumText = Color(0xFFFFFFFF),
                accent = Color(0xFF60A5FA),
                highlight = Color(0xFF34D399),
                glassBorder = Color(0x2EFFFFFF),
                dividerColor = Color(0x28FFFFFF)
            )
            "paper" -> WidgetThemeConfig(
                id = "paper",
                name = "手账纸感",
                subtitle = "暖米护眼 · 焦糖点缀",
                isDark = false,
                widgetBg = Color(0xEBFAF6EE),
                cardBg = Color(0xF2EFE7D8),
                headerText = Color(0xFF2C241B),
                subText = Color(0xFF7A6D5D),
                dateNumText = Color(0xFF2C241B),
                accent = Color(0xFFC26D3A),
                highlight = Color(0xFF3F7D58),
                glassBorder = Color(0x45C9B99F),
                dividerColor = Color(0x265A4A36)
            )
            "minimal_light" -> WidgetThemeConfig(
                id = "minimal_light",
                name = "苹果纯白",
                subtitle = "高透纯白 · 经典红标",
                isDark = false,
                widgetBg = Color(0xE0FFFFFF),
                cardBg = Color(0xCCF1F5F9),
                headerText = Color(0xFF111827),
                subText = Color(0xFF6B7280),
                dateNumText = Color(0xFF111827),
                accent = Color(0xFFFF3B30),
                highlight = Color(0xFF007AFF),
                glassBorder = Color(0x40CBD5E1),
                dividerColor = Color(0x1F000000)
            )
            "light" -> WidgetThemeConfig(
                id = "light",
                name = "晨曦透白",
                subtitle = "浅灰磨砂 · 靛蓝高亮",
                isDark = false,
                widgetBg = Color(0xCCF8FAFC),
                cardBg = Color(0xE6EEF2F6),
                headerText = Color(0xFF0F172A),
                subText = Color(0xFF64748B),
                dateNumText = Color(0xFF1E293B),
                accent = Color(0xFF6366F1),
                highlight = Color(0xFF0D9488),
                glassBorder = Color(0x33CBD5E1),
                dividerColor = Color(0x20000000)
            )
            "midnight" -> WidgetThemeConfig(
                id = "midnight",
                name = "午夜蓝晶",
                subtitle = "深海藏青 · 冰蓝科技",
                isDark = true,
                widgetBg = Color(0xD40A192F),
                cardBg = Color(0x66172A45),
                headerText = Color(0xFFE6F1FF),
                subText = Color(0xFF8892B0),
                dateNumText = Color(0xFFE6F1FF),
                accent = Color(0xFF38BDF8),
                highlight = Color(0xFF64FFDA),
                glassBorder = Color(0x3D38BDF8),
                dividerColor = Color(0x2464FFDA)
            )
            "forest" -> WidgetThemeConfig(
                id = "forest",
                name = "森系墨绿",
                subtitle = "深松磨砂 · 鼠尾草绿",
                isDark = true,
                widgetBg = Color(0xCC0D1F1A),
                cardBg = Color(0x6619362E),
                headerText = Color(0xFFECFDF5),
                subText = Color(0xFF9CAFA6),
                dateNumText = Color(0xFFECFDF5),
                accent = Color(0xFF34D399),
                highlight = Color(0xFFFBBF24),
                glassBorder = Color(0x3334D399),
                dividerColor = Color(0x22FFFFFF)
            )
            "sunset" -> WidgetThemeConfig(
                id = "sunset",
                name = "暖霞落日",
                subtitle = "暗棕暖玻 · 珊瑚落霞",
                isDark = true,
                widgetBg = Color(0xCC24141A),
                cardBg = Color(0x663D222B),
                headerText = Color(0xFFFFF1F2),
                subText = Color(0xFFD6A8B0),
                dateNumText = Color(0xFFFFF1F2),
                accent = Color(0xFFFB7185),
                highlight = Color(0xFFF59E0B),
                glassBorder = Color(0x38FB7185),
                dividerColor = Color(0x24FFFFFF)
            )
            "dark" -> WidgetThemeConfig(
                id = "dark",
                name = "深空暗黑",
                subtitle = "经典暗紫 · 沉稳耐看",
                isDark = true,
                widgetBg = Color(0xFF181824),
                cardBg = Color(0xFF26273A),
                headerText = Color(0xFFFFFFFF),
                subText = Color(0xFFB0BEC5),
                dateNumText = Color(0xFFFFFFFF),
                accent = Color(0xFF9575CD),
                highlight = Color(0xFF80CBC4),
                glassBorder = Color(0x1AFFFFFF),
                dividerColor = Color(0x1FFFFFFF)
            )
            "amoled" -> WidgetThemeConfig(
                id = "amoled",
                name = "纯粹极黑",
                subtitle = "OLED纯黑 · 极致省电",
                isDark = true,
                widgetBg = Color(0xFF000000),
                cardBg = Color(0xFF14141C),
                headerText = Color(0xFFFFFFFF),
                subText = Color(0xFF9E9E9E),
                dateNumText = Color(0xFFFFFFFF),
                accent = Color(0xFFBB86FC),
                highlight = Color(0xFF03DAC6),
                glassBorder = Color(0x26FFFFFF),
                dividerColor = Color(0x22FFFFFF)
            )
            else -> WidgetThemeConfig(
                id = "glass",
                name = "柔光玻璃",
                subtitle = "暗晶磨砂 · 紫晶极光",
                isDark = true,
                widgetBg = Color(0x8C111628),
                cardBg = Color(0x45262E48),
                headerText = Color(0xFFFFFFFF),
                subText = Color(0xFF94A3B8),
                dateNumText = Color(0xFFFFFFFF),
                accent = Color(0xFF8B5CF6),
                highlight = Color(0xFF10B981),
                glassBorder = Color(0x40FFFFFF),
                dividerColor = Color(0x1FFFFFFF)
            )
        }
    }
}

/**
 * 桌面微件配色参数模型
 */
data class WidgetThemeConfig(
    val id: String,
    val name: String,
    val subtitle: String = "",
    val isDark: Boolean = true,
    val widgetBg: Color,
    val cardBg: Color,
    val headerText: Color,
    val subText: Color,
    val dateNumText: Color,
    val accent: Color,
    val highlight: Color,
    val glassBorder: Color,
    val dividerColor: Color
)
