package app.forge.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import forge.engine.formatKm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

@Serializable
data class BackupFile(
    val app: String = "forge", val version: Int = 1, val savedAt: Long, val player: Player, val states: List<ExerciseState>, val workouts: List<WorkoutRow>,
    val sets: List<SetRow>, val xp: List<XpRow>, val unlocks: List<Unlock>, val days: List<DayRow>, val challenges: List<ChallengeRow>, val logs: List<DayLog>, val routines: List<Routine>,
    val moves: List<MoveRow> = emptyList(), val routes: List<RouteRow> = emptyList(), val steps: List<StepDay> = emptyList(),
)

class Backup(private val context: Context, private val db: ForgeDb) {
    private val dao = db.dao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun export(): String = db.withTransaction {
        json.encodeToString(BackupFile.serializer(), BackupFile(savedAt = System.currentTimeMillis(), player = dao.player() ?: Player(), states = dao.states(), workouts = dao.workouts(),
            sets = dao.sets(), xp = dao.xp(), unlocks = dao.unlocks(), days = dao.days(), challenges = dao.challenges(), logs = dao.logs(), routines = dao.routines(),
            moves = db.moves().moves().filter { it.finished }, routes = db.moves().routes(), steps = db.moves().stepDays()))
    }

    /** Reads and checks a backup completely before anything is changed. */
    fun parse(text: String): BackupFile {
        val b = json.decodeFromString(BackupFile.serializer(), text)
        require(b.app == "forge" && b.version == 1) { "Not a Forge backup" }
        val ids = b.workouts.map { it.id }.toSet()
        require(b.sets.all { it.workoutId in ids }) { "Backup is incomplete" }
        b.sets.forEach { it.ex }; b.player.toStreak(); b.player.profile; b.workouts.forEach { LocalDate.parse(it.date) }; b.routines.forEach { it.plan() }
        b.states.forEach { forge.engine.Exercise.valueOf(it.exercise) }; b.challenges.forEach { it.model }
        b.moves.forEach { it.move; LocalDate.parse(it.date) }; b.steps.forEach { LocalDate.parse(it.date) }; b.routes.forEach { forge.engine.Geo.decode(it.path) }
        return b
    }

    suspend fun restore(text: String) = withContext(Dispatchers.IO) {
        val b = parse(text)
        File(context.filesDir, "before-restore.json").writeText(export())
        val folder = dao.player()?.backupFolder
        db.withTransaction {
            val sql = db.openHelper.writableDatabase
            listOf("exercise_set", "workout", "player", "exercise_state", "xp", "unlock", "day", "challenge", "day_log", "routine", "move", "live_point", "route", "step_day").forEach { sql.execSQL("DELETE FROM `$it`") }
            dao.save(b.player.copy(id = 1, backupFolder = folder))
            b.states.forEach { dao.save(it) }; b.workouts.forEach { dao.insert(it) }; b.sets.forEach { dao.insert(it) }
            b.xp.forEach { dao.award(it) }; b.unlocks.forEach { dao.unlock(it) }; b.days.forEach { dao.save(it) }
            b.challenges.forEach { dao.insert(it) }; b.logs.forEach { dao.save(it) }; b.routines.forEach { dao.save(it) }
            b.moves.forEach { db.moves().insert(it) }; b.routes.forEach { db.moves().save(it) }; b.steps.forEach { db.moves().save(it) }
        }
        db.invalidationTracker.refreshAsync()
    }

    suspend fun write(uri: Uri, text: String) = withContext(Dispatchers.IO) {
        (context.contentResolver.openOutputStream(uri, "wt") ?: error("Could not open the file")).use { it.write(text.toByteArray()) }
    }
    suspend fun read(uri: Uri): String = withContext(Dispatchers.IO) {
        (context.contentResolver.openInputStream(uri) ?: error("Could not open the file")).use { it.readBytes().decodeToString() }
    }

    fun rememberFolder(uri: Uri) = context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)

    /** Keeps one file per weekday, so a week of older copies is always there. Returns false if it failed. */
    suspend fun auto(): Boolean = withContext(Dispatchers.IO) {
        val folder = dao.player()?.backupFolder ?: return@withContext true
        runCatching {
            val tree = Uri.parse(folder); val cr = context.contentResolver
            val root = DocumentsContract.getTreeDocumentId(tree)
            val name = "forge-backup-${LocalDate.now().dayOfWeek.name.lowercase()}.json"
            var target: Uri? = null
            cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                while (it.moveToNext()) if (it.getString(1) == name) target = DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
            }
            val uri = target ?: DocumentsContract.createDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, root), "application/json", name) ?: error("no file")
            write(uri, export())
            db.withTransaction { dao.player()?.let { dao.save(it.copy(lastBackupAt = System.currentTimeMillis())) } }
        }.isSuccess
    }

    suspend fun csv(): String {
        val w = dao.workouts().associateBy { it.id }
        return buildString {
            append("date,workout,exercise,target,done,seen_by_camera,half_reps,perfect,best_combo,seconds\n")
            dao.sets().forEach { s -> append("${s.date},\"${w[s.workoutId]?.name.orEmpty().replace("\"", "'")}\",${s.ex.label},${s.target},${s.done},${s.counted},${s.partials},${s.perfect},${s.bestCombo},${s.seconds}\n") }
        }
    }
    suspend fun movesCsv(): String = buildString {
        append("date,activity,indoor,kilometres,seconds,moving_seconds,climb_m,steps,kcal_estimate\n")
        db.moves().moves().filter { it.finished }.forEach { m -> append("${m.date},${m.move.label},${m.indoor},${formatKm(m.meters)},${m.seconds},${m.movingSec},${m.climb.toInt()},${m.steps},${m.kcal}\n") }
    }
}
