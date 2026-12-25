package design.youcancallmeben.robowidget.core

/**
 * Default names and emoji, per spec.md "Default labels". A default depends only
 * on the routine's own Roborock name, so adding, renaming or deleting other
 * routines never changes it.
 */
object Labels {
    private const val DEFAULT_ICON = "🧹"
    private const val CORRIDOR_ICON = "🚪"
    private const val ZWJ = 0x200D
    private const val VARIATION = 0xFE0F
    private val skinTones = 0x1F3FB..0x1F3FF
    private val flagLetters = 0x1F1E6..0x1F1FF
    private val emojiTags = 0xE0020..0xE007F

    data class Parsed(val icon: String, val label: String)

    private fun isEmoji(cp: Int): Boolean = cp == ZWJ || cp == VARIATION || cp == 0x20E3 ||
        cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2190..0x21FF ||
        cp in 0x2B00..0x2BFF || cp in 0x2300..0x23FF || cp in 0xFE00..0xFE0F

    private fun isEmojiGrapheme(g: String): Boolean = g.codePoints().anyMatch { isEmoji(it) }

    /** Splits into characters as a person sees them: an emoji keeps its skin tone and joined parts. */
    fun graphemes(text: String): List<String> {
        val cps = text.codePoints().toArray()
        val result = mutableListOf<String>()
        var start = 0
        while (start < cps.size) {
            var end = start + 1
            if (cps[start] in flagLetters && end < cps.size && cps[end] in flagLetters) end++
            while (end < cps.size) {
                val cp = cps[end]
                val extends = cp == VARIATION || cp in skinTones || cp in emojiTags ||
                    Character.getType(cp) == Character.NON_SPACING_MARK.toInt() ||
                    Character.getType(cp) == Character.ENCLOSING_MARK.toInt()
                if (extends) end++
                else if (cp == ZWJ && end + 1 < cps.size) end += 2
                else break
            }
            result += String(cps, start, end - start)
            start = end
        }
        return result
    }

    /** The same emoji whatever its skin tone or presentation selector. */
    private fun plainEmoji(value: String): String = buildString {
        value.codePoints().forEach { if (it != VARIATION && it !in skinTones) appendCodePoint(it) }
    }

    /** The default name and emoji for a routine called [name] in Roborock. */
    fun parse(name: String): Parsed {
        val trimmed = name.trim()
        val rest = if (trimmed == "VM" || trimmed.startsWith("VM ")) trimmed.removePrefix("VM").trim() else trimmed
        val (emoji, plain) = graphemes(rest).partition(::isEmojiGrapheme)
        val words = plain.joinToString("").trim().replace(Regex("\\s+"), " ")
        val label = when {
            words.isNotEmpty() -> words
            rest.isEmpty() -> trimmed.ifEmpty { "Routine" }
            else -> when (plainEmoji(rest)) {
                "🚽" -> "Bathroom"
                "🧑‍🍳", "👨‍🍳", "👩‍🍳" -> "Kitchen"
                else -> rest
            }
        }.replaceFirstChar { it.titlecase() }
        val icon = emoji.firstOrNull()
            ?: if (words.contains("corridor", ignoreCase = true)) CORRIDOR_ICON else DEFAULT_ICON
        return Parsed(icon, label)
    }

    /**
     * Whether the saved name is a computed one that may be recomputed: not edited, and
     * something this or an earlier build computes. Settings from the first builds do not
     * say whether it was edited, and a default whose rule is gone stays as it was saved.
     */
    internal fun usesDefault(routine: RoutineEntry): Boolean = routine.labelEdited != true &&
        (routine.label.isBlank() || routine.label == parse(routine.originalName).label ||
            routine.label in earlierDefaults(routine.originalName))

    private fun baseName(routine: RoutineEntry): String =
        if (usesDefault(routine)) parse(routine.originalName).label else routine.label

    /** The name to show. Two visible routines never silently share a default name. */
    fun displayName(routine: RoutineEntry, all: List<RoutineEntry>): String {
        val others = all.filter { it.visible && it.id != routine.id }
        val names = (others + routine).associate { it.id to baseName(it) }.toMutableMap()
        do {
            val shared = names.values.groupingBy { it.lowercase() }.eachCount()
            var changed = false
            for (entry in others + routine) {
                val name = names.getValue(entry.id)
                val original = entry.originalName.trim()
                if ((usesDefault(entry) || entry.labelEdited == false) && name != original && shared.getValue(name.lowercase()) > 1) {
                    names[entry.id] = original
                    changed = true
                }
            }
        } while (changed)
        return names.getValue(routine.id)
    }

    /**
     * The name on the widget. An edited one loses the routine's emoji, which the key already
     * shows; a default one is left alone, as that emoji may be all that tells two apart.
     */
    fun widgetName(routine: RoutineEntry, all: List<RoutineEntry>): String {
        val name = displayName(routine, all)
        if (usesDefault(routine)) return name
        val own = plainEmoji(emoji(routine))
        return graphemes(name).filterNot { plainEmoji(it) == own }.joinToString("")
            .trim().replace(Regex("\\s+"), " ").ifEmpty { name }
    }

    fun isSingleEmoji(value: String): Boolean = graphemes(value).singleOrNull()?.let(::isEmojiGrapheme) == true

    /** [original] after an edit, marking as the user's own only what they changed from [shownName]. */
    fun edited(original: RoutineEntry, shownName: String, name: String, emoji: String): RoutineEntry {
        val renamed = if (name.trim() == shownName) original
            else original.copy(label = name.trim(), labelEdited = true)
        return if (emoji == emoji(original)) renamed else renamed.copy(icon = emoji, iconEdited = true)
    }

    fun emoji(routine: RoutineEntry): String =
        if (routine.iconEdited == true) routine.icon else parse(routine.originalName).icon

    /**
     * What earlier builds computed for this name. They dropped the first word only
     * when every routine shared it, so both outcomes are possible.
     */
    private fun earlierDefaults(name: String): Set<String> {
        val trimmed = name.trim()
        val firstWord = trimmed.takeWhile { !it.isWhitespace() }
        val rests = listOf(trimmed, trimmed.removePrefix(firstWord).trim())
        return rests.flatMapTo(mutableSetOf()) { rest ->
            // The first build kept the words and removed only a leading emoji, without its skin tone.
            val first = graphemes(rest).firstOrNull()?.takeIf(::isEmojiGrapheme)
            val oldFirst = first?.let { value ->
                val tone = value.codePoints().toArray().indexOfFirst { it in skinTones }
                if (tone < 0) value else String(value.codePoints().toArray(), 0, tone)
            }
            val firstBuild = if (oldFirst == null) rest else rest.removePrefix(oldFirst).trim()
            // The next one removed every emoji, and kept a lone unknown one as the name.
            val words = graphemes(rest).filterNot(::isEmojiGrapheme).joinToString("")
                .trim().replace(Regex("\\s+"), " ")
            val second = when {
                words.isNotEmpty() -> words
                rest.isEmpty() -> trimmed.ifEmpty { "Routine" }
                else -> when (rest.replace("\uFE0F", "")) {
                    "🚽" -> "Bathroom"
                    "🧑‍🍳" -> "Kitchen"
                    else -> rest
                }
            }.replaceFirstChar { it.titlecase() }
            listOf(firstBuild, second)
        }
    }
}
