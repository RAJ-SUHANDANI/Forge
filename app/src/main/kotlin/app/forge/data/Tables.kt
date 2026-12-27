package app.forge.data

import androidx.room.*
import forge.engine.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate

/** Everything about you and your settings. There is only ever one row. */
@Serializable @Entity(tableName = "player")
data class Player(
    @PrimaryKey val id: Int = 1,
    val onboarded: Boolean = false,
    val name: String = "",
    val minutes: Int = 14,
    /** ISO weekday numbers, comma separated. 4 = Thursday, 7 = Sunday. */
    val recoveryDays: String = "4,7",
    val pushupStyle: String = PushupStyle.FULL.name,
    val accent: String = Accent.MINT.name,
    val dark: Boolean = true,
    val voice: Boolean = true,
    val sound: Boolean = true,
    val haptics: Boolean = true,
    val frontCamera: Boolean = true,
    val reminderOn: Boolean = false,
    val reminderHour: Int = 18,
    val reminderMinute: Int = 0,
    val streak: Int = 0,
    val bestStreak: Int = 0,
    val shields: Int = 1,
    val settledTo: String? = null,
    val lastTrained: String? = null,
    val comeback: Boolean = false,
    val shieldedDays: String = "",
    val comebacks: Int = 0,
    val sinceEpic: Int = 0,
    val chests: Int = 0,
    val backupFolder: String? = null,
    val lastBackupAt: Long = 0,
    /** False until "About you" has been answered. */
    val aboutDone: Boolean = false,
    val goal: String = Goal.FITNESS.name,
    val experience: String = Experience.NEW.name,
    val age: Int? = null,
    val heightCm: Int? = null,
    val weightKg: Double? = null,
    val care: String = "",
    val focus: String = "",
    val skipMoves: String = "",
    /** Off until you allow it, because Android asks for permission. */
    val stepsOn: Boolean = false,
    val stepGoal: Int = 7000,
    /** Street maps are the only thing that uses the internet. */
    val maps: Boolean = true,
) {
    val profile: Profile get() {
        fun <T : Enum<T>> pick(all: List<T>, text: String) = text.split(",").mapNotNull { n -> all.find { it.name == n } }.toSet()
        return Profile(Goal.entries.find { it.name == goal } ?: Goal.FITNESS, Experience.entries.find { it.name == experience } ?: Experience.NEW,
            age, heightCm, weightKg, pick(Care.entries, care), pick(Focus.entries, focus), pick(Exercise.entries, skipMoves))
    }
    fun with(p: Profile) = copy(aboutDone = true, goal = p.goal.name, experience = p.experience.name, age = p.age, heightCm = p.heightCm, weightKg = p.weightKg,
        care = p.care.sorted().joinToString(",") { it.name }, focus = p.focus.sorted().joinToString(",") { it.name }, skipMoves = p.skip.sorted().joinToString(",") { it.name })
    val recovery: Set<DayOfWeek> get() = recoveryDays.split(",").mapNotNull { it.toIntOrNull()?.takeIf { d -> d in 1..7 } }.map(DayOfWeek::of).toSet()
    val style get() = PushupStyle.entries.find { it.name == pushupStyle } ?: PushupStyle.FULL
    val accentColor get() = Accent.entries.find { it.name == accent } ?: Accent.MINT
    fun toStreak() = Streak(
        streak, bestStreak, shields, settledTo?.let(LocalDate::parse), lastTrained?.let(LocalDate::parse), comeback,
        shieldedDays.split(",").filter { it.isNotBlank() }.map(LocalDate::parse).toSet(),
    )
    fun with(s: Streak) = copy(
        streak = s.current, bestStreak = s.best, shields = s.shields, settledTo = s.settledTo?.toString(),
        lastTrained = s.lastTrained?.toString(), comeback = s.comeback, shieldedDays = s.shieldedDays.sorted().joinToString(","),
    )
}

@Serializable @Entity(tableName = "exercise_state")
data class ExerciseState(@PrimaryKey val exercise: String, val workingMax: Double, val calRest: Float? = null, val calDeep: Float? = null)

@Serializable @Entity(tableName = "workout")
data class WorkoutRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val date: String, val startedAt: Long, val endedAt: Long = 0,
    val kind: String, val name: String, val finished: Boolean = false, val feel: String? = null, val xp: Int = 0,
)

@Serializable
@Entity(tableName = "exercise_set", indices = [Index("workoutId"), Index("date")],
    foreignKeys = [ForeignKey(WorkoutRow::class, ["id"], ["workoutId"], onDelete = ForeignKey.CASCADE)])
