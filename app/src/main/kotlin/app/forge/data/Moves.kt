package app.forge.data

import androidx.room.*
import forge.engine.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** One walk, run, hike or ride. Saved every few seconds while it happens, so nothing is lost if the app is closed. */
@Serializable @Entity(tableName = "move", indices = [Index("date")])
data class MoveRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val date: String, val startedAt: Long, val endedAt: Long = 0, val kind: String,
    /** Measured by steps instead of GPS. */
    val indoor: Boolean = false,
    val goal: String = MoveGoal.OPEN.name, val target: Int = 0,
    /** Time on the clock, without pauses. */
    val seconds: Int = 0, val movingSec: Int = 0, val meters: Double = 0.0, val climb: Double = 0.0, val steps: Int = 0,
    /** Seconds for each full kilometre, comma separated. */
    val splits: String = "",
    /** Fastest speed held for a moment, metres per second. */
    val fast: Double = 0.0, val kcal: Int = 0, val finished: Boolean = false,
    /** Long enough to count for the streak. */
    val counted: Boolean = false, val xp: Int = 0,
) {
    val move get() = Move.valueOf(kind)
    val splitList get() = splits.split(",").mapNotNull { it.toIntOrNull() }
    /** Average over the time you were actually moving. */
    val speed get() = if (movingSec > 0) meters / movingSec else null
}

/** Points of a route that is still being recorded. They become one [RouteRow] at the end. */
@Entity(tableName = "live_point", indices = [Index("moveId")])
data class LivePoint(@PrimaryKey(autoGenerate = true) val id: Long = 0, val moveId: Long, val line: Int, val lat: Double, val lon: Double)

@Serializable @Entity(tableName = "route")
data class RouteRow(@PrimaryKey val moveId: Long, val path: String)

@Serializable @Entity(tableName = "step_day")
data class StepDay(@PrimaryKey val date: String, val count: Int)

/** The last value read from the phone's step counter. */
@Entity(tableName = "step_reading")
data class StepReading(@PrimaryKey val id: Int = 1, val count: Long, val at: Long, val boot: Int, val recorder: Boolean = false)

@Dao
interface MoveDao {
    @Query("SELECT * FROM move WHERE finished = 1 ORDER BY startedAt DESC") fun movesFlow(): Flow<List<MoveRow>>
    @Query("SELECT * FROM move ORDER BY id") suspend fun moves(): List<MoveRow>
    @Query("SELECT * FROM move WHERE id = :id") suspend fun move(id: Long): MoveRow?
    @Insert suspend fun insert(m: MoveRow): Long
    @Update suspend fun update(m: MoveRow)
    @Query("DELETE FROM move WHERE id = :id") suspend fun deleteMove(id: Long)

    @Insert suspend fun insert(p: List<LivePoint>)
    @Query("SELECT * FROM live_point WHERE moveId = :id ORDER BY id") suspend fun points(id: Long): List<LivePoint>
    @Query("DELETE FROM live_point WHERE moveId = :id") suspend fun deletePoints(id: Long)

    @Upsert suspend fun save(r: RouteRow)
    @Query("SELECT * FROM route WHERE moveId = :id") suspend fun route(id: Long): RouteRow?
    @Query("SELECT * FROM route") suspend fun routes(): List<RouteRow>
    @Query("DELETE FROM route WHERE moveId = :id") suspend fun deleteRoute(id: Long)

    @Query("SELECT * FROM step_day") fun stepsFlow(): Flow<List<StepDay>>
    @Query("SELECT * FROM step_day") suspend fun stepDays(): List<StepDay>
    @Query("SELECT * FROM step_day WHERE date = :d") suspend fun stepDay(d: String): StepDay?
    @Upsert suspend fun save(s: StepDay)
    @Query("SELECT count FROM step_day WHERE date = :d") fun stepsOn(d: String): Flow<Int?>
    @Query("SELECT * FROM step_reading WHERE id = 1") suspend fun reading(): StepReading?
    @Upsert suspend fun save(r: StepReading)
}
