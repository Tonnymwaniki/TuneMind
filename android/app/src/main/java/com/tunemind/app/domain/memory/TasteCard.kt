package com.tunemind.app.domain.memory

object TasteCard {
    val choices = listOf(
        "Afrobeats", "Alternative", "Classical", "Country", "Dance", "Experimental",
        "Folk", "Gospel", "Hip-hop", "Jazz", "Latin", "Metal", "Pop", "R&B", "Reggae", "Rock", "Soul"
    )

    fun encode(genres: Set<String>): String = "TuneMind taste card\n" +
        choices.filter { it in genres }.joinToString(", ")

    fun decode(text: String): Set<String>? {
        val lines = text.trim().lines()
        if (lines.size != 2 || !lines[0].equals("TuneMind taste card", ignoreCase = true)) return null
        val input = lines[1].split(',').map { it.trim() }.toSet()
        val decoded = choices.filter { candidate -> input.any { it.equals(candidate, ignoreCase = true) } }.toSet()
        return decoded.takeIf { it.isNotEmpty() && it.size == input.size }
    }

    fun compare(own: Set<String>, peer: Set<String>): Int? {
        if (own.isEmpty() || peer.isEmpty()) return null
        return (100 * own.intersect(peer).size + own.union(peer).size / 2) / own.union(peer).size
    }
}