data class SetRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val workoutId: Long, val date: String, val exercise: String,
    val style: String? = null, val target: Int,
    /** Final number, after any correction by you. Seconds for timed moves. */
    val done: Int,
    /** What the camera saw. 0 when counted by hand. */
    val counted: Int,
    val partials: Int = 0, val perfect: Int = 0, val bestCombo: Int = 0, val seconds: Int = 0,
    /** duration ms and depth per rep: "1800:1.05;..." */
    val reps: String = "",
) {
    val ex get() = Exercise.valueOf(exercise)
    /** The part of the result the camera can vouch for, in the full version of the move. Moves without camera counting go by your word. */
    val verified get() = if (!ex.camera) done else if (ex == Exercise.PUSHUP && style != null && style != PushupStyle.FULL.name) 0 else minOf(done, counted)
}

@Serializable @Entity(tableName = "xp", indices = [Index("date")])
data class XpRow(@PrimaryKey val ref: String, val date: String, val label: String, val amount: Int)

@Serializable @Entity(tableName = "unlock")
data class Unlock(@PrimaryKey val id: String, val date: String)

/** Freezes the day's starting numbers, so the plan and quests do not shift after you train. */
@Serializable @Entity(tableName = "day")
data class DayRow(@PrimaryKey val date: String, val pushup: Double, val squat: Double, val situp: Double, val plank: Double,
    val lunge: Double = 10.0, val bridge: Double = 15.0, val wallsit: Double = 20.0) {
    val maxes get() = mapOf(Exercise.PUSHUP to pushup, Exercise.SQUAT to squat, Exercise.SITUP to situp, Exercise.PLANK to plank,
        Exercise.LUNGE to lunge, Exercise.BRIDGE to bridge, Exercise.WALLSIT to wallsit)
    companion object {
        fun of(date: String, m: (Exercise) -> Double) = DayRow(date, m(Exercise.PUSHUP), m(Exercise.SQUAT), m(Exercise.SITUP), m(Exercise.PLANK), m(Exercise.LUNGE), m(Exercise.BRIDGE), m(Exercise.WALLSIT))
    }
}

@Serializable @Entity(tableName = "challenge")
data class ChallengeRow(@PrimaryKey val id: String, val exercise: String, val bronze: Int, val silver: Int, val gold: Int) {
    val model get() = Challenge(id, Exercise.valueOf(exercise), bronze, silver, gold)
}

@Serializable @Entity(tableName = "day_log")
data class DayLog(@PrimaryKey val date: String, val weight: Double? = null, val sleep: Double? = null, val soreness: Int? = null, val note: String = "")

@Serializable @Entity(tableName = "routine")
data class Routine(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, /** "PUSHUP:10:30;..." */ val sets: String) {
    fun plan() = WorkoutPlan(name, "Your own routine.", sets.split(";").mapNotNull { s ->
        val p = s.split(":"); if (p.size == 3) SetSpec(Exercise.valueOf(p[0]), p[1].toInt(), p[2].toInt()) else null
    }, "custom")
    companion object { fun encode(sets: List<SetSpec>) = sets.joinToString(";") { "${it.exercise.name}:${it.target}:${it.restSec}" } }
}

@Dao
interface ForgeDao {
    @Query("SELECT * FROM player WHERE id = 1") fun playerFlow(): Flow<Player?>
    @Query("SELECT * FROM player WHERE id = 1") suspend fun player(): Player?
    @Upsert suspend fun save(p: Player)

    @Query("SELECT * FROM exercise_state") fun statesFlow(): Flow<List<ExerciseState>>
    @Query("SELECT * FROM exercise_state") suspend fun states(): List<ExerciseState>
    @Upsert suspend fun save(s: ExerciseState)

    @Query("SELECT * FROM workout WHERE finished = 1 ORDER BY startedAt DESC") fun workoutsFlow(): Flow<List<WorkoutRow>>
    @Query("SELECT * FROM workout ORDER BY id") suspend fun workouts(): List<WorkoutRow>
    @Query("SELECT * FROM workout WHERE id = :id") suspend fun workout(id: Long): WorkoutRow?
    @Insert suspend fun insert(w: WorkoutRow): Long
    @Update suspend fun update(w: WorkoutRow)
    @Query("DELETE FROM workout WHERE id = :id") suspend fun deleteWorkout(id: Long)

    @Query("SELECT s.* FROM exercise_set s JOIN workout w ON w.id = s.workoutId WHERE w.finished = 1 ORDER BY s.id") fun setsFlow(): Flow<List<SetRow>>
    @Query("SELECT * FROM exercise_set ORDER BY id") suspend fun sets(): List<SetRow>
    @Query("SELECT * FROM exercise_set WHERE workoutId = :id ORDER BY id") suspend fun setsOf(id: Long): List<SetRow>
    @Insert suspend fun insert(s: SetRow): Long
    @Update suspend fun update(s: SetRow)

