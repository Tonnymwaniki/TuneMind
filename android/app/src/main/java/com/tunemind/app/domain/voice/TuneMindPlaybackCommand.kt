package com.tunemind.app.domain.voice

internal sealed interface TuneMindPlaybackCommand {
    data class PhoneAudio(val title: String, val artist: String) : TuneMindPlaybackCommand
    data object PickPhoneAudio : TuneMindPlaybackCommand
    data object ClarifySource : TuneMindPlaybackCommand
    data class Spotify(val query: String?) : TuneMindPlaybackCommand

    companion object {
        private val address = Regex("^(?:(?:hey|hi)\\s+)?tune\\s*mind\\b[,.:]?\\s+", RegexOption.IGNORE_CASE)
        private val openSpotify = Regex("^open spotify(?:\\s+and\\s+search for\\s+(.+))?$", RegexOption.IGNORE_CASE)
        private val spotifySearch = Regex("^(?:open|play|search for)\\s+(.+)\\s+(?:in|on) spotify$", RegexOption.IGNORE_CASE)
        private val playPrefix = Regex("^(?:(?:please|can you|could you)\\s+)?play\\s+(?:(?:for\\s+)?me\\s+)?", RegexOption.IGNORE_CASE)
        private val localSource = "(?:(?:my|the)\\s+)?(?:phone(?: audio| files| music| library)?|local (?:audio|files|music|library)|offline (?:music|library)|downloads|(?:music|songs?|files) (?:stored |saved )?on (?:my|the) phone)"
        private val localSuffix = Regex("\\s+(?:from|on|in)\\s+$localSource$", RegexOption.IGNORE_CASE)
        private val localOnly = Regex("^$localSource$", RegexOption.IGNORE_CASE)
        private val genericPick = Regex("^(?:something|anything|(?:some |any )?music|(?:a |any |some )songs?|one of my songs|a track|any track)$", RegexOption.IGNORE_CASE)
        private val genericWithSource = Regex("^(.+?)\\s+(?:from|on|in)\\s+.+$", RegexOption.IGNORE_CASE)
        private val artistSeparator = Regex("\\s+by\\s+", RegexOption.IGNORE_CASE)

        fun parse(transcript: String): TuneMindPlaybackCommand? {
            if (transcript.length > 250 || transcript.any { it.isISOControl() }) return null
            val spoken = transcript.trim().trimEnd('.', '!', '?').replace(address, "")
            openSpotify.matchEntire(spoken)?.let { return Spotify(it.groups[1]?.value?.trim()) }
            spotifySearch.matchEntire(spoken)?.let { return Spotify(it.groupValues[1].trim()) }
            val prefix = playPrefix.find(spoken) ?: return null
            val request = spoken.substring(prefix.range.last + 1).trim()
            if (localOnly.matches(request)) return PickPhoneAudio
            val track = request.replace(localSuffix, "").trim()
            if (genericPick.matches(track)) return if (track == request) ClarifySource else PickPhoneAudio
            val unspecifiedSource = genericWithSource.matchEntire(request)?.groupValues?.get(1)
            if (unspecifiedSource != null && genericPick.matches(unspecifiedSource)) return ClarifySource
            val credit = artistSeparator.split(track, limit = 2)
            val title = credit[0].trim().trim('"', '“', '”')
            if (title.isBlank()) return null
            return PhoneAudio(title, credit.getOrElse(1) { "" }.trim().trim('"', '“', '”'))
        }
    }
}
