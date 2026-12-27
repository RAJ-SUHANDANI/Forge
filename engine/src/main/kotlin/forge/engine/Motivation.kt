package forge.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.IsoFields
import kotlin.math.roundToInt
import kotlin.random.Random

// ---- streak -----------------------------------------------------------------------------------

data class Streak(
    val current: Int = 0, val best: Int = 0, val shields: Int = 1,
    /** The last day already accounted for. */
    val settledTo: LocalDate? = null,
    val lastTrained: LocalDate? = null,
    /** True after a streak ended, until the next workout. Earns the comeback bonus. */
    val comeback: Boolean = false,
    val shieldedDays: Set<LocalDate> = emptySet(),
) {
    fun trainedOn(day: LocalDate) = lastTrained == day
}

object Streaks {
    const val MAX_SHIELDS = 3
    const val MAX_RECOVERY_DAYS = 3

    /**
     * Accounts for every full day that passed since we last looked.
     * Recovery days are free, a shield covers a missed day, otherwise the streak ends.
     */
    fun settle(s: Streak, today: LocalDate, recovery: Set<DayOfWeek>): Streak {
        val from = s.settledTo ?: return s
        var r = s
        var day = from.plusDays(1)
        while (day.isBefore(today)) {
            if (r.current == 0) { r = r.copy(settledTo = today.minusDays(1)); break }
            r = when {
                day.dayOfWeek in recovery -> r.copy(settledTo = day)
                r.shields > 0 -> r.copy(settledTo = day, shields = r.shields - 1, shieldedDays = r.shieldedDays + day)
                else -> r.copy(settledTo = day, current = 0, comeback = true)
            }
            day = day.plusDays(1)
        }
        return r
    }

    fun train(before: Streak, today: LocalDate, recovery: Set<DayOfWeek>): Streak {
        val s = settle(before, today, recovery)
        if (s.lastTrained == today) return s
        // A clock set backwards must never damage the streak.
        if (s.lastTrained != null && today.isBefore(s.lastTrained)) return s
        val now = s.current + 1
        val shield = if (now % 7 == 0) 1 else 0
        return s.copy(
            current = now, best = maxOf(s.best, now), settledTo = today, lastTrained = today,
            comeback = false, shields = (s.shields + shield).coerceAtMost(MAX_SHIELDS),
        )
    }

    val milestones = listOf(3, 7, 14, 21, 30, 50, 66, 100, 150, 200, 365)
    fun nextMilestone(n: Int) = milestones.firstOrNull { it > n } ?: ((n / 100 + 1) * 100)
}

// ---- XP and level -----------------------------------------------------------------------------

data class Level(val number: Int, val into: Int, val need: Int) { val fraction get() = into.toFloat() / need }

data class SetScore(val exercise: Exercise, val done: Int, val target: Int, val perfect: Int, val bestCombo: Int)

data class XpLine(val label: String, val amount: Int)

object Xp {
    private fun need(level: Int) = 100 + 50 * (level - 1)
    fun level(total: Int): Level {
        var n = 1; var left = total.coerceAtLeast(0)
        while (left >= need(n)) { left -= need(n); n++ }
        return Level(n, left, need(n))
    }

    fun ofSet(s: SetScore) = when (s.exercise) {
        Exercise.PUSHUP -> s.done * 2
        Exercise.SITUP -> (s.done * 1.5).roundToInt()
        Exercise.SQUAT, Exercise.LUNGE, Exercise.BRIDGE -> s.done
        Exercise.PLANK, Exercise.WALLSIT -> s.done / 3
    }

