import request from 'supertest';
import { createApp } from '../../app';
import { SongIdentityService } from '../../domain/identity/SongIdentityService';
import { TrackCardStore } from '../../domain/storage/TrackCardStore';
import { DopamineVaultStore } from '../../domain/vault/DopamineVaultStore';

describe('Songs API (/api/v1/songs & /api/v1/users/me/songs)', () => {
  const app = createApp();

  beforeEach(() => {
    SongIdentityService.clearInMemoryStateForTests();
    TrackCardStore.clearInMemoryStateForTests();
    DopamineVaultStore.clearInMemoryStateForTests();
  });

  it('resolves, lists, and serves Song Memory Profile sub-endpoints for canonical recordings', async () => {
    const resolveRes = await request(app)
      .post('/api/v1/songs/resolve')
      .send({
        title: 'Water',
        artist: 'Tyla',
        spotify_uri: 'spotify:track:5aIVCs50cD4N1N8u707D6a',
        source_package: 'com.spotify.music',
        duration_ms: 200_000
      });

    expect(resolveRes.status).toBe(200);
    const recordingId = resolveRes.body.recording.recordingId as string;
    expect(recordingId).toMatch(/^tm_recording_/);

    await request(app)
      .post('/api/v1/track-cards/sync')
      .send({
        user_id: 'song-api-user',
        track_cards: [
          {
            canonical_track_key: 'water|tyla',
            recording_id: recordingId,
            title: 'Water',
            artist: 'Tyla',
            spotify_uri: 'spotify:track:5aIVCs50cD4N1N8u707D6a',
            primary_source_package: 'com.spotify.music'
          }
        ],
        play_events: [
          {
            play_event_id: 'api_ev_1',
            canonical_track_key: 'water|tyla',
            title: 'Water',
            artist: 'Tyla',
            source_package: 'com.spotify.music',
            source_app_name: 'Spotify',
            played_at_ms: Date.now() - 60_000,
            listened_ms: 195_000
          }
        ]
      });

    const listRes = await request(app).get('/api/v1/users/me/songs?user_id=song-api-user');
    expect(listRes.status).toBe(200);
    expect(listRes.body.songs).toHaveLength(1);
    expect(listRes.body.songs[0].recordingId).toBe(recordingId);
    expect(listRes.body.songs[0].playSummary.observedPlayCount).toBe(1);

    const cardRes = await request(app).get(`/api/v1/songs/${recordingId}?user_id=song-api-user`);
    expect(cardRes.status).toBe(200);
    expect(cardRes.body.card.recordingId).toBe(recordingId);

    const memRes = await request(app).get(`/api/v1/songs/${recordingId}/memory?user_id=song-api-user`);
    expect(memRes.status).toBe(200);
    expect(memRes.body.lastPlayedPlatform).toBe('spotify');

    const timeRes = await request(app).get(`/api/v1/songs/${recordingId}/timeline?user_id=song-api-user`);
    expect(timeRes.status).toBe(200);
    expect(timeRes.body.timeline.length).toBeGreaterThanOrEqual(1);

    const platRes = await request(app).get(`/api/v1/songs/${recordingId}/platforms?user_id=song-api-user`);
    expect(platRes.status).toBe(200);
    expect(platRes.body.platforms.some((p: any) => p.platform === 'spotify')).toBe(true);

    const intelRes = await request(app).get(`/api/v1/songs/${recordingId}/intelligence?user_id=song-api-user`);
    expect(intelRes.status).toBe(200);
    expect(intelRes.body.mpeSummary).toBeNull();
  });
});
