import crypto from 'node:crypto';
import { Router, type Request, type Response } from 'express';
import { z } from 'zod';
import { createRateLimiter } from '../../middleware/rateLimiter';
import { getSupabaseAdminClient } from '../../config/supabase';
import {
  buildCanonicalRecordingId,
  detectRecordingVersion,
  resolveUniversalProviderLinks,
  type ResolvedProviderLink,
} from '../../domain/universalLinks/trackResolver';

const createUniversalLinkSchema = z
  .object({
    recordingId: z.string().min(4).max(80).optional(),
    title: z.string().min(1).max(160),
    artist: z.string().min(1).max(140),
    album: z.string().max(160).optional(),
    durationMs: z.number().int().min(0).max(7_200_000).optional(),
    isrc: z.string().max(20).optional(),
    knownSpotifyTrackId: z.string().max(40).optional(),
    knownYtmVideoId: z.string().max(30).optional(),
    knownDeezerUrl: z.string().max(300).optional(),
    knownAppleMusicUrl: z.string().max(300).optional(),
    skipRemoteLookups: z.boolean().optional(),
  })
  .strict();

const brokenReportSchema = z
  .object({
    providerId: z.string().min(2).max(40),
    reason: z.string().max(180).default('broken_or_mismatch'),
  })
  .strict();

const ALLOWED_LINK_EVENTS = [
  'universal_link_generated',
  'share_preview_opened',
  'sharesheet_opened',
  'public_link_visited',
  'verified_provider_clicked',
  'search_fallback_clicked',
  'broken_link_reported',
  'install_cta_clicked',
] as const;

const linkAnalyticsSchema = z
  .object({
    eventType: z.enum(ALLOWED_LINK_EVENTS),
    slug: z.string().max(40).optional(),
    providerId: z.string().max(40).optional(),
    matchState: z.string().max(30).optional(),
  })
  .strict();

interface StoredUniversalLink {
  slug: string;
  recording_id: string;
  canonical_title: string;
  primary_artist: string;
  album_name: string | null;
  recording_version: string;
  duration_ms: number | null;
  isrc: string | null;
  provider_links_json: ResolvedProviderLink[];
  visit_count: number;
  cta_click_count: number;
  created_at: string;
  updated_at: string;
}

const memLinksBySlug = new Map<string, StoredUniversalLink>();
const memSlugByRecording = new Map<string, string>();
const memLinkEvents: Array<{ event_type: string; slug: string | null; provider_id: string | null; match_state: string | null; created_at: string }> = [];

