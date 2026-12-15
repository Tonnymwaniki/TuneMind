import { Router } from 'express';
import { publicCheckoutConfig } from './checkout';

const router = Router();
const features = [
  ['Listening stats', 'See your most played songs, artists, listening patterns and history.'],
  ['Music memory', 'Open a Song Card to revisit your history with a recording and find links across services.'],
  ['Fresh and Resting', 'Find music ready for another listen and give heavily repeated tracks a break.'],
  ['Dopamine Vault', 'See which tracks are resting and bring them back into rotation when you choose.'],
  ['Musical stories', 'Revisit your listening through weekly, monthly and yearly stories and Musical DNA.'],
  ['Discovery', 'Explore Artist Journeys, rediscover your own collection and revisit an era in Time Machine.'],
  ['Music together', 'Compare listening tastes and share music through Music Circles.'],
  ['Across players', 'Keep a single listening history across supported Android players, and open song links in your preferred service.'],
  ['Listening Health', 'Review listening exposure and patterns in the Listening Health Centre.'],
];

const style = `
:root{
  --bg-canvas:#120c0b;
  --bg-band:#19100e;
  --bg-surface:#211512;
  --bg-surface-raised:#2a1b16;
  --bg-accent-tint:#2e1d15;
  --text-primary:#faf0e7;
  --text-secondary:#d9c4b7;
  --text-muted:#b59c8e;
  --accent:#ffb17b;
  --accent-strong:#f5884f;
  --accent-ink:#241006;
  --border-subtle:rgba(255,189,145,.12);
  --border-interactive:rgba(255,177,123,.34);
  --border-strong:rgba(245,136,79,.55);
  --radius-card:1.25rem;
  --radius-inner:.75rem;
  --radius-field:.65rem;
  --radius-action:999px;
  --space-section:clamp(3.5rem,6vw,5.5rem);
  --motion-fast:160ms;
  --motion-med:260ms;
  --ease-out:cubic-bezier(.22,1,.36,1);
}
*{box-sizing:border-box}
[hidden]{display:none!important}
html{color-scheme:dark;scroll-behavior:smooth}
body{margin:0;background:var(--bg-canvas);color:var(--text-primary);font:16px/1.65 "Segoe UI",system-ui,-apple-system,sans-serif;-webkit-font-smoothing:antialiased}
a{color:var(--accent);text-underline-offset:.24em;transition:color var(--motion-fast) var(--ease-out)}
a:hover{color:#ffd0ae}
a:focus-visible,summary:focus-visible,button:focus-visible,input:focus-visible,select:focus-visible{outline:2px solid var(--accent);outline-offset:4px}
h1,h2,h3,p,ul,ol{margin:0}
h1,h2,h3{line-height:1.12;font-weight:700}
h1{font-size:clamp(2.35rem,6.4vw,5.2rem);letter-spacing:-.025em;max-width:12ch}
h2{font-size:clamp(1.95rem,4.2vw,3.1rem);letter-spacing:-.018em;max-width:18ch}
h3{font-size:1.2rem;letter-spacing:-.01em;line-height:1.25}
p{color:var(--text-secondary);max-width:62ch}
h2+p,h3+p{margin-top:.85rem}
.wrap{width:min(1140px,calc(100% - 3rem));margin:auto}
.wrap,.wrap :is(h1,h2,h3,p,a,button){overflow-wrap:anywhere}
.skip{position:absolute;left:1rem;top:-8rem;border-radius:var(--radius-field)}
.skip:focus{top:1rem;background:var(--bg-surface-raised);color:var(--text-primary);z-index:10;padding:.55rem 1rem;border:1px solid var(--border-interactive)}
header{background:rgba(18,12,11,.92);border-bottom:1px solid var(--border-subtle)}
header .wrap,footer .wrap,nav,.actions{display:flex;align-items:center;gap:1.25rem;flex-wrap:wrap}
header .wrap{padding:1.15rem 0;justify-content:space-between}
nav a,footer a,.brand{text-decoration:none}
nav a,footer a{color:var(--text-secondary);font-size:.95rem}
nav a:hover,footer a:hover{color:var(--text-primary)}
.brand{color:var(--text-primary);font-size:1.25rem;font-weight:700;letter-spacing:-.02em;display:inline-flex;align-items:center;gap:.55rem}
.brand::before{content:"";display:inline-block;width:.68rem;height:.68rem;background:var(--accent-strong);border-radius:50%;box-shadow:0 0 14px rgba(245,136,79,.6)}
.hero{overflow:hidden;background:radial-gradient(ellipse 68% 62% at 74% 46%,rgba(122,52,25,.36) 0%,rgba(65,27,16,.14) 48%,transparent 74%)}
.hero .wrap{min-height:560px;display:grid;grid-template-columns:1.15fr 1fr;align-items:center;gap:2.5rem;padding:4.5rem 0}
.hero .wrap>*{min-width:0}
.hero p{font-size:1.12rem;line-height:1.62;margin:1.35rem 0 1.9rem;max-width:min(42ch,100%)}
.button{display:inline-flex;align-items:center;justify-content:center;border-radius:var(--radius-action);min-height:44px;padding:.72rem 1.4rem;background:var(--accent);color:var(--accent-ink);font-weight:700;text-decoration:none;transition:transform var(--motion-fast) var(--ease-out),background var(--motion-fast) var(--ease-out),border-color var(--motion-fast) var(--ease-out)}
.button:hover{background:#ffc397;color:var(--accent-ink);transform:translateY(-1px)}
.button:active:not(:disabled){transform:translateY(0) scale(.985)}
.secondary{background:transparent;color:var(--text-primary);border:1px solid var(--border-interactive)}
.secondary:hover{background:rgba(255,177,123,.08);color:var(--text-primary);border-color:var(--border-strong)}
.visual{position:relative;aspect-ratio:1;max-width:460px;width:100%;justify-self:center;display:grid;place-items:center;isolation:isolate}
.record{position:absolute;width:92%;aspect-ratio:1;border-radius:50%;border:1px solid rgba(214,126,82,.38);background:repeating-radial-gradient(circle,transparent 0px 10px,rgba(255,149,106,.16) 11px 12px,transparent 13px 16px),radial-gradient(circle at 64% 58%,#d96f2e 0%,#5f2b1d 28%,#221410 58%,#150e0d 84%);box-shadow:0 18px 64px rgba(218,90,34,.22),inset 0 0 42px #0f0807;transform:rotate(-22deg) scaleY(.8)}
.record::after{content:"";position:absolute;inset:43%;border-radius:50%;background:#170d0a;border:1px solid var(--accent);box-shadow:0 0 16px rgba(255,153,101,.5)}
.meters{z-index:1;height:28%;display:flex;align-items:center;gap:clamp(4px,.75vw,9px)}
.meters i{width:clamp(3px,.55vw,6px);height:var(--size);background:#ffd7b8;border-radius:var(--radius-action);box-shadow:0 0 12px rgba(255,144,100,.55);animation:pulse 2.2s ease-in-out 2 alternate;animation-delay:var(--delay)}
@keyframes pulse{to{transform:scaleY(.6);opacity:.66}}
section.block{padding:var(--space-section) 0}
.strip{background:var(--bg-band)}
.section-head{max-width:62ch}
.steps{margin-top:2.25rem;padding:0;list-style:none;display:grid;grid-template-columns:repeat(5,1fr);gap:1rem}
.steps li{background:var(--bg-surface);border-radius:var(--radius-card);padding:1.25rem;display:flex;flex-direction:column;gap:.45rem}
.step-k{color:var(--accent);font-size:.82rem;font-weight:700;font-variant-numeric:tabular-nums}
.steps strong{color:var(--text-primary);font-size:1rem;line-height:1.3}
.steps span{color:var(--text-muted);font-size:.9rem;line-height:1.45}
.grid{margin-top:2.25rem;display:grid;grid-template-columns:repeat(3,1fr);gap:1.15rem}
.feature-card{background:var(--bg-surface);border-radius:var(--radius-card);padding:1.4rem;transition:background var(--motion-fast) var(--ease-out)}
.feature-card:hover{background:var(--bg-surface-raised)}
.feature-card p{margin-top:.55rem;font-size:.95rem;line-height:1.58}
.ai-grid{margin-top:2.25rem;display:grid;grid-template-columns:repeat(3,1fr);gap:1.25rem}
.ai-card{background:var(--bg-surface);border:1px solid var(--border-subtle);border-radius:var(--radius-card);padding:1.6rem}
.ai-card p{margin-top:.65rem;font-size:.96rem}
.plans{margin-top:2.25rem;display:grid;grid-template-columns:repeat(3,1fr);gap:1.25rem;align-items:stretch}
.plan-card{background:var(--bg-surface);border-radius:var(--radius-card);padding:1.65rem;display:flex;flex-direction:column;justify-content:space-between;gap:1.25rem}
.plan-card.featured{background:var(--bg-accent-tint);border:1px solid var(--border-interactive)}
.plan-card:focus-within{box-shadow:0 0 0 1px var(--border-strong)}
a.state:hover{text-decoration:underline;text-underline-offset:.22em}
.plan-list{margin-top:1rem;padding:0;list-style:none;display:grid;gap:.5rem;color:var(--text-secondary);font-size:.93rem}
.plan-list li{padding-left:1rem;position:relative}
.plan-list li::before{content:"";position:absolute;left:0;top:.62em;width:.36rem;height:.36rem;border-radius:50%;background:var(--accent)}
.state{display:inline-block;color:var(--accent);font-weight:650;font-size:.95rem}
.faq{margin-top:1.75rem;max-width:68ch}
details{border-top:1px solid var(--border-subtle);padding:1.05rem 0}
details:last-of-type{border-bottom:1px solid var(--border-subtle)}
summary{cursor:pointer;color:var(--text-primary);font-weight:650;list-style-position:outside}
details p{padding:.65rem 0 .2rem;font-size:.96rem}
footer{padding:2.25rem 0;border-top:1px solid var(--border-subtle)}
footer .wrap{justify-content:space-between}
.checkout{max-width:640px}
.checkout section.block{padding:clamp(2.5rem,5vw,4rem) 0}
.checkout-panel{margin-top:1.5rem;background:var(--bg-surface);border-radius:var(--radius-card);padding:1.5rem}
.checkout form:not([hidden]){display:grid;gap:.85rem;margin-top:1.15rem;max-width:30rem}
.checkout .field{display:grid;gap:.4rem}
.checkout label{color:var(--text-primary);font-size:.93rem;font-weight:600}
.checkout input,.checkout select{min-height:46px;padding:.55rem .85rem;border:1px solid var(--border-interactive);border-radius:var(--radius-field);background:var(--bg-canvas);color:var(--text-primary);font:inherit;min-width:0;max-width:100%}
.checkout input:focus,.checkout select:focus{border-color:var(--accent)}
.checkout button{cursor:pointer;border:0;font:inherit;font-weight:700;justify-self:start}
.checkout button.secondary{border:1px solid var(--border-interactive)}
.checkout button:disabled{opacity:.68;cursor:wait}
.checkout [role=status]{margin:0;color:var(--text-secondary)}
.checkout [data-state=verified]{border:1px solid #547153;border-radius:var(--radius-inner);background:#1c261c;color:#d7eacc;padding:.9rem 1rem}
@media(prefers-reduced-motion:no-preference){.checkout [data-state=verified]{animation:verified-settlement var(--motion-fast) var(--ease-out) both}}
@keyframes verified-settlement{from{opacity:.8;transform:translateY(2px)}to{opacity:1;transform:none}}
.checkout .checkout-actions{display:flex;gap:.75rem;flex-wrap:wrap;margin-top:1.15rem}
.checkout .support-link{margin-top:1.5rem;font-size:.95rem}
.checkout-benefits{margin-top:1.5rem;background:var(--bg-surface);border:1px solid var(--border-subtle);border-radius:var(--radius-card);padding:1.5rem;display:grid;gap:1.1rem}
.checkout-benefits h2{font-size:1.25rem;max-width:none}
.benefit-item{background:var(--bg-surface-raised);border-radius:var(--radius-inner);padding:1rem 1.1rem}
.benefit-item h3{font-size:1rem;color:var(--accent)}
.benefit-item p{margin-top:.35rem;font-size:.92rem;line-height:1.55}
.tier-compare{display:grid;grid-template-columns:repeat(2,1fr);gap:.85rem}
.tier-pill{background:var(--bg-canvas);border:1px solid var(--border-subtle);border-radius:var(--radius-inner);padding:.9rem 1rem}
.tier-pill.featured{border-color:var(--border-interactive);background:var(--bg-accent-tint)}
.tier-pill strong{display:block;color:var(--text-primary);font-size:.98rem}
.tier-pill span{display:block;color:var(--text-secondary);font-size:.86rem;margin-top:.25rem;line-height:1.45}
.welcome-box{margin-top:1rem;background:var(--bg-accent-tint);border:1px solid var(--border-interactive);border-radius:var(--radius-inner);padding:1.15rem 1.2rem;display:grid;gap:.65rem}
.welcome-box h2{font-size:1.15rem;color:var(--accent);max-width:none}
.welcome-box p{font-size:.93rem}
.welcome-box ul{margin:0;padding-left:1.15rem;color:var(--text-secondary);font-size:.9rem;display:grid;gap:.35rem}
.roadmap-grid{margin-top:2.25rem;display:grid;grid-template-columns:repeat(3,1fr);gap:1.15rem}
.roadmap-card{background:var(--bg-surface);border:1px solid var(--border-subtle);border-radius:var(--radius-card);padding:1.45rem;display:flex;flex-direction:column;gap:.65rem}
.roadmap-card p{font-size:.93rem;line-height:1.58}
.roadmap-note{margin-top:1.5rem;font-size:.9rem;color:var(--text-muted);max-width:68ch}
.status-pill{display:inline-flex;align-items:center;align-self:flex-start;padding:.24rem .62rem;border-radius:999px;font-size:.76rem;font-weight:700;letter-spacing:.04em;text-transform:uppercase}
.status-review{background:rgba(245,136,79,.16);color:#f5884f;border:1px solid rgba(245,136,79,.38)}
.status-progress{background:rgba(56,189,248,.14);color:#7dd3fc;border:1px solid rgba(56,189,248,.34)}
.status-next{background:rgba(167,139,250,.15);color:#c4b5fd;border:1px solid rgba(167,139,250,.34)}
.status-exploring{background:rgba(16,185,129,.14);color:#6ee7b7;border:1px solid rgba(16,185,129,.34)}
@media(max-width:900px){.hero .wrap{grid-template-columns:1fr;padding:3rem 0;gap:1.5rem;min-height:0}.visual{max-width:340px}.steps{grid-template-columns:repeat(2,1fr)}.grid,.ai-grid,.plans,.roadmap-grid{grid-template-columns:repeat(2,1fr)}}
@media(max-width:540px){.wrap{width:calc(100% - 2rem)}.grid,.ai-grid,.plans,.steps,.tier-compare,.roadmap-grid{grid-template-columns:1fr}section.block{padding:3rem 0}header .wrap,nav{gap:.85rem}nav a{font-size:.9rem}.checkout-panel,.checkout-benefits{padding:1.25rem}}
@media(prefers-reduced-motion:reduce){html{scroll-behavior:auto}.meters i{animation:none}a,.button,.feature-card{transition:none}.button:hover,.button:active:not(:disabled){transform:none}}
`;

