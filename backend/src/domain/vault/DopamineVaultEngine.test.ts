import {
  DAY_MS,
  DEFAULT_VAULT_MODEL_CONFIG,
  DopamineVaultEngine,
  HOUR_MS,
  VaultListeningEvidence
} from './DopamineVaultEngine';
import { DopamineVaultStore } from './DopamineVaultStore';
import { SupabaseIntelligenceStore } from '../storage/SupabaseIntelligenceStore';

describe('DopamineVaultEngine V1 & DopamineVaultStore', () => {
  const now = 1_760_000_000_000;

  beforeEach(() => {
    DopamineVaultStore.clearInMemoryStateForTests();
    SupabaseIntelligenceStore.clearInMemoryStateForTests();
  });

  function makeEvidence(
    recordingId: string,
    agesMs: number[],
    opts: Partial<VaultListeningEvidence> = {}
  ): VaultListeningEvidence[] {
    return agesMs.map((age, idx) => ({
      eventId: `${recordingId}_ev_${idx}_${age}`,
      recordingId,
      observedAtMs: now - age,
      listenedMs: opts.listenedMs !== undefined ? opts.listenedMs : 190_000,
      durationMs: opts.durationMs !== undefined ? opts.durationMs : 200_000,
      sourcePlatform: opts.sourcePlatform || 'com.spotify.music',
      wasSkipped: opts.wasSkipped ?? false,
      isInterrupted: opts.isInterrupted ?? false,
      evidenceQuality: opts.evidenceQuality || 'DIRECT_TIMED'
    }));
  }

  test('1-2. accumulates exposure on clustered plays and decays cleanly over time', () => {
    const recentCluster = makeEvidence('trk:song1', [1 * HOUR_MS, 2 * HOUR_MS, 3 * HOUR_MS]);
    const freshCluster = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:song1',
      title: 'Cluster Track',
      artist: 'Artist A',
      evidence: recentCluster,
      nowMs: now
    });
    expect(freshCluster.state.exposureLoad).toBeGreaterThan(2.5);
    expect(freshCluster.state.freshnessScore).toBeLessThan(40);

    // Evaluate same events 10 days later with zero new plays
    const later = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:song1',
      title: 'Cluster Track',
      artist: 'Artist A',
      evidence: recentCluster,
      nowMs: now + 10 * DAY_MS
    });
    expect(later.state.exposureLoad).toBeLessThan(0.35);
    expect(later.state.freshnessScore).toBeGreaterThanOrEqual(90);
  });

  test('3-6. transitions FRESH -> RESTING on heavy exposure and graduates RESTING -> FRESH after recovery', () => {
    const binge = makeEvidence('trk:burnout', [1 * HOUR_MS, 2 * HOUR_MS, 3 * HOUR_MS, 5 * HOUR_MS]);
    const entered = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:burnout',
      title: 'Burnout Hit',
      artist: 'Artist B',
      evidence: binge,
      nowMs: now
    });

    expect(entered.state.currentState).toBe('RESTING');
    expect(entered.state.freshnessScore).toBeLessThanOrEqual(DEFAULT_VAULT_MODEL_CONFIG.enterRestingFreshnessThreshold);
    expect(entered.state.recoveryProgress).toBe(0);
    expect(entered.state.statusLabel).toBe('Recovering');
    expect(entered.transition?.newState).toBe('RESTING');
    expect(entered.transition?.reasonCode).toBe('EXPOSURE_THRESHOLD_REACHED');

    // Mid-way recovery (3 days later) -> still RESTING, progress > 0 and < 1
    const mid = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:burnout',
      title: 'Burnout Hit',
      artist: 'Artist B',
      previousState: entered.state,
      evidence: binge,
      nowMs: now + 3 * DAY_MS
    });
    expect(mid.state.currentState).toBe('RESTING');
    expect(mid.state.recoveryProgress).toBeGreaterThan(0.2);
    expect(mid.state.recoveryProgress).toBeLessThan(1.0);

    // Full recovery (9 days later) -> graduates back to FRESH with audit event
    const graduated = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:burnout',
      title: 'Burnout Hit',
      artist: 'Artist B',
      previousState: mid.state,
      evidence: binge,
      nowMs: now + 9 * DAY_MS
    });
    expect(graduated.state.currentState).toBe('FRESH');
    expect(graduated.state.freshnessScore).toBeGreaterThanOrEqual(DEFAULT_VAULT_MODEL_CONFIG.graduateToFreshFreshnessThreshold);
    expect(graduated.state.recoveryProgress).toBe(1);
    expect(graduated.transition?.previousState).toBe('RESTING');
    expect(graduated.transition?.newState).toBe('FRESH');
    expect(graduated.transition?.reasonCode).toBe('RECOVERY_THRESHOLD_REACHED');
  });

  test('7. hysteresis prevents repeated ping-ponging across entry and exit band and dwell interval', () => {
    const binge = makeEvidence('trk:hyst', [1 * HOUR_MS, 2 * HOUR_MS, 3 * HOUR_MS, 4 * HOUR_MS]);
    const resting = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:hyst',
      title: 'Hysteresis Song',
      artist: 'Artist C',
      evidence: binge,
      nowMs: now
    }).state;
    expect(resting.currentState).toBe('RESTING');

    // Slight recovery into 50% freshness (middle of [32..78] hysteresis band): stays RESTING
    const midBand = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:hyst',
      title: 'Hysteresis Song',
      artist: 'Artist C',
      previousState: resting,
      evidence: binge,
      nowMs: now + 3 * DAY_MS
    });
    expect(midBand.state.freshnessScore).toBeGreaterThan(32);
    expect(midBand.state.freshnessScore).toBeLessThan(78);
    expect(midBand.state.currentState).toBe('RESTING');
    expect(midBand.transition).toBeNull();

    // Immediate manual restore followed 1 hour later by moderate load stays FRESH due to 6h dwell guard
    const manualFresh = DopamineVaultEngine.applyManualTransition({
      userId: 'u1',
      recordingId: 'trk:hyst',
      title: 'Hysteresis Song',
      artist: 'Artist C',
      targetState: 'FRESH',
      previousState: resting,
      evidence: binge,
      nowMs: now + 3 * DAY_MS
    }).state;
    const tooSoon = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:hyst',
      title: 'Hysteresis Song',
      artist: 'Artist C',
      previousState: manualFresh,
      evidence: binge,
      nowMs: now + 3 * DAY_MS + 1 * HOUR_MS
    });
    expect(tooSoon.state.currentState).toBe('FRESH');
    expect(tooSoon.transition).toBeNull();
  });

  test('8-9. deduplicates near-identical events and gives tiny weight to interrupted glimpses', () => {
    const duplicates = makeEvidence('trk:dup', [60_000, 72_000, 80_000]); // 3 triggers within 20s
    const resDup = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:dup',
      title: 'Dup Song',
      artist: 'Artist D',
      evidence: duplicates,
      nowMs: now
    });
    expect(resDup.deduplicatedEvidenceCount).toBe(1);

    const glimpses = makeEvidence('trk:glimpse', [1 * HOUR_MS, 2 * HOUR_MS, 3 * HOUR_MS, 4 * HOUR_MS], {
      listenedMs: 7_000,
      durationMs: 210_000,
      isInterrupted: true
    });
    const resGlimpse = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:glimpse',
      title: 'Interrupted Song',
      artist: 'Artist D',
      evidence: glimpses,
      nowMs: now
    });
    expect(resGlimpse.state.exposureLoad).toBeLessThan(1.5);
    expect(resGlimpse.state.currentState).toBe('FRESH');
  });

  test('10 & 16. same recording can be RESTING for sensitive user A and FRESH for resilient user B', () => {
    const fivePlays = makeEvidence('trk:shared', [1, 3, 6, 12, 24].map((h) => h * HOUR_MS));
    const userSensitive = DopamineVaultEngine.evaluateSong({
      userId: 'user-low-tolerance',
      recordingId: 'trk:shared',
      title: 'Shared Song',
      artist: 'Shared Artist',
      evidence: fivePlays,
      sensitivity: 0.95,
      nowMs: now
    });
    const userResilient = DopamineVaultEngine.evaluateSong({
      userId: 'user-high-tolerance',
      recordingId: 'trk:shared',
      title: 'Shared Song',
      artist: 'Shared Artist',
      evidence: fivePlays,
      personalProfile: {
        userId: 'user-high-tolerance',
        userFatigueRepeatBaseline: 30,
        personalRecoveryRatePerDay: 0.95,
        updatedAtMs: now
      },
      config: { eMax: 8.5 },
      nowMs: now
    });

    expect(userSensitive.state.currentState).toBe('RESTING');
    expect(userResilient.state.currentState).toBe('FRESH');
  });

  test('15 & 17. handles missing duration evidence conservatively and supports model version upgrades', () => {
    const unavailableEv: VaultListeningEvidence[] = [
      {
        eventId: 'unavail_1',
        recordingId: 'trk:gap',
        observedAtMs: now - 2 * HOUR_MS,
        listenedMs: null,
        durationMs: null,
        sourcePlatform: 'unknown_player',
        evidenceQuality: 'UNAVAILABLE'
      }
    ];
    const v1 = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:gap',
      title: 'Gap Song',
      artist: 'Artist E',
      evidence: unavailableEv,
      nowMs: now
    });
    expect(v1.state.lastEvidenceQuality).toBe('UNAVAILABLE');
    expect(v1.state.explanationSummary.toLowerCase()).toContain('unavailable');

    const v2 = DopamineVaultEngine.evaluateSong({
      userId: 'u1',
      recordingId: 'trk:gap',
      title: 'Gap Song',
      artist: 'Artist E',
      previousState: v1.state,
      evidence: unavailableEv,
      config: { modelVersion: 'dv-v1.1.0', defaultRecoveryRateLambdaPerDay: 0.35 },
      nowMs: now + DAY_MS
    });
    expect(v2.state.modelVersion).toBe('dv-v1.1.0');
    expect(v2.state.freshnessScore).toBeGreaterThanOrEqual(v1.state.freshnessScore);
  });

  test('DopamineVaultStore persists transitions & multi-user isolation in memory/Supabase fallback', async () => {
    const res = await DopamineVaultStore.reconcileForUser({
      userId: 'store-u1',
      songs: [
        {
          recordingId: 'trk:store1',
          title: 'Vaulted Track',
          artist: 'Artist X',
          evidence: makeEvidence('trk:store1', [1 * HOUR_MS, 2 * HOUR_MS, 3 * HOUR_MS, 4 * HOUR_MS])
        },
        {
          recordingId: 'trk:store2',
          title: 'Manual Rest Track',
          artist: 'Artist Y',
          manualAction: 'REST'
        }
      ],
      nowMs: now
    });

    expect(res.states.length).toBe(2);
    expect(res.states.every((s) => s.currentState === 'RESTING')).toBe(true);
    expect(res.allTransitions.length).toBe(2);
    expect(DopamineVaultStore.getStates('store-u2').length).toBe(0);
  });
});