function esc(s: string): string {
  return s
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function getBaseDomain(): string {
  return (process.env.TUNEMIND_PUBLIC_ORIGIN || 'https://tunemind.co').replace(/\/+$/, '');
}

function getPlayStoreUrl(slug: string): string {
  const pkg = process.env.TUNEMIND_ANDROID_PACKAGE || 'com.tunemind.app';
  const ref = encodeURIComponent(`utm_source=universal_link&utm_medium=song_share&utm_campaign=${slug}`);
  return `https://play.google.com/store/apps/details?id=${pkg}&referrer=${ref}`;
}

function renderOgSvg(link: StoredUniversalLink): string {
  const title = esc(link.canonical_title.slice(0, 46));
  const artist = esc(link.primary_artist.slice(0, 52));
  const verifiedCount = link.provider_links_json.filter((p) => p.isDirectTrackLink).length;
  const badge = verifiedCount > 0 ? `${verifiedCount} VERIFIED DIRECT · 9 PLATFORMS` : 'OPEN ON YOUR MUSIC PLATFORM';
  return `<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="630" viewBox="0 0 1200 630">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#221308"/>
      <stop offset="55%" stop-color="#120C08"/>
      <stop offset="100%" stop-color="#070606"/>
    </linearGradient>
    <radialGradient id="glow" cx="80%" cy="22%" r="55%">
      <stop offset="0%" stop-color="#F59E0B" stop-opacity="0.34"/>
      <stop offset="100%" stop-color="#F59E0B" stop-opacity="0"/>
    </radialGradient>
  </defs>
  <rect width="1200" height="630" fill="url(#bg)"/>
  <rect width="1200" height="630" fill="url(#glow)"/>
  <rect x="64" y="64" width="1072" height="502" rx="34" fill="#17110B" stroke="#F59E0B" stroke-opacity="0.35" stroke-width="2"/>
  <text x="112" y="138" fill="#F59E0B" font-family="system-ui,Segoe UI,Roboto,sans-serif" font-size="22" font-weight="800" letter-spacing="4">TUNEMIND MUSIC LINK</text>
  <text x="112" y="270" fill="#FFFFFF" font-family="system-ui,Segoe UI,Roboto,sans-serif" font-size="60" font-weight="800">${title}</text>
  <text x="112" y="336" fill="#E2E8F0" fill-opacity="0.82" font-family="system-ui,Segoe UI,Roboto,sans-serif" font-size="34" font-weight="600">${artist}</text>
  <rect x="112" y="388" width="460" height="50" rx="25" fill="#F59E0B" fill-opacity="0.16" stroke="#F59E0B" stroke-opacity="0.45"/>
  <text x="140" y="421" fill="#F59E0B" font-family="system-ui,Segoe UI,Roboto,sans-serif" font-size="19" font-weight="700">${badge}</text>
  <text x="112" y="516" fill="#94A3B8" font-family="system-ui,Segoe UI,Roboto,sans-serif" font-size="22">Shared through TuneMind — Your music, your choice.</text>
</svg>`;
}

function renderPublicMusicLinkHtml(link: StoredUniversalLink): string {
  const baseUrl = getBaseDomain();
  const canonicalUrl = `${baseUrl}/s/${encodeURIComponent(link.slug)}`;
  const ogImage = `${baseUrl}/s/${encodeURIComponent(link.slug)}/og.svg`;
  const titleText = `${link.canonical_title} — ${link.primary_artist} | TuneMind Music Link`;
  const descText = `Open ${link.canonical_title} by ${link.primary_artist} on Spotify, Apple Music, YouTube Music, Audiomack, Boomplay, Deezer & more.`;
  const safeProvidersJson = JSON.stringify(link.provider_links_json).replace(/</g, '\\u003c');

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8"/>
  <meta name="viewport" content="width=device-width,initial-scale=1"/>
  <title>${esc(titleText)}</title>
  <meta name="description" content="${esc(descText)}"/>
  <link rel="canonical" href="${esc(canonicalUrl)}"/>
  <meta property="og:type" content="music.song"/>
  <meta property="og:title" content="${esc(titleText)}"/>
  <meta property="og:description" content="${esc(descText)}"/>
  <meta property="og:url" content="${esc(canonicalUrl)}"/>
  <meta property="og:image" content="${esc(ogImage)}"/>
  <meta name="twitter:card" content="summary_large_image"/>
  <meta name="twitter:title" content="${esc(titleText)}"/>
  <meta name="twitter:description" content="${esc(descText)}"/>
  <meta name="twitter:image" content="${esc(ogImage)}"/>
  <style>
    :root { --bg:#0a0807; --card:#17110b; --amber:#f59e0b; --green:#10b981; --muted:#a1a1aa; }
    * { box-sizing:border-box; }
    body { margin:0; font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif; background:radial-gradient(circle at top,#26160a,#0a0807 65%); color:#fff; min-height:100vh; display:flex; justify-content:center; padding:24px 16px 48px; }
    .wrap { width:100%; max-width:520px; }
    .card { background:var(--card); border:1px solid rgba(245,158,11,.28); border-radius:24px; padding:24px; box-shadow:0 20px 60px rgba(0,0,0,.55); }
    .eyebrow { color:var(--amber); font-size:11px; font-weight:800; letter-spacing:1.8px; text-transform:uppercase; }
    h1 { margin:10px 0 4px; font-size:28px; line-height:1.15; }
    .artist { color:#e2e8f0; font-size:16px; margin:0 0 6px; }
    .album { color:var(--muted); font-size:13px; margin:0 0 18px; }
    .section { margin-top:18px; font-size:11px; font-weight:700; letter-spacing:1.2px; color:var(--muted); text-transform:uppercase; }
    .list { display:flex; flex-direction:column; gap:10px; margin-top:10px; }
    .btn { display:flex; justify-content:space-between; align-items:center; text-decoration:none; color:#fff; padding:14px 16px; border-radius:14px; background:rgba(255,255,255,.06); border:1px solid rgba(255,255,255,.1); transition:border-color .15s; }
    .btn.verified { border-color:rgba(16,185,129,.45); background:rgba(16,185,129,.08); }
    .btn.preferred { border-color:var(--amber); background:rgba(245,158,11,.16); }
    .badge { font-size:10px; font-weight:700; padding:3px 8px; border-radius:999px; }
    .badge.v { background:rgba(16,185,129,.2); color:var(--green); }
    .badge.s { background:rgba(255,255,255,.1); color:#cbd5e1; }
    .pref-bar { display:flex; justify-content:space-between; align-items:center; margin-top:14px; font-size:12px; color:var(--muted); }
    .link-btn { background:none; border:none; color:var(--amber); cursor:pointer; font-size:12px; font-weight:600; padding:0; }
    .cta { margin-top:22px; padding-top:18px; border-top:1px solid rgba(255,255,255,.08); text-align:center; }
    .cta a { display:inline-block; margin-top:10px; background:var(--amber); color:#0a0807; font-weight:800; text-decoration:none; padding:12px 22px; border-radius:999px; font-size:14px; }
    .foot { margin-top:14px; text-align:center; font-size:12px; color:var(--muted); }
  </style>
</head>
<body>
  <main class="wrap">
    <section class="card">
      <div class="eyebrow">TUNEMIND MUSIC LINK</div>
      <h1>${esc(link.canonical_title)}</h1>
      <p class="artist">${esc(link.primary_artist)}</p>
      ${link.album_name ? `<p class="album">${esc(link.album_name)}</p>` : ''}
      <div class="pref-bar" id="prefBar">
        <span id="prefLabel">Open with your preferred music service</span>
        <button class="link-btn" id="clearPrefBtn" style="display:none" type="button">Change / Clear</button>
      </div>
      <div id="providersRoot"></div>
      <div class="cta">
        <div style="font-size:13px;color:#e2e8f0">Shared through TuneMind — Your music, your choice.</div>
        <div style="font-size:12px;color:#a1a1aa;margin-top:4px">Discover your own musical story.</div>
        <a href="/s/${encodeURIComponent(link.slug)}/install">Get TuneMind on Google Play</a>
      </div>
      <div class="foot">
        <button class="link-btn" id="reportBtn" type="button">Report a broken or mismatched link</button>
      </div>
    </section>
  </main>
  <script>
    (function(){
      var SLUG = ${JSON.stringify(link.slug)};
      var PROVIDERS = ${safeProvidersJson};
      var PREF_KEY = 'tunemind_preferred_platform';
      var root = document.getElementById('providersRoot');
      var prefLabel = document.getElementById('prefLabel');
      var clearBtn = document.getElementById('clearPrefBtn');

      function getPref(){ try { return localStorage.getItem(PREF_KEY) || ''; } catch(e){ return ''; } }
      function setPref(id){ try { if(id) localStorage.setItem(PREF_KEY, id); else localStorage.removeItem(PREF_KEY); } catch(e){} }

      function track(type, p){
        try {
          fetch('/api/v1/analytics/universal-link-events', {
            method:'POST',
            headers:{'Content-Type':'application/json'},
            body: JSON.stringify({ eventType: type, slug: SLUG, providerId: p.providerId, matchState: p.matchState }),
            keepalive: true
          });
        } catch(e){}
      }

      function render(){
        var pref = getPref();
        var sorted = PROVIDERS.slice().sort(function(a,b){
          if(a.providerId === pref && a.isDirectTrackLink) return -1;
          if(b.providerId === pref && b.isDirectTrackLink) return 1;
          if(a.providerId === pref) return -1;
          if(b.providerId === pref) return 1;
          return (b.isDirectTrackLink ? 1 : 0) - (a.isDirectTrackLink ? 1 : 0);
        });
        if(pref){
          var matched = PROVIDERS.find(function(x){ return x.providerId === pref; });
          prefLabel.textContent = matched ? ('Preferred: ' + matched.providerName) : 'Open with your preferred music service';
          clearBtn.style.display = 'inline';
        } else {
          prefLabel.textContent = 'Open with your preferred music service';
          clearBtn.style.display = 'none';
        }
        var verified = sorted.filter(function(p){ return p.isDirectTrackLink; });
        var searchOnly = sorted.filter(function(p){ return !p.isDirectTrackLink; });
        var html = '';
        if(verified.length){
          html += '<div class="section">Verified Direct Links</div><div class="list">';
          verified.forEach(function(p){ html += rowHtml(p, pref); });
          html += '</div>';
        }
        if(searchOnly.length){
          html += '<div class="section">Search on Other Platforms</div><div class="list">';
          searchOnly.forEach(function(p){ html += rowHtml(p, pref); });
          html += '</div>';
        }
        root.innerHTML = html;
        root.querySelectorAll('a[data-pid]').forEach(function(a){
          a.addEventListener('click', function(){
            var pid = a.getAttribute('data-pid');
            var p = PROVIDERS.find(function(x){ return x.providerId === pid; });
            if(!p) return;
            setPref(pid);
            track(p.isDirectTrackLink ? 'verified_provider_clicked' : 'search_fallback_clicked', p);
          });
        });
      }

      function rowHtml(p, pref){
        var cls = 'btn ' + (p.providerId === pref ? 'preferred ' : '') + (p.isDirectTrackLink ? 'verified' : '');
        var badge = p.isDirectTrackLink ? '<span class="badge v">Verified</span>' : '<span class="badge s">Search</span>';
        return '<a class="' + cls + '" href="' + p.url.replace(/"/g,'&quot;') + '" target="_blank" rel="noopener noreferrer" data-pid="' + p.providerId + '"><span>' + p.actionLabel.replace(/</g,'&lt;') + '</span>' + badge + '</a>';
      }

      clearBtn.addEventListener('click', function(){ setPref(''); render(); });
      document.getElementById('reportBtn').addEventListener('click', function(){
        fetch('/api/v1/universal-links/' + encodeURIComponent(SLUG) + '/report', {
          method:'POST',
          headers:{'Content-Type':'application/json'},
          body: JSON.stringify({ providerId: getPref() || 'general', reason: 'visitor_reported_mismatch' })
        }).then(function(){ alert('Thanks! Broken link report recorded.'); }).catch(function(){});
      });

      render();
    })();
  </script>
</body>
</html>`;
}

export function createUniversalLinksRouter(): Router {
  const router = Router();
  const linkLimiter = createRateLimiter({
    windowMs: 60_000,
    max: 60,
    keyPrefix: 'universal-links',
    message: 'Too many universal link requests. Please try again shortly.',
  });

  // 1. Create or retrieve deduplicated Universal Music Link
  router.post('/api/v1/universal-links', linkLimiter, async (req: Request, res: Response) => {
    const parsed = createUniversalLinkSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: 'INVALID_UNIVERSAL_LINK_PAYLOAD', details: parsed.error.issues.slice(0, 4) });
      return;
    }

    const d = parsed.data;
    const recordingId = d.recordingId?.trim() || buildCanonicalRecordingId(d.title, d.artist);
    const existingSlug = memSlugByRecording.get(recordingId);
    if (existingSlug) {
      const existing = memLinksBySlug.get(existingSlug);
      if (existing) {
        res.status(200).json({
          slug: existing.slug,
          recordingId: existing.recording_id,
          publicUrl: `${getBaseDomain()}/s/${existing.slug}`,
          title: existing.canonical_title,
          artist: existing.primary_artist,
          album: existing.album_name,
          recordingVersion: existing.recording_version,
          providers: existing.provider_links_json,
          reused: true,
        });
        return;
      }
    }

    const providers = await resolveUniversalProviderLinks({
      recordingId,
      title: d.title.trim(),
      artist: d.artist.trim(),
      album: d.album?.trim(),
      durationMs: d.durationMs,
      isrc: d.isrc?.trim(),
      knownSpotifyTrackId: d.knownSpotifyTrackId,
      knownYtmVideoId: d.knownYtmVideoId,
      knownDeezerUrl: d.knownDeezerUrl,
      knownAppleMusicUrl: d.knownAppleMusicUrl,
      skipRemoteLookups: d.skipRemoteLookups,
    });

    const slug = crypto.randomBytes(8).toString('base64url');
    const nowIso = new Date().toISOString();
    const record: StoredUniversalLink = {
      slug,
      recording_id: recordingId,
      canonical_title: d.title.trim(),
      primary_artist: d.artist.trim(),
      album_name: d.album?.trim() || null,
      recording_version: detectRecordingVersion(d.title),
      duration_ms: d.durationMs ?? null,
      isrc: d.isrc?.trim() || null,
      provider_links_json: providers,
      visit_count: 0,
      cta_click_count: 0,
      created_at: nowIso,
      updated_at: nowIso,
    };

    memLinksBySlug.set(slug, record);
    memSlugByRecording.set(recordingId, slug);
    memLinkEvents.push({ event_type: 'universal_link_generated', slug, provider_id: null, match_state: null, created_at: nowIso });

    const db = getSupabaseAdminClient();
    if (db) {
      try {
        await db.from('universal_music_links').upsert(record, { onConflict: 'recording_id' });
      } catch { /* non-fatal in offline/test mode */ }
    }

    res.status(201).json({
      slug,
      recordingId,
      publicUrl: `${getBaseDomain()}/s/${slug}`,
      title: record.canonical_title,
      artist: record.primary_artist,
      album: record.album_name,
      recordingVersion: record.recording_version,
      providers,
      reused: false,
    });
  });

  // 2. Public Music Link Landing Page
  router.get('/s/:slug', async (req: Request, res: Response) => {
    const slug = String(req.params.slug || '').trim();
    let link = memLinksBySlug.get(slug);
    if (!link) {
      const db = getSupabaseAdminClient();
      if (db) {
        const { data } = await db.from('universal_music_links').select('*').eq('slug', slug).maybeSingle();
        if (data) {
          link = data as StoredUniversalLink;
          memLinksBySlug.set(slug, link);
        }
      }
    }
    if (!link) {
      res.status(404).type('text/html').send('<h1>Music link not found</h1>');
      return;
    }
    link.visit_count += 1;
    memLinkEvents.push({ event_type: 'public_link_visited', slug, provider_id: null, match_state: null, created_at: new Date().toISOString() });
    res.setHeader('Cache-Control', 'public, max-age=300');
    res.type('text/html').send(renderPublicMusicLinkHtml(link));
  });

  // 3. TuneMind-native Social Preview SVG (zero unauthorized third-party artwork redistribution)
  router.get('/s/:slug/og.svg', async (req: Request, res: Response) => {
    const slug = String(req.params.slug || '').trim();
    const link = memLinksBySlug.get(slug);
    if (!link) {
      res.status(404).end();
      return;
    }
    res.setHeader('Cache-Control', 'public, max-age=3600');
    res.type('image/svg+xml').send(renderOgSvg(link));
  });

  // 4. Play Store CTA Redirect with campaign attribution
  router.get('/s/:slug/install', (req: Request, res: Response) => {
    const slug = String(req.params.slug || '').trim();
    const link = memLinksBySlug.get(slug);
    if (link) link.cta_click_count += 1;
    memLinkEvents.push({ event_type: 'install_cta_clicked', slug, provider_id: null, match_state: null, created_at: new Date().toISOString() });
    res.redirect(302, getPlayStoreUrl(slug));
  });

  // 5. Broken Link Reporting
  router.post('/api/v1/universal-links/:slug/report', linkLimiter, async (req: Request, res: Response) => {
    const slug = String(req.params.slug || '').trim();
    const parsed = brokenReportSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: 'INVALID_REPORT' });
      return;
    }
    memLinkEvents.push({ event_type: 'broken_link_reported', slug, provider_id: parsed.data.providerId, match_state: null, created_at: new Date().toISOString() });
    const db = getSupabaseAdminClient();
    if (db) {
      try {
        await db.from('universal_link_broken_reports').insert({
          slug,
          provider_id: parsed.data.providerId,
          reason: parsed.data.reason,
        });
      } catch { /* non-fatal */ }
    }
    res.status(202).json({ reported: true });
  });

  // 6. Privacy-Preserving Universal Link Analytics
  router.post('/api/v1/analytics/universal-link-events', linkLimiter, async (req: Request, res: Response) => {
    const parsed = linkAnalyticsSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: 'INVALID_LINK_EVENT' });
      return;
    }
    const ev = {
      event_type: parsed.data.eventType,
      slug: parsed.data.slug ?? null,
      provider_id: parsed.data.providerId ?? null,
      match_state: parsed.data.matchState ?? null,
      created_at: new Date().toISOString(),
    };
    memLinkEvents.push(ev);
    if (memLinkEvents.length > 5000) memLinkEvents.shift();
    const db = getSupabaseAdminClient();
    if (db) {
      try { await db.from('universal_link_analytics_events').insert(ev); } catch { /* non-fatal */ }
    }
    res.status(202).json({ accepted: true });
  });

  router.get('/api/v1/analytics/universal-link-summary', (_req: Request, res: Response) => {
    const counts: Record<string, number> = {};
    for (const ev of memLinkEvents) {
      counts[ev.event_type] = (counts[ev.event_type] ?? 0) + 1;
    }
    res.json({
      measuredEvents: counts,
      note: 'Aggregated universal link events only; does not treat Sharesheet opens as completed shares or button clicks as confirmed playback.',
    });
  });

  return router;
}
