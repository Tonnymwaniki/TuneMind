# Listening sources and limits

[Now Playing](https://developer.apple.com/documentation/mediaplayer/mpnowplayinginfocenter) publishes the app's own media metadata. No supported global notification listener was identified. [Background execution](https://developer.apple.com/documentation/backgroundtasks/choosing-background-strategies-for-your-app) is system scheduled. No continuous sampling, microphone fingerprinting or private APIs.

|Source and permission|What is knowable|Limits and handling|
|---|---|---|
|TuneMind bearer account|Owner-scoped metadata changes marked playing, title, optional artist, original observation time and source|Manual refresh, 200 rows/page, bounded snapshot. Missing or repeated changes, no completion or partial duration inference. Respect 429.|
|Explicit local entries or JSON|User-supplied title, artist and time|No background collection, plays asserted by user only. Stable IDs for reimport.|
|[Apple Music recents](https://developer.apple.com/documentation/applemusicapi/get-v1-me-recent-played-tracks) via [MusicKit](https://developer.apple.com/documentation/musickit/musicrecentlyplayedrequest)|Music authorization, configured app ID and eligible account. Recent track metadata only.|Foreground request only. No per-play time, counts or fraction assumed. Keep separate and ephemeral. Handle denial and service limits without retry loops.|
|[Spotify recents](https://developer.spotify.com/documentation/web-api/reference/get-recently-played) and [iOS SDK](https://developer.spotify.com/documentation/ios)|OAuth user-read-recently-played, cursor window, track and played_at, no reliable partial duration. Remote controls are not an archive.|Disabled pending business approval and explicit permitted use. [Policy](https://developer.spotify.com/policy) restricts analytics and AI use. [Limits](https://developer.spotify.com/documentation/web-api/concepts/rate-limits) include 429. No Spotify requests or credential collection.|
|TuneMind-owned playback|AVPlayer could observe local item time, interruptions and seeks with user-selected files.|No current iOS player. No background mode or provider quota needed.|
|Other providers|No proven consented history contract in this checkout.|No access inferred from outbound links.|

Review provider terms before release, including provenance of synced observations. Never turn a recent-item list into a timestamped play log.
