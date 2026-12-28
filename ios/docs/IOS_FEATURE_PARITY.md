# iOS scope

Native compilation and both Simulator suites passed. See TEST_REPORT.md for the specific paths exercised. “Local” describes the intended execution path. No fixture content ships in production views.

|Feature|iOS implementation|Remaining gap|
|---|---|---|
|Onboarding and identity|Guest journal, password login, device-only Keychain, proactive and 401 refresh|Existing accounts only. No signup, recovery, OAuth or remote sign-out.|
|Home and history|Studio, searchable records, swipe delete, manual logging, bounded JSON import|No global tracking. Input dates and attribution depend on the user.|
|Cloud sync|Manual one-way GET of up to 5,000 raw rows, owner checks, snapshot replacement, offline reads|No uploads, background sync, continuous cursor or Android episode reconstruction. Simultaneous changes may require a fresh sync.|
|Apple Music|Optional permission-triggered transient list via MusicKit|Disabled pending provisioning and live validation. No timing inference.|
|Spotify|Disabled source, no SDK requests. Known Spotify package rows excluded.|Business and policy approval pending.|
|Song Cards and stats|Source, date bounds, counts, artist and active-day totals, ranked songs|Title and artist grouping can combine versions. No duration or completed-play estimates.|
|Musical DNA|Returning-song proportion and diversity counts|No Android archetype, genre or acoustic model.|
|Dopamine Vault|Seven-day local rest, progress and Fresh state|No automated fatigue detection, listening resets or cloud reconciliation.|
|Wraps|Current calendar week, month, year and native text share|No historical periods, graphic exports or public Wrap hosting.|
|For You|Five least-recent saved songs outside active rests|Local rediscovery only. Premium daily-drop and feedback missing.|
|Research and lyrics discovery|Premium text questions including lyric clues, last 12 conversation turns, explicit send|Text only. No structured candidate cards, full lyrics, saved conversations or live service verification.|
|Voice|Read aloud, stop, keyboard dictation where available|No realtime microphone session, wake word or autonomous actions.|
|Universal music links|Confirm public title/artist publication, share HTTPS result|No inbound associated domains, slug durability or provider matching verification.|
|Settings and privacy|Local erase, account deletion confirmation, snapshot separation, background cover|Privacy and deletion review pending. Cloud deletion does not cancel subscriptions.|
|Subscription|Read server tier, inspect verified Apple entitlements, restore and manage, debug Xcode purchase path|No live checkout or Apple server verification. No entitlement granted locally.|
