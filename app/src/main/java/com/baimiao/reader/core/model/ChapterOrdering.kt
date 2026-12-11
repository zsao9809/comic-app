package com.baimiao.reader.core.model

import java.math.BigDecimal

/**
 * Provider feeds are not a display contract: languages, scanlation groups and missing numbers
 * vary. This ordering is intentionally deterministic and treats unnumbered extras as a trailing
 * group in both directions instead of letting a simple list reversal move them to the top.
 */
object ChapterOrdering {

    fun dedupe(chapters: List<Chapter>): List<Chapter> = chapters
        .groupBy { chapter -> "${chapter.volume.orEmpty()}|${chapter.number ?: chapter.title}" }
        .map { (_, options) ->
            options.sortedWith(
                compareByDescending<Chapter> { languagePriority(it.language) }
                    .thenByDescending { it.pageCount }
                    .thenByDescending { it.publishedAt ?: 0L },
            ).first()
        }

    fun sortedAscending(chapters: List<Chapter>): List<Chapter> =
        sorted(chapters, descending = false)

    fun sorted(chapters: List<Chapter>, descending: Boolean): List<Chapter> {
        val (numbered, unnumbered) = chapters.partition { it.number?.toBigDecimalOrNull() != null }
        val numberedComparator = Comparator<Chapter> { first, second ->
            val numberComparison = requireNumber(first).compareTo(requireNumber(second))
            if (numberComparison != 0) {
                numberComparison
            } else {
                val volumeComparison = compareOptionalNumbers(first.volume, second.volume)
                if (volumeComparison != 0) {
                    volumeComparison
                } else {
                    (first.publishedAt ?: 0L).compareTo(second.publishedAt ?: 0L)
                }
            }
        }.let { comparator -> if (descending) comparator.reversed() else comparator }

        val extras = if (descending) {
            unnumbered.sortedByDescending { it.publishedAt ?: 0L }
        } else {
            unnumbered.sortedBy { it.publishedAt ?: 0L }
        }
        return numbered.sortedWith(numberedComparator) + extras
    }

    fun dedupeAndSort(chapters: List<Chapter>, descending: Boolean = false): List<Chapter> =
        sorted(dedupe(chapters), descending)

    private fun requireNumber(chapter: Chapter): BigDecimal =
        checkNotNull(chapter.number?.toBigDecimalOrNull())

    private fun compareOptionalNumbers(first: String?, second: String?): Int {
        val firstNumber = first?.toBigDecimalOrNull()
        val secondNumber = second?.toBigDecimalOrNull()
        return when {
            firstNumber != null && secondNumber != null -> firstNumber.compareTo(secondNumber)
            firstNumber != null -> -1
            secondNumber != null -> 1
            else -> 0
        }
    }

    private fun String.toBigDecimalOrNull(): BigDecimal? =
        runCatching { BigDecimal(this) }.getOrNull()

    private fun languagePriority(language: String): Int = when (language) {
        "zh", "zh-hans", "zh-cn" -> 2
        "zh-hk", "zh-hant", "zh-tw" -> 1
        else -> 0
    }
}
