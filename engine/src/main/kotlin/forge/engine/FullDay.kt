package forge.engine

import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

// ---- the full day -----------------------------------------------------------------------------

/** One of the things that make a day complete. */
data class DayPart(val id: String, val title: String, val now: Int, val goal: Int) { val done get() = now >= goal; val fraction get() = (now.toFloat() / goal).coerceIn(0f, 1f) }

/** Train, move and finish your quests: then the day is full and a prize is yours. */
object FullDay {
    const val XP = 80; const val QUESTS = 2
    /** On a recovery day resting counts as training, and quests are not asked for, because they need a workout. */
    fun parts(trained: Boolean, recovery: Boolean, steps: Int, stepGoal: Int, stepsOn: Boolean, quests: Int): List<DayPart> = buildList {
        // Without a step counter there has to be something left to do on a recovery day.
        val rest = recovery && stepsOn && !trained
        add(DayPart("train", if (rest) "Rest" else "Train", if (trained || rest) 1 else 0, 1))
        if (stepsOn) add(DayPart("steps", "Steps", steps, stepGoal.coerceAtLeast(1)))
        if (!recovery) add(DayPart("quests", "Quests", quests.coerceAtMost(QUESTS), QUESTS))
    }
    fun complete(parts: List<DayPart>) = parts.isNotEmpty() && parts.all { it.done }
    /** Every seventh full day the prize is at least epic. */
    fun least(number: Int) = if (number % 7 == 0) Rarity.EPIC else Rarity.RARE
    /** Full days in a row up to today. Today does not break it while it is still open. */
    fun run(days: Set<LocalDate>, today: LocalDate): Int { var d = if (today in days) today else today.minusDays(1); var n = 0; while (d in days) { n++; d = d.minusDays(1) }; return n }
}

// ---- reminders --------------------------------------------------------------------------------

/** Moments of the day at which a reminder may come. TRAIN is the time you chose. */
enum class Slot(val at: LocalTime?) { MORNING(LocalTime.of(8, 30)), NOON(LocalTime.of(12, 30)), MOVE(LocalTime.of(16, 0)), TRAIN(null), AGAIN(null), EVENING(LocalTime.of(19, 30)), LAST(LocalTime.of(20, 45)) }

enum class Push(val label: String, val detail: String, val slots: Set<Slot>) {
    LIGHT("Light", "Your workout time, and a last call when your streak is at risk", setOf(Slot.TRAIN, Slot.LAST)),
    NORMAL("Steady", "Also a morning plan, a nudge to walk when you fall behind, and an evening check", setOf(Slot.MORNING, Slot.MOVE, Slot.TRAIN, Slot.EVENING, Slot.LAST)),
    HARD("Push me", "Also at midday, and again an hour after your workout time if you haven't trained", Slot.entries.toSet());

    /** When everything comes, in order. Fixed moments too close to your workout time are left out. */
    fun times(train: LocalTime): Map<Slot, LocalTime> {
        val t = train.toSecondOfDay() / 60; val again = t + 60
        return slots.mapNotNull { s -> val m = when (s) { Slot.TRAIN -> t; Slot.AGAIN -> again.takeIf { it <= 22 * 60 && kotlin.math.abs(it - (20 * 60 + 45)) >= 40 }; else -> (s.at!!.toSecondOfDay() / 60).takeIf { kotlin.math.abs(it - t) >= 40 && (s == Slot.LAST || Slot.AGAIN !in slots || kotlin.math.abs(it - again) >= 40) } }
            m?.let { s to LocalTime.of(it / 60, it % 60) } }.sortedBy { it.second }.toMap()
    }
}

/** What a reminder button does. */
enum class Go { PLAN, SPARK, WALK, OPEN }
data class Nudge(val title: String, val text: String, val go: Go = Go.OPEN)

/** Everything a reminder needs to know about the day. */
data class DayNow(
    val day: LocalDate, val name: String = "", val recovery: Boolean = false, val streak: Int = 0, val comeback: Boolean = false, val trained: Boolean = false,
    val workout: String = "", val minutes: Int = 14, val steps: Int = 0, val stepGoal: Int = 7000, val stepsOn: Boolean = true, val questsLeft: Int = 2, val full: Boolean = false,
)

