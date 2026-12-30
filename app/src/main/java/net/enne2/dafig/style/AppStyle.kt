package net.enne2.dafig.style

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import net.enne2.dafig.ui.theme.LcdPalette

data class LauncherTheme(
    val theme: String,
    val label: String,
    val dark: Boolean,
    val background: Color,
    val foreground: Color,
    val accent: Color,
    val dim: Color,
    val font: String = "",
    val source: String = ""
)

data class ResolvedStyle(
    val id: String,
    val label: String,
    val palette: LcdPalette,
    val source: String
)

data class StylePreset(
    val id: String,
    val label: String,
    val light: LcdPalette,
    val dark: LcdPalette? = null
)

object StyleCatalog {

    fun deriveDim(background: Color, ink: Color): Color =
        ink.copy(alpha = 0.60f).compositeOver(background)

    private fun p(bg: Long, ink: Long, accent: Long, dim: Long? = null): LcdPalette {
        val b = Color(bg)
        val i = Color(ink)
        val a = Color(accent)
        return LcdPalette(b, i, a, dim?.let { Color(it) } ?: deriveDim(b, i))
    }

    val presets: List<StylePreset> = listOf(
        StylePreset(
            id = "LcdClassic", label = "LCD Classic",
            light = p(0xFFABB894, 0xFF1A2016, 0xFF1A2016),
            dark = p(0xFF1A2016, 0xFFABB894, 0xFFABB894)
        ),
        StylePreset(
            id = "LcdMidnight", label = "LCD Midnight",
            light = p(0xFF0F172A, 0xFFF8FAFC, 0xFF38BDF8, 0xFF94A3B8)
        ),
        StylePreset(
            id = "LcdAmber", label = "LCD Amber",
            light = p(0xFFE0A83C, 0xFF2B1A06, 0xFF2B1A06),
            dark = p(0xFF2B1A06, 0xFFE0A83C, 0xFFE0A83C)
        ),
        StylePreset(
            id = "LcdTerminal", label = "LCD Terminal",
            light = p(0xFF04170B, 0xFF6FE08A, 0xFF6FE08A)
        ),
        StylePreset(
            id = "LcdIce", label = "LCD Ice",
            light = p(0xFF111C30, 0xFFBCD0E4, 0xFFBCD0E4)
        ),
        StylePreset(
            id = "LcdPaper", label = "LCD Paper",
            light = p(0xFFE9E6DC, 0xFF17171A, 0xFF17171A)
        ),
        StylePreset(
            id = "Midnight", label = "Midnight",
            light = p(0xFF0F172A, 0xFFF8FAFC, 0xFF38BDF8, 0xFF94A3B8)
        ),
        StylePreset(
            id = "Dracula", label = "Dracula",
            light = p(0xFF282A36, 0xFFF8F8F2, 0xFFBD93F9)
        ),
        StylePreset(
            id = "SolarizedDark", label = "Solarized Dark",
            light = p(0xFF002B36, 0xFFEEE8D5, 0xFF2AA198)
        ),
        StylePreset(
            id = "Gruvbox", label = "Gruvbox",
            light = p(0xFFFBF1C7, 0xFF3C3836, 0xFFAF3A03),
            dark = p(0xFF282828, 0xFFEBDBB2, 0xFFFE8019)
        )
    )

    val defaultPreset: StylePreset = presets.first { it.id == "LcdMidnight" }

    fun paletteFor(preset: StylePreset, darkSystem: Boolean): LcdPalette =
        if (preset.dark != null && darkSystem) preset.dark else preset.light

    fun parseHex(text: String): Color? {
        val s = text.trim().removePrefix("#")
        if (s.length != 6 || s.any { Character.digit(it, 16) < 0 }) return null
        return Color(0xFF000000 or s.toLong(16))
    }

    fun hex(color: Color): String = String.format("#%06X", 0xFFFFFF and android.graphics.Color.rgb(
        (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt()
    ))

    fun resolve(choice: String, launcher: LauncherTheme?, darkSystem: Boolean): ResolvedStyle {
        if (choice == "follow") {
            if (launcher != null) {
                return ResolvedStyle(
                    id = "follow",
                    label = launcher.label,
                    palette = LcdPalette(launcher.background, launcher.foreground, launcher.accent, launcher.dim),
                    source = "Terminal Signal"
                )
            }
            val d = paletteFor(defaultPreset, darkSystem)
            return ResolvedStyle("follow", "LCD Midnight", d, "fallback · Terminal Signal assente")
        }
        if (choice.startsWith("preset:")) {
            val id = choice.removePrefix("preset:")
            val preset = presets.firstOrNull { it.id == id } ?: defaultPreset
            return ResolvedStyle(choice, preset.label, paletteFor(preset, darkSystem), "preset")
        }
        if (choice.startsWith("custom:")) {
            val parts = choice.removePrefix("custom:").split(",")
            val bg = parts.getOrNull(0)?.let { parseHex(it) }
            val ink = parts.getOrNull(1)?.let { parseHex(it) }
            val accent = parts.getOrNull(2)?.let { parseHex(it) }
            if (bg != null && ink != null && accent != null) {
                val dim = parts.getOrNull(3)?.let { parseHex(it) } ?: deriveDim(bg, ink)
                return ResolvedStyle(choice, "Personalizzato", LcdPalette(bg, ink, accent, dim), "custom")
            }
        }
        val d = paletteFor(defaultPreset, darkSystem)
        return ResolvedStyle("follow", defaultPreset.label, d, "fallback")
    }

    fun encodeCustom(bg: String, ink: String, accent: String, dim: String): String? {
        val b = parseHex(bg) ?: return null
        val i = parseHex(ink) ?: return null
        val a = parseHex(accent) ?: return null
        val d = parseHex(dim) ?: deriveDim(b, i)
        return "custom:${hex(b)},${hex(i)},${hex(a)},${hex(d)}"
    }
}
