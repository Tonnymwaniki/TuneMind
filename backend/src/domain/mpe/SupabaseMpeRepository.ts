import { getLiveSupabaseClient, getSupabaseAdminClient } from '../../config/supabase';
import type { ForYouMpePerceptionSummary } from './ForYouMpeBridge';
import type { TtmrDocument } from './ttmr';

export interface MpeQueueEnqueueItem {
  canonicalTrackKey: string;
  trackId?: string | null;
  spotifyUri?: string | null;
  title: string;
  artist: string;
  previewUrl?: string | null;
  audiusStreamUrl?: string | null;
  priority?: number;
}

export interface SupabaseOverride {
  supabaseUrl?: string;
  supabaseKey?: string;
}

function getClient(override?: SupabaseOverride) {
  return (
    getSupabaseAdminClient(override?.supabaseUrl) ||
    getLiveSupabaseClient(override?.supabaseUrl, override?.supabaseKey)
  );
}

export function buildCompactTtmrPayload(doc: TtmrDocument) {
  return {
    analysisId: doc.analysisId,
    revision: doc.revision,
    schemaVersion: doc.schemaVersion,
    createdAtIso: doc.createdAtIso,
    recordingIdentity: doc.recordingIdentity,
    provenance: {
      sourceType: doc.provenance.sourceType,
      sourceScope: doc.provenance.sourceScope,
      sourceLabel: doc.provenance.sourceLabel,
      authorized: doc.provenance.authorized,
      audioRetainedPermanently: false
    },
    analysisStatus: doc.analysisStatus,
    extractorVersions: {
      engineVersion: doc.extractorVersions.engineVersion
    },
    quality: doc.quality,
    globalFeatures: doc.globalFeatures,
    structuralSections: doc.structuralSections,
    extensions: doc.extensions
      ? {
          syncopationIndex: (doc.extensions as Record<string, unknown>).syncopationIndex ?? null,
          vocalUncertainRatio: (doc.extensions as Record<string, unknown>).vocalUncertainRatio ?? null,
          repeatedSectionClusters: (doc.extensions as Record<string, unknown>).repeatedSectionClusters ?? []
        }
      : undefined
  };
}

export function extractSummaryFromTtmr(doc: TtmrDocument): ForYouMpePerceptionSummary {
  return {
    analysisId: doc.analysisId,
    schemaVersion: doc.schemaVersion,
    sourceScope: doc.provenance.sourceScope,
    primaryBpm: doc.globalFeatures.rhythm.primaryBpm,
    primaryBpmConfidence: doc.globalFeatures.rhythm.primaryBpmConfidence,
    estimatedKey: doc.globalFeatures.harmony.estimatedKey,
    estimatedScale: doc.globalFeatures.harmony.estimatedScale,
    keyConfidence: doc.globalFeatures.harmony.keyConfidence,
    vocalPresenceRatio: doc.globalFeatures.vocals.vocalPresenceRatio,
    percussiveEnergyRatio: doc.globalFeatures.instrumentation.percussiveEnergyRatio,
    timbralBrightness: doc.globalFeatures.instrumentation.timbralBrightness,
    dynamicRangeDb: doc.globalFeatures.energy.dynamicRangeDb,
    meanRmsDb: doc.globalFeatures.energy.meanRmsDb,
    spectralCentroidHzMean: doc.globalFeatures.acoustics.spectralCentroidHzMean,
    sectionCount: doc.structuralSections.length,
    overallConfidence: doc.quality.overallConfidence
  };
}

export class SupabaseMpeRepository {
  public static async fetchCachedSummariesByKeys(
    canonicalKeys: string[],
    override?: SupabaseOverride
  ): Promise<Map<string, ForYouMpePerceptionSummary>> {
    const out = new Map<string, ForYouMpePerceptionSummary>();
    const sb = getClient(override);
    if (!sb) return out;

    const uniqueKeys = Array.from(
      new Set(canonicalKeys.map((k) => k.trim().toLowerCase()).filter(Boolean))
    );
    if (uniqueKeys.length === 0) return out;

    for (let i = 0; i < uniqueKeys.length; i += 100) {
      const chunk = uniqueKeys.slice(i, i + 100);
      try {
        const { data, error } = await sb
          .from('mpe_track_representations')
          .select('canonical_track_key, summary_json')
          .in('canonical_track_key', chunk);

        if (error || !Array.isArray(data)) continue;
        for (const row of data) {
          const key = String(row.canonical_track_key || '').trim().toLowerCase();
          if (!key || !row.summary_json) continue;
          out.set(key, row.summary_json as ForYouMpePerceptionSummary);
        }
      } catch {
        // Non-blocking fallback when offline or schema not applied yet
      }
    }

    return out;
  }