/** Words for every reminder. Null means there is nothing worth interrupting you for. */
object Nudges {
    private fun n(k: Int) = "%,d".format(java.util.Locale.US, k)
    private fun walk(steps: Int) = (steps / 105.0).roundToInt().coerceAtLeast(2)
    private fun pick(d: DayNow, vararg s: String) = s[(d.day.toEpochDay() % s.size).toInt()]

    fun text(slot: Slot, d: DayNow): Nudge? {
        if (d.full) return null
        val left = if (d.stepsOn) (d.stepGoal - d.steps).coerceAtLeast(0) else 0; val next = Streaks.nextMilestone(d.streak); val who = if (d.name.isBlank()) "" else ", ${d.name}"
        // A walk is only suggested when the day is really behind.
        fun behind(share: Double) = d.stepsOn && d.steps < d.stepGoal * share
        return when (slot) {
            Slot.MORNING -> if (d.trained) null else if (d.recovery) { if (d.stepsOn) Nudge("Recovery day$who", "Rest your muscles. ${n(d.stepGoal)} easy steps make it a full day, with a prize.") else null }
                else Nudge(if (d.streak > 0) "Day ${d.streak + 1} starts now$who" else "Good morning$who", "Today: ${d.workout}, ${d.minutes} minutes" + (if (d.stepsOn) ", and ${n(d.stepGoal)} steps." else ".") + pick(d, " Finish both and a prize is yours.", " Pick your moment now.", " Small and done beats big and planned."), Go.PLAN)
            Slot.NOON -> if (behind(.3)) Nudge("Stretch your legs", "${n(d.steps)} steps so far. A 10-minute walk now adds about 1,000.", Go.WALK) else if (!d.trained && !d.recovery) Nudge("Got 2 minutes?", "A quick Spark now keeps your streak safe for today.", Go.SPARK) else null
            Slot.MOVE -> if (behind(.55)) Nudge(pick(d, "Time to move", "Your legs are waiting", "Get up and go"), "${n(d.steps)} of ${n(d.stepGoal)} steps. A ${walk((d.stepGoal * .7 - d.steps).toInt()).coerceIn(5, 30)}-minute walk puts you back on track.", Go.WALK) else null
            Slot.TRAIN -> when {
                d.trained || d.recovery -> null
                d.comeback -> Nudge("Your comeback starts here", "Bonus XP is waiting. One small workout.", Go.PLAN)
                d.streak == 0 -> Nudge("Light the fire", "${d.workout} is ready. ${d.minutes} minutes, or just 2.", Go.PLAN)
                next - d.streak == 1 -> Nudge("One workout from a $next-day streak", "${d.workout}, ${d.minutes} minutes. Go get it.", Go.PLAN)
                else -> Nudge("It's go time$who", pick(d, "${d.workout}, ${d.minutes} minutes. Start with one rep.", "Day ${d.streak + 1}: ${d.workout}. Your reward card is waiting.", "${d.workout} is loaded. You never regret the one you did."), Go.PLAN)
            }
            Slot.AGAIN -> if (d.trained || d.recovery) null else Nudge("Still in?", "Shoes on, phone against the wall, press start. ${d.minutes} minutes and you're done.", Go.PLAN)
            Slot.EVENING -> { val train = !d.trained && !d.recovery; when {
                train && left > 0 -> Nudge("Two things left today", "${d.workout} and ${n(left)} steps. Start with the workout.", Go.PLAN)
                train -> Nudge("Only the workout is left", "Steps are done. ${d.minutes} minutes and the prize is yours.", Go.PLAN)
                left in 1..6000 -> Nudge("${n(left)} steps to go", "About ${walk(left)} minutes of walking, and your day is complete.", Go.WALK)
                left == 0 && d.questsLeft > 0 && !d.recovery -> Nudge(if (d.questsLeft == 1) "One quest left" else "${d.questsLeft} quests left", "Finish it and your prize is ready to open.")
                else -> null } }
            Slot.LAST -> if (!d.trained && !d.recovery && d.streak > 0) Nudge("Keep your ${d.streak}-day streak", "A 2-minute Spark is enough. That's all it takes today.", Go.SPARK) else null
        }
    }
}