    fun workout(sets: List<SetScore>, firstToday: Boolean, streak: Int, comeback: Boolean): List<XpLine> {
        val lines = mutableListOf<XpLine>()
        val work = sets.sumOf { ofSet(it) }
        lines += XpLine("Work done", work)
        val perfect = sets.sumOf { it.perfect }
        if (perfect > 0) lines += XpLine("$perfect perfect reps", perfect)
        if (sets.none { it.done > 0 }) return listOf(XpLine("Work done", 0))
        if (firstToday) {
            lines += XpLine("Showed up today", 50)
            if (streak > 1) lines += XpLine("$streak-day streak", (streak * 3).coerceAtMost(90))
            if (comeback) lines += XpLine("Comeback bonus", 75)
        }
        if (sets.all { it.target > 0 && it.done >= it.target }) lines += XpLine("Every target hit", 30)
        return lines
    }
}

// ---- strength rank ----------------------------------------------------------------------------

data class Rank(val index: Int, val name: String, val line: String)

object Ranks {
    val all = listOf(
        "Raw Ore" to "Everything strong starts here.", "Iron" to "The shape is starting to show.", "Bronze" to "Heat is working.",
        "Steel" to "Harder than last month.", "Tempered" to "Pressure made you better.", "Silver" to "Polished by repetition.",
        "Gold" to "Rare, and earned.", "Titanium" to "Light on words. Heavy on work.", "Diamond" to "Nothing scratches you.",
        "Obsidian" to "Forged in fire.", "Meteorite" to "Not from around here.", "Forgemaster" to "You make the standard.",
    ).mapIndexed { i, (n, l) -> Rank(i, n, l) }

    private val table = mapOf(
        Exercise.PUSHUP to listOf(1, 5, 10, 15, 20, 26, 32, 40, 48, 58, 70, 85),
        Exercise.SQUAT to listOf(5, 15, 25, 35, 45, 55, 65, 78, 90, 105, 120, 140),
        Exercise.SITUP to listOf(3, 8, 15, 22, 30, 38, 46, 55, 65, 76, 88, 100),
        Exercise.PLANK to listOf(10, 20, 35, 50, 70, 95, 120, 150, 180, 220, 260, 300),
    )

    /** 0..11, or -1 below the first step. */
    fun of(e: Exercise, best: Int) = table.getValue(e).indexOfLast { best >= it }
    fun nextTarget(e: Exercise, best: Int): Int? = table.getValue(e).firstOrNull { it > best }

    /** Average of the camera moves you train, so an injury does not hold your rank down. */
    fun overall(best: Map<Exercise, Int>, moves: Collection<Exercise> = Exercise.entries): Rank {
        val steps = moves.filter { it.camera }.map { of(it, best[it] ?: 0).coerceAtLeast(0) }
        return all[if (steps.isEmpty()) 0 else steps.average().toInt()]
    }
}

// ---- daily quests -----------------------------------------------------------------------------

data class DayStats(
    val workouts: Int = 0, val reps: Map<Exercise, Int> = emptyMap(), val perfect: Int = 0,
    val bestCombo: Int = 0, val setsOnTarget: Int = 0, val moves: Int = 0,
) {
    val totalReps get() = reps.filterKeys { !it.timed }.values.sum()
}

data class Quest(val id: String, val title: String, val target: Int, val xp: Int, private val read: (DayStats) -> Int) {
    fun progress(d: DayStats) = read(d).coerceAtMost(target)
    fun done(d: DayStats) = read(d) >= target
}

object Quests {
    const val ALL_DONE_XP = 60

    /** Three a day: the first is always just showing up, so the day starts with an easy win. */
    fun forDay(day: LocalDate, maxes: Map<Exercise, Double>, who: Profile = Profile()): List<Quest> {
        val r = Random(day.toEpochDay() * 7919)
        fun m(e: Exercise) = maxes[e] ?: Planner.defaultMaxes().getValue(e)
        fun reps(e: Exercise, k: Double) = Quest("reps_$e", "", 1, 30) { it.reps[e] ?: 0 }.let {
            val t = (m(e) * k).roundToInt().coerceAtLeast(3)
            it.copy(title = if (e.timed) "${e.label}: hold ${formatSeconds(t)} in total" else "Do $t ${e.label.lowercase()}", target = t)
        }
        // Reachable on any workout type.
        val volume = who.anchors.map { reps(it, 1.0) }.random(r)
        val targets = Quest("targets", "Hit your target in 3 sets", 3, 35) { it.setsOnTarget }
        // Perfect reps and combos need the camera.
        val skill = if (who.anchors.none { it.camera && !it.timed }) targets else listOf(
            Quest("perfect", "Land 5 perfect reps", 5, 35) { it.perfect },
            Quest("combo", "Get a 6-rep combo", 6, 35) { it.bestCombo }, targets,
        ).random(r)
        return listOf(Quest("show", "Finish a workout, walk or run", 1, 20) { it.workouts + it.moves }, volume, skill)
    }
}