export function renderPublicWebsite(): string {
  const playUrl = process.env.TUNEMIND_PLAY_PRODUCTION_CONFIRMED === 'true'
    ? 'https://play.google.com/store/apps/details?id=com.tunemind.app' : null;
  const checkoutOpen = process.env.TUNEMIND_PAYHERO_MODE === 'live' && publicCheckoutConfig().enabled;
  const planAction = (tier: 'PRO' | 'ULTRA') => checkoutOpen
    ? `<a class="state" href="/subscribe?tier=${tier}">See ${tier === 'PRO' ? 'Pro' : 'Ultra'} pricing</a>`
    : '<span class="state">Subscriptions are not yet available</span>';
  const pipeline = [
    ['01', 'Your music players', 'Keep listening in your preferred Android apps.'],
    ['02', 'Playback observations', 'With your permission, TuneMind notes what plays.'],
    ['03', 'Personal music memory', 'Every track builds a unified Song Card and history.'],
    ['04', 'Listening patterns', 'Stats, Fresh and Resting, Vault and stories update locally.'],
    ['05', 'Optional TuneMind AI', 'Layer Voice, Research Chat and For You when you want them.'],
  ];
  const roadmap: Array<[string, string, string, string]> = [
    [
      'In review',
      'status-review',
      'Deep Spotify integration',
      'Applying for Spotify extended and business-tier API access to unlock direct playback control, richer library sync, and one-tap Spotify playlist export straight from Voice and Chat.',
    ],
    [
      'In progress',
      'status-progress',
      'Faster Voice AI & accent tuning',
      'Lower turn latency, stronger African and Kenyan accent & multilingual recognition, and smoother hands-free multi-song DJ sessions.',
    ],
    [
      'In progress',
      'status-progress',
      'Multi-player playlist sync',
      'Deeper handoff and playlist creation across YouTube Music, Boomplay, Audiomack, and Apple Music on Android.',
    ],
    [
      'Up next',
      'status-next',
      'Social Music Circles & shared Wraps',
      'Compare taste fingerprints with friends, share live Listening Wraps, and co-build mood playlists together inside TuneMind.',
    ],
    [
      'Up next',
      'status-next',
      'Smarter Listening Health & Vault',
      'Deeper song-fatigue alerts, adaptive Resting Vault rotation, and faster indexing for large local phone audio libraries.',
    ],
    [
      'Exploring',
      'status-exploring',
      'TuneMind for Creators & Business',
      'A dedicated business tier for artists, DJs, curators, and music teams — audience mood intelligence, catalog rotation insights, and team access.',
    ],
  ];
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>TuneMind — Music that understands you</title>
<meta name="description" content="Bring your listening across supported Android players together with TuneMind. Explore your listening history, music discoveries and personal stats.">
<meta property="og:title" content="TuneMind — Music that understands you"><meta property="og:description" content="Your listening history, discoveries and personal music intelligence in one place."><meta property="og:type" content="website"><meta property="og:url" content="https://tunemind.co/"><meta name="theme-color" content="#120c0b"><link rel="canonical" href="https://tunemind.co/"><link rel="icon" type="image/svg+xml" href="/favicon.svg"><link rel="stylesheet" href="/launch.css"></head>
<body><a class="skip" href="#main">Skip to content</a>
<header><div class="wrap"><a class="brand" href="/">TuneMind</a><nav aria-label="Main"><a href="#how">How it works</a><a href="#features">Features</a><a href="#ai">TuneMind AI</a><a href="#pricing">Pricing</a><a href="#roadmap">Roadmap</a><a href="#support">Support</a></nav></div></header>
<main id="main"><section class="hero"><div class="wrap"><div><h1>Music that understands you</h1><p>Your music lives across different players. TuneMind brings your listening together so you can remember what you loved, spot your patterns and discover where to go next.</p><div class="actions"><a class="button" href="${playUrl || '#features'}">${playUrl ? 'Get it on Google Play' : 'Explore TuneMind'}</a><a class="button secondary" href="#how">How it works</a></div></div>
<div class="visual" aria-hidden="true"><div class="record"></div><div class="meters">${[16,30,48,22,57,85,63,96,79,45,68,38,57,23,39,14].map((size, i) => `<i style="--size:${size}%;--delay:-${i * .13}s"></i>`).join('')}</div></div></div></section>
<section class="block strip" id="how"><div class="wrap"><div class="section-head"><h2>From listening to insight</h2><p>Keep using your preferred player. TuneMind observes playback from supported Android apps with your permission and builds a single personal music memory. Music stays in your chosen player or supported local audio.</p></div><ol class="steps">${pipeline.map(([num, title, desc]) => `<li><span class="step-k">${num}</span><strong>${title}</strong><span>${desc}</span></li>`).join('')}</ol></div></section>
<section class="block" id="features"><div class="wrap"><div class="section-head"><h2>Your listening life</h2><p>Your full listening history, statistics, stories and music memory are included in TuneMind Free.</p></div><div class="grid">${features.map(([name, desc]) => `<article class="feature-card"><h3>${name}</h3><p>${desc}</p></article>`).join('')}</div></div></section>
<section class="block strip" id="ai"><div class="wrap"><div class="section-head"><h2>TuneMind AI</h2><p>Three focused intelligence features built on your listening memory, included in both Pro and Ultra.</p></div><div class="ai-grid"><article class="ai-card"><h3>Autonomous AI Voice</h3><p>Talk naturally hands-free. Play your local phone audio files and multi-song mixes natively inside TuneMind without leaving the app, launch songs straight in your chosen music player (Spotify, YouTube Music, Boomplay, Audiomack &amp; more), check your stats, Song Cards, Resting Vault, Wraps, and create playlists by voice.</p></article><article class="ai-card"><h3>Music Research Chat</h3><p>Shares live context with Voice so every voice conversation continues in Chat with tappable Song &amp; Playlist Cards. Find half-remembered songs from lyrics or vibes, explore samples and artist journeys, inspect Song Cards, and build curated playlists.</p></article><article class="ai-card"><h3>For You &amp; Wildcards</h3><p>Daily personalized song picks calibrated to Familiar, Balanced or Explore, plus 48-hour World Chart Wildcards across Global, Kenya, Nigeria, South Africa, UK &amp; US — ready to save or open in your preferred player.</p></article></div></div></section>
<section class="block" id="pricing"><div class="wrap"><div class="section-head"><h2>Plans</h2><p>Core listening intelligence stays free forever. Both paid tiers include all three AI capabilities, distinguished by monthly capacity.</p></div><div class="plans"><article class="plan-card"><div><h3>Free</h3><p>Complete personal listening intelligence with no paywall on your history.</p><ul class="plan-list"><li>Lifetime stats and cross-app history</li><li>Song Cards, Fresh &amp; Resting and Dopamine Vault</li><li>Weekly, monthly and yearly stories &amp; Musical DNA</li><li>Listening Health, Artist Journeys and Music Circles</li></ul></div><span class="state">Included on Android</span></article><article class="plan-card featured"><div><h3>Pro · KSh 249/mo</h3><p>All three TuneMind AI features sized for everyday listening.</p><ul class="plan-list"><li>Autonomous AI Voice (20 min/mo · 5 min/day)</li><li>Music Research Chat (45 queries/mo · 2 Deep Research)</li><li>Daily For You picks &amp; World Chart Wildcards (30 drops/mo)</li><li>Native phone audio playback &amp; preferred player handoff</li></ul></div>${planAction('PRO')}</article><article class="plan-card"><div><h3>Ultra · KSh 599/mo</h3><p>The same three TuneMind AI features with ~3.5× higher capacity.</p><ul class="plan-list"><li>Autonomous AI Voice (75 min/mo · 15 min/day)</li><li>Music Research Chat (150 queries/mo · 10 Deep Research)</li><li>Daily For You picks &amp; World Chart Wildcards (45 drops/mo)</li><li>Built for daily voice listeners &amp; deep music explorers</li></ul></div>${planAction('ULTRA')}</article></div></div></section>
<section class="block strip" id="roadmap"><div class="wrap"><div class="section-head"><h2>What’s coming next</h2><p>TuneMind is actively evolving. Here is what we are building, applying for, and exploring for upcoming releases.</p></div><div class="roadmap-grid">${roadmap.map(([statusLabel, statusClass, title, desc]) => `<article class="roadmap-card"><span class="status-pill ${statusClass}">${statusLabel}</span><h3>${title}</h3><p>${desc}</p></article>`).join('')}</div><p class="roadmap-note">Roadmap items are in active development or partner review and are separate from today’s Free, Pro, and Ultra plan features. Have a feature request? Email <a href="mailto:support@tunemind.co">support@tunemind.co</a>.</p></div></section>
<section class="block" id="download"><div class="wrap"><div class="section-head"><h2>TuneMind for Android</h2>${playUrl ? `<p>Ready to install from Google Play.</p><div class="actions" style="margin-top:1.4rem"><a class="button" href="${playUrl}">Get it on Google Play</a></div>` : '<p>Closed testing is complete. The public Google Play listing is pending confirmation.</p>'}</div></div></section>
<section class="block strip" id="support"><div class="wrap"><div class="section-head"><h2>Support</h2><p>Email <a href="mailto:support@tunemind.co">support@tunemind.co</a> for help.</p></div><div class="faq"><details><summary>Will TuneMind replace my music player?</summary><p>Keep listening in your preferred player. Playback control and detection depend on the player and your Android permissions.</p></details><details><summary>How do subscriptions and payments work?</summary><p>${checkoutOpen ? 'Kenyan subscriptions use M-Pesa and renew when you authorise a new payment.' : 'Subscriptions are currently closed.'} For billing help, contact support with your order reference.</p></details><details><summary>How do I manage my account and listening data?</summary><p>Use your TuneMind account on Android. See our <a href="/privacy">Privacy Policy</a> or visit <a href="/delete-account">Delete your account</a>.</p></details></div></div></section></main>
<footer><div class="wrap"><a class="brand" href="/">TuneMind</a><nav aria-label="Legal"><a href="/privacy">Privacy</a><a href="/terms">Terms</a><a href="/delete-account">Delete account</a><a href="#support">Support</a></nav></div></footer>
</body></html>`;
}

router.get('/favicon.svg', (_req, res) => {
  res.type('image/svg+xml').set('Cache-Control', 'public, max-age=86400').send(
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32"><rect width="32" height="32" rx="8" fill="#120c0b"/><circle cx="16" cy="16" r="9" fill="#f5884f"/><circle cx="16" cy="16" r="3.5" fill="#120c0b"/></svg>'
  );
});

router.get('/launch.css', (_req, res) => {
  res.type('css').set('Cache-Control', 'public, max-age=300').send(style);
});

router.get('/subscribe', (_req, res) => {
  const config = publicCheckoutConfig();
  res.set('Content-Security-Policy', `default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'${config.enabled ? ' ' + config.authUrl : ''}; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`);
  res.set('Cache-Control', 'private, no-store').set('Referrer-Policy', 'no-referrer').type('html').send(`<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex"><title>Subscriptions — TuneMind</title><link rel="icon" type="image/svg+xml" href="/favicon.svg"><link rel="stylesheet" href="/launch.css"></head>
<body><a class="skip" href="#main">Skip to content</a><header><div class="wrap"><a class="brand" href="/">TuneMind</a></div></header>
<main class="wrap checkout" id="main"><section class="block"><h1>Subscriptions</h1>
<div class="checkout-panel"><p id="status" role="status" aria-live="polite" aria-atomic="true" tabindex="-1">Checking availability…</p>
<form id="sign-in" hidden><div class="checkout-actions" style="margin-bottom:1rem"><button class="button" id="google-sign-in" type="button" style="width:100%">Continue with Google</button></div><div class="field"><label for="email">Or sign in with email &amp; password</label><input id="email" type="email" autocomplete="email" placeholder="you@example.com" required></div><div class="field"><label for="password">Password</label><input id="password" type="password" autocomplete="current-password" placeholder="Your TuneMind password" required></div><div class="checkout-actions"><button class="button secondary" type="submit">Sign in with password</button><button class="button secondary" id="magic-link" type="button">Email sign-in link</button></div></form>
<form id="order" hidden><div class="field"><label for="plan">Plan</label><select id="plan" required></select></div>
<div class="field"><label for="phone">Kenyan M-Pesa number</label><input id="phone" type="tel" autocomplete="tel" placeholder="07XX XXX XXX" required></div><button class="button">Send M-Pesa prompt</button></form>
<div class="checkout-actions"><button class="button" id="check" hidden>Check payment</button><button class="button secondary" id="renew" hidden>Renew</button></div>
<div class="welcome-box" id="welcome-unlocked" hidden>
  <h2 id="welcome-title">Welcome to TuneMind Premium</h2>
  <p>Your account is now unlocked on Android, and we’ve sent your M-Pesa receipt and quick-start guide to your email. Open TuneMind with this same account and try:</p>
  <ul>
    <li><strong>Autonomous Voice AI:</strong> Say “Play a chill mix from my phone files” (plays natively inside TuneMind) or ask for any artist to launch straight in your chosen music player.</li>
    <li><strong>Music Research Chat:</strong> Ask about your top songs, Resting Vault, lyrics in your head, or build a playable playlist — synced live with Voice.</li>
    <li><strong>For You &amp; Wildcards:</strong> Sync today’s personalized picks and reveal your 48-hour regional World Chart Wildcard.</li>
  </ul>
</div></div>
<section class="checkout-benefits" aria-label="Included in TuneMind Pro and Ultra">
  <h2>What you unlock with TuneMind Pro &amp; Ultra</h2>
  <div class="benefit-item"><h3>Autonomous AI Voice</h3><p>Talk naturally hands-free. Play local phone audio files &amp; multi-song mixes natively inside TuneMind without leaving the app, open your chosen music player (Spotify, YouTube Music, Boomplay, Audiomack &amp; more) straight to any track, and access your live stats, Song Cards, Resting Vault, Streaks, Wraps &amp; playlists.</p></div>
  <div class="benefit-item"><h3>Music Research Chat</h3><p>Connected live with Voice — every spoken answer flows into Chat with tappable Song &amp; Playlist Cards. Track down half-remembered songs from lyrics or vibes, inspect Song Cards, explore samples &amp; artist journeys, and save curated playlists.</p></div>
  <div class="benefit-item"><h3>For You Drops &amp; World Chart Wildcards</h3><p>Daily personalized song picks tuned to Familiar, Balanced or Explore, plus 48-hour regional World Chart Wildcards (Global, Kenya, Nigeria, South Africa, UK &amp; US) — save any track or open it straight in your preferred music player.</p></div>
  <div class="tier-compare">
    <div class="tier-pill featured"><strong>TuneMind Pro · KSh 249/mo</strong><span>20 Voice min/mo (5/day) · 45 Chat queries/mo · 2 Deep Research · 30 For You drops/mo</span></div>
    <div class="tier-pill"><strong>TuneMind Ultra · KSh 599/mo</strong><span>75 Voice min/mo (15/day) · 150 Chat queries/mo · 10 Deep Research · 45 For You drops/mo</span></div>
  </div>
</section>
<p class="support-link"><a href="/#support">Contact support</a></p></section></main><script src="/checkout.js" defer></script></body></html>`);
});

