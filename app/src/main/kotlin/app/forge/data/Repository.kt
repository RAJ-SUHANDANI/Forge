package app.forge.data

import androidx.room.withTransaction
import forge.engine.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import kotlin.random.Random

/** Everything the screens need, worked out from the database in one place. */
data class Snapshot(
    val player: Player, val today: LocalDate, val states: Map<Exercise, ExerciseState>, val workouts: List<WorkoutRow>,
    val sets: List<SetRow>, val xp: Int, val unlocks: Set<String>, val day: DayRow, val challenge: Challenge,
    val logs: Map<String, DayLog>, val routines: List<Routine>,
    val moves: List<MoveRow> = emptyList(), val steps: Map<String, Int> = emptyMap(), val stepGoalDays: Int = 0,
) {
    val streak = player.toStreak()
    val level = Xp.level(xp)
    val recovery = today.dayOfWeek in player.recovery
    val profile = player.profile
    val plan = Planner.workout(day.maxes, player.minutes, today, recovery, profile)
    val spark = Planner.spark(day.maxes, profile)
    val quests = Quests.forDay(today, day.maxes, profile)
    val dayStats = statsOf(sets.filter { it.date == today.toString() }, workouts.count { it.date == today.toString() }, moves.count { it.counted && it.date == today.toString() })
    val best = bests(sets)
    val rank = Ranks.overall(best, profile.allowed)
    val lifetime = lifetimeOf(player, sets, workouts, level.number, unlocks, moves, steps.values.maxOrNull() ?: 0, stepGoalDays)
    val weekProgress = weekTotal(sets, today, challenge.exercise)
    val accents = Accent.entries.filter { it.rarity == null || "accent:${it.name}" in unlocks }.toSet()
    val fullDays = unlocks.filter { it.startsWith("full:") }.map { LocalDate.parse(it.drop(5)) }.toSet()
    /** Full days whose prize has not been opened yet, oldest first. */
    val prizes = fullDays.filter { "prize:$it" !in unlocks }.sorted()
    val fullRun = FullDay.run(fullDays, today)
    val trainedDays = (workouts.map { it.date } + moves.filter { it.counted }.map { it.date }).toSet()
    val kg = logs.values.filter { it.weight != null }.maxByOrNull { it.date }?.weight ?: player.weightKg ?: Burn.USUAL_KG
    val cm = player.heightCm ?: Burn.USUAL_CM
    val move = moveDay(today)
    /** What makes today complete. */
    val parts = FullDay.parts(today.toString() in trainedDays, recovery, move.steps, player.stepGoal, player.stepsOn, quests.count { it.done(dayStats) })
    fun moveDay(d: LocalDate): MoveDay {
        val k = d.toString(); val m = moves.filter { it.date == k }; val s = sets.filter { it.date == k }; val steps = steps[k] ?: 0
        // Steps taken during a recorded walk or run are already part of it.
        val spare = (steps - m.filter { it.move.onFoot }.sumOf { it.steps }).coerceAtLeast(0)
        return MoveDay(steps, m.sumOf { it.meters } + spare * Steps.length(Move.WALK, cm), (m.sumOf { it.movingSec } + s.sumOf { minOf(it.seconds, Planner.workSeconds(SetSpec(it.ex, it.done, 0)) * 2) }) / 60,
            (m.sumOf { it.kcal } + s.sumOf { Burn.set(SetSpec(it.ex, it.done, 0), it.seconds, kg) } + Burn.steps(spare, cm, kg)).toInt())
    }
    fun maxOf(e: Exercise) = states[e]?.workingMax ?: Planner.defaultMaxes().getValue(e)
    fun calibration(e: Exercise): Calibration {
        val s = states[e]; val r = s?.calRest; val d = s?.calDeep
        return if (r != null && d != null) Calibration(r, d) else Calibration.default(e)
    }
}