// ---- reward chest -----------------------------------------------------------------------------

enum class Rarity(val label: String) { COMMON("Common"), RARE("Rare"), EPIC("Epic"), LEGENDARY("Legendary") }

enum class Accent(val label: String, val rarity: Rarity?) {
    MINT("Red", null), OCEAN("Cobalt", Rarity.RARE), SUNSET("Orange", Rarity.RARE), LIME("Volt", Rarity.RARE),
    ROSE("Pink", Rarity.EPIC), VIOLET("Violet", Rarity.EPIC), GOLD("Gold", Rarity.LEGENDARY),
}

sealed interface Reward {
    val rarity: Rarity
    data class BonusXp(override val rarity: Rarity, val amount: Int) : Reward
    data class Shield(override val rarity: Rarity = Rarity.RARE) : Reward
    data class NewAccent(val accent: Accent) : Reward { override val rarity get() = accent.rarity ?: Rarity.COMMON }
}

object Chest {
    /** After this many chests without an epic, the next one is at least epic. */
    const val PITY = 7

    /** A prize for a full day is never below [least]. */
    fun open(random: Random, sinceEpic: Int, owned: Set<Accent>, shields: Int, least: Rarity = Rarity.COMMON): Reward {
        val roll = random.nextInt(100)
        val rarity = when {
            roll < 4 -> Rarity.LEGENDARY
            roll < 16 || sinceEpic >= PITY -> Rarity.EPIC
            roll < 45 -> Rarity.RARE
            else -> Rarity.COMMON
        }.coerceAtLeast(least)
        val accents = Accent.entries.filter { it.rarity == rarity && it !in owned }
        return when (rarity) {
            Rarity.COMMON -> Reward.BonusXp(rarity, 10 + random.nextInt(5) * 5)
            Rarity.RARE -> if (shields < Streaks.MAX_SHIELDS && random.nextBoolean()) Reward.Shield()
                else accents.randomOrNull(random)?.let { Reward.NewAccent(it) } ?: Reward.BonusXp(rarity, 60)
            Rarity.EPIC -> accents.randomOrNull(random)?.let { Reward.NewAccent(it) } ?: Reward.BonusXp(rarity, 120)
            Rarity.LEGENDARY -> accents.randomOrNull(random)?.let { Reward.NewAccent(it) } ?: Reward.BonusXp(rarity, 250)
        }
    }
}

// ---- weekly challenge -------------------------------------------------------------------------

data class Challenge(val id: String, val exercise: Exercise, val bronze: Int, val silver: Int, val gold: Int) {
    fun medal(n: Int) = when { n >= gold -> 3; n >= silver -> 2; n >= bronze -> 1; else -> 0 }
    fun nextTarget(n: Int) = when (medal(n)) { 0 -> bronze; 1 -> silver; else -> gold }
}

object Challenges {
    val medalNames = listOf("", "Bronze", "Silver", "Gold")
    val medalXp = listOf(0, 50, 75, 125)

