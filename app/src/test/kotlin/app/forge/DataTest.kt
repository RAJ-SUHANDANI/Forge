package app.forge

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.forge.data.*
import app.forge.system.Reminders
import forge.engine.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DataTest {
    private lateinit var db: ForgeDb; private lateinit var repo: Repository; private lateinit var backup: Backup
    private val today: LocalDate = LocalDate.now()

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ForgeDb::class.java).allowMainThreadQueries().build()
        repo = Repository(db); backup = Backup(ApplicationProvider.getApplicationContext(), db)
        runBlocking { repo.openDay(today); repo.editPlayer { it.copy(onboarded = true, recoveryDays = "") } }
    }
    @After fun close() = db.close()

    private suspend fun train(done: Int = 10, target: Int = 10, e: Exercise = Exercise.PUSHUP, kind: String = "plan", feel: Feel = Feel.RIGHT): Rewards? {
        val id = repo.startWorkout(WorkoutPlan("T", "", listOf(SetSpec(e, target, 0)), kind))
        repo.saveSet(SetRow(workoutId = id, date = today.toString(), exercise = e.name, style = "FULL", target = target, done = done, counted = done, perfect = 2, bestCombo = done))
        return repo.finish(id, feel)
    }

    @Test fun firstWorkoutPaysOut() = runBlocking {
        val r = train()!!
        assertEquals(1, r.streakAfter); assertTrue(r.chest); assertTrue(r.xp > 100); assertTrue(r.levelAfter.number > r.levelBefore.number)
        assertTrue(r.achievements.any { it.title == "Day One" })
        val s = repo.snapshot.first()!!; assertEquals(r.xp, s.xp); assertEquals(1, s.player.chests); assertEquals(10, s.best[Exercise.PUSHUP]); assertEquals(1, s.workouts.size)
    }
    @Test fun finishingTwicePaysOnce() = runBlocking {
        val id = repo.startWorkout(WorkoutPlan("T", "", listOf(SetSpec(Exercise.SQUAT, 5, 0))))
        repo.saveSet(SetRow(workoutId = id, date = today.toString(), exercise = "SQUAT", target = 5, done = 5, counted = 5))
        assertNotNull(repo.finish(id, Feel.RIGHT)); val xp = db.dao().xpTotal(); assertNull(repo.finish(id, Feel.RIGHT)); assertEquals(xp, db.dao().xpTotal())
    }
    @Test fun secondWorkoutSameDayHasNoSecondChestOrStreak() = runBlocking { train(); val r = train()!!; assertFalse(r.chest); assertEquals(1, r.streakAfter); assertEquals(1, repo.snapshot.first()!!.player.chests); assertTrue(r.quests.none { it.id == "show" }) }
    @Test fun emptyWorkoutLeavesNoTrace() = runBlocking { assertNull(train(done = 0)); val s = repo.snapshot.first()!!; assertEquals(0, s.xp); assertEquals(0, s.streak.current); assertTrue(s.workouts.isEmpty()); assertTrue(db.dao().sets().isEmpty()) }
    @Test fun interruptedWorkoutIsRescued() = runBlocking {
        val id = repo.startWorkout(WorkoutPlan("T", "", emptyList()))
        repo.saveSet(SetRow(workoutId = id, date = today.toString(), exercise = "PUSHUP", style = "FULL", target = 10, done = 7, counted = 7))
        val empty = repo.startWorkout(WorkoutPlan("E", "", emptyList()))
        repo.openDay(today)
        assertNull(db.dao().workout(empty)); assertTrue(db.dao().workout(id)!!.finished); assertEquals(1, repo.snapshot.first()!!.streak.current)
    }
    @Test fun planDoesNotShiftAfterTraining() = runBlocking {
        val a = repo.snapshot.first()!!; train(feel = Feel.EASY); val b = repo.snapshot.first()!!
        assertEquals(a.plan, b.plan); assertEquals(a.quests.map { it.title }, b.quests.map { it.title }); assertEquals(a.challenge, b.challenge)
    }
    @Test fun maxTestSetsWorkingMax() = runBlocking { train(done = 23, target = 0, kind = "test"); assertEquals(23.0, repo.snapshot.first()!!.maxOf(Exercise.PUSHUP), 0.0) }
    @Test fun handEnteredRepsAreNotVerified() = runBlocking {
        val id = repo.startWorkout(WorkoutPlan("T", "", emptyList(), "custom"))
        repo.saveSet(SetRow(workoutId = id, date = today.toString(), exercise = "PUSHUP", style = "FULL", target = 50, done = 50, counted = 0)); repo.finish(id, Feel.RIGHT)
        assertEquals(0, repo.snapshot.first()!!.best[Exercise.PUSHUP]); assertEquals(0, repo.snapshot.first()!!.rank.index)
    }
    @Test fun kneePushupsDoNotRaiseRank() = runBlocking { assertEquals(0, SetRow(workoutId = 1, date = "", exercise = "PUSHUP", style = "KNEE", target = 1, done = 30, counted = 30).verified) }
    @Test fun missedDaysThenComeback() = runBlocking {
        train(); repo.editPlayer { it.copy(shields = 0, lastTrained = today.minusDays(4).toString(), settledTo = today.minusDays(4).toString()) }
        repo.openDay(today); val s = repo.snapshot.first()!!; assertEquals(0, s.streak.current); assertTrue(s.streak.comeback); assertEquals(1, s.streak.best)
        val r = train()!!; assertEquals(1, r.streakAfter); assertTrue(r.achievements.any { it.id == "comeback" })
    }
    @Test fun chestsOpenOnceAndPay() = runBlocking {
        assertNull(repo.openChest()); train()
        assertNotNull(repo.openChest(Random(1))); assertNull(repo.openChest()); assertEquals(0, repo.snapshot.first()!!.player.chests)
    }
    @Test fun manyChestsNeverBreakAnything() = runBlocking { repo.editPlayer { it.copy(chests = 150) }; repeat(150) { assertNotNull(repo.openChest(Random(it))) }; val s = repo.snapshot.first()!!; assertTrue(s.player.shields <= 3); assertEquals(Accent.entries.size, s.accents.size) }
    @Test fun backupRoundTrip() = runBlocking {
        train(); repo.saveLog(DayLog(today.toString(), 70.5, 7.5, 2, "good \"day\", really")); repo.saveRoutine(Routine(name = "Mine", sets = "PUSHUP:10:30;PLANK:30:0"))
        val a = repo.snapshot.first()!!; val file = backup.export()
        train(done = 30, target = 30); repo.editPlayer { it.copy(name = "changed") }
        backup.restore(file)
        val b = repo.snapshot.first()!!
        assertEquals(a.player, b.player); assertEquals(a.sets, b.sets); assertEquals(a.workouts, b.workouts); assertEquals(a.xp, b.xp); assertEquals(a.unlocks, b.unlocks); assertEquals(a.logs, b.logs); assertEquals(a.routines, b.routines)
        train(); assertEquals(2, repo.snapshot.first()!!.workouts.size)
    }
    @Test fun badBackupChangesNothing() = runBlocking {
        train(); val before = db.dao().xpTotal()
        for (bad in listOf("", "{}", "hello", backup.export().replace("PUSHUP", "FLYING"), backup.export().replace("\"app\":\"forge\"", "\"app\":\"x\""))) assertTrue(runCatching { backup.restore(bad) }.isFailure)
        assertEquals(before, db.dao().xpTotal())
    }
    @Test fun aFullDayPaysOnceAndGivesOneGoodPrize() = runBlocking {
        val z = java.time.ZoneId.systemDefault(); val t = System.currentTimeMillis(); repo.editPlayer { it.copy(stepsOn = true, stepGoal = 1000) }
        repo.addSteps(1200, 1200, 1, t, z); assertTrue(repo.snapshot.first()!!.fullDays.isEmpty())
        val q = repo.snapshot.first()!!.quests; var r: Rewards? = null
        // Training enough for the first two quests, whatever today's moves are.
        val e = Exercise.entries.first { x -> q[1].id == "reps_$x" }; r = train(q[1].target, q[1].target, e)
        assertTrue(r!!.lines.any { it.label == "Full day" && it.amount == FullDay.XP }); assertTrue(r.achievements.any { it.title == "Whole Day" })
        val s = repo.snapshot.first()!!; assertEquals(setOf(today), s.fullDays); assertEquals(listOf(today), s.prizes); assertEquals(1, s.fullRun); assertTrue(FullDay.complete(s.parts))
        val xp = db.dao().xpTotal(); repo.openDay(today); repo.addSteps(500, 1700, 1, t + 1000, z); assertEquals(xp, db.dao().xpTotal())
        val cards = s.player.chests; val prize = repo.openChest(prize = today)!!; assertTrue(prize.rarity >= Rarity.RARE); assertNull(repo.openChest(prize = today)); assertNull(repo.openChest(prize = today.minusDays(3)))
        val after = repo.snapshot.first()!!; assertEquals(cards, after.player.chests); assertTrue(after.prizes.isEmpty()); assertEquals(setOf(today), after.fullDays); assertTrue(repo.now(today)!!.full)
    }
    @Test fun stepsCanCompleteTheDayToo() = runBlocking {
        val z = java.time.ZoneId.systemDefault(); repo.editPlayer { it.copy(stepsOn = true, stepGoal = 1000, recoveryDays = "1,2,3,4,5,6,7") }; repo.openDay(today)
        repo.addSteps(999, 999, 1, System.currentTimeMillis(), z); assertTrue(repo.snapshot.first()!!.fullDays.isEmpty()); repo.addSteps(1, 1000, 1, System.currentTimeMillis(), z); assertEquals(1, repo.snapshot.first()!!.fullDays.size)
    }
    @Test fun midnightStartsFromZero() = runBlocking {
        val z = java.time.ZoneId.systemDefault(); val late = today.atTime(23, 59, 50).atZone(z).toInstant().toEpochMilli()
        repo.addSteps(4000, 4000, 1, late, z); assertEquals(4000, repo.snapshot.first()!!.move.steps); val open = repo.startWorkout(WorkoutPlan("T", "", emptyList()))
        repo.beginDay(today.plusDays(1)); val s = repo.snapshot.first()!!; assertEquals(today.plusDays(1), s.today); assertEquals(0, s.move.steps); assertEquals(4000, s.moveDay(today).steps); assertNotNull(db.dao().workout(open))
        repo.addSteps(20, 4020, 1, late + 30_000, z); assertEquals(20, repo.snapshot.first()!!.move.steps); assertEquals(4000, repo.snapshot.first()!!.moveDay(today).steps)
    }
    @Test fun remindersKnowTheDay() = runBlocking {
        repo.editPlayer { it.copy(stepsOn = true, streak = 5, lastTrained = today.minusDays(1).toString(), settledTo = today.minusDays(1).toString()) }
        val n = repo.now(today)!!; assertEquals(5, n.streak); assertFalse(n.trained); assertTrue(Nudges.text(Slot.LAST, n)!!.title.contains("5-day")); train(); assertNull(Nudges.text(Slot.LAST, repo.now(today)!!))
        repo.editPlayer { it.copy(onboarded = false) }; assertNull(repo.now(today))
        val z = java.time.ZoneId.of("Asia/Kolkata"); val noon = today.atTime(12, 0).atZone(z)
        assertEquals(today.atTime(16, 0).atZone(z), Reminders.next(java.time.LocalTime.of(16, 0), noon)); assertEquals(today.plusDays(1).atTime(8, 30).atZone(z), Reminders.next(java.time.LocalTime.of(8, 30), noon))
    }
    @Test fun csvHasOneLinePerSet() = runBlocking { train(); train(); assertEquals(3, backup.csv().trim().lines().size) }

    @Test fun trackerGuardStopsAfterTwoCrashesAndForgetsAfterSuccess() {
        val c = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        // Each new guard stands for the app starting again after a crash.
        app.forge.workout.StartGuard(c).starting(); assertEquals(1, app.forge.workout.StartGuard(c).crashes())
        app.forge.workout.StartGuard(c).starting(); assertEquals(2, app.forge.workout.StartGuard(c).crashes())
        app.forge.workout.StartGuard(c).worked(); assertEquals(0, app.forge.workout.StartGuard(c).crashes())
    }

    // ---- About you ----
    @Test fun aboutYouShapesTheDayAndSurvivesSaving() = runBlocking {
        val who = Profile(Goal.MUSCLE, Experience.SOME, 52, 175, 82.5, setOf(Care.KNEES, Care.WRISTS), setOf(Focus.CORE), setOf(Exercise.SITUP))
        assertFalse(repo.snapshot.first()!!.player.aboutDone)
        repo.saveProfile(who); val s = repo.snapshot.first()!!
        assertEquals(who, s.profile); assertTrue(s.player.aboutDone)
        val off = setOf(Exercise.PUSHUP, Exercise.SQUAT, Exercise.LUNGE, Exercise.WALLSIT, Exercise.SITUP)
        assertTrue(s.plan.exercises.none { it in off }); assertTrue(s.spark.exercises.none { it in off }); assertFalse(s.challenge.exercise in off)
        repo.openDay(today); assertFalse(repo.snapshot.first()!!.challenge.exercise in off)
        assertEquals(who, backup.parse(backup.export()).player.profile)
    }
    @Test fun aboutYouAppliesEvenAfterTrainingToday() = runBlocking {
        train(); repo.saveProfile(Profile(care = setOf(Care.SHOULDERS))); val s = repo.snapshot.first()!!
        assertTrue(s.plan.exercises.none { it == Exercise.PUSHUP || it == Exercise.PLANK }); assertEquals(1, s.streak.current); assertEquals(1, s.workouts.size)
    }
    @Test fun aboutYouKeepsNumbersYouEarned() = runBlocking {
        train(done = 31, target = 0, kind = "test"); repo.saveProfile(Profile(experience = Experience.NEW, age = 70)); assertEquals(31.0, repo.snapshot.first()!!.maxOf(Exercise.PUSHUP), 0.0)
    }
    @Test fun handCountedMovesProgressAndEarn() = runBlocking {
        suspend fun lunges(n: Int): Rewards? { val id = repo.startWorkout(WorkoutPlan("T", "", emptyList())); repo.saveSet(SetRow(workoutId = id, date = today.toString(), exercise = "LUNGE", target = n, done = n, counted = 0)); return repo.finish(id, Feel.EASY) }
        val r = lunges(12)!!; assertTrue(r.xp > 0); assertEquals(12.0, repo.snapshot.first()!!.maxOf(Exercise.LUNGE), 0.0)
        assertEquals(NewBest(Exercise.LUNGE, 12, 15), lunges(15)!!.newBests.single()); assertEquals(0, repo.snapshot.first()!!.rank.index)
    }
    @Test fun olderBackupStillRestores() = runBlocking {
        train()
        val old = backup.export().replace(Regex(",\"(aboutDone|goal|experience|age|heightCm|weightKg|care|focus|skipMoves|lunge|bridge|wallsit)\":(\"[^\"]*\"|[^,}]*)"), "")
        assertFalse("goal" in old); backup.restore(old); val s = repo.snapshot.first()!!; assertEquals(Profile(), s.profile); assertEquals(1, s.workouts.size); assertFalse(s.player.aboutDone)
    }

    /** Builds a real 1.0 or 1.2 database from its recorded blueprint, fills it, and opens it with today's app. */
    @Test fun updateFromVersion1KeepsEverything() = update(1)
    @Test fun updateFromVersion2KeepsEverything() = update(2)
    private fun update(v: Int) = runBlocking {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>(); c.deleteDatabase("old.db")
        val schema = org.json.JSONObject(java.io.File("schemas/app.forge.data.ForgeDb/$v.json").readText()).getJSONObject("database")
        val f = c.getDatabasePath("old.db"); f.parentFile!!.mkdirs()
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(f, null).use { d ->
            val es = schema.getJSONArray("entities")
            for (i in 0 until es.length()) { val e = es.getJSONObject(i); val n = e.getString("tableName"); d.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", n))
                e.optJSONArray("indices")?.let { x -> for (j in 0 until x.length()) d.execSQL(x.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", n)) } }
            val q = schema.getJSONArray("setupQueries"); for (i in 0 until q.length()) d.execSQL(q.getString(i))
            d.execSQL("INSERT INTO player (${if (v == 2) "aboutDone,goal,experience,care,focus,skipMoves," else ""}id,onboarded,name,minutes,recoveryDays,pushupStyle,accent,dark,voice,sound,haptics,frontCamera,reminderOn,reminderHour,reminderMinute,streak,bestStreak,shields,settledTo,lastTrained,comeback,shieldedDays,comebacks,sinceEpic,chests,lastBackupAt) VALUES (${if (v == 2) "0,'FITNESS','NEW','','',''," else ""}1,1,'Me',21,'7','KNEE','MINT',1,1,1,1,1,0,18,0,9,12,2,'$today','$today',0,'',0,0,1,0)")
            d.execSQL("INSERT INTO exercise_state VALUES ('PUSHUP',27.0,NULL,NULL)")
            d.execSQL("INSERT INTO workout (id,date,startedAt,endedAt,kind,name,finished,feel,xp) VALUES (1,'$today',1,2,'plan','Old',1,'RIGHT',50)")
            d.execSQL("INSERT INTO exercise_set (workoutId,date,exercise,style,target,done,counted,partials,perfect,bestCombo,seconds,reps) VALUES (1,'$today','PUSHUP','FULL',20,20,20,0,0,0,9,'')")
            d.execSQL("INSERT INTO day VALUES ('$today',27,40,20,60${if (v == 2) ",10,15,20" else ""})"); d.version = v
        }
        val db2 = Room.databaseBuilder(c, ForgeDb::class.java, "old.db").addMigrations(ForgeDb.from1to2, ForgeDb.from2to3).allowMainThreadQueries().build()
        try {
            val r2 = Repository(db2); r2.openDay(today); val s = r2.snapshot.first()!!
            assertEquals("Me", s.player.name); assertEquals(9, s.streak.current); assertEquals(27.0, s.maxOf(Exercise.PUSHUP), 0.0); assertEquals(1, s.sets.size); assertFalse(s.player.aboutDone)
            r2.saveProfile(Profile(experience = Experience.REGULAR)); val t = r2.snapshot.first()!!
            assertEquals(27.0, t.maxOf(Exercise.PUSHUP), 0.0); assertEquals(35.0, t.maxOf(Exercise.LUNGE), 0.0)
        } finally { db2.close() }
    }
    @Test fun firstChallengeFitsYourLevel() = runBlocking {
        repo.setMaxes(Exercise.entries.associateWith { 50 }); val c = repo.snapshot.first()!!.challenge; assertEquals(150, c.bronze); assertEquals(400, c.gold)
    }

    // ---- walks, runs and steps ----
    private val spots = List(50) { Spot(28.6 + it * .0001, 77.2 + it * .0002) }
    private suspend fun go(m: Move = Move.RUN, meters: Double = 3000.0, sec: Int = 1000, splits: String = "330,335,325", goal: MoveGoal = MoveGoal.OPEN, target: Int = 0, steps: Int = 0): Rewards? {
        val r = repo.startMove(m, false, goal, target); repo.saveMove(r.copy(meters = meters, seconds = sec, movingSec = sec, splits = splits, steps = steps), spots.map { LivePoint(moveId = r.id, line = 0, lat = it.lat, lon = it.lon) }); return repo.finishMove(r.id)
    }
    @Test fun aRunKeepsTheStreakAndEarnsTheCard() = runBlocking {
        val r = go()!!; assertEquals(1, r.streakAfter); assertTrue(r.chest); assertTrue(r.quests.any { it.id == "show" }); assertTrue(r.achievements.any { it.title == "First Kilometre" }); assertEquals(210, r.move!!.kcal)
        val s = repo.snapshot.first()!!; assertEquals(r.xp, s.xp); assertEquals(r.xp, s.moves.single().xp); assertTrue(today.toString() in s.trainedDays); assertEquals(1, s.player.chests)
        assertEquals(50, repo.route(r.move!!.id).single().size); assertTrue(db.moves().points(r.move!!.id).isEmpty()); assertNull(repo.finishMove(r.move!!.id))
        val w = train()!!; assertFalse(w.chest); assertEquals(1, w.streakAfter); assertEquals(1, repo.snapshot.first()!!.player.chests)
    }
    @Test fun aRunAfterAWorkoutGivesNoSecondCard() = runBlocking { train(); val r = go()!!; assertFalse(r.chest); assertEquals(1, r.streakAfter); assertTrue(r.xp > 0) }
    @Test fun aShortStrollIsSavedButIsNotTraining() = runBlocking { val r = go(Move.WALK, 300.0, 240, "")!!; assertFalse(r.chest); assertEquals(0, r.streakAfter); val s = repo.snapshot.first()!!; assertEquals(1, s.moves.size); assertTrue(s.trainedDays.isEmpty()); assertTrue(r.quests.isEmpty()) }
    @Test fun aFalseStartLeavesNoTrace() = runBlocking { assertNull(go(meters = 10.0, sec = 8)); assertTrue(db.moves().moves().isEmpty()); assertTrue(db.moves().points(1).isEmpty()) }
    @Test fun recordsNeedSomethingToBeat() = runBlocking {
        assertTrue(go()!!.records.isEmpty()); assertTrue(go(meters = 2000.0, splits = "340,350")!!.records.isEmpty())
        assertEquals(listOf("Longest run", "Fastest kilometre"), go(meters = 4000.0, splits = "330,300,335,340")!!.records.map { it.title }); assertTrue(go(Move.WALK, 9000.0, 6000)!!.records.isEmpty())
    }
    @Test fun goalsPayOnlyWhenReached() = runBlocking { assertTrue(go(goal = MoveGoal.DISTANCE, target = 3000)!!.lines.any { it.label == "Goal reached" }); assertFalse(go(goal = MoveGoal.TIME, target = 1200)!!.lines.any { it.label == "Goal reached" }) }
    @Test fun aRunCutOffByTheSystemIsRescued() = runBlocking {
        val r = repo.startMove(Move.RUN, false, MoveGoal.OPEN, 0); repo.saveMove(r.copy(meters = 1500.0, seconds = 500, movingSec = 500), spots.map { LivePoint(moveId = r.id, line = 0, lat = it.lat, lon = it.lon) })
        repo.openDay(today, appStarted = r.startedAt); assertFalse(db.moves().move(r.id)!!.finished)
        repo.openDay(today, appStarted = r.startedAt + 1); assertTrue(db.moves().move(r.id)!!.finished); assertEquals(1, repo.snapshot.first()!!.streak.current); assertEquals(50, repo.route(r.id).single().size)
    }
    @Test fun stepsAddUpAndTheGoalPaysOnce() = runBlocking {
        val z = java.time.ZoneId.systemDefault(); val t = today.atTime(12, 0).atZone(z).toInstant().toEpochMilli()
        assertFalse(repo.addSteps(3000, 53_000, 1, t, z)); assertEquals(3000, repo.snapshot.first()!!.move.steps)
        assertTrue(repo.addSteps(4100, 57_100, 1, t + 60_000, z)); val xp = db.dao().xpTotal(); assertFalse(repo.addSteps(900, 58_000, 1, t + 180_000, z)); assertEquals(xp, db.dao().xpTotal())
        assertEquals(1, repo.snapshot.first()!!.stepGoalDays); assertEquals(8000, repo.snapshot.first()!!.move.steps)
    }
    @Test fun timeWithoutTheAppIsFilledIn() = runBlocking {
        val z = java.time.ZoneId.systemDefault(); val t = today.atTime(12, 0).atZone(z).toInstant().toEpochMilli(); val m = t / 60_000; suspend fun steps() = repo.snapshot.first()!!.move.steps
        repo.stepGap(1000, 1, t, null, z); assertEquals(0, steps())
        // The recorder knows the minutes: a ten-minute walk counts, a few jolts do not, and nothing counts twice.
        repo.stepGap(2300, 1, t + 3_600_000, (0L..9).associate { m + it to 110 } + mapOf(m + 30 to 12, m + 40 to 6), z); assertEquals(1100, steps())
        repo.stepGap(2300, 1, t + 3_660_000, null, z); assertEquals(1100, steps())
        // Without a recorder the phone's own total is used, also after a restart. A handful of steps is not a walk.
        repo.stepGap(2900, 1, t + 7_200_000, null, z); assertEquals(1700, steps()); repo.stepGap(300, 2, t + 9_000_000, null, z); assertEquals(2000, steps()); repo.stepGap(312, 2, t + 9_600_000, null, z); assertEquals(2000, steps())
    }
    @Test fun stepsInsideARunAreNotBurnedTwice() = runBlocking {
        repo.addSteps(3000, 1, 1); val before = repo.snapshot.first()!!.move; go(steps = 3000); val after = repo.snapshot.first()!!.move
        assertTrue(before.kcal in 60..90); assertEquals(210, after.kcal); assertEquals(3000.0, after.meters, .1)
    }
    @Test fun backupKeepsRoutesAndSteps() = runBlocking {
        go(); repo.addSteps(4321, 1, 1); val a = repo.snapshot.first()!!; val file = backup.export(); go(); backup.restore(file); val b = repo.snapshot.first()!!
        assertEquals(a.moves, b.moves); assertEquals(a.steps, b.steps); assertEquals(50, repo.route(a.moves[0].id).single().size); assertEquals(2, backup.movesCsv().trim().lines().size)
        val old = file.replace(Regex(",\"moves\":\\[.*\\](?=\\})"), ""); assertFalse("\"steps\":[" in old); backup.restore(old); assertTrue(repo.snapshot.first()!!.moves.isEmpty())
    }
    @Test fun everyCoachHasEveryRecording() {
        val home = java.io.File("src/main/assets"); val missing = Coaches.entries.flatMap { c -> Voice.lines.flatMap { (k, l) -> l.versions.indices.map { java.io.File(home, "${c.folder}/${Voice.file(k, it)}") } } }.filter { !it.exists() || it.length() < 400 }
        assertTrue("${missing.size} missing, such as ${missing.take(5)}", missing.isEmpty())
    }
}