/** [km] and [kcal] are estimates that include every step of the day. */
data class MoveDay(val steps: Int, val meters: Double, val minutes: Int, val kcal: Int)

fun statsOf(sets: List<SetRow>, workouts: Int, moves: Int = 0) = DayStats(
    workouts, sets.groupBy { it.ex }.mapValues { (_, l) -> l.sumOf { it.done } }, sets.sumOf { it.perfect },
    sets.maxOfOrNull { it.bestCombo } ?: 0, sets.count { it.target > 0 && it.done >= it.target }, moves,
)
fun bests(sets: List<SetRow>): Map<Exercise, Int> = sets.groupBy { it.ex }.mapValues { (_, l) -> l.maxOf { it.verified } }
fun weekTotal(sets: List<SetRow>, day: LocalDate, e: Exercise): Int {
    val from = Challenges.weekStart(day).toString(); val to = Challenges.weekStart(day).plusDays(6).toString()
    return sets.filter { it.ex == e && it.date in from..to }.sumOf { it.done }
}
fun lifetimeOf(p: Player, sets: List<SetRow>, workouts: List<WorkoutRow>, level: Int, unlocks: Set<String>, moves: List<MoveRow> = emptyList(), bestSteps: Int = 0, stepDays: Int = 0) = Lifetime(
    sets.groupBy { it.ex }.mapValues { (_, l) -> l.sumOf { it.done } }, workouts.size, p.bestStreak, level, sets.sumOf { it.perfect },
    sets.maxOfOrNull { it.bestCombo } ?: 0, unlocks.count { it.startsWith("medal:") && it.endsWith(":3") }, p.comebacks, workouts.count { it.kind == "spark" },
    (moves.sumOf { it.meters } / 1000).toInt(), ((moves.filter { it.move == Move.RUN }.maxOfOrNull { it.meters } ?: 0.0) / 1000).toInt(), bestSteps, stepDays, unlocks.count { it.startsWith("full:") },
)

/** A best for a walk, run, hike or ride. */
data class Record(val title: String, val value: String, val before: String)
data class NewBest(val exercise: Exercise, val before: Int, val now: Int)

/** What one finished workout earned, in the order it is celebrated. */
data class Rewards(
    val lines: List<XpLine>, val levelBefore: Level, val levelAfter: Level, val streakBefore: Int, val streakAfter: Int, val firstToday: Boolean,
    val quests: List<Quest>, val allQuests: Boolean, val medal: Int, val achievements: List<Achievement>, val newBests: List<NewBest>,
    val rankBefore: Rank, val rankAfter: Rank, val chest: Boolean, val shieldEarned: Boolean,
    val records: List<Record> = emptyList(), val move: MoveRow? = null,
) { val xp get() = lines.sumOf { it.amount } }

class Repository(private val db: ForgeDb, private val clock: () -> Long = System::currentTimeMillis) {
    private val dao = db.dao()
    private val road = db.moves()
    private val today = MutableStateFlow(LocalDate.now())

    private data class A(val p: Player?, val s: List<ExerciseState>, val w: List<WorkoutRow>, val sets: List<SetRow>, val xp: List<XpRow>)
    private data class B(val u: List<Unlock>, val d: List<DayRow>, val c: List<ChallengeRow>, val l: List<DayLog>, val r: List<Routine>)

    /** Null until the first day has been prepared. */
    val snapshot: Flow<Snapshot?> = combine(
        combine(dao.playerFlow(), dao.statesFlow(), dao.workoutsFlow(), dao.setsFlow(), dao.xpFlow(), ::A),
        combine(dao.unlocksFlow(), dao.daysFlow(), dao.challengesFlow(), dao.logsFlow(), dao.routinesFlow(), ::B), today, road.movesFlow(), road.stepsFlow(),
    ) { a, b, now, moves, steps ->
        val p = a.p ?: return@combine null
        val day = b.d.find { it.date == now.toString() } ?: return@combine null
        val ch = b.c.find { it.id == Challenges.weekId(now) } ?: return@combine null
        Snapshot(p, now, a.s.associateBy { Exercise.valueOf(it.exercise) }, a.w, a.sets, a.xp.sumOf { it.amount }, b.u.map { it.id }.toSet(), day, ch.model, b.l.associateBy { it.date }, b.r,
            moves, steps.associate { it.date to it.count }, a.xp.count { it.ref.startsWith("steps:") })
    }.flowOn(Dispatchers.Default)

