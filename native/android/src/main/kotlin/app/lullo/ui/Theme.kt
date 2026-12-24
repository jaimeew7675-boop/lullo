package app.lullo.ui

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import app.lullo.R

/** Colour roles (docs/DESIGN_SYSTEM.md). Screens use roles, never raw colours; "T" roles are for text and icons on surfaces. */
class Roles(val bg: Color, val p1: Color, val p2: Color, val line: Color, val ink: Color, val mute: Color, val glow: Color, val onGlow: Color, val glowT: Color,
    val rose: Color, val onRose: Color, val roseT: Color, val deep: Color, val onDeep: Color, val deepT: Color, val warn: Color, val onWarn: Color, val warnT: Color, val dark: Boolean)
private fun c(x: Long) = Color(0xff000000 or x)
val Midnight = Roles(c(0x0f1724), c(0x18233a), c(0x22304d), c(0x3a4d72), c(0xeef3fb), c(0xa9b8d1), c(0x7cc4ff), c(0x08182b), c(0x7cc4ff), c(0xff5d6c), c(0x1f0509), c(0xff7f8b), c(0x5fd3b0), c(0x0f1724), c(0x6fdcbc), c(0xffc266), c(0x2a1a00), c(0xffc670), true)
val Daylight = Roles(c(0xeef2f8), c(0xffffff), c(0xe3eaf4), c(0xc6d2e3), c(0x0f1d36), c(0x45556f), c(0x0b67b3), c(0xffffff), c(0x0a5ea3), c(0xd42638), c(0xffffff), c(0xb3172a), c(0x1c9a79), c(0x0f1724), c(0x0a6b53), c(0xc97f00), c(0x2a1a00), c(0x8a4f00), false)
val Night = Roles(c(0x03060c), c(0x0a1019), c(0x111a29), c(0x1f2c42), c(0xc4cedd), c(0x8b98ad), c(0x5a9ad0), c(0x020c18), c(0x71ade0), c(0xe0475a), c(0x1a0407), c(0xf07480), c(0x4db394), c(0x000000), c(0x5cc3a3), c(0xc99a4e), c(0x140c00), c(0xd8ab62), true)
/** Overlays on the live picture and the black night screens keep these in every theme. */
object Fixed { val scrim = Color(0xb3080d18); val ink = c(0xeef3fb); val black = c(0x000000); val clock = c(0xd3dbe7); val dim = c(0x717d93); val rose = c(0xf07480); val roseBg = c(0x2a0a10); val calm = c(0x4db394); val warn = c(0xc99a4e) }

val LocalRoles = staticCompositionLocalOf { Midnight }
val LocalStill = staticCompositionLocalOf { false }
val LocalPad = staticCompositionLocalOf { 18 }
val roles: Roles @Composable @ReadOnlyComposable get() = LocalRoles.current

@OptIn(ExperimentalTextApi::class)
private fun nunito(w: FontWeight) = Font(R.font.nunito_sans, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
val Sans = FontFamily(nunito(FontWeight.Normal), nunito(FontWeight.SemiBold), nunito(FontWeight.Bold), nunito(FontWeight.ExtraBold))
val Serif = FontFamily(Font(R.font.young_serif))

@Composable fun LulloTheme(theme: String, text: String = "m", compact: Boolean = false, still: Boolean = false, content: @Composable () -> Unit) {
    val r = when (theme) { "light" -> Daylight; "dark" -> Midnight; "night" -> Night; else -> if (isSystemInDarkTheme()) Midnight else Daylight }
    val d = LocalDensity.current; val scale = when (text) { "l" -> 1.125f; "xl" -> 1.25f; else -> 1f }; val ctx = LocalContext.current
    val off = remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    fun s(size: Int, w: FontWeight = FontWeight.Normal, f: FontFamily = Sans, lh: Double = 1.45) = TextStyle(fontFamily = f, fontWeight = w, fontSize = size.sp, lineHeight = (size * lh).sp)
    val scheme = (if (r.dark) darkColorScheme() else lightColorScheme()).copy(primary = r.glow, onPrimary = r.onGlow, secondary = r.deep, onSecondary = r.onDeep, background = r.bg, onBackground = r.ink, surface = r.p1, onSurface = r.ink, surfaceVariant = r.p2, onSurfaceVariant = r.mute, outline = r.line, outlineVariant = r.line, error = r.rose, onError = r.onRose,
        surfaceContainer = r.p1, surfaceContainerHigh = r.p1, surfaceContainerHighest = r.p2, surfaceContainerLow = r.p1, surfaceContainerLowest = r.bg, primaryContainer = r.p2, onPrimaryContainer = r.ink, secondaryContainer = r.p2, onSecondaryContainer = r.ink)
    CompositionLocalProvider(LocalRoles provides r, LocalStill provides (still || off), LocalPad provides if (compact) 13 else 18, LocalDensity provides Density(d.density, d.fontScale * scale)) {
        MaterialTheme(scheme, typography = Typography(headlineMedium = s(28, f = Serif, lh = 1.15), titleLarge = s(20, f = Serif, lh = 1.2), titleMedium = s(16, FontWeight.Bold), bodyLarge = s(16), bodyMedium = s(16), bodySmall = s(14), labelLarge = s(16, FontWeight.Bold, lh = 1.2), labelMedium = s(13, FontWeight.Bold, lh = 1.2), labelSmall = s(12, FontWeight.Bold, lh = 1.2)), content = content)
    }
}
