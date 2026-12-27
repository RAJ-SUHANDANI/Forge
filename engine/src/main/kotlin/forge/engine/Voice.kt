package forge.engine

/** The voices you can choose from. */
enum class Coaches(val label: String, val folder: String) { RYAN("Ryan", "ryan"), AIDEN("Aiden", "aiden") }

/**
 * Everything the coach can say. Every line was recorded once with a realistic voice and is stored inside the app,
 * so it needs no internet and sounds the same on every phone. A line with several versions never says the same twice in a row.
 */
object Voice {
    /** How a line is spoken. Used when recording. */
    enum class Tone { COUNT, CALM, PUSH, CHEER }
    data class Line(val tone: Tone, val versions: List<String>)

    private val ones = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    fun words(n: Int): String = when { n < 20 -> ones[n]; n < 100 -> tens[n / 10] + if (n % 10 > 0) "-" + ones[n % 10] else ""; else -> "one hundred" }
    private fun some(n: Int, one: String) = "${words(n)} $one${if (n == 1) "" else "s"}".replaceFirstChar { it.uppercase() } + "."

    val lines: Map<String, Line> = buildMap {
        fun add(key: String, tone: Tone, vararg v: String) { put(key, Line(tone, v.toList())) }
        for (n in 1..100) { add("n$n", Tone.COUNT, words(n).replaceFirstChar { it.uppercase() } + "!"); add("r$n", Tone.CALM, some(n, "rep")) }
        for (n in 1..59) { add("m$n", Tone.CALM, some(n, "minute")); add("s$n", Tone.CALM, some(n, "second")) }
        for (n in 1..12) add("h$n", Tone.CALM, some(n, "hour"))
        for (n in 1..60) add("k$n", Tone.CALM, some(n, "kilometre"))
        for (n in 1..15) add("round$n", Tone.PUSH, "Round ${words(n)}.")
        Exercise.entries.forEach { add("x_${it.name}", Tone.CALM, "${it.label}.") }
        add("hello", Tone.PUSH, "Alright, let's get to work.", "Good to see you. Let's do this.", "You showed up. Now let's make it count.")
        add("all_you_can", Tone.PUSH, "As many as you can!")
        add("position", Tone.CALM, "Get in position.", "Set up when you're ready.")
        add("go", Tone.PUSH, "Go!", "Let's go!", "And, go!")
        add("half", Tone.PUSH, "Halfway!", "That's half. Keep going!")
        add("two_more", Tone.PUSH, "Two more!", "Just two more!")
        add("last_one", Tone.PUSH, "Last one!", "Last one, make it good!")
        add("time", Tone.PUSH, "Time!")
        add("next", Tone.CALM, "Next up.", "Coming up next.")
        add("set_done", Tone.CHEER, "Nice work. Take a breath.", "That's the set. Well done.", "Strong set. Shake it out.", "Good. Rest up, you earned it.", "Clean work. Breathe.", "That's how it's done.")
        add("workout_done", Tone.CHEER, "That's it, workout complete. Amazing work!", "Done! You should be proud of that one.", "Workout complete. That's another one in the bank!")
        add("learned", Tone.CHEER, "Got it. I know your movement now.")
        add("lost", Tone.CALM, "I can't see you. Get back in position.")
        // The corrections are looked up by the text shown on screen.
        add("Go lower", Tone.PUSH, "Go lower.", "A little deeper."); add("Come up higher", Tone.PUSH, "Come up higher.", "All the way up.")
        add("Keep your body straight", Tone.PUSH, "Keep your body straight.", "Tighten your core."); add("Slow it down", Tone.PUSH, "Slow it down.", "Easy. Control it.")
        add("Lift your hips", Tone.PUSH, "Lift your hips."); add("Lower your hips", Tone.PUSH, "Lower your hips."); add("Get back in position", Tone.PUSH, "Get back in position.")
        add("Hold it there", Tone.CALM, "Hold it there."); add("Keep your feet still", Tone.PUSH, "Keep your feet still.")
        add("go_WALK", Tone.PUSH, "Let's walk. Enjoy it."); add("go_RUN", Tone.PUSH, "Let's run. Start easy."); add("go_HIKE", Tone.PUSH, "Let's hike. Take in the view."); add("go_RIDE", Tone.PUSH, "Let's ride. Stay safe out there.")
        add("warm_up", Tone.CALM, "Start with an easy walk, for three minutes.")
        add("run", Tone.PUSH, "Run!", "And, run!"); add("walk", Tone.CALM, "Walk, and breathe.", "Ease off. Walk it out."); add("last_round", Tone.PUSH, "Last round!")
        add("last_km", Tone.CALM, "Last kilometre."); add("goal", Tone.CHEER, "Goal reached. That was brilliant!", "You did it! Goal reached.")
        add("full_day", Tone.CHEER, "That's your whole day done. Be proud of that one.", "Nothing left on your list today. Amazing work.", "You finished everything today. Go and get your prize.")
        add("paused", Tone.CALM, "Okay, paused."); add("resumed", Tone.PUSH, "Let's keep going.")
    }

    /** A time like 1:05:20, in the parts that were recorded. Seconds are left out once hours are involved. */
    fun time(sec: Int): List<String> = listOfNotNull((sec / 3600).takeIf { it > 0 }?.let { "h${it.coerceAtMost(12)}" }, (sec / 60 % 60).takeIf { it > 0 }?.let { "m$it" }, (sec % 60).takeIf { it > 0 && sec < 3600 }?.let { "s$it" })

    fun set(e: Exercise, target: Int, limit: Int): List<String> = listOf("x_${e.name}") + when {
        limit > 0 -> time(limit); target <= 0 -> listOf("all_you_can"); e.timed -> time(target); target <= 100 -> listOf("r$target"); else -> emptyList() }

    /** What to say on a rep, short enough to finish before the next one. */
    fun rep(number: Int, target: Int): String? = when { target > 5 && number == target - 2 -> "two_more"; target > 5 && number == target - 1 -> "last_one"; target > 9 && number == target / 2 -> "half"; number in 1..100 -> "n$number"; else -> null }

    fun kilometre(km: Int, sec: Int, split: Int?): List<String> = (if (km in 1..60) listOf("k$km") else emptyList()) + time(sec) + if (split != null) listOf("last_km") + time(split) else emptyList()

    /** The name of a recording. */
    fun file(key: String, version: Int) = "voice/" + key.lowercase().replace(Regex("[^a-z0-9]+"), "_") + "_$version.ogg"
}