    /** Call whenever the app opens: settles missed days, rescues interrupted workouts, prepares today. */
    suspend fun openDay(date: LocalDate = LocalDate.now(), appStarted: Long = Long.MAX_VALUE) {
        beginDay(date)
        dao.workouts().filter { !it.finished }.forEach { w ->
            if (dao.setsOf(w.id).any { it.done > 0 }) finish(w.id, Feel.RIGHT) else dao.deleteWorkout(w.id)
        }
        road.moves().filter { !it.finished && it.startedAt < appStarted }.forEach { finishMove(it.id) }
        db.withTransaction { dao.player()?.let { p -> if (p.onboarded) { val out = Payout("$date"); if (fullDay(date, p, out)) payAchievements(p, out) } } }
    }

    /** Turns the page at midnight: steps, quests and the plan start fresh, also while the app stays open. Leaves a running workout alone. */
    suspend fun beginDay(date: LocalDate = LocalDate.now()) {
        db.withTransaction {
            val p = dao.player() ?: Player()
            dao.save(p.with(Streaks.settle(p.toStreak(), date, p.recovery)))
            if (dao.states().isEmpty()) Planner.defaultMaxes().forEach { (e, m) -> dao.save(ExerciseState(e.name, m)) }
        }
        prepare(date); today.value = date
    }

    private suspend fun prepare(date: LocalDate) = db.withTransaction {
        val maxes = workingMaxes()
        if (dao.day(date.toString()) == null) dao.save(dayRow(date))
        val c = Challenges.make(date, dao.player()?.profile ?: Profile()) { maxes.getValue(it) }
        dao.insert(ChallengeRow(c.id, c.exercise.name, c.bronze, c.silver, c.gold))
    }

    private suspend fun dayRow(date: LocalDate): DayRow {
        val maxes = workingMaxes()
        val off = dao.player()?.lastTrained?.let { Planner.daysBetween(LocalDate.parse(it), date) } ?: 0
        return DayRow.of(date.toString()) { Planner.afterBreak(maxes.getValue(it), off) }
    }

    /** Saves "About you". Numbers you already trained or entered stay; only moves you never had get a starting number. */
    suspend fun saveProfile(who: Profile) = db.withTransaction {
        dao.save((dao.player() ?: Player()).with(who))
        val have = dao.states().map { it.exercise }.toSet()
        who.startMaxes().forEach { (e, v) -> if (e.name !in have) dao.save(ExerciseState(e.name, v)) }
        refreshToday()
        // A weekly goal must never ask for a move that is now off limits.
        val now = dao.challenges().find { it.id == Challenges.weekId(today.value) }
        if (now == null || now.model.exercise !in who.anchors) newChallenge(who)
    }
    private suspend fun newChallenge(who: Profile) {
        val maxes = workingMaxes(); val c = Challenges.make(today.value, who) { maxes.getValue(it) }
        dao.replace(ChallengeRow(c.id, c.exercise.name, c.bronze, c.silver, c.gold))
    }

    private suspend fun workingMaxes(): Map<Exercise, Double> =
        Planner.defaultMaxes() + dao.states().associate { Exercise.valueOf(it.exercise) to it.workingMax }

    suspend fun editPlayer(change: (Player) -> Player) = db.withTransaction { dao.save(change(dao.player() ?: Player())) }