    @Query("SELECT * FROM xp") fun xpFlow(): Flow<List<XpRow>>
    @Query("SELECT * FROM xp") suspend fun xp(): List<XpRow>
    @Query("SELECT COALESCE(SUM(amount), 0) FROM xp") suspend fun xpTotal(): Int
    /** The same reward can never be paid twice. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun award(x: XpRow): Long

    @Query("SELECT * FROM unlock") fun unlocksFlow(): Flow<List<Unlock>>
    @Query("SELECT * FROM unlock") suspend fun unlocks(): List<Unlock>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun unlock(u: Unlock): Long

    @Query("SELECT * FROM day") fun daysFlow(): Flow<List<DayRow>>
    @Query("SELECT * FROM day") suspend fun days(): List<DayRow>
    @Query("SELECT * FROM day WHERE date = :d") suspend fun day(d: String): DayRow?
    @Upsert suspend fun save(d: DayRow)

    @Query("SELECT * FROM challenge") fun challengesFlow(): Flow<List<ChallengeRow>>
    @Query("SELECT * FROM challenge") suspend fun challenges(): List<ChallengeRow>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(c: ChallengeRow): Long
    @Upsert suspend fun replace(c: ChallengeRow)

    @Query("SELECT * FROM day_log") fun logsFlow(): Flow<List<DayLog>>
    @Query("SELECT * FROM day_log") suspend fun logs(): List<DayLog>
    @Upsert suspend fun save(l: DayLog)

    @Query("SELECT * FROM routine ORDER BY id") fun routinesFlow(): Flow<List<Routine>>
    @Query("SELECT * FROM routine ORDER BY id") suspend fun routines(): List<Routine>
    @Upsert suspend fun save(r: Routine)
    @Query("DELETE FROM routine WHERE id = :id") suspend fun deleteRoutine(id: Long)
}

@Database(
    entities = [Player::class, ExerciseState::class, WorkoutRow::class, SetRow::class, XpRow::class, Unlock::class, DayRow::class, ChallengeRow::class, DayLog::class, Routine::class,
        MoveRow::class, LivePoint::class, RouteRow::class, StepDay::class, StepReading::class],
    version = 3, exportSchema = true,
)
abstract class ForgeDb : RoomDatabase() {
    abstract fun dao(): ForgeDao
    abstract fun moves(): MoveDao
    companion object {
        /** 1.1 added "About you" and three moves. Everything from 1.0 is kept as it is. */
        val from1to2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                listOf("aboutDone INTEGER NOT NULL DEFAULT 0", "goal TEXT NOT NULL DEFAULT 'FITNESS'", "experience TEXT NOT NULL DEFAULT 'NEW'", "age INTEGER", "heightCm INTEGER",
                    "weightKg REAL", "care TEXT NOT NULL DEFAULT ''", "focus TEXT NOT NULL DEFAULT ''", "skipMoves TEXT NOT NULL DEFAULT ''").forEach { db.execSQL("ALTER TABLE player ADD COLUMN $it") }
                listOf("lunge REAL NOT NULL DEFAULT 10", "bridge REAL NOT NULL DEFAULT 15", "wallsit REAL NOT NULL DEFAULT 20").forEach { db.execSQL("ALTER TABLE day ADD COLUMN $it") }
            }
        }
        /** 1.3 added steps, walks and runs. Only new columns and tables, so nothing old is touched. */
        val from2to3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                listOf("stepsOn INTEGER NOT NULL DEFAULT 0", "stepGoal INTEGER NOT NULL DEFAULT 7000", "maps INTEGER NOT NULL DEFAULT 1").forEach { db.execSQL("ALTER TABLE player ADD COLUMN $it") }
                db.execSQL("CREATE TABLE IF NOT EXISTS `move` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER NOT NULL, `kind` TEXT NOT NULL, `indoor` INTEGER NOT NULL, `goal` TEXT NOT NULL, `target` INTEGER NOT NULL, `seconds` INTEGER NOT NULL, `movingSec` INTEGER NOT NULL, `meters` REAL NOT NULL, `climb` REAL NOT NULL, `steps` INTEGER NOT NULL, `splits` TEXT NOT NULL, `fast` REAL NOT NULL, `kcal` INTEGER NOT NULL, `finished` INTEGER NOT NULL, `counted` INTEGER NOT NULL, `xp` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_move_date` ON `move` (`date`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `live_point` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `moveId` INTEGER NOT NULL, `line` INTEGER NOT NULL, `lat` REAL NOT NULL, `lon` REAL NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_live_point_moveId` ON `live_point` (`moveId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `route` (`moveId` INTEGER NOT NULL, `path` TEXT NOT NULL, PRIMARY KEY(`moveId`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `step_day` (`date` TEXT NOT NULL, `count` INTEGER NOT NULL, PRIMARY KEY(`date`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `step_reading` (`id` INTEGER NOT NULL, `count` INTEGER NOT NULL, `at` INTEGER NOT NULL, `boot` INTEGER NOT NULL, `recorder` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            }
        }
    }
}