  public static async fetchStoredRecordByKey(
    canonicalKey: string,
    override?: SupabaseOverride
  ): Promise<{ summary: ForYouMpePerceptionSummary; ttmrGlobal: Record<string, unknown> } | null> {
    const sb = getClient(override);
    if (!sb) return null;
    const cleanKey = canonicalKey.trim().toLowerCase();
    if (!cleanKey) return null;

    try {
      const { data, error } = await sb
        .from('mpe_track_representations')
        .select('summary_json, ttmr_global_json')
        .eq('canonical_track_key', cleanKey)
        .maybeSingle();

      if (error || !data || !data.summary_json) return null;
      return {
        summary: data.summary_json as ForYouMpePerceptionSummary,
        ttmrGlobal: (data.ttmr_global_json || {}) as Record<string, unknown>
      };
    } catch {
      return null;
    }
  }

  public static async upsertTrackRepresentation(
    doc: TtmrDocument,
    override?: SupabaseOverride
  ): Promise<boolean> {
    if (doc.analysisStatus.state !== 'complete' && doc.analysisStatus.state !== 'partial') {
      return false;
    }
    const sb = getClient(override);
    if (!sb) return false;

    const canonicalKey = doc.recordingIdentity.canonicalTrackKey.trim().toLowerCase();
    const summary = extractSummaryFromTtmr(doc);
    const compactGlobal = buildCompactTtmrPayload(doc);

    try {
      const { error } = await sb.from('mpe_track_representations').upsert(
        {
          canonical_track_key: canonicalKey,
          track_id: doc.recordingIdentity.trackId || null,
          spotify_uri: doc.recordingIdentity.spotifyUri || null,
          title: doc.recordingIdentity.title || canonicalKey,
          artist: doc.recordingIdentity.artist || 'Unknown Artist',
          engine_version: doc.extractorVersions.engineVersion,
          schema_version: doc.schemaVersion,
          source_scope: doc.provenance.sourceScope,
          source_type: doc.provenance.sourceType,
          duration_ms: doc.recordingIdentity.durationMs,
          overall_confidence: doc.quality.overallConfidence,
          summary_json: summary,
          ttmr_global_json: compactGlobal,
          updated_at: new Date().toISOString()
        },
        { onConflict: 'canonical_track_key' }
      );
      if (error) return false;

      await sb
        .from('mpe_analysis_queue')
        .update({ status: 'done', updated_at: new Date().toISOString() })
        .eq('canonical_track_key', canonicalKey);

      return true;
    } catch {
      return false;
    }
  }

  public static async enqueueTracksForAnalysis(
    items: MpeQueueEnqueueItem[],
    override?: SupabaseOverride
  ): Promise<number> {
    const sb = getClient(override);
    if (!sb || items.length === 0) return 0;

    const dedup = new Map<string, MpeQueueEnqueueItem>();
    for (const item of items) {
      const key = item.canonicalTrackKey.trim().toLowerCase();
      if (!key || !item.title.trim() || !item.artist.trim()) continue;
      if (!item.previewUrl && !item.audiusStreamUrl) continue;
      const existing = dedup.get(key);
      if (!existing || (item.priority || 5) > (existing.priority || 5)) {
        dedup.set(key, { ...item, canonicalTrackKey: key });
      }
    }
    if (dedup.size === 0) return 0;

    try {
      const keys = Array.from(dedup.keys());
      const alreadyDone = await this.fetchCachedSummariesByKeys(keys, override);
      const pendingRows = keys
        .filter((k) => !alreadyDone.has(k))
        .map((k) => {
          const it = dedup.get(k)!;
          return {
            canonical_track_key: k,
            track_id: it.trackId || null,
            spotify_uri: it.spotifyUri || null,
            title: it.title.trim(),
            artist: it.artist.trim(),
            preview_url: it.previewUrl || null,
            audius_stream_url: it.audiusStreamUrl || null,
            priority: it.priority ?? 5,
            status: 'pending',
            updated_at: new Date().toISOString()
          };
        });

      if (pendingRows.length === 0) return 0;

      const { error } = await sb
        .from('mpe_analysis_queue')
        .upsert(pendingRows, { onConflict: 'canonical_track_key', ignoreDuplicates: true });

      return error ? 0 : pendingRows.length;
    } catch {
      return 0;
    }
  }

  public static async getStatusStats(override?: SupabaseOverride): Promise<{
    supabaseConnected: boolean;
    storedTrackCount: number;
    pendingQueueCount: number;
  }> {
    const sb = getClient(override);
    if (!sb) {
      return { supabaseConnected: false, storedTrackCount: 0, pendingQueueCount: 0 };
    }
    try {
      const [repsRes, queueRes] = await Promise.all([
        sb.from('mpe_track_representations').select('canonical_track_key', { count: 'exact', head: true }),
        sb
          .from('mpe_analysis_queue')
          .select('canonical_track_key', { count: 'exact', head: true })
          .eq('status', 'pending')
      ]);
      return {
        supabaseConnected: !repsRes.error,
        storedTrackCount: repsRes.count ?? 0,
        pendingQueueCount: queueRes.count ?? 0
      };
    } catch {
      return { supabaseConnected: false, storedTrackCount: 0, pendingQueueCount: 0 };
    }
  }
}