    /** Saves first-run answers and rebuilds today around them. */
    suspend fun setMaxes(maxes: Map<Exercise, Int>) = db.withTransaction {
        val old = dao.states().associateBy { it.exercise }
        maxes.forEach { (e, v) -> dao.save((old[e.name] ?: ExerciseState(e.name, 1.0)).copy(workingMax = v.coerceIn(1, 1000).toDouble())) }
        refreshToday()
        newChallenge(dao.player()?.profile ?: Profile())
    }

    private suspend fun refreshToday() {
        val d = today.value
        val alreadyTrained = dao.player()?.lastTrained == d.toString()
        if (!alreadyTrained) dao.save(dayRow(d))
    }

    suspend fun saveCalibration(e: Exercise, c: Calibration?) = db.withTransaction {
        val s = dao.states().find { it.exercise == e.name } ?: ExerciseState(e.name, Planner.defaultMaxes().getValue(e))
        dao.save(s.copy(calRest = c?.rest, calDeep = c?.deep))
    }

    suspend fun startWorkout(plan: WorkoutPlan): Long =
        dao.insert(WorkoutRow(date = LocalDate.now().toString(), startedAt = clock(), kind = plan.kind, name = plan.name))

    suspend fun saveSet(s: SetRow): Long = dao.insert(s)
    suspend fun setsOf(workoutId: Long) = dao.setsOf(workoutId)
    suspend fun correctSet(s: SetRow, done: Int) = dao.update(s.copy(done = done.coerceIn(0, 9999)))
    suspend fun discard(workoutId: Long) = dao.deleteWorkout(workoutId)
    suspend fun saveLog(l: DayLog) = dao.save(l)
    suspend fun saveRoutine(r: Routine) = dao.save(r)
    suspend fun deleteRoutine(id: Long) = dao.deleteRoutine(id)

    /** Closes a workout and pays out everything it earned, as one all-or-nothing step. */
    suspend fun finish(workoutId: Long, feel: Feel): Rewards? = db.withTransaction {
        val w = dao.workout(workoutId) ?: return@withTransaction null
        if (w.finished) return@withTransaction null
        val sets = dao.setsOf(workoutId)
        if (sets.none { it.done > 0 }) { dao.deleteWorkout(workoutId); return@withTransaction null }
        val date = LocalDate.parse(w.date)
        prepare(date)

        val all = dao.sets(); val finishedIds = dao.workouts().filter { it.finished }.map { it.id }.toSet()
        val earlier = all.filter { it.workoutId in finishedIds }
        val after = earlier + sets
        val p = dao.player() ?: Player()
        val settled = Streaks.settle(p.toStreak(), date, p.recovery)
        val streak = Streaks.train(settled, date, p.recovery)
        val first = firstToday(w.date)
        val levelBefore = Xp.level(dao.xpTotal())
        val out = Payout(w.date); val lines = out.lines
        suspend fun pay(ref: String, line: XpLine) = out.pay(ref, line)

        Xp.workout(sets.map { SetScore(it.ex, it.done, it.target, it.perfect, it.bestCombo) }, first, streak.current, settled.comeback)
            .forEachIndexed { i, l -> pay("workout:$workoutId:$i", l) }

        // Quests
        val maxes = dao.day(w.date)?.maxes ?: workingMaxes()
        val stats = statsOf(after.filter { it.date == w.date }, dao.workouts().count { it.finished && it.date == w.date } + 1, countedMoves(w.date))
        val (newQuests, allQuests) = payQuests(date, maxes, p, stats, out)

        // Weekly challenge
        val challenge = dao.challenges().first { it.id == Challenges.weekId(date) }.model
        val reached = challenge.medal(weekTotal(after, date, challenge.exercise))
        var medal = 0
        for (m in 1..reached) if (dao.unlock(Unlock("medal:${challenge.id}:$m", w.date)) != -1L) { medal = m; pay("medal:${challenge.id}:$m", XpLine("${Challenges.medalNames[m]} medal", Challenges.medalXp[m])) }

        // Strength
        val before = bests(earlier); val now = bests(after)
        val newBests = now.filter { (e, v) -> v > (before[e] ?: 0) && (before[e] ?: 0) > 0 }.map { (e, v) -> NewBest(e, before[e] ?: 0, v) }
        newBests.forEach { pay("best:${it.exercise}:${it.now}", XpLine("New best: ${it.exercise.label}", 40)) }
        val states = dao.states().associateBy { it.exercise }
        for ((e, l) in sets.groupBy { it.ex }) {
            val old = states[e.name] ?: ExerciseState(e.name, maxes.getValue(e))
            val top = l.maxOf { it.done }.toDouble()
            val next = when (w.kind) {
                "test" -> top.takeIf { it > 0 } ?: old.workingMax
                "plan" -> maxOf(Planner.adjust(maxes.getValue(e), l.sumOf { it.done }, l.sumOf { it.target }, feel, p.profile.pace), top)
                else -> maxOf(old.workingMax, top)
            }
            dao.save(old.copy(workingMax = next))
        }

        val p2 = p.with(streak).copy(comebacks = p.comebacks + if (settled.comeback) 1 else 0, chests = p.chests + if (first) 1 else 0)
        dao.save(p2)
        dao.update(w.copy(finished = true, endedAt = clock(), feel = feel.name))

        fullDay(date, p2, out)
        val earned = payAchievements(p2, out)
        dao.update(w.copy(finished = true, endedAt = clock(), feel = feel.name, xp = lines.sumOf { it.amount }))
        Rewards(lines, levelBefore, Xp.level(dao.xpTotal()), settled.current, streak.current, first, newQuests, allQuests, medal, earned, newBests,
            Ranks.overall(before, p.profile.allowed), Ranks.overall(now, p.profile.allowed), first, streak.shields > settled.shields)
    }

