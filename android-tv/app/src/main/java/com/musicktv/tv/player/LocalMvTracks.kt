package com.musicktv.tv.player

internal object LocalMvTracks {
    private val backing = Regex("伴奏|伴唱|无人声|純音樂|instrumental|karaoke|backing|off[ -]?vocal|no vocals?", RegexOption.IGNORE_CASE)
    private val original = Regex("原唱|原聲|原声|original|on[ -]?vocal|lead vocal", RegexOption.IGNORE_CASE)

    fun identify(labels: List<String?>, saved: Int?): Int? {
        if (labels.size != 2) return null
        if (saved == 0 || saved == 1) return saved
        val candidates = labels.mapIndexedNotNull { index, label ->
            val name = label.orEmpty()
            when {
                backing.containsMatchIn(name) -> 1 - index
                original.containsMatchIn(name) -> index
                else -> null
            }
        }
        return candidates.distinct().singleOrNull()
    }

    fun target(originalIndex: Int?, accompaniment: Boolean, swapped: Boolean): Int {
        val first = originalIndex ?: 0
        return if (accompaniment xor swapped) 1 - first else first
    }
}
