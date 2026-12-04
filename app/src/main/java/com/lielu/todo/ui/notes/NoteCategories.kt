package com.lielu.todo.ui.notes

import java.text.Collator
import java.util.Locale

internal data class NoteCategory(
    val key: String,
    val label: String,
)

private fun categoryLabel(title: String): String? {
    val dot = title.indexOf('·')
    if (dot <= 0 || dot >= title.lastIndex || !title[dot - 1].isWhitespace() || !title[dot + 1].isWhitespace()) {
        return null
    }
    val prefix = title.substring(0, dot).trim()
    return prefix.takeIf { it.isNotBlank() && title.substring(dot + 1).isNotBlank() }
}

/** Empty key means the note has no category. Null in the filter means show all notes. */
internal fun noteCategoryKey(title: String): String = categoryLabel(title)?.lowercase(Locale.ROOT).orEmpty()

internal fun noteCategories(titles: List<String>): List<NoteCategory> {
    val collator = Collator.getInstance(Locale.FRENCH)
    val prefixes =
        titles
            .mapNotNull(::categoryLabel)
            .map { NoteCategory(it.lowercase(Locale.ROOT), it) }
            .distinctBy { it.key }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    return if (prefixes.isNotEmpty() && titles.any { noteCategoryKey(it).isEmpty() }) {
        prefixes + NoteCategory("", "Sans préfixe")
    } else {
        prefixes
    }
}
