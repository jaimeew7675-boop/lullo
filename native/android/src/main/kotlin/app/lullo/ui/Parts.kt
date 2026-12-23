package app.lullo.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val made = HashMap<String, ImageVector>()
fun icon(k: String): ImageVector = made.getOrPut(k) { ImageVector.Builder(k, 24.dp, 24.dp, 24f, 24f).addPath(PathParser().parsePathString(PATHS[k] ?: PATHS.getValue("help")).toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build() }
@Composable fun Ic(k: String, tint: Color = LocalContentColor.current, size: Dp = 22.dp, label: String? = null) = Icon(icon(k), label, Modifier.size(size), tint)

@Composable fun Txt(t: String, m: Modifier = Modifier, mute: Boolean = false, small: Boolean = false, bold: Boolean = false, color: Color = if (mute) roles.mute else roles.ink, lines: Int = Int.MAX_VALUE) =
    Text(t, m, color, style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.Bold else null, maxLines = lines, overflow = TextOverflow.Ellipsis)
@Composable fun Title(t: String, m: Modifier = Modifier) = Text(t, m.semantics { heading() }, roles.ink, style = MaterialTheme.typography.headlineMedium)
/** A code people compare or type: a plain typeface, so 1, l and I can be told apart. */
@Composable fun Code(t: String) = Text(t, Modifier.semantics { contentDescription = t.toList().joinToString(" ") }, roles.ink, fontWeight = FontWeight.Bold, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
@Composable fun Sub(t: String, m: Modifier = Modifier) = Text(t, m.semantics { heading() }, roles.ink, style = MaterialTheme.typography.titleLarge)

/** A panel. */
@Composable fun Panel(m: Modifier = Modifier, title: String? = null, badge: String? = null, tone: Color? = null, body: @Composable ColumnScope.() -> Unit) = Column(
    m.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(roles.p1).border(1.dp, tone ?: roles.line, RoundedCornerShape(20.dp)).padding(LocalPad.current.dp), Arrangement.spacedBy(10.dp)) {
    if (title != null) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Sub(title, Modifier.weight(1f)); if (badge != null) Badge(badge) }
    body()
}
@Composable fun Badge(t: String, color: Color = roles.mute) = Text(t, Modifier.clip(CircleShape).background(roles.p2).padding(10.dp, 4.dp), color, style = MaterialTheme.typography.labelSmall)

/** A button at least 48 dp high. [main]: the screen's one primary action. */
@Composable fun Btn(t: String, m: Modifier = Modifier, icon: String? = null, main: Boolean = false, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val r = roles; val bg = if (main) r.glow else if (danger) Color.Transparent else r.p2; val fg = if (main) r.onGlow else if (danger) r.roseT else r.ink
    Button(onClick, m.heightIn(min = 48.dp), enabled, RoundedCornerShape(14.dp), ButtonDefaults.buttonColors(bg, fg, r.p2.copy(alpha = .5f), r.mute), null, if (danger) BorderStroke(1.dp, r.roseT) else null, PaddingValues(16.dp, 10.dp)) { if (icon != null) { Ic(icon, size = 20.dp); Spacer(Modifier.width(8.dp)) }; Text(t, style = MaterialTheme.typography.labelLarge) }
}
@Composable fun IconBtn(k: String, label: String, m: Modifier = Modifier, on: Boolean? = null, onClick: () -> Unit) { val r = roles
    Column(m.heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).background(if (on == true) r.glow else r.p2).then(if (on == null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.toggleable(on, role = Role.Button) { onClick() }).padding(6.dp, 8.dp), Arrangement.Center, Alignment.CenterHorizontally) { val c = if (on == true) r.onGlow else r.ink; Ic(k, c); Text(label, Modifier.padding(top = 3.dp), c, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) } }

/** A setting with a switch; the whole row is the target. */
@Composable fun Switched(title: String, about: String?, on: Boolean, enabled: Boolean = true, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = set), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Txt(title, bold = true); if (about != null) Txt(about, mute = true, small = true) }
    Switch(on, null, enabled = enabled, colors = SwitchDefaults.colors(checkedThumbColor = roles.onGlow, checkedTrackColor = roles.glow, uncheckedThumbColor = roles.mute, uncheckedTrackColor = roles.p2, uncheckedBorderColor = roles.mute))
}
@Composable fun Acted(title: String, about: String?, action: String, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Txt(title, bold = true); if (about != null) Txt(about, mute = true, small = true) }; Btn(action, danger = danger, enabled = enabled, onClick = onClick) }

