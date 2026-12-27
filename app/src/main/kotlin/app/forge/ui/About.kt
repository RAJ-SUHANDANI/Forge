package app.forge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import app.forge.data.Player
import forge.engine.*

/** What is being filled in. Numbers stay text until they are valid. */
class AboutState(p: Profile) {
    var goal by mutableStateOf(p.goal); var experience by mutableStateOf(p.experience)
    var age by mutableStateOf(p.age?.toString() ?: ""); var height by mutableStateOf(p.heightCm?.toString() ?: ""); var weight by mutableStateOf(p.weightKg?.let { if (it % 1 == 0.0) "${it.toInt()}" else "$it" } ?: "")
    var care by mutableStateOf(p.care); var focus by mutableStateOf(p.focus); var skip by mutableStateOf(p.skip)

    private fun whole(t: String, r: IntRange) = t.trim().toIntOrNull()?.takeIf { it in r }
    private fun kg() = weight.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 25.0..350.0 }
    val ageBad get() = age.isNotBlank() && whole(age, 10..110) == null
    val heightBad get() = height.isNotBlank() && whole(height, 100..250) == null
    val weightBad get() = weight.isNotBlank() && kg() == null
    val numbersOk get() = !ageBad && !heightBad && !weightBad
    val profile get() = Profile(goal, experience, whole(age, 10..110), whole(height, 100..250), kg(), care, focus, skip)

    companion object {
        val Saver = listSaver<AboutState, String>(
            save = { val p = Player().with(it.profile); listOf(p.goal, p.experience, it.age, it.height, it.weight, p.care, p.focus, p.skipMoves) },
            restore = { l -> AboutState(Player(goal = l[0], experience = l[1], care = l[5], focus = l[6], skipMoves = l[7]).profile).apply { age = l[2]; height = l[3]; weight = l[4] } },
        )
    }
}

@Composable private fun Label(t: String) = Text(t, Modifier.padding(top = 6.dp), fontWeight = FontWeight.SemiBold)

/** One of a few big options. The chosen one turns solid. */
@Composable fun Pick(title: String, detail: String, on: Boolean, onClick: () -> Unit) = Card(Modifier.semantics { selected = on }, if (on) C.text else C.card, onClick, 15.dp) { CompositionLocalProvider(LocalContentColor provides if (on) C.bg else C.text) {
    Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Head(title); Text(detail, fontSize = 15.sp, color = LocalContentColor.current.copy(alpha = .78f)) }; if (on) Icon(Icons.Rounded.Check, null, Modifier.size(28.dp)) } } }

@Composable fun GoalPart(a: AboutState) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Goal.entries.forEach { g -> Pick(g.label, g.detail, a.goal == g) { a.goal = g } }
    Label("Training experience")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Experience.entries.forEach { e -> Choice(e.label, a.experience == e, Modifier.weight(1f)) { a.experience = e } } }
}

@Composable fun BodyPart(a: AboutState) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    @Composable fun field(label: String, value: String, bad: Boolean, help: String, decimal: Boolean, last: Boolean, set: (String) -> Unit) = OutlinedTextField(value, { set(it.take(6)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, isError = bad,
        supportingText = if (bad) { { Text(help) } } else null, shape = Edge, keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = if (last) ImeAction.Done else ImeAction.Next))
    field("Age", a.age, a.ageBad, "A number from 10 to 110", false, false) { a.age = it }
    field("Height, cm", a.height, a.heightBad, "A number from 100 to 250", false, false) { a.height = it }
    field("Weight, kg", a.weight, a.weightBad, "A number from 25 to 350", true, true) { a.weight = it }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun CarePart(a: AboutState) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    @Composable fun <T> chips(all: List<T>, on: Set<T>, name: (T) -> String, set: (Set<T>) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { all.forEach { x -> Choice(name(x), x in on) { set(if (x in on) on - x else on + x) } } }
    Label("Anything sore or injured?")
    chips(Care.entries, a.care, { it.label }) { a.care = it }
    Label("Want extra work on something?")
    chips(Focus.entries, a.focus, { it.label }) { a.focus = it }
    Label("Moves you'd rather skip")
    val safe = a.profile.safe
    chips(safe, a.skip.intersect(safe.toSet()), { it.label }) { s -> a.skip = a.skip - safe.toSet() + s }
    if (a.skip.containsAll(safe)) Dim("You skipped every move that is left, so the plan will still use: ${safe.joinToString { it.label.lowercase() }}.")
    Note(Icons.Rounded.EventAvailable, "Your plan will use: ${a.profile.allowed.joinToString { it.label.lowercase() }}.")
    if (a.care.isNotEmpty()) Dim("This leaves out the moves that load those places most. It is not medical advice. If something hurts, stop, and ask a doctor or physiotherapist.")
}

const val WHY_BODY = "All optional. It only sets gentle starting numbers and how fast they grow. It stays on this phone."

/** Everything on one page, for changing answers later. */
@Composable fun AboutScreen(p: Player, onClose: () -> Unit, onSave: (Profile) -> Unit) {
    BackHandler(onBack = onClose)
    val a = androidx.compose.runtime.saveable.rememberSaveable(saver = AboutState.Saver) { AboutState(p.profile) }
    BarIcons(false)
    Column(Modifier.fillMaxSize().floor().safeDrawingPadding().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { RoundIcon(Icons.Rounded.Close, "Close", onClick = onClose); Spacer(Modifier.width(12.dp)); Title("About you") }
            Head("Your goal"); GoalPart(a)
            Head("Your body", Modifier.padding(top = 8.dp)); Dim(WHY_BODY); BodyPart(a)
            Head("Make it yours", Modifier.padding(top = 8.dp)); CarePart(a)
        }
        Box(Modifier.padding(20.dp, 8.dp, 20.dp, 16.dp)) { BigButton("Update my plan", enabled = a.numbersOk) { onSave(a.profile) } }
    }
}