    private inner class Payout(val date: String) {
        val lines = mutableListOf<XpLine>()
        suspend fun pay(ref: String, line: XpLine) { if (line.amount > 0 && dao.award(XpRow(ref, date, line.label, line.amount)) != -1L) lines += line }
    }
    private suspend fun countedMoves(date: String) = road.moves().count { it.finished && it.counted && it.date == date }
    /** Workouts and longer walks or runs share one streak and one card a day. */
    private suspend fun firstToday(date: String) = dao.workouts().none { it.finished && it.date == date } && countedMoves(date) == 0

    private suspend fun payQuests(date: LocalDate, maxes: Map<Exercise, Double>, p: Player, stats: DayStats, out: Payout): Pair<List<Quest>, Boolean> {
        val quests = Quests.forDay(date, maxes, p.profile)
        val fresh = quests.filter { it.done(stats) && dao.award(XpRow("quest:$date:${it.id}", "$date", it.title, it.xp)) != -1L }
        fresh.forEach { out.lines += XpLine("Quest: ${it.title}", it.xp) }
        val all = quests.all { it.done(stats) } && dao.award(XpRow("quest:$date:all", "$date", "All quests done", Quests.ALL_DONE_XP)) != -1L
        if (all) out.lines += XpLine("All 3 quests done", Quests.ALL_DONE_XP)
        return fresh to all
    }

    /** Days that became complete, for a notification when the app is not open. */
    val fullDays = MutableSharedFlow<LocalDate>(extraBufferCapacity = 8)
    /** Checks whether [date] is complete now. A day is paid once and stays complete. */
    private suspend fun fullDay(date: LocalDate, p: Player, out: Payout): Boolean {
        val d = "$date"; if (dao.unlocks().any { it.id == "full:$d" }) return false
        val stats = statsOf(dao.sets().filter { s -> s.date == d && dao.workout(s.workoutId)?.finished == true }, dao.workouts().count { it.finished && it.date == d }, countedMoves(d))
        val quests = Quests.forDay(date, dao.day(d)?.maxes ?: workingMaxes(), p.profile).count { it.done(stats) }
        if (!FullDay.complete(FullDay.parts(stats.workouts + stats.moves > 0, date.dayOfWeek in p.recovery, road.stepDay(d)?.count ?: 0, p.stepGoal, p.stepsOn, quests))) return false
        if (dao.unlock(Unlock("full:$d", d)) == -1L) return false
        out.pay("full:$d", XpLine("Full day", FullDay.XP)); fullDays.tryEmit(date); return true
    }

