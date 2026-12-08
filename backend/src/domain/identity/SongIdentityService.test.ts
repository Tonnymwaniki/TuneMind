import { SongIdentityService } from './SongIdentityService';
import { UniversalSongCardBuilder } from './UniversalSongCardBuilder';
import { resolveCanonicalTrackIdentity } from './trackIdentity';
import { TrackCardStore } from '../storage/TrackCardStore';
import { DopamineVaultStore } from '../vault/DopamineVaultStore';

describe('Universal Song Identity Card Architecture', () => {
  beforeEach(() => {
    SongIdentityService.clearInMemoryStateForTests();
    TrackCardStore.clearInMemoryStateForTests();
    DopamineVaultStore.clearInMemoryStateForTests();
  });

  it('produces identical tm_recording_ IDs across Spotify, Boomplay, and YouTube Music for the same studio recording', async () => {
    const sp = await SongIdentityService.resolveOrRegister({
      title: 'Essence',
      artist: 'Wizkid feat. Tems',
      spotifyUri: 'spotify:track:5FG7Tl93LdH117jEKYl35v',
      sourcePackage: 'com.spotify.music',
      durationMs: 248_000
    });

    const bp = await SongIdentityService.resolveOrRegister({
      title: 'Essence (feat. Tems)',
      artist: 'Wizkid',
      externalTrackId: 'bp_98123',
      sourcePackage: 'com.afmobi.boomplay',
      durationMs: 249_000
    });

    const ytm = await SongIdentityService.resolveOrRegister({
      title: 'Essence',
      artist: 'Wizkid',
      ytmVideoId: 'jipQpjUA_o8',
      sourcePackage: 'com.google.android.apps.youtube.music',
      durationMs: 248_500
    });

    expect(sp.recording.recordingId).toMatch(/^tm_recording_[a-f0-9]{24}$/);
    expect(bp.recording.recordingId).toBe(sp.recording.recordingId);
    expect(ytm.recording.recordingId).toBe(sp.recording.recordingId);
    expect(sp.recording.recordingVersion).toBe('studio');

    const links = SongIdentityService.getPlatformsForRecording(sp.recording.recordingId);
    expect(links.map((l) => l.platform).sort()).toEqual(['boomplay', 'spotify', 'youtube_music']);
  });

  it('never merges distinct recording versions (Studio vs Live vs Remix vs Acoustic vs Cover vs Remaster)', async () => {
    const studio = await SongIdentityService.resolveOrRegister({
      title: 'Hotel California',
      artist: 'Eagles',
      sourcePackage: 'com.spotify.music'
    });
    const live = await SongIdentityService.resolveOrRegister({
      title: 'Hotel California (Live)',
      artist: 'Eagles',
      sourcePackage: 'com.spotify.music'
    });
    const acoustic = await SongIdentityService.resolveOrRegister({
      title: 'Hotel California - Acoustic',
      artist: 'Eagles',
      sourcePackage: 'com.afmobi.boomplay'
    });
    const remix = await SongIdentityService.resolveOrRegister({
      title: 'Hotel California ( Club Remix )',
      artist: 'Eagles',
      sourcePackage: 'com.google.android.apps.youtube.music'
    });
    const remaster = await SongIdentityService.resolveOrRegister({
      title: 'Hotel California - 2013 Remaster',
      artist: 'Eagles',
      sourcePackage: 'com.spotify.music'
    });
    const cover = await SongIdentityService.resolveOrRegister({
      title: 'Hotel California (Cover)',
      artist: 'Eagles',
      sourcePackage: 'com.audiomack'
    });

    const ids = new Set([
      studio.recording.recordingId,
      live.recording.recordingId,
      acoustic.recording.recordingId,
      remix.recording.recordingId,
      remaster.recording.recordingId,
      cover.recording.recordingId
    ]);
    expect(ids.size).toBe(6);
    expect(live.matchDecision).toBe('kept_separate_version');
    expect(live.recording.recordingVersion).toBe('live');
    expect(remix.recording.recordingVersion).toBe('remix');
    expect(acoustic.recording.recordingVersion).toBe('acoustic');
    expect(remaster.recording.recordingVersion).toBe('remaster');
    expect(cover.recording.recordingVersion).toBe('cover');
  });

  it('keeps recordings separate when duration diverges beyond threshold despite identical title/artist', async () => {
    const first = await SongIdentityService.resolveOrRegister({
      title: 'Introspective',
      artist: 'Indie Artist',
      durationMs: 120_000,
      sourcePackage: 'com.spotify.music'
    });
    const second = await SongIdentityService.resolveOrRegister({
      title: 'Introspective',
      artist: 'Indie Artist',
      durationMs: 310_000,
      sourcePackage: 'com.afmobi.boomplay'
    });

    expect(second.matchDecision).toBe('kept_separate_ambiguous');
    expect(second.recording.recordingId).not.toBe(first.recording.recordingId);
  });

  it('distinguishes observed plays, last played platform, and most often played platform accurately without fabrication', async () => {
    const userId = 'user-card-test';
    const baseMs = 1_733_500_000_000;

    await TrackCardStore.syncSnapshot(userId, {
      track_cards: [
        {
          canonical_track_key: 'last last|burna boy',
          title: 'Last Last',
          artist: 'Burna Boy',
          spotify_uri: 'spotify:track:5YbPxJwPfrj7uswNwoF1pJ',
          primary_source_package: 'com.afmobi.boomplay',
          source_packages: ['com.afmobi.boomplay', 'com.spotify.music', 'unknown_player']
        },
        {
          canonical_track_key: 'unheard gem|tems',
          title: 'Unheard Gem',
          artist: 'Tems',
          primary_source_package: 'unknown_player'
        }
      ],
      play_events: [
        {
          play_event_id: 'ev_1',
          canonical_track_key: 'last last|burna boy',
          title: 'Last Last',
          artist: 'Burna Boy',
          source_package: 'com.afmobi.boomplay',
          source_app_name: 'Boomplay',
          played_at_ms: baseMs,
          listened_ms: 160_000
        },
        {
          play_event_id: 'ev_2',
          canonical_track_key: 'last last|burna boy',
          title: 'Last Last',
          artist: 'Burna Boy',
          source_package: 'com.afmobi.boomplay',
          source_app_name: 'Boomplay',
          played_at_ms: baseMs + 600_000,
          listened_ms: 170_000
        },
        {
          play_event_id: 'ev_3',
          canonical_track_key: 'last last|burna boy',
          title: 'Last Last',
          artist: 'Burna Boy',
          source_package: 'com.spotify.music',
          source_app_name: 'Spotify',
          played_at_ms: baseMs + 3_600_000,
          listened_ms: 155_000
        }
      ]
    });

    const expectedRecId = resolveCanonicalTrackIdentity({ title: 'Last Last', artist: 'Burna Boy' }).recordingId;
    const profile = await UniversalSongCardBuilder.buildSongMemoryProfile(userId, expectedRecId);

    expect(profile).not.toBeNull();
    expect(profile!.card.recordingId).toBe(expectedRecId);
    expect(profile!.card.playSummary.observedPlayCount).toBe(3);
    expect(profile!.card.mostOftenPlayedPlatform).toBe('boomplay');
    expect(profile!.card.lastPlayedPlatform).toBe('spotify');
    expect(profile!.card.platforms).not.toContain('unknown');
    expect(profile!.card.mpeSummary).toBeNull();
    expect(profile!.timeline.length).toBeGreaterThanOrEqual(3);

    const unheardRecId = resolveCanonicalTrackIdentity({ title: 'Unheard Gem', artist: 'Tems' }).recordingId;
    const unheardProfile = await UniversalSongCardBuilder.buildSongMemoryProfile(userId, unheardRecId);
    expect(unheardProfile!.card.playSummary.observedPlayCount).toBe(0);
    expect(unheardProfile!.card.primaryPlatform).toBeNull();
    expect(unheardProfile!.card.lastPlayedPlatform).toBeNull();
  });
});
