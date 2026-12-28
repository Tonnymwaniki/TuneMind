# Android evidence

Implemented means code paths exist in this checkout, not that a live service or end-to-end flow was verified. Paths below are under android/app/src/main/java/com/tunemind/app unless qualified.

|Capability|Status and evidence|
|---|---|
|Cross-app capture and history|Implemented with notification/media access, domain/event/ObservationEventType, domain/reconstruction, data/local/ListeningHistoryDao and ui/screens/FlowListeningHistory. Player metadata and permission determine coverage.|
|Stats, Song Cards, DNA|Implemented in ui/screens/ListeningStudio, StatsScreen, RhythmDnaScreen and ui/components/SongProfileSheet. Backend api/v1/songs supports identity and memory.|
|Weekly, monthly, yearly Wraps and sharing|Implemented in WeeklyReportScreen, domain/wrap/WrapCardRegistry (Sunday, monthly, yearly) and WrapPublicShareClient. Public reachability untested.|
|Vault, Resting, Fresh|Implemented with domain/vault/DopamineVaultEngine and DAO. Scored transitions and renewed interest exceed a simple elapsed timer.|
|For You|Implemented in ForYouDiscoveryView and domain/recommendation. Backend discovery.ts daily-drop requires premium.|
|Research and lyrics clues|Implemented chat path via AgentChatTab and backend /api/chat. Partial lyric coverage, musicGraph/run.ts strips restricted fields.|
|Voice|Partial operational coverage. PulseAgentScreen, AgentVoiceManager and RealtimeVoiceAgent depend on audio permissions and relay availability.|
|Accounts, privacy and sync|Implemented email, OAuth, refresh, settings, observation replay and account deletion paths. Production migration and ownership behavior unverified.|
|Subscriptions|Implemented Play Billing manager and SubscriptionManagementScreen, server Google Play verification. Apple billing planned.|
|Universal links|Partial. domain/links and backend api/v1/universalLinks.ts create provider pages with in-memory slug storage. Durable resolution unverified.|
|Spotify provider ingestion|Restricted. Existing Spotify routes do not establish business approval.|

MainActivity and ui/screens organize listening, discovery, profile and settings around Compose surfaces. Reference dark layered cards, heavy system headlines and feature accents. Existing unit coverage includes Android src/test and backend Jest timeline, vault, identity, observation integration and billing suites.
