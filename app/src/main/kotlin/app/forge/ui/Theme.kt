package app.forge.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.forge.R
import forge.engine.Accent
import forge.engine.Exercise
import forge.engine.Rarity

/** Upright and calm for reading. */
val Read = FontFamily(Font(R.font.read_medium, FontWeight.Normal), Font(R.font.read_medium, FontWeight.Medium), Font(R.font.read_semibold, FontWeight.SemiBold), Font(R.font.read_bold, FontWeight.Bold))
/** Heavy, narrow and leaning forward, like the lettering on kit and race numbers. */
val Loud = FontFamily(Font(R.font.loud_bold, FontWeight.Bold), Font(R.font.loud_extra, FontWeight.ExtraBold), Font(R.font.loud_black, FontWeight.Black))

/** [accent] fills buttons, [mark] is the same colour made readable as text and thin bars, [glow] is for use over photos. */
data class Palette(val bg: Color, val card: Color, val raised: Color, val line: Color, val text: Color, val dim: Color, val accent: Color, val onAccent: Color, val mark: Color, val glow: Color, val dark: Boolean)

val LocalPalette = staticCompositionLocalOf<Palette> { error("no theme") }
val C: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
val Edge = RoundedCornerShape(2.dp)
val OnPhotoDim = Color(0xFFD6D6D6)

fun accentOf(a: Accent) = when (a) {
    Accent.MINT -> Color(0xFFE3301B); Accent.OCEAN -> Color(0xFF2F5BEA); Accent.SUNSET -> Color(0xFFFF7A1A); Accent.LIME -> Color(0xFFD6F32F)
    Accent.ROSE -> Color(0xFFFF5C93); Accent.VIOLET -> Color(0xFF7A4DFF); Accent.GOLD -> Color(0xFFF5C518)
}
private fun markOf(a: Accent, dark: Boolean) = when (a) {
    Accent.MINT -> if (dark) Color(0xFFFF5A43) else Color(0xFFC92613)
    Accent.OCEAN -> if (dark) Color(0xFF7C9BFF) else Color(0xFF2449C9)
    Accent.SUNSET -> if (dark) Color(0xFFFF8A33) else Color(0xFFB34700)
    Accent.LIME -> if (dark) Color(0xFFD6F32F) else Color(0xFF566600)
    Accent.ROSE -> if (dark) Color(0xFFFF7FA9) else Color(0xFFC2245C)
    Accent.VIOLET -> if (dark) Color(0xFFA88BFF) else Color(0xFF5F35DB)
    Accent.GOLD -> if (dark) Color(0xFFF5C518) else Color(0xFF7D6000)
}

val Exercise.photo get() = when (this) {
    Exercise.PUSHUP -> R.drawable.ph_pushup; Exercise.SQUAT -> R.drawable.ph_squat; Exercise.SITUP -> R.drawable.ph_situp; Exercise.PLANK -> R.drawable.ph_plank
    Exercise.LUNGE -> R.drawable.ph_lunge; Exercise.BRIDGE -> R.drawable.ph_bridge; Exercise.WALLSIT -> R.drawable.ph_wallsit
}
val Exercise.thumb get() = when (this) {
    Exercise.PUSHUP -> R.drawable.th_pushup; Exercise.SQUAT -> R.drawable.th_squat; Exercise.SITUP -> R.drawable.th_situp; Exercise.PLANK -> R.drawable.th_plank
    Exercise.LUNGE -> R.drawable.th_lunge; Exercise.BRIDGE -> R.drawable.th_bridge; Exercise.WALLSIT -> R.drawable.th_wallsit
}
val Rarity.color: Color get() = when (this) { Rarity.COMMON -> Color(0xFFE8E8E8); Rarity.RARE -> Color(0xFF6E9BFF); Rarity.EPIC -> Color(0xFFB08CFF); Rarity.LEGENDARY -> Color(0xFFF5C518) }

@Composable
fun ForgeTheme(accent: Accent, dark: Boolean, content: @Composable () -> Unit) {
    val a by animateColorAsState(accentOf(accent), tween(400), label = "accent")
    val on = if (a.luminance() > .3f) Color(0xFF111111) else Color.White
    val p = if (dark) Palette(Color(0xFF0E0F11), Color(0xFF1A1C1F), Color(0xFF282B30), Color(0xFF33373D), Color(0xFFF7F7F7), Color(0xFFA9AEB5), a, on, markOf(accent, true), markOf(accent, true), true)
        else Palette(Color(0xFFE9EAEC), Color.White, Color(0xFFD5D8DC), Color(0xFFC6CAD0), Color(0xFF0E0F11), Color(0xFF50555C), a, on, markOf(accent, false), markOf(accent, true), false)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(primary = p.mark, onPrimary = p.bg, background = p.bg, onBackground = p.text, surface = p.card, onSurface = p.text,
        surfaceVariant = p.raised, onSurfaceVariant = p.dim, outline = p.line, surfaceContainer = p.card, surfaceContainerHigh = p.card, surfaceContainerLow = p.card,
        surfaceContainerHighest = p.raised, secondaryContainer = p.raised, onSecondaryContainer = p.text)
    val t = Typography()
    fun TextStyle.o() = copy(fontFamily = Read)
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(scheme, shapes = Shapes(Edge, Edge, Edge, Edge, Edge), typography = Typography(t.displayLarge.o(), t.displayMedium.o(), t.displaySmall.o(), t.headlineLarge.o(), t.headlineMedium.o(), t.headlineSmall.o(), t.titleLarge.o(), t.titleMedium.o(), t.titleSmall.o(), t.bodyLarge.o(), t.bodyMedium.o(), t.bodySmall.o(), t.labelLarge.o(), t.labelMedium.o(), t.labelSmall.o())) {
            CompositionLocalProvider(LocalContentColor provides p.text, LocalTextStyle provides TextStyle(fontFamily = Read, fontSize = 16.sp), content = content)
        }
    }
}