    /** Everything a reminder has to know, read fresh, because the app may have been asleep since yesterday. */
    suspend fun now(date: LocalDate = LocalDate.now()): DayNow? = db.withTransaction {
        val p = dao.player() ?: return@withTransaction null; if (!p.onboarded) return@withTransaction null
        prepare(date); val d = "$date"; val s = Streaks.settle(p.toStreak(), date, p.recovery); val rest = date.dayOfWeek in p.recovery; val maxes = dao.day(d)!!.maxes
        val stats = statsOf(dao.sets().filter { it.date == d }, dao.workouts().count { it.finished && it.date == d }, countedMoves(d)); val plan = Planner.workout(maxes, p.minutes, date, rest, p.profile)
        DayNow(date, p.name, rest, s.current, s.comeback, s.trainedOn(date), plan.name, plan.minutes, road.stepDay(d)?.count ?: 0, p.stepGoal, p.stepsOn,
            (FullDay.QUESTS - Quests.forDay(date, maxes, p.profile).count { it.done(stats) }).coerceAtLeast(0), dao.unlocks().any { it.id == "full:$d" })
    }

    /** Achievements can raise the level, which can unlock another achievement. */
    private suspend fun payAchievements(p: Player, out: Payout): List<Achievement> {
        val earned = mutableListOf<Achievement>()
        val workouts = dao.workouts().filter { it.finished }; val ids0 = workouts.map { it.id }.toSet(); val sets = dao.sets().filter { it.workoutId in ids0 }
        val moves = road.moves().filter { it.finished }; val steps = road.stepDays().maxOfOrNull { it.count } ?: 0; val stepDays = dao.xp().count { it.ref.startsWith("steps:") }
        do {
            val ids = dao.unlocks().map { it.id }.toSet()
            val life = lifetimeOf(p, sets, workouts, Xp.level(dao.xpTotal()).number, ids, moves, steps, stepDays)
            val fresh = Achievements.all.filter { "ach:${it.id}" !in ids && it.done(life) }
            fresh.forEach { dao.unlock(Unlock("ach:${it.id}", out.date)); out.pay("ach:${it.id}", XpLine(it.title, it.xp)) }
            earned += fresh
        } while (fresh.isNotEmpty())
        return earned
    }

    // ---- walks and runs ----

    suspend fun startMove(m: Move, indoor: Boolean, goal: MoveGoal, target: Int): MoveRow {
        val row = MoveRow(date = LocalDate.now().toString(), startedAt = clock(), kind = m.name, indoor = indoor, goal = goal.name, target = target)
        return row.copy(id = road.insert(row))
    }
    suspend fun saveMove(m: MoveRow, points: List<LivePoint>) = db.withTransaction { if (road.move(m.id)?.finished == false) { road.update(m); if (points.isNotEmpty()) road.insert(points) } }
    suspend fun route(id: Long): List<List<Spot>> = road.route(id)?.let { r -> runCatching { Geo.decode(r.path) }.getOrNull() } ?: emptyList()
    suspend fun discardMove(id: Long) = db.withTransaction { road.deletePoints(id); road.deleteRoute(id); road.deleteMove(id) }

