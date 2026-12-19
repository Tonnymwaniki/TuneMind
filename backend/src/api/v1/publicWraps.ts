import crypto from 'node:crypto';
import assetLinks from '../../public/.well-known/assetlinks.json';
import { Router, type Request, type Response, type RequestHandler, type NextFunction } from 'express';
import { z } from 'zod';
import { createRateLimiter } from '../../middleware/rateLimiter';
import { getSupabaseAdminClient } from '../../config/supabase';

const ALLOWED_GROWTH_EVENTS = [
  'wrap_eligible',
  'wrap_generated',
  'wrap_generation_failed',
  'wrap_opened',
  'wrap_card_viewed',
  'wrap_completed',
  'share_preview_opened',
  'image_export_completed',
  'sharesheet_opened',
  'public_wrap_published',
  'public_wrap_viewed',
  'play_store_cta_clicked',
  'attributable_install',
  'first_mini_wrap_generated',
] as const;

const cardItemSchema = z
  .object({
    label: z.string().min(1).max(80),
    sublabel: z.string().max(80).default(''),
    value: z.string().max(40).default(''),
    numericValue: z.number().finite().default(0),
  })
  .strict();

const cardSchema = z
  .object({
    templateId: z.string().min(1).max(64),
    category: z.string().min(1).max(40),
    visualType: z.string().min(1).max(40),
    eyebrow: z.string().max(60),
    headline: z.string().min(1).max(120),
    heroValue: z.string().max(40),
    heroUnit: z.string().max(40).default(''),
    narrative: z.string().max(280),
    accentHex: z.string().regex(/^#[0-9A-Fa-f]{6}$/).default('#F59E0B'),
    items: z.array(cardItemSchema).max(6).default([]),
  })
  .strict();

const dnaSchema = z
  .object({
    exploration: z.number().int().min(0).max(100),
    repetition: z.number().int().min(0).max(100),
    artistLoyalty: z.number().int().min(0).max(100),
    diversity: z.number().int().min(0).max(100),
    rediscovery: z.number().int().min(0).max(100),
    consistency: z.number().int().min(0).max(100),
    fingerprintSeed: z.string().max(64).optional(),
    archetypeId: z.string().max(40).optional(),
    sufficientEvidence: z.boolean().optional(),
    samplePlayCount: z.number().int().min(0).optional(),
    version: z.number().int().optional(),
  })
  .strict();

// Strict schema rejects any accidental PII (email, userId, deviceId, rawLogs, tokens).
const publishWrapSchema = z
  .object({
    snapshotVersion: z.number().int().min(1).max(100).default(1),
    periodType: z.enum(['mini', 'sunday', 'monthly', 'yearly']),
    periodLabel: z.string().min(1).max(64),
    dateRangeLabel: z.string().min(1).max(64),
    displayName: z.string().max(36).optional(),
    themeId: z.string().max(32).default('molten_amber'),
    brandPhrase: z.string().max(80).default('Your music. Your story.'),
    expiresInDays: z.number().int().min(1).max(365).default(30),
    cards: z.array(cardSchema).min(1).max(15),
    dna: dnaSchema.optional(),
  })
  .strict();

const growthEventSchema = z
  .object({
    eventType: z.enum(ALLOWED_GROWTH_EVENTS),
    periodType: z.enum(['mini', 'sunday', 'monthly', 'yearly']).optional(),
    cardCategory: z.string().max(40).optional(),
    shareSlug: z.string().max(64).optional(),
    campaignId: z.string().max(64).optional(),
  })
  .strict();

interface StoredPublicWrap {
  slug: string;
  snapshot_version: number;
  period_type: string;
  period_label: string;
  date_range_label: string;
  display_name: string | null;
  theme_id: string;
  brand_phrase: string;
  cards_json: z.infer<typeof cardSchema>[];
  dna_json: z.infer<typeof dnaSchema> | null;
  revoke_token_hash: string;
  expires_at: string | null;
  revoked_at: string | null;
  view_count: number;
  cta_click_count: number;
  created_at: string;
}

interface StoredGrowthEvent {
  event_type: string;
  period_type: string | null;
  card_category: string | null;
  share_slug: string | null;
  campaign_id: string | null;
  created_at: string;
}

const memoryWraps = new Map<string, StoredPublicWrap>();
const memoryEvents: StoredGrowthEvent[] = [];

function sha256Hex(raw: string): string {
  return crypto.createHash('sha256').update(raw, 'utf8').digest('hex');
}

function escapeHtml(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function getBaseUrl(req: Request): string {
  const configured = (process.env.PUBLIC_WEB_ORIGIN || '').trim().replace(/\/+$/, '');
  if (configured) return configured;
  const host = req.get('host');
  if (host) return `${req.protocol}://${host}`;
  return 'https://tunemind.co';
}

async function saveWrapRecord(row: StoredPublicWrap): Promise<void> {
  const db = getSupabaseAdminClient();
  if (db) {
    const { error } = await db.from('public_wrap_shares').upsert(row, { onConflict: 'slug' });
    if (error) throw new Error('Wrap write failed');
  } else if (process.env.NODE_ENV === 'production') {
    throw new Error('Wrap database unavailable');
  } else {
    memoryWraps.set(row.slug, row);
  }
}

async function loadWrapRecord(slug: string): Promise<StoredPublicWrap | null> {
  if (!/^[\w-]{1,80}$/.test(slug)) return null;
  const db = getSupabaseAdminClient();
  if (!db) {
    if (process.env.NODE_ENV === 'production') throw new Error('Wrap database unavailable');
    return memoryWraps.get(slug) ?? null;
  }
  const { data, error } = await db.from('public_wrap_shares').select('*').eq('slug', slug).maybeSingle();
  if (error) throw new Error('Wrap read failed');
  return data as StoredPublicWrap | null;
}

async function countWrapVisit(wrap: StoredPublicWrap, field: 'view_count' | 'cta_click_count'): Promise<void> {
  const db = getSupabaseAdminClient();
  if (!db) {
    const current = memoryWraps.get(wrap.slug);
    if (current && !current.revoked_at) current[field] += 1;
    return;
  }
  try {
    await db.from('public_wrap_shares').update({ [field]: wrap[field] + 1 }).eq('slug', wrap.slug).is('revoked_at', null);
  } catch {
    // The independent growth event also records this visit.
  }
}

async function recordGrowthEvent(ev: StoredGrowthEvent): Promise<void> {
  memoryEvents.push(ev);
  if (memoryEvents.length > 5000) memoryEvents.shift();
  const db = getSupabaseAdminClient();
  if (!db) return;
  try {
    await db.from('wrap_growth_events').insert(ev);
  } catch {
    // Non-fatal analytics write
  }
}

export function renderPublicWrapHtml(wrap: StoredPublicWrap, baseUrl: string): string {
  const titleText = wrap.display_name
    ? `${wrap.display_name}'s ${wrap.period_label} · TuneMind`
    : `${wrap.period_label} · TuneMind`;
  const firstCard = wrap.cards_json[0];
  const descText = firstCard
    ? `${firstCard.headline} — ${firstCard.narrative}`
    : `${wrap.date_range_label} · Discover your own musical story on TuneMind.`;
  const ogImg = `${baseUrl}/w/${encodeURIComponent(wrap.slug)}/og.svg`;
  const pageUrl = `${baseUrl}/w/${encodeURIComponent(wrap.slug)}`;
  const installHref = `${baseUrl}/w/${encodeURIComponent(wrap.slug)}/install`;

  const cardsHtml = wrap.cards_json
    .map((c) => {
      const accent = /^#[0-9A-Fa-f]{6}$/.test(c.accentHex) ? c.accentHex : '#F59E0B';
      const itemsHtml = c.items.length
        ? `<ul class="items">${c.items
            .map(
              (it) =>
                `<li><div><strong>${escapeHtml(it.label)}</strong>${
                  it.sublabel ? `<span>${escapeHtml(it.sublabel)}</span>` : ''
                }</div><em>${escapeHtml(it.value)}</em></li>`,
            )
            .join('')}</ul>`
        : '';
      return `
      <article class="card" style="border-color:${accent}44">
        <div class="eyebrow" style="color:${accent}">${escapeHtml(c.eyebrow)}</div>
        <h2>${escapeHtml(c.headline)}</h2>
        <div class="hero" style="color:${accent}">${escapeHtml(c.heroValue)} <span class="unit">${escapeHtml(c.heroUnit)}</span></div>
        <p class="narrative">${escapeHtml(c.narrative)}</p>
        ${itemsHtml}
      </article>`;
    })
    .join('\n');

  const dnaHtml = wrap.dna_json
    ? `<section class="card dna-card">
        <div class="eyebrow" style="color:#F59E0B">MUSICAL DNA</div>
        <h2>Observed Listening Fingerprint</h2>
        <div class="dna-grid">
          <div><span>Exploration</span><strong>${wrap.dna_json.exploration}</strong></div>
          <div><span>Repetition</span><strong>${wrap.dna_json.repetition}</strong></div>
          <div><span>Artist Loyalty</span><strong>${wrap.dna_json.artistLoyalty}</strong></div>
          <div><span>Diversity</span><strong>${wrap.dna_json.diversity}</strong></div>
          <div><span>Rediscovery</span><strong>${wrap.dna_json.rediscovery}</strong></div>
          <div><span>Consistency</span><strong>${wrap.dna_json.consistency}</strong></div>
        </div>
      </section>`
    : '';

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>${escapeHtml(titleText)}</title>
  <meta name="description" content="${escapeHtml(descText)}" />
  <meta property="og:type" content="website" />
  <meta property="og:title" content="${escapeHtml(titleText)}" />
  <meta property="og:description" content="${escapeHtml(descText)}" />
  <meta property="og:url" content="${escapeHtml(pageUrl)}" />
  <meta property="og:image" content="${escapeHtml(ogImg)}" />
  <meta name="twitter:card" content="summary_large_image" />
  <meta name="twitter:title" content="${escapeHtml(titleText)}" />
  <meta name="twitter:description" content="${escapeHtml(descText)}" />
  <meta name="twitter:image" content="${escapeHtml(ogImg)}" />
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    body { margin:0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: radial-gradient(circle at 80% 10%, #2a1b0d, #0b0806 55%, #050403); color:#f8f5f0; min-height:100vh; }
    .wrap { max-width:520px; margin:0 auto; padding:28px 18px 64px; }
    header { text-align:center; margin-bottom:24px; }
    .badge { display:inline-block; font-size:11px; letter-spacing:0.18em; font-weight:700; color:#f59e0b; padding:6px 12px; border:1px solid #f59e0b55; border-radius:999px; margin-bottom:12px; }
    h1 { margin:0 0 6px; font-size:28px; line-height:1.2; }
    .range { color:#b8afa3; font-size:14px; }
    .card { background:rgba(255,255,255,0.045); border:1px solid rgba(245,158,11,0.28); border-radius:24px; padding:22px; margin-bottom:16px; backdrop-filter:blur(10px); }
    .eyebrow { font-size:11px; font-weight:700; letter-spacing:0.14em; margin-bottom:8px; text-transform:uppercase; }
    .card h2 { margin:0 0 10px; font-size:22px; line-height:1.25; }
    .hero { font-size:38px; font-weight:900; margin-bottom:8px; }
    .unit { font-size:15px; font-weight:500; color:#d8d0c5; }
    .narrative { margin:0; color:#e5dfd6; font-size:15px; line-height:1.5; }
    .items { list-style:none; padding:0; margin:14px 0 0; display:flex; flex-direction:column; gap:8px; }
    .items li { display:flex; justify-content:space-between; align-items:center; background:rgba(255,255,255,0.05); padding:10px 12px; border-radius:12px; gap:10px; }
    .items li div { display:flex; flex-direction:column; }
    .items li span { font-size:12px; color:#b3aa9e; }
    .items li em { font-style:normal; font-weight:700; color:#f59e0b; font-size:13px; white-space:nowrap; }
    .dna-grid { display:grid; grid-template-columns:1fr 1fr; gap:10px; margin-top:12px; }
    .dna-grid div { display:flex; justify-content:space-between; background:rgba(255,255,255,0.05); padding:10px 12px; border-radius:12px; font-size:13px; }
    .dna-grid strong { color:#f59e0b; }
    .cta { margin-top:28px; text-align:center; padding:24px; border-radius:24px; background:linear-gradient(135deg, rgba(245,158,11,0.18), rgba(245,158,11,0.05)); border:1px solid rgba(245,158,11,0.4); }
    .cta h3 { margin:0 0 8px; font-size:20px; }
    .cta p { margin:0 0 18px; font-size:14px; color:#cfc7bc; }
    .btn { display:inline-block; background:#f59e0b; color:#090705; font-weight:800; text-decoration:none; padding:14px 24px; border-radius:14px; font-size:15px; }
    footer { margin-top:26px; text-align:center; font-size:12px; color:#8f877d; }
  </style>
</head>
<body>
  <main class="wrap">
    <header>
      <div class="badge">TUNEMIND SUNDAYS</div>
      <h1>${escapeHtml(wrap.display_name ? `${wrap.display_name}'s ${wrap.period_label}` : wrap.period_label)}</h1>
      <div class="range">${escapeHtml(wrap.date_range_label)}</div>
    </header>
    ${cardsHtml}
    ${dnaHtml}
    <section class="cta">
      <h3>Discover your own musical story.</h3>
      <p>Free Sunday Wraps, Musical DNA, and cross-app listening memory — private by default on Android.</p>
      <a class="btn" href="${escapeHtml(installHref)}">Get TuneMind on Google Play</a>
    </section>
    <footer>${escapeHtml(wrap.brand_phrase)} · Shared with explicit user permission</footer>
  </main>
</body>
</html>`;
}

export function renderPublicWrapOgSvg(wrap: StoredPublicWrap): string {
  const first = wrap.cards_json[0];
  const headline = escapeHtml((first?.headline || wrap.period_label).slice(0, 44));
  const heroVal = escapeHtml((first?.heroValue || 'DNA').slice(0, 18));
  const heroUnit = escapeHtml((first?.heroUnit || '').slice(0, 22));
  const subtitle = escapeHtml(`${wrap.period_label} · ${wrap.date_range_label}`.slice(0, 56));
  const accent = first && /^#[0-9A-Fa-f]{6}$/.test(first.accentHex) ? first.accentHex : '#F59E0B';

  return `<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="630" viewBox="0 0 1200 630">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#1E140B"/>
      <stop offset="100%" stop-color="#080605"/>
    </linearGradient>
    <radialGradient id="glow" cx="80%" cy="20%" r="55%">
      <stop offset="0%" stop-color="${accent}" stop-opacity="0.35"/>
      <stop offset="100%" stop-color="${accent}" stop-opacity="0"/>
    </radialGradient>
  </defs>
  <rect width="1200" height="630" fill="url(#bg)"/>
  <rect width="1200" height="630" fill="url(#glow)"/>
  <rect x="44" y="44" width="1112" height="542" rx="36" fill="none" stroke="${accent}" stroke-opacity="0.35" stroke-width="2"/>
  <circle cx="950" cy="315" r="145" fill="none" stroke="${accent}" stroke-opacity="0.24" stroke-width="2"/>
  <circle cx="950" cy="315" r="95" fill="none" stroke="${accent}" stroke-opacity="0.4" stroke-width="2"/>
  <text x="96" y="128" fill="${accent}" font-family="sans-serif" font-size="24" font-weight="700" letter-spacing="4">TUNEMIND SUNDAYS</text>
  <text x="96" y="176" fill="#B8AFA3" font-family="sans-serif" font-size="24">${subtitle}</text>
  <text x="96" y="280" fill="#FFFFFF" font-family="sans-serif" font-size="52" font-weight="800">${headline}</text>
  <text x="96" y="395" fill="${accent}" font-family="sans-serif" font-size="96" font-weight="900">${heroVal}</text>
  <text x="96" y="446" fill="#E5DFD6" font-family="sans-serif" font-size="30">${heroUnit}</text>
  <text x="96" y="535" fill="#F59E0B" font-family="sans-serif" font-size="24" font-weight="700">Discover your own musical story · tunemind.co</text>
</svg>`;
}

function wrapRequest(handler: (req: Request, res: Response) => Promise<void>): RequestHandler {
  return (req, res, next) => { void handler(req, res).catch(next); };
}

export function createPublicWrapsRouter(): Router {
  const router = Router();
  const publishLimiter = createRateLimiter({
    windowMs: 60_000,
    max: 10,
    keyPrefix: 'wrap-publish',
    message: 'Too many Wrap publish requests. Please wait a minute.',
  });
  const eventLimiter = createRateLimiter({
    windowMs: 60_000,
    max: 60,
    keyPrefix: 'wrap-events',
    message: 'Too many analytics events.',
  });

  router.post('/api/v1/wraps/public', publishLimiter, wrapRequest(async (req, res) => {
    const parsed = publishWrapSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({
        error: 'INVALID_WRAP_PAYLOAD',
        message: 'Wrap payload rejected (only sanitized Wrap cards are permitted; no private identifiers).',
        details: parsed.error.issues.slice(0, 5),
      });
      return;
    }

    const data = parsed.data;
    const slug = crypto.randomBytes(16).toString('base64url');
    const revokeToken = crypto.randomBytes(24).toString('base64url');
    const expiresAt = new Date(Date.now() + data.expiresInDays * 86_400_000).toISOString();

    const record: StoredPublicWrap = {
      slug,
      snapshot_version: data.snapshotVersion,
      period_type: data.periodType,
      period_label: data.periodLabel,
      date_range_label: data.dateRangeLabel,
      display_name: data.displayName?.trim() || null,
      theme_id: data.themeId,
      brand_phrase: data.brandPhrase,
      cards_json: data.cards,
      dna_json: data.dna ?? null,
      revoke_token_hash: sha256Hex(revokeToken),
      expires_at: expiresAt,
      revoked_at: null,
      view_count: 0,
      cta_click_count: 0,
      created_at: new Date().toISOString(),
    };

    await saveWrapRecord(record);
    await recordGrowthEvent({
      event_type: 'public_wrap_published',
      period_type: data.periodType,
      card_category: null,
      share_slug: slug.slice(0, 12),
      campaign_id: 'tunemind_sundays',
      created_at: new Date().toISOString(),
    });

    const baseUrl = getBaseUrl(req);
    res.status(201).json({
      slug,
      publicUrl: `${baseUrl}/w/${slug}`,
      ogImageUrl: `${baseUrl}/w/${slug}/og.svg`,
      revokeToken,
      expiresAt,
    });
  }));

  router.delete('/api/v1/wraps/public/:slug', wrapRequest(async (req, res) => {
    const slug = String(req.params.slug || '').trim();
    const token = String(req.header('X-Wrap-Revoke-Token') || req.body?.revokeToken || '').trim();
    if (!slug || !token) {
      res.status(401).json({ error: 'REVOKE_TOKEN_REQUIRED' });
      return;
    }
    const existing = await loadWrapRecord(slug);
    if (!existing || existing.revoked_at) {
      res.status(404).json({ error: 'NOT_FOUND' });
      return;
    }
    const providedHash = Buffer.from(sha256Hex(token), 'hex');
    const storedHash = Buffer.from(existing.revoke_token_hash, 'hex');
    if (providedHash.length !== storedHash.length || !crypto.timingSafeEqual(providedHash, storedHash)) {
      res.status(403).json({ error: 'INVALID_REVOKE_TOKEN' });
      return;
    }

    const revoked: StoredPublicWrap = {
      ...existing,
      revoked_at: new Date().toISOString(),
      cards_json: [],
      dna_json: null,
    };
    await saveWrapRecord(revoked);
    res.json({ revoked: true, slug });
  }));

  router.get('/w/:slug', wrapRequest(async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    const slug = String(req.params.slug || '').trim();
    const wrap = await loadWrapRecord(slug);
    if (!wrap || wrap.revoked_at) {
      res.status(404).type('html').send('<h1>Wrap not found</h1><p>This shared TuneMind Wrap was removed or never existed.</p>');
      return;
    }
    if (wrap.expires_at && new Date(wrap.expires_at).getTime() < Date.now()) {
      res.status(410).type('html').send('<h1>Wrap link expired</h1><p>This shared TuneMind Wrap has expired.</p>');
      return;
    }

    void countWrapVisit(wrap, 'view_count');
    void recordGrowthEvent({
      event_type: 'public_wrap_viewed',
      period_type: wrap.period_type,
      card_category: null,
      share_slug: slug.slice(0, 12),
      campaign_id: 'tunemind_sundays',
      created_at: new Date().toISOString(),
    });

    res.type('html').send(renderPublicWrapHtml(wrap, getBaseUrl(req)));
  }));

  router.get('/w/:slug/og.svg', wrapRequest(async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    const slug = String(req.params.slug || '').trim();
    const wrap = await loadWrapRecord(slug);
    if (!wrap || wrap.revoked_at || (wrap.expires_at && new Date(wrap.expires_at).getTime() < Date.now())) {
      res.status(404).end();
      return;
    }
    res.type('image/svg+xml').send(renderPublicWrapOgSvg(wrap));
  }));

  router.get('/w/:slug/install', wrapRequest(async (req, res) => {
    const slug = String(req.params.slug || '').trim();
    const wrap = await loadWrapRecord(slug);
    if (wrap && !wrap.revoked_at) {
      void countWrapVisit(wrap, 'cta_click_count');
    }
    await recordGrowthEvent({
      event_type: 'play_store_cta_clicked',
      period_type: wrap?.period_type ?? null,
      card_category: null,
      share_slug: slug.slice(0, 12),
      campaign_id: 'tunemind_sundays',
      created_at: new Date().toISOString(),
    });
    const refParams = encodeURIComponent(
      `utm_source=wrap&utm_medium=public_share&utm_campaign=tunemind_sundays&utm_content=${slug.slice(0, 12)}`,
    );
    const playUrl = `https://play.google.com/store/apps/details?id=com.tunemind.app&referrer=${refParams}`;
    res.redirect(302, playUrl);
  }));

  router.get('/.well-known/assetlinks.json', (_req: Request, res: Response) => {
    const extra = (process.env.ANDROID_APP_SHA256_CERT_FINGERPRINT || '').trim().toUpperCase();
    res.setHeader('Cache-Control', 'public, max-age=300');
    if (!/^(?:[0-9A-F]{2}:){31}[0-9A-F]{2}$/.test(extra)) return res.json(assetLinks);
    return res.json(assetLinks.map(statement => {
      const { target } = statement;
      if (target.package_name !== 'com.tunemind.app' ||
          !statement.relation.includes('delegate_permission/common.handle_all_urls')) return statement;
      const fingerprints = new Set([...target.sha256_cert_fingerprints, extra]);
      return { ...statement, target: { ...target, sha256_cert_fingerprints: [...fingerprints] } };
    }));
  });

  router.post('/api/v1/analytics/wrap-events', eventLimiter, async (req: Request, res: Response) => {
    const parsed = growthEventSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: 'INVALID_EVENT' });
      return;
    }
    const d = parsed.data;
    await recordGrowthEvent({
      event_type: d.eventType,
      period_type: d.periodType ?? null,
      card_category: d.cardCategory ?? null,
      share_slug: d.shareSlug?.slice(0, 12) ?? null,
      campaign_id: d.campaignId ?? null,
      created_at: new Date().toISOString(),
    });
    res.status(202).json({ accepted: true });
  });

  router.get('/api/v1/analytics/wrap-growth', async (req: Request, res: Response) => {
    const adminKey = (process.env.WRAP_ANALYTICS_ADMIN_KEY || '').trim();
    if (adminKey && req.header('X-Admin-Key') !== adminKey) {
      res.status(403).json({ error: 'FORBIDDEN' });
      return;
    }

    let events = [...memoryEvents];
    const db = getSupabaseAdminClient();
    if (db) {
      try {
        const { data } = await db
          .from('wrap_growth_events')
          .select('event_type, period_type, card_category, share_slug, campaign_id, created_at')
          .order('created_at', { ascending: false })
          .limit(5000);
        if (data?.length) events = data as StoredGrowthEvent[];
      } catch {
        // Fallback to memoryEvents
      }
    }

    const counts: Record<string, number> = {};
    const categoryExports: Record<string, number> = {};
    for (const e of events) {
      counts[e.event_type] = (counts[e.event_type] ?? 0) + 1;
      if (e.event_type === 'image_export_completed' && e.card_category) {
        categoryExports[e.card_category] = (categoryExports[e.card_category] ?? 0) + 1;
      }
    }

    const ratio = (num: number, den: number) => (den > 0 ? Number(((num / den) * 100).toFixed(1)) : 0);
    const opened = counts['wrap_opened'] ?? 0;
    const completed = counts['wrap_completed'] ?? 0;
    const sharePreview = counts['share_preview_opened'] ?? 0;
    const exported = counts['image_export_completed'] ?? 0;
    const publicViews = counts['public_wrap_viewed'] ?? 0;
    const ctaClicks = counts['play_store_cta_clicked'] ?? 0;
    const installs = counts['attributable_install'] ?? 0;

    res.json({
      measuredTotals: counts,
      ratesPercent: {
        wrapCompletionRate: ratio(completed, opened),
        shareInitiationRate: ratio(sharePreview, opened),
        exportCompletionRate: ratio(exported, sharePreview),
        publicVisitorToPlayCtaRate: ratio(ctaClicks, publicViews),
        ctaToAttributableInstallRate: ratio(installs, ctaClicks),
      },
      topExportedCardCategories: Object.entries(categoryExports)
        .sort((a, b) => b[1] - a[1])
        .map(([category, count]) => ({ category, count })),
      measurementNote:
        'All figures reflect directly measured, anonymized events. Social media impressions and unattributed installs are never fabricated.',
    });
  });

  router.use((_error: unknown, _req: Request, res: Response, next: NextFunction) => {
    if (res.headersSent) { next(_error); return; }
    console.warn('[Public Wraps] Could not complete a request');
    res.setHeader('Cache-Control', 'no-store');
    res.status(503).json({ error: 'Public Wraps are temporarily unavailable.' });
  });

  return router;
}