/** One choice of a few. Wraps on narrow phones and with large text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun <T> Choice(label: String?, options: List<Pair<T, String>>, value: T, m: Modifier = Modifier, set: (T) -> Unit) = Column(m, Arrangement.spacedBy(6.dp)) {
    if (label != null) Txt(label, bold = true)
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { for ((k, t) in options) { val on = k == value
        Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(if (on) roles.glow else roles.p2).selectable(on, role = Role.RadioButton) { set(k) }.padding(14.dp, 10.dp), Alignment.Center) { Text(t, color = if (on) roles.onGlow else roles.ink, style = MaterialTheme.typography.labelLarge) } } }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Slide(label: String, shown: String, value: Int, range: IntRange, set: (Int) -> Unit) { var v by remember(value) { mutableIntStateOf(value) }
    Column { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Txt(label, bold = true); Txt(shown, mute = true) }
        Slider(v.toFloat(), { v = it.toInt() }, Modifier.fillMaxWidth().semantics { contentDescription = label }, valueRange = range.first.toFloat()..range.last.toFloat(), onValueChangeFinished = { set(v) }, colors = SliderDefaults.colors(thumbColor = roles.glow, activeTrackColor = roles.glow, inactiveTrackColor = roles.p2)) } }
@Composable fun Field(label: String, value: String, m: Modifier = Modifier, number: Boolean = false, lines: Int = 1, hint: String? = null, set: (String) -> Unit) = OutlinedTextField(value, set, m.fillMaxWidth(), label = { Text(label) }, placeholder = hint?.let { { Text(it) } }, singleLine = lines == 1, minLines = lines, keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text), shape = RoundedCornerShape(14.dp),
    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = roles.glow, unfocusedBorderColor = roles.mute, focusedLabelColor = roles.glowT, unfocusedLabelColor = roles.mute, unfocusedPlaceholderColor = roles.mute, focusedPlaceholderColor = roles.mute))

/** A line in a list: icon, text, and something at the end. */
@Composable fun Line(ic: String?, title: String, about: String? = null, end: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (onClick != null) Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick) else Modifier), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    if (ic != null) Ic(ic, roles.mute); Column(Modifier.weight(1f)) { Txt(title); if (!about.isNullOrEmpty()) Txt(about, mute = true, small = true) }; end?.invoke() }

/** An alarm or warning that a screen reader announces at once. */
@Composable fun Banner(t: String, alarm: Boolean = true) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (alarm) roles.rose else roles.warn).padding(14.dp).semantics { liveRegion = LiveRegionMode.Assertive }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { val c = if (alarm) roles.onRose else roles.onWarn; Ic("alert", c); Text(t, color = c, style = MaterialTheme.typography.titleMedium) }
@Composable fun Safety(m: Modifier = Modifier) = Txt("Lullo is not a medical device and does not monitor breathing.", m, mute = true, small = true)

/** A question before something that can't be undone. */
class Ask(val title: String, val text: String, val yes: String, val danger: Boolean = true, val then: () -> Unit)
@Composable fun Asking(a: Ask?, close: () -> Unit) { if (a != null) AlertDialog(close, { Btn(a.yes, main = !a.danger, danger = a.danger) { close(); a.then() } }, dismissButton = { Btn("Cancel", onClick = close) }, title = { Text(a.title, style = MaterialTheme.typography.titleLarge) }, text = { Txt(a.text) }, containerColor = roles.p1) }

/** A form from the bottom of the screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheet(title: String, close: () -> Unit, body: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = roles.p1) { Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp, 0.dp, 20.dp, 28.dp).imePadding(), Arrangement.spacedBy(14.dp)) { Sub(title); body() } }

/** The room's sound level over the last 20 seconds, with the crying line. Decorative; the state is in words next to it. */
@Composable fun Meter(levels: List<Double>, cry: Double, m: Modifier = Modifier, dim: Boolean = false) { val r = roles
    Canvas(m.fillMaxWidth().height(44.dp).semantics { contentDescription = "Sound level in the nursery" }) { val n = 60; val w = size.width / n; levels.takeLast(n).forEachIndexed { i, v -> val h = (size.height * v.coerceIn(.03, 1.0)).toFloat(); drawLine(if (dim) Fixed.dim else if (v > cry) r.rose else r.glow, androidx.compose.ui.geometry.Offset((n - levels.size.coerceAtMost(n) + i + .5f) * w, size.height), androidx.compose.ui.geometry.Offset((n - levels.size.coerceAtMost(n) + i + .5f) * w, size.height - h), w * .6f, StrokeCap.Round) }
        val y = size.height * (1 - cry.toFloat()); drawLine(if (dim) Fixed.dim else r.mute, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))) } }

@Composable fun Modifier.quiet(onClick: () -> Unit) = clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
@Composable fun Folded(title: String, body: @Composable ColumnScope.() -> Unit) { var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) { Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = !open }.semantics { stateDescription = if (open) "Expanded" else "Collapsed" }, Arrangement.SpaceBetween, Alignment.CenterVertically) { Txt(title, Modifier.weight(1f), bold = true); Ic(if (open) "up" else "down", roles.mute) }; if (open) Column(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(8.dp), content = body) } }
fun toneColor(tone: String, r: Roles) = when (tone) { "cry", "off" -> r.roseT; "fuss", "warn" -> r.warnT; "quiet" -> r.deepT; else -> r.mute }
/** One of several things that can each be on. */
@Composable fun Toggle(t: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(if (on) roles.glow else roles.p2).toggleable(on, role = Role.Checkbox, onValueChange = set).padding(14.dp, 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { if (on) Ic("check", roles.onGlow, 18.dp); Text(t, color = if (on) roles.onGlow else roles.ink, style = MaterialTheme.typography.labelLarge) }