    fun weekId(day: LocalDate) = "%d-W%02d".format(day.get(IsoFields.WEEK_BASED_YEAR), day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
    fun weekStart(day: LocalDate): LocalDate = day.minusDays((day.dayOfWeek.value - 1).toLong())

    fun make(day: LocalDate, who: Profile = Profile(), max: (Exercise) -> Double): Challenge {
        // Anchor moves appear in every kind of plan, so the week's goal is always reachable.
        val e = who.anchors.let { it[((weekStart(day).toEpochDay() / 7) % it.size).toInt()] }
        fun t(k: Int, least: Int) = ((max(e) * k / 5).roundToInt() * 5).coerceAtLeast(least)
        val bronze = t(3, 5)
        val silver = t(5, bronze + 5)
        return Challenge(weekId(day), e, bronze, silver, t(8, silver + 5))
    }
}

// ---- achievements -----------------------------------------------------------------------------

data class Lifetime(
    val reps: Map<Exercise, Int> = emptyMap(), val workouts: Int = 0, val bestStreak: Int = 0, val level: Int = 1,
    val perfect: Int = 0, val bestCombo: Int = 0, val golds: Int = 0, val comebacks: Int = 0, val sparks: Int = 0,
    /** Whole kilometres on foot or by bike, longest single run, most steps in one day, days at your step goal. */
    val km: Int = 0, val longestRun: Int = 0, val bestSteps: Int = 0, val stepDays: Int = 0,
    /** Days on which everything was finished. */
    val fullDays: Int = 0,
)

data class Achievement(val id: String, val title: String, val detail: String, val target: Int, val xp: Int, private val read: (Lifetime) -> Int) {
    fun value(l: Lifetime) = read(l)
    fun done(l: Lifetime) = read(l) >= target
    fun fraction(l: Lifetime) = (read(l).toFloat() / target).coerceIn(0f, 1f)
}

object Achievements {
    val all: List<Achievement> = buildList {
        fun tiers(id: String, xp: List<Int>, targets: List<Int>, names: List<String>, detail: (Int) -> String, read: (Lifetime) -> Int) =
            targets.forEachIndexed { i, t -> add(Achievement("$id$t", names[i], detail(t), t, xp[i], read)) }
        val x5 = listOf(25, 50, 100, 150, 250)
        tiers("push", x5, listOf(50, 250, 1000, 2500, 5000), listOf("First Push", "Pressing On", "Thousand Push", "Iron Chest", "Pushing Limits"), { "$it push-ups in total" }) { it.reps[Exercise.PUSHUP] ?: 0 }
        tiers("squat", x5, listOf(100, 500, 1500, 4000, 8000), listOf("Leg Day", "Solid Base", "Tree Trunks", "Unshakable", "Pillars"), { "$it squats in total" }) { it.reps[Exercise.SQUAT] ?: 0 }
        tiers("situp", x5, listOf(50, 250, 1000, 2500, 5000), listOf("Core Curious", "Core Crew", "Thousand Curls", "Steel Core", "Unbreakable"), { "$it sit-ups in total" }) { it.reps[Exercise.SITUP] ?: 0 }
        tiers("plank", listOf(25, 75, 150), listOf(300, 1800, 3600), listOf("Holding Steady", "Half-Hour Hold", "The Long Hour"), { "${it / 60} minutes of plank in total" }) { it.reps[Exercise.PLANK] ?: 0 }
        val x3 = listOf(25, 75, 150)
        tiers("lunge", x3, listOf(50, 500, 2000), listOf("One Step", "Long Stride", "Mountain Legs"), { "$it lunges in total" }) { it.reps[Exercise.LUNGE] ?: 0 }
        tiers("bridge", x3, listOf(50, 500, 2000), listOf("Bridge Builder", "Solid Span", "Load Bearing"), { "$it glute bridges in total" }) { it.reps[Exercise.BRIDGE] ?: 0 }
        tiers("wallsit", x3, listOf(300, 1800, 3600), listOf("Invisible Chair", "Part of the Wall", "Keystone"), { "${it / 60} minutes of wall sits in total" }) { it.reps[Exercise.WALLSIT] ?: 0 }
        tiers("work", x5, listOf(1, 10, 30, 75, 150), listOf("Day One", "Finding Rhythm", "This Is Who I Am", "Machine", "Lifer"), { if (it == 1) "Finish your first workout" else "Finish $it workouts" }) { it.workouts }
        tiers("streak", listOf(30, 60, 100, 200, 300, 500), listOf(3, 7, 14, 30, 66, 100), listOf("Spark", "One Full Week", "Two Weeks Strong", "Monthly Fire", "It's a Habit", "Triple Digits"), { "Reach a $it-day streak" }) { it.bestStreak }
        tiers("perfect", listOf(25, 75, 200), listOf(25, 200, 1000), listOf("Clean Work", "Form First", "Textbook"), { "$it perfect reps" }) { it.perfect }
        tiers("combo", listOf(25, 60, 125), listOf(10, 20, 40), listOf("On a Roll", "Unstoppable", "In the Zone"), { "$it good reps in a row" }) { it.bestCombo }
        tiers("km", x5, listOf(5, 25, 100, 250, 500), listOf("Out the Door", "Explorer", "Hundred Club", "Long Haul", "Atlas"), { "$it kilometres in total" }) { it.km }
        tiers("run", listOf(40, 75, 150, 300), listOf(1, 5, 10, 21), listOf("First Kilometre", "Five K", "Ten K", "Half Marathon"), { if (it == 1) "Run 1 kilometre in one go" else "Run $it kilometres in one go" }) { it.longestRun }
        tiers("steps", listOf(25, 75, 150), listOf(5000, 10000, 20000), listOf("On Your Feet", "Five Figures", "Restless"), { "%,d steps in one day".format(java.util.Locale.US, it) }) { it.bestSteps }
        tiers("stepdays", x3, listOf(3, 20, 75), listOf("Goal Getter", "Daily Mover", "Perpetual Motion"), { "Reach your step goal on $it days" }) { it.stepDays }
        tiers("full", x5, listOf(1, 7, 30, 75, 150), listOf("Whole Day", "Seven for Seven", "The Complete Package", "Relentless", "Built Different"), { if (it == 1) "Complete a full day" else "Complete $it full days" }) { it.fullDays }
        tiers("level", listOf(25, 75, 150), listOf(5, 10, 25), listOf("Warming Up", "Double Figures", "Veteran"), { "Reach level $it" }) { it.level }
        add(Achievement("comeback", "Got Back Up", "Train again after a broken streak", 1, 75) { it.comebacks })
        add(Achievement("spark", "Showed Up Anyway", "Finish a 2-Minute Spark on a hard day", 1, 40) { it.sparks })
        add(Achievement("gold", "Gold Week", "Win gold in a weekly challenge", 1, 75) { it.golds })
    }
}

// ---- words ------------------------------------------------------------------------------------

object Coach {
    fun greeting(s: Streak, today: LocalDate, recovery: Boolean, name: String, hour: Int): Pair<String, String> {
        val who = if (name.isBlank()) "" else ", $name"
        val hello = when (hour) { in 5..11 -> "Good morning$who"; in 12..16 -> "Good afternoon$who"; in 17..22 -> "Good evening$who"; else -> "Still up$who?" }
        val next = Streaks.nextMilestone(s.current)
        val line = when {
            s.trainedOn(today) -> pick(today, "Done for today. That's one more day you kept your word.", "Today is in the bank. Rest well.", "You showed up. That's the whole secret.")
            s.comeback -> "Streaks end. You don't. A comeback bonus is waiting."
            recovery -> "Recovery day. Your streak is safe, so rest or move lightly."
            s.current == 0 -> "One small workout starts the fire."
            next - s.current == 1 -> "One workout from a $next-day streak."
            else -> pick(today, "Day ${s.current + 1} is yours. Keep the fire going.", "Start with one rep. The rest follows.", "You never regret the workout you did.", "Future you is watching. Make it count.")
        }
        return hello to line
    }

    private fun pick(day: LocalDate, vararg lines: String) = lines[(day.toEpochDay() % lines.size).toInt()]
    val cheers = listOf("Nice", "Strong", "Clean", "Keep going", "That's it", "Looking good")
}
