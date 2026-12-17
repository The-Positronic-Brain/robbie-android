package org.positronicbrain.robbie.core

import java.text.Normalizer

/**
 * Whether [text] contains [query], ignoring case and accents.
 *
 * People type "reunion" for "reunión" on a phone keyboard. A filter that misses that makes a
 * claim look gone when it is only spelled with an accent. A blank query matches everything.
 */
fun containsFolded(text: String, query: String): Boolean {
    val needle = fold(query.trim())
    return needle.isEmpty() || fold(text).contains(needle)
}

private val MARKS = Regex("\\p{M}+")

private fun fold(text: String): String =
    MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase()
