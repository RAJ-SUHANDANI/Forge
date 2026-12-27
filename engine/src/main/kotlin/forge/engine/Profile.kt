package forge.engine

enum class Goal(val label: String, val detail: String) {
    FITNESS("General fitness", "A balanced mix of everything"),
    MUSCLE("Strength and muscle", "Harder sets with longer rests"),
    FAT_LOSS("Lose fat", "More circuits, more legs, shorter rests"),
    ENDURANCE("Endurance", "Lighter sets, very short rests"),
}

enum class Experience(val label: String) { NEW("New to it"), SOME("Some"), REGULAR("Regular") }

/** Sore or injured places, and the moves that load them most. Glute bridges stay available for all of them. */
enum class Care(val label: String, val avoids: Set<Exercise>) {
    KNEES("Knees", setOf(Exercise.SQUAT, Exercise.LUNGE, Exercise.WALLSIT)),
    WRISTS("Wrists", setOf(Exercise.PUSHUP)),
    SHOULDERS("Shoulders", setOf(Exercise.PUSHUP, Exercise.PLANK)),
    LOWER_BACK("Lower back", setOf(Exercise.SITUP)),
    NECK("Neck", setOf(Exercise.SITUP)),
}

enum class Focus(val label: String) { UPPER("Upper body"), CORE("Core"), LEGS("Legs") }

/** Your answers from "About you". Every one of them changes the plan. */
data class Profile(
    val goal: Goal = Goal.FITNESS, val experience: Experience = Experience.NEW,
    val age: Int? = null, val heightCm: Int? = null, val weightKg: Double? = null,
    val care: Set<Care> = emptySet(), val focus: Set<Focus> = emptySet(), val skip: Set<Exercise> = emptySet(),
) {
    /** Moves that are fine for your body. Never empty. */
    val safe: List<Exercise> get() = Exercise.entries.filter { e -> care.none { e in it.avoids } }
    /** Moves the plan may use. If everything was skipped, what is safe wins over what is liked. */
    val allowed: List<Exercise> get() = safe.filter { it !in skip }.ifEmpty { safe }

    /** One upper and one leg move that every workout contains, so quests and challenges are always reachable. */
    val anchors: List<Exercise> get() {
        val ok = allowed
        return listOfNotNull(Exercise.PUSHUP.takeIf { it in ok }, mainLeg).ifEmpty { listOf(ok.first()) }
    }
    val mainLeg: Exercise? get() = legOrder.firstOrNull { it in allowed }

    /** How fast targets grow. Joints need longer than muscles, so new and older bodies climb more gently. */
    val pace: Double get() = when (experience) { Experience.NEW -> .8; Experience.SOME -> 1.0; Experience.REGULAR -> 1.2 } *
        when (age ?: 0) { in 60..200 -> .6; in 50..59 -> .75; in 40..49 -> .9; else -> 1.0 }

    val restFactor: Double get() = when (goal) { Goal.FITNESS -> 1.0; Goal.MUSCLE -> 1.4; Goal.FAT_LOSS -> .75; Goal.ENDURANCE -> .65 } *
        (if (experience == Experience.NEW) 1.1 else 1.0) * (if ((age ?: 0) >= 50) 1.2 else 1.0)
    val effortFactor: Double get() = when (goal) { Goal.MUSCLE -> 1.2; Goal.ENDURANCE -> .85; else -> 1.0 }

    /** A careful first guess of what you can do in one set. The plan corrects it after every workout. */
    fun startMaxes(): Map<Exercise, Double> {
        val level = when (experience) { Experience.NEW -> 1.0; Experience.SOME -> 2.0; Experience.REGULAR -> 3.5 }
        val years = when (age ?: 0) { in 60..200 -> .7; in 50..59 -> .8; in 40..49 -> .9; else -> 1.0 }
        val h = heightCm; val w = weightKg
        // The more body there is to lift for its height, the lighter the start.
        val load = if (h == null || w == null || h <= 0) 1.0 else (w / (h / 100.0 * h / 100.0)).let { when { it >= 35 -> .6; it >= 30 -> .75; it >= 27 -> .9; else -> 1.0 } }
        return Planner.defaultMaxes().mapValues { (_, m) -> (m * level * years * load).coerceAtLeast(2.0) }
    }

    val summary: String get() = buildList {
        add(goal.label)
        if (focus.isNotEmpty()) add("extra " + focus.sorted().joinToString(" and ") { it.label.lowercase() })
        if (care.isNotEmpty()) add("easy on your " + care.sorted().joinToString(" and ") { it.label.lowercase() })
    }.joinToString(" · ")

    companion object { val legOrder = listOf(Exercise.SQUAT, Exercise.BRIDGE, Exercise.LUNGE, Exercise.WALLSIT) }
}