router.get('/checkout.js', (_req, res) => {
  res.type('application/javascript').set('Cache-Control', 'no-store').send(`
const status = document.querySelector('#status');
const signIn = document.querySelector('#sign-in');
const orderForm = document.querySelector('#order');
const check = document.querySelector('#check');
const renew = document.querySelector('#renew');
const welcomeBox = document.querySelector('#welcome-unlocked');
const welcomeTitle = document.querySelector('#welcome-title');
const linkedTier = new URLSearchParams(location.search).get('tier');
if (linkedTier === 'PRO' || linkedTier === 'ULTRA') sessionStorage.setItem('tunemind_checkout_plan', linkedTier);
const requestedTier = sessionStorage.getItem('tunemind_checkout_plan');
const fragment = new URLSearchParams(location.hash.slice(1));
let token = fragment.get('access_token');
if (location.hash) history.replaceState(null, '', '/subscribe');
let orderId = sessionStorage.getItem('tunemind_order');
let requestId = sessionStorage.getItem('tunemind_checkout_request');
let config;
let checks = 0;
let pollTimer;
let busy = false;
const orderButton = orderForm.querySelector('button');
const signInButton = signIn.querySelector('button[type="submit"]');
const googleSignInButton = document.querySelector('#google-sign-in');
const magicLinkButton = document.querySelector('#magic-link');
const planField = document.querySelector('#plan');

async function api(path, body) {
  const response = await fetch('/api/v1/checkout/' + path, {
    headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
    ...(body ? { method: 'POST', body: JSON.stringify(body) } : {})
  });
  return response.json();
}

function showOrder(order) {
  clearTimeout(pollTimer);
  orderId = order.id;
  sessionStorage.setItem('tunemind_order', orderId);
  const wasFocused = orderForm.contains(document.activeElement) || document.activeElement === check;
  orderForm.hidden = true;
  const waiting = ['pending', 'dispatching'].includes(order.state);
  check.hidden = !waiting;
  renew.hidden = order.state !== 'paid';
  if (order.state === 'paid') {
    status.dataset.state = 'verified';
    const planLabel = order.tier === 'ULTRA' ? 'TuneMind Ultra' : 'TuneMind Pro';
    status.textContent = planLabel + ' is active! Payment verified — open TuneMind on Android using this same account.';
    if (welcomeTitle) welcomeTitle.textContent = 'Welcome to ' + planLabel;
    if (welcomeBox) welcomeBox.hidden = false;
  }
  else if (order.state === 'failed') {
    if (welcomeBox) welcomeBox.hidden = true;
    status.textContent = 'Payment did not complete. You can submit a new request.';
    resetOrder();
  } else if (waiting) {
    if (welcomeBox) welcomeBox.hidden = true;
    status.textContent = 'Waiting for M-Pesa confirmation.';
    if (++checks < 20) pollTimer = setTimeout(refreshOrder, 15000);
  } else {
    if (welcomeBox) welcomeBox.hidden = true;
    status.textContent = 'Payment needs reconciliation. Contact support with order ' + order.id + '.';
  }
  if (wasFocused && document.activeElement === document.body) status.focus();
}

function resetOrder() {
  clearTimeout(pollTimer);
  delete status.dataset.state;
  sessionStorage.removeItem('tunemind_order');
  sessionStorage.removeItem('tunemind_checkout_request');
  orderId = requestId = null;
  checks = 0;
  renew.hidden = check.hidden = true;
  if (welcomeBox) welcomeBox.hidden = true;
  orderForm.hidden = false;
}

renew.addEventListener('click', () => {
  status.textContent = 'Confirm your plan and phone number to renew for another month.';
  resetOrder();
  planField.focus();
});

async function refreshOrder() {
  if (!orderId || busy) return;
  busy = true;
  check.setAttribute('aria-busy', 'true');
  try {
    const result = await api('orders/' + encodeURIComponent(orderId));
    if (result.order) showOrder(result.order);
    else {
      status.textContent = result.error || 'Payment status is unavailable.';
      check.hidden = false;
    }
  } catch {
    status.textContent = 'Could not check payment. Try checking again.';
    check.hidden = false;
  } finally { busy = false; check.removeAttribute('aria-busy'); }
}
check.addEventListener('click', refreshOrder);

async function loadAccountAndPlans() {
  const result = await api('plans');
  if (!result.enabled) { status.textContent = 'Checkout is unavailable for this account or session.'; return; }
  planField.textContent = '';
  for (const plan of result.plans) {
    const option = document.createElement('option');
    option.value = plan.tier;
    option.textContent = 'TuneMind ' + (plan.tier === 'PRO' ? 'Pro' : 'Ultra') + ' — KSh ' + plan.amountKes;
    planField.append(option);
  }
  if (result.plans.some(plan => plan.tier === requestedTier)) {
    planField.value = requestedTier;
    sessionStorage.removeItem('tunemind_checkout_plan');
  }
  if (orderId) await refreshOrder();
  else {
    const open = await api('orders/open');
    if (open.order) showOrder(open.order);
    else if (open.error) status.textContent = open.error;
    else { status.textContent = 'M-Pesa payments renew manually each month.'; orderForm.hidden = false; }
  }
}

googleSignInButton.addEventListener('click', () => {
  if (!config || !config.authUrl) return;
  const authUrl = new URL(config.authUrl + '/auth/v1/authorize');
  authUrl.searchParams.set('provider', 'google');
  authUrl.searchParams.set('redirect_to', location.origin + '/subscribe');
  location.assign(authUrl.toString());
});

signIn.addEventListener('submit', async event => {
  event.preventDefault();
  if (signInButton.disabled) return;
  const email = document.querySelector('#email').value.trim();
  const password = document.querySelector('#password').value;
  if (!email || !password) { status.textContent = 'Enter your TuneMind email and password.'; return; }
  signInButton.disabled = magicLinkButton.disabled = true;
  signIn.setAttribute('aria-busy', 'true');
  status.textContent = 'Signing in…';
  try {
    const response = await fetch(config.authUrl + '/auth/v1/token?grant_type=password', {
      method: 'POST',
      headers: { apikey: config.publicKey, 'Content-Type': 'application/json' },
      body: JSON.stringify({ email, password })
    });
    const data = await response.json().catch(() => ({}));
    if (response.ok && data.access_token) {
      token = data.access_token;
      document.querySelector('#password').value = '';
      signIn.hidden = true;
      status.textContent = 'Loading your plans…';
      await loadAccountAndPlans();
    } else if (response.status === 400 || response.status === 401) {
      status.textContent = 'Incorrect email or password. Use the same account you use in TuneMind on Android.';
    } else if (response.status === 429) {
      status.textContent = 'Too many attempts. Try again in a minute.';
    } else {
      status.textContent = 'Sign-in is temporarily unavailable.';
    }
  } catch { status.textContent = 'Sign-in is temporarily unavailable.'; }
  finally { signInButton.disabled = magicLinkButton.disabled = false; signIn.removeAttribute('aria-busy'); }
});

magicLinkButton.addEventListener('click', async () => {
  if (magicLinkButton.disabled) return;
  const email = document.querySelector('#email').value.trim();
  if (!email) { status.textContent = 'Enter your TuneMind account email first.'; document.querySelector('#email').focus(); return; }
  signInButton.disabled = magicLinkButton.disabled = true;
  signIn.setAttribute('aria-busy', 'true');
  status.textContent = 'Requesting a sign-in link…';
  try {
    const url = new URL(config.authUrl + '/auth/v1/otp');
    url.searchParams.set('redirect_to', location.origin + '/subscribe');
    const response = await fetch(url, {
      method: 'POST', headers: { apikey: config.publicKey, 'Content-Type': 'application/json' },
      body: JSON.stringify({ email, create_user: false })
    });
    status.textContent = response.status === 429 ? 'Try again in a minute.'
      : response.status >= 500 ? 'Email sign-in link is unavailable right now. Sign in with your password instead.'
      : 'If the address belongs to a TuneMind account, check your email for a sign-in link.';
  } catch { status.textContent = 'Email sign-in link is unavailable right now. Sign in with your password instead.'; }
  finally { signInButton.disabled = magicLinkButton.disabled = false; signIn.removeAttribute('aria-busy'); }
});

orderForm.addEventListener('submit', async event => {
  event.preventDefault();
  if (busy) return;
  busy = orderButton.disabled = true;
  orderForm.setAttribute('aria-busy', 'true');
  status.textContent = 'Requesting your M-Pesa prompt…';
  requestId ||= crypto.randomUUID();
  sessionStorage.setItem('tunemind_checkout_request', requestId);
  try {
    const result = await api('orders', { tier: planField.value, phone: document.querySelector('#phone').value, requestId });
    document.querySelector('#phone').value = '';
    if (result.order) showOrder(result.order);
    else status.textContent = result.error || 'Checkout is temporarily unavailable.';
  } catch { status.textContent = 'Request unconfirmed. Retrying will check the same order.'; }
  finally { busy = orderButton.disabled = false; orderForm.removeAttribute('aria-busy'); }
});

async function initialize() {
  try {
    config = await fetch('/api/v1/checkout/config').then(response => response.json());
    if (!config.enabled) { status.textContent = 'Subscriptions are not yet available.'; return; }
    if (!token) {
      status.textContent = 'Sign in with the same account you use in TuneMind on Android.';
      signIn.hidden = false;
      return;
    }
    await loadAccountAndPlans();
  } catch { status.textContent = 'Checkout is temporarily unavailable.'; }
}
initialize();
`);
});

export default router;