    /** Closes a walk or run and pays out. Returns null if there was nothing worth saving. */
    suspend fun finishMove(id: Long): Rewards? = db.withTransaction {
        val m = road.move(id) ?: return@withTransaction null
        if (m.finished) return@withTransaction null
        if (m.meters < 50 && m.movingSec < 60) { discardMove(id); return@withTransaction null }
        val date = LocalDate.parse(m.date); prepare(date)
        val points = road.points(id)
        if (points.isNotEmpty()) road.save(RouteRow(id, Geo.encode(points.groupBy { it.line }.toSortedMap().values.map { l -> l.map { Spot(it.lat, it.lon) } })))
        road.deletePoints(id)

        val p = dao.player() ?: Player(); val settled = Streaks.settle(p.toStreak(), date, p.recovery)
        val counted = m.move.counts(m.meters, m.movingSec); val first = counted && firstToday(m.date)
        val streak = if (counted) Streaks.train(settled, date, p.recovery) else settled
        val levelBefore = Xp.level(dao.xpTotal()); val out = Payout(m.date)
        out.pay("move:$id:work", XpLine("${formatKm(m.meters)} km ${m.move.verb.lowercase()}", (m.meters / 1000 * m.move.xpPerKm).toInt()))
        if (first) {
            out.pay("move:$id:day", XpLine("Showed up today", 50))
            if (streak.current > 1) out.pay("move:$id:streak", XpLine("${streak.current}-day streak", (streak.current * 3).coerceAtMost(90)))
            if (settled.comeback) out.pay("move:$id:comeback", XpLine("Comeback bonus", 75))
        }
        val hit = when (MoveGoal.valueOf(m.goal)) { MoveGoal.OPEN -> false; MoveGoal.DISTANCE -> m.meters >= m.target; MoveGoal.TIME -> m.seconds >= m.target; MoveGoal.INTERVALS -> m.seconds >= Intervals.total(m.target) }
        if (hit) out.pay("move:$id:goal", XpLine("Goal reached", 30))

        // Bests against everything you did before, never on the very first one.
        val old = road.moves().filter { it.finished && it.kind == m.kind }
        val records = buildList {
            val far = old.maxOfOrNull { it.meters } ?: 0.0
            if (far > 0 && m.meters > far + 50) add(Record("Longest ${m.move.label.lowercase()}", "${formatKm(m.meters)} km", "${formatKm(far)} km"))
            val quick = old.flatMap { it.splitList }.minOrNull(); val now = m.splitList.minOrNull()
            if (m.move == Move.RUN && quick != null && now != null && now < quick) add(Record("Fastest kilometre", formatClock(now), formatClock(quick)))
        }
        records.forEachIndexed { i, r -> out.pay("move:$id:best$i", XpLine(r.title, 40)) }

        val kg = dao.logs().filter { it.weight != null }.maxByOrNull { it.date }?.weight ?: p.weightKg ?: Burn.USUAL_KG
        val done = m.copy(finished = true, counted = counted, endedAt = if (m.endedAt > 0) m.endedAt else clock(), kcal = Burn.move(m.move, m.meters, m.movingSec, m.climb, kg).toInt())
        road.update(done)
        val sets = dao.sets().filter { it.date == m.date }; val stats = statsOf(sets, dao.workouts().count { it.finished && it.date == m.date }, countedMoves(m.date))
        val (quests, all) = payQuests(date, dao.day(m.date)?.maxes ?: workingMaxes(), p, stats, out)
        val p2 = p.with(streak).copy(comebacks = p.comebacks + if (first && settled.comeback) 1 else 0, chests = p.chests + if (first) 1 else 0)
        dao.save(p2)
        fullDay(date, p2, out)
        val earned = payAchievements(p2, out)
        val saved = done.copy(xp = out.lines.sumOf { it.amount }); road.update(saved)
        val rank = Ranks.overall(bests(dao.sets()), p.profile.allowed)
        Rewards(out.lines, levelBefore, Xp.level(dao.xpTotal()), settled.current, streak.current, first, quests, all, 0, earned, emptyList(), rank, rank, first, streak.shields > settled.shields, records, saved)
    }

    // ---- steps ----

    /** A new value from the phone's step counter. Returns true when today's goal has just been reached. */
    suspend fun addSteps(n: Int, count: Long, boot: Int, at: Long = clock(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Boolean = db.withTransaction {
        road.save(StepReading(count = count, at = at, boot = boot)); val d = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate(); more(mapOf(d to n)); stepGoal(at, zone).also { filled(setOf(d)) }
    }
    /**
     * Steps from the time when the app was not running. [minutes] is what Google's recorder saw in each minute since then.
     * Without it, only the phone's own total is left, which has to look like walking as a whole.
     */
    suspend fun stepGap(count: Long, boot: Int, at: Long = clock(), minutes: Map<Long, Int>? = null, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Boolean = db.withTransaction {
        val old = road.reading(); road.save(StepReading(count = count, at = at, boot = boot))
        if (old == null) return@withTransaction false
        val touched = mutableSetOf<LocalDate>()
        if (minutes != null) more(Gait.walks(minutes).entries.groupBy({ java.time.Instant.ofEpochSecond(it.key * 60).atZone(zone).toLocalDate() }, { it.value }).mapValues { it.value.sum() }.also { touched += it.keys })
        else { val all = Steps.between(old.count, old.at, count, at, boot != old.boot, zone); val n = all.values.sum(); if (n >= 20 && n * 1000.0 / (at - old.at) <= Gait.TOP) { more(all); touched += all.keys } }
        stepGoal(at, zone).also { filled(touched) }
    }
    private suspend fun filled(days: Set<LocalDate>) { val p = dao.player() ?: return; days.sorted().forEach { val out = Payout("$it"); if (fullDay(it, p, out)) payAchievements(p, out) } }
    private suspend fun more(days: Map<LocalDate, Int>) = days.forEach { (d, n) -> road.save(StepDay("$d", (road.stepDay("$d")?.count ?: 0) + n)) }
    private suspend fun stepGoal(at: Long, zone: java.time.ZoneId): Boolean {
        val d = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toString(); val p = dao.player() ?: return false
        if ((road.stepDay(d)?.count ?: 0) < p.stepGoal) return false
        val out = Payout(d); out.pay("steps:$d", XpLine("Step goal", 40)); if (out.lines.isEmpty()) return false
        payAchievements(p, out); return true
    }

    /** Opens the card of the day, or with [prize] the better one for a full day. */
    suspend fun openChest(random: Random = Random.Default, prize: LocalDate? = null): Reward? = db.withTransaction {
        val p = dao.player() ?: return@withTransaction null
        if (prize == null && p.chests <= 0) return@withTransaction null
        val full = dao.unlocks().map { it.id }.filter { it.startsWith("full:") }.sorted()
        if (prize != null && ("full:$prize" !in full || dao.unlock(Unlock("prize:$prize", today.value.toString())) == -1L)) return@withTransaction null
        val owned = dao.unlocks().map { it.id }.toSet().let { u -> Accent.entries.filter { it.rarity == null || "accent:${it.name}" in u }.toSet() }
        val r = Chest.open(random, p.sinceEpic, owned, p.shields, if (prize == null) Rarity.COMMON else FullDay.least(full.indexOf("full:$prize") + 1))
        val date = today.value.toString()
        var next = p.copy(chests = p.chests - if (prize == null) 1 else 0, sinceEpic = if (r.rarity >= Rarity.EPIC) 0 else p.sinceEpic + 1)
        when (r) {
            is Reward.BonusXp -> dao.award(XpRow("chest:${clock()}:${random.nextInt()}", date, "Card bonus", r.amount))
            is Reward.Shield -> next = next.copy(shields = (next.shields + 1).coerceAtMost(Streaks.MAX_SHIELDS))
            is Reward.NewAccent -> dao.unlock(Unlock("accent:${r.accent.name}", date))
        }
        dao.save(next)
        r
    }
}
