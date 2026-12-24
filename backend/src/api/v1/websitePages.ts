import { createHash } from 'node:crypto';
import { Router, static as serveStatic } from 'express';
import path from 'node:path';
import { PLAY_BOOST_PACKS, PLAY_PLANS } from '../../domain/billing/GooglePlaySubscriptions';

export const zendeskWidgetSnippet = `<!-- Start of tunemindhelp Zendesk Widget script -->
<script id="ze-snippet" src="https://static.zdassets.com/ekr/snippet.js?key=7a86e0dc-1aea-4bb7-bc02-2ef0b75bc321"></script>
<!-- End of tunemindhelp Zendesk Widget script -->`;

export const supportLauncherScript =
  `document.addEventListener('click',function(e){var t=e.target&&e.target.closest&&e.target.closest('[data-open-support]');if(!t||typeof window.zE!=='function')return;e.preventDefault();window.zE('messenger','open');});`;

export const supportLauncherScriptHash = createHash('sha256').update(supportLauncherScript).digest('base64');

const origin = 'https://tunemind.co';
const playUrl = 'https://play.google.com/store/apps/details?id=com.tunemind.app';
const operator = 'Tunemind Technologies';
const registration = 'BN-DLSZVBDE';
export const operatorNotice = `TuneMind is operated by ${operator}, registered in Kenya under business registration number ${registration}.`;
export const organization = JSON.stringify({
  '@context': 'https://schema.org',
  '@type': 'Organization',
  '@id': origin + '/#organization',
  name: operator,
  legalName: operator,
  brand: { '@type': 'Brand', name: 'TuneMind' },
  url: origin + '/',
  email: 'support@tunemind.co',
  address: { '@type': 'PostalAddress', addressLocality: 'Nairobi', addressCountry: 'KE' },
  identifier: { '@type': 'PropertyValue', propertyID: 'Kenya business registration number', value: registration },
});
const email = '<a href="mailto:support@tunemind.co">support@tunemind.co</a>';
const pages = ['/', '/ai', '/about', '/technology', '/contact', '/privacy', '/terms', '/cookies', '/refund-policy', '/delete-account', '/subscribe'];

const playIconSvg = `<svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M3.6 2.3c-.4.4-.6 1-.6 1.8v15.8c0 .8.2 1.4.6 1.8l.1.1 8.9-8.9v-.2L3.7 2.2l-.1.1zm11.8 11.9-3-3v-.4l3-3 .1.1 3.5 2c1 .6 1 1.5 0 2.1l-3.5 2-.1.2zm.1.1-3.1-3.1-8.8 8.8c.4.4 1 .4 1.8 0l10.1-5.7zm0-4.6L5.4 4c-.8-.4-1.4-.4-1.8 0l8.8 8.8 3.1-3.1z"/></svg>`;

const brandSvg = `<span class="brand-mark" aria-hidden="true"><svg width="18" height="18" viewBox="0 0 24 24" fill="none"><circle cx="12" cy="12" r="5" fill="#f5884f"/><circle cx="12" cy="12" r="9" stroke="#ffb17b" stroke-width="1.5" stroke-dasharray="3 3"/></svg></span>`;

export function pageHead(url: string, title: string, description: string) {
  return `<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title}</title><meta name="description" content="${description}">
<link rel="canonical" href="${origin}${url}"><link rel="icon" href="/favicon.svg" type="image/svg+xml">
<meta name="theme-color" content="#120c0b"><meta property="og:type" content="website">
<meta property="og:site_name" content="TuneMind"><meta property="og:url" content="${origin}${url}">
<meta property="og:title" content="${title}"><meta property="og:description" content="${description}">
<meta property="og:image" content="${origin}/product/preview.jpg"><meta property="og:image:alt" content="TuneMind for Android showing listening rhythm in Flow">
<meta name="twitter:card" content="summary_large_image">
<script type="application/ld+json">${organization}</script>`;
}

export function renderSiteHeader(currentUrl: string) {
  const nav = [
    ['/#features', 'Features'],
    ['/ai', 'AI Studio'],
    ['/subscribe', 'Plans'],
    ['/technology', 'Technology'],
    ['/about', 'About'],
    ['/contact', 'Support'],
  ];
  return `<header class="site-header"><div class="wrap header-inner">
  <a class="brand" href="/">${brandSvg}<span>TuneMind</span></a>
  <nav class="site-nav" aria-label="Main">${nav.map(([href, label]) => `<a href="${href}"${currentUrl === href ? ' aria-current="page"' : ''}>${label}</a>`).join('')}</nav>
  <a class="button sm" href="${playUrl}" target="_blank" rel="noopener noreferrer">${playIconSvg}<span>Get on Google Play</span></a>
</div></header>`;
}

export function renderSiteFooter() {
  return `<footer class="site-footer"><div class="wrap">
  <div class="footer-top">
    <a class="brand" href="/">${brandSvg}<span>TuneMind</span></a>
    <nav class="footer-nav" aria-label="Legal and support">
      <a href="/ai">AI Studio</a>
      <a href="/subscribe">Plans</a>
      <a href="/technology">Technology</a>
      <a href="/about">About</a>
      <a href="/privacy">Privacy</a>
      <a href="/terms">Terms</a>
      <a href="/cookies">Cookies</a>
      <a href="/refund-policy">Refunds</a>
      <a href="/delete-account">Delete account</a>
      <a href="/contact">Support</a>
    </nav>
  </div>
  <div class="footer-meta">${operatorNotice} <a href="/about">Business information</a> · ${email} · <a href="${playUrl}" target="_blank" rel="noopener noreferrer">Download on Google Play</a></div>
</div></footer>`;
}

function page(url: string, title: string, description: string, content: string) {
  return `<!doctype html><html lang="en"><head><meta charset="utf-8">
${pageHead(url, title, description)}<link rel="stylesheet" href="/launch.css"></head>
<body><a class="skip" href="#main">Skip to content</a>
${renderSiteHeader(url)}
<main id="main">${content}</main>
${renderSiteFooter()}
${zendeskWidgetSnippet}
</body></html>`;
}

const screens = [
  ['flow', 'Flow & Streaks', 'TuneMind Flow showing a listening streak and time of day rhythm', 'Your daily listening pulse', 'Track daily streaks, peak listening hours, and revisit earlier weeks with Time Machine.'],
  ['history', 'Daily Replay', 'History with Today, Yesterday and top songs by play count', 'Find that song from yesterday', 'Compare Today vs. Yesterday across supported Android players and open Song Cards for every track.'],
  ['activity', 'Listening Studio', 'Weekly listening activity, play counts and a listening map', 'Play count vs. listening time', 'Switch between play counts and corroborated listening duration across Day, Week, Month, and Year.'],
  ['dna', 'Wraps & Musical DNA', 'Musical DNA showing the Explorer listening archetype and six listening patterns', 'Weekly Wraps, not just December', 'Get Sunday, Monthly, and Yearly Wraps plus shareable 6-axis Musical DNA cards.'],
];

const founder = 'Tonny Mwaniki Chumari is the founder and CEO of TuneMind, based in Nairobi, Kenya.';

export function renderPublicWebsite() {
  return renderProductPage();
}

function planCardsHtml() {
  const pro = PLAY_PLANS.tunemind_pro;
  const ultra = PLAY_PLANS.tunemind_ultra;
  return `<div class="plans-3">
    <article class="bento-card">
      <div>
        <span class="pill live"><span class="dot" aria-hidden="true"></span>Free Forever</span>
        <h3 style="margin-top:.85rem">Free Core</h3>
        <div class="plan-price tabular">KSh 0</div>
        <p style="font-size:.92rem;margin-bottom:1rem">Your personal listening history and analytics stay free on Android.</p>
        <ul class="check-list">
          <li>Cross-app history, Daily Replay &amp; Time Machine</li>
          <li>Listening Studio, streaks &amp; Song Cards</li>
          <li>Sunday, Monthly &amp; Yearly Wraps + Musical DNA</li>
          <li>Fresh, Resting &amp; Dopamine Vault pacing</li>
          <li>Built-in local Phone Audio player</li>
        </ul>
      </div>
      <a class="button secondary" href="${playUrl}" target="_blank" rel="noopener noreferrer">${playIconSvg}<span>Download Free App</span></a>
    </article>

    <article class="bento-card accent">
      <div>
        <span class="pill"><span class="dot" aria-hidden="true"></span>Popular · Google Play</span>
        <h3 style="margin-top:.85rem">TuneMind Pro</h3>
        <div class="plan-price tabular">KSh 249 <span>/month in Kenya</span></div>
        <p style="font-size:.92rem;margin-bottom:1rem">All three live AI capabilities on top of your cross-app listening profile.</p>
        <ul class="check-list">
          <li>${pro.voice} Autonomous AI Voice minutes / month</li>
          <li>${pro.chat} AI Music Research &amp; Lyrics Chat requests / month</li>
          <li>Daily 15-song For You drops (Familiar, Balanced, Explore)</li>
          <li>World Wildcards (top 2 chart hits from 1960s onward)</li>
          <li>Optional 30-day Voice &amp; Chat Boost packs</li>
        </ul>
      </div>
      <a class="button" href="${playUrl}" target="_blank" rel="noopener noreferrer">${playIconSvg}<span>Get Pro on Google Play</span></a>
    </article>

    <article class="bento-card">
      <div>
        <span class="pill"><span class="dot" aria-hidden="true"></span>Power Tier</span>
        <h3 style="margin-top:.85rem">TuneMind Ultra</h3>
        <div class="plan-price tabular">KSh 499 <span>/month in Kenya</span></div>
        <p style="font-size:.92rem;margin-bottom:1rem">2.5× monthly Voice &amp; Research Chat allowance for heavy music explorers.</p>
        <ul class="check-list">
          <li>${ultra.voice} Autonomous AI Voice minutes / month</li>
          <li>${ultra.chat} AI Music Research &amp; Lyrics Chat requests / month</li>
          <li>Daily 15-song For You drops + World Wildcards</li>
          <li>Full access to all Free Core listening tools</li>
          <li>Manage or cancel anytime in Google Play</li>
        </ul>
      </div>
      <a class="button secondary" href="/subscribe">Compare Plans &amp; Boosts →</a>
    </article>
  </div>`;
}

export function renderProductPage() {
  return page('/', 'TuneMind | Music history, Musical DNA & AI companion for Android',
    'Your music apps play your music. TuneMind understands your listening life. Unified history across supported Android players, Wraps, Dopamine Vault, and AI Voice & Lyrics Chat.',
    `<section class="hero"><div class="wrap hero-grid">
      <div class="hero-copy">
        <span class="pill live"><span class="dot" aria-hidden="true"></span>Live on Google Play · Built in Nairobi</span>
        <h1>Your music apps play your music. TuneMind <em>understands</em> your listening life.</h1>
        <p class="lead">Passive Android playback intelligence across the music players you already use — uniting cross-app history, Musical DNA, Dopamine Vault fatigue pacing, and hands-free AI in one dark studio.</p>
        <div class="actions">
          <a class="button" href="${playUrl}" target="_blank" rel="noopener noreferrer">${playIconSvg}<span>Download on Google Play</span></a>
          <a class="button secondary" href="/ai">Explore TuneMind AI →</a>
        </div>
        <div class="hero-trust">
          <span><strong>Free</strong> core stats &amp; Wraps</span>
          <span>·</span>
          <span><strong>No</strong> streaming account login</span>
          <span>·</span>
          <span><strong>Offline</strong> local audio included</span>
        </div>
      </div>

      <div class="hero-bento">
        <div class="bento-card span-2">
          <div class="dna-row">
            <div>
              <div class="card-kicker mono">Musical DNA · Weekly Wrap</div>
              <h3 style="margin-top:.35rem">The Explorer · Late-Night Rhythm</h3>
              <p style="font-size:.88rem;margin-top:.25rem">6 deterministic listening axes updated every Sunday, month, and year.</p>
            </div>
            <div class="bars" aria-hidden="true"><span></span><span></span><span></span><span></span><span></span></div>
          </div>
        </div>

        <div class="bento-card">
          <div class="card-kicker mono">Dopamine Vault</div>
          <div>
            <div class="tabular" style="font-size:1.55rem;font-weight:800;color:var(--text)">Fresh &amp; Resting</div>
            <p style="font-size:.86rem;margin-top:.25rem">Rest overplayed favourites before burnout — without editing playlists.</p>
          </div>
          <div class="meter" aria-hidden="true"><span></span></div>
        </div>

        <div class="bento-card accent">
          <div class="card-kicker mono">AI Voice Orb</div>
          <div class="orb-mini">
            <img class="orb-thumb" src="/product/voice.jpg" alt="TuneMind AI Voice Companion Orb" width="54" height="54">
            <p style="font-size:.88rem;color:var(--text)">“Find that song from yesterday or play my local audio.”</p>
          </div>
          <a class="card-link" href="/ai">See AI Studio →</a>
        </div>
      </div>
    </div></section>

    <section class="section" style="padding-top:1rem;padding-bottom:2rem"><div class="wrap">
      <div class="players-strip">
        <p style="font-size:.94rem;color:var(--text);max-width:none"><strong>Works alongside your players:</strong> Passive Android MediaSession observation — no streaming password or microphone needed.</p>
        <div class="player-pills">
          <span class="player-chip">Spotify</span>
          <span class="player-chip">YouTube Music</span>
          <span class="player-chip">Boomplay</span>
          <span class="player-chip">Audiomack</span>
          <span class="player-chip">Deezer</span>
          <span class="player-chip local">Local Phone Audio</span>
        </div>
      </div>
    </div></section>

    <section class="section" id="features"><div class="wrap">
      <div class="sec-head">
        <div>
          <span class="card-kicker mono">Free Core Intelligence</span>
          <h2>Built for every listener, across <em>every app</em>.</h2>
        </div>
        <a class="button secondary sm" href="/technology">How tracking works →</a>
      </div>

      <div class="bento-6">
        <article class="bento-card col-3">
          <div class="card-kicker mono">01 · Unified History</div>
          <h3>Cross-App History &amp; Daily Replay</h3>
          <p>Every qualifying play from supported Android players and local files flows into one searchable history with Today vs. Yesterday replay, Song Cards, and Time Machine.</p>
        </article>
        <article class="bento-card col-3">
          <div class="card-kicker mono">02 · Deep Analytics</div>
          <h3>Listening Studio &amp; Streaks</h3>
          <p>Toggle between play counts and corroborated listening duration across Day, Week, Month, Quarter, and Year views — plus streaks and peak listening hours.</p>
        </article>
        <article class="bento-card col-2">
          <div class="card-kicker mono">03 · Shareable Identity</div>
          <h3>Sunday, Monthly &amp; Yearly Wraps</h3>
          <p>Why wait until December? Generate weekly Wraps and shareable 6-axis Musical DNA cards whenever you want.</p>
        </article>
        <article class="bento-card accent col-2">
          <div class="card-kicker mono">04 · Fatigue Pacing</div>
          <h3>Fresh, Resting &amp; Dopamine Vault</h3>
          <p>Spots heavily repeated songs so you can give favourites a break in the Vault until they feel fresh again.</p>
        </article>
        <article class="bento-card col-2">
          <div class="card-kicker mono">05 · Offline Ready</div>
          <h3>Built-in Phone Audio Player</h3>
          <p>Browse and play local MP3/audio files right inside TuneMind with custom playlists — fully counted in your stats.</p>
        </article>
      </div>

      <div class="phone-gallery">
        ${screens.map(([file, name, alt, heading, body]) => `<div class="phone-item">
          <a class="phone-frame" href="/product/${file}.jpg"><img src="/product/${file}.jpg" loading="lazy" width="702" height="1600" alt="${alt}"></a>
          <div><strong>${name}</strong><span>${body}</span></div>
        </div>`).join('')}
      </div>
    </div></section>

    <section class="section band" id="ai"><div class="wrap">
      <div class="sec-head">
        <div>
          <span class="card-kicker mono">TuneMind AI · Optional Pro &amp; Ultra</span>
          <h2>Three live <em>AI superpowers</em> built on your real taste.</h2>
        </div>
        <a class="button sm" href="/ai">Open AI Studio Page →</a>
      </div>

      <div class="split-2">
        <div style="display:grid;gap:1rem">
          <article class="bento-card accent">
            <div class="card-kicker mono">01 · Hands-Free Orb</div>
            <h3>Autonomous AI Voice Companion</h3>
            <p>Tap the glowing orb to ask about your top songs, streaks, Wraps, or forgotten tracks; manage your Vault and playlists; play local Phone Audio directly; or launch external players.</p>
            <div class="prompt-chip">“What did I play most this week? Play something from my phone.”</div>
          </article>

          <article class="bento-card">
            <div class="card-kicker mono">02 · Lyrics Recall &amp; Music Graph</div>
            <h3>AI Music Research &amp; Lyrics Chat</h3>
            <p>Identify a song from just a few remembered lyrics, explore song stories, credits, and artist comparisons, or ask deep questions about your own listening history.</p>
            <div class="prompt-chip">“Find the song with the lyrics I remember…”</div>
          </article>

          <article class="bento-card">
            <div class="card-kicker mono">03 · Daily Drops + 1960s–Now</div>
            <h3>AI “For You” &amp; World Wildcards</h3>
            <p>Daily 15-song drops tuned across Familiar, Balanced, and Explore modes — plus World Wildcards surfacing the top 2 most-listened chart tracks from decades back to the 1960s across Global, Kenya, Nigeria, South Africa, UK &amp; US.</p>
            <div class="prompt-chip">Familiar · Balanced · Explore · KE · NG · ZA · UK · US · Global</div>
          </article>
        </div>

        <div class="dual-phones">
          <a class="phone-frame" href="/product/voice.jpg"><img src="/product/voice.jpg" loading="lazy" width="702" height="1600" alt="TuneMind Autonomous AI Voice Mode orb"></a>
          <a class="phone-frame" href="/product/chat.jpg"><img src="/product/chat.jpg" loading="lazy" width="702" height="1600" alt="TuneMind AI Music Research and Lyrics Chat"></a>
        </div>
      </div>
    </div></section>

    <section class="section" id="pricing"><div class="wrap">
      <div class="sec-head">
        <div>
          <span class="card-kicker mono">Plans on Google Play</span>
          <h2>Your stats stay <em>free</em>.</h2>
        </div>
        <a class="button secondary sm" href="/subscribe">Full plan &amp; boost details →</a>
      </div>
      ${planCardsHtml()}
      <p style="margin-top:1.1rem;font-size:.88rem;color:var(--muted)">Subscriptions and optional Boost packs are purchased securely inside TuneMind for Android. Google Play displays your local currency and lets you cancel anytime.</p>
    </div></section>

    <section class="section band"><div class="wrap">
      <div class="sec-head">
        <div>
          <span class="card-kicker mono">Common Questions</span>
          <h2>Clear answers, zero hype.</h2>
        </div>
        <a class="button secondary sm" href="/contact">Contact Support →</a>
      </div>
      <div class="faq-list">
        <details class="faq-item"><summary>Do I need to connect my Spotify or YouTube Music account?</summary><p>No. TuneMind uses Android Notification Access and MediaSession APIs to observe supported playback locally without requiring streaming logins or passwords. Official Spotify API integration is currently under review and is not required to use TuneMind.</p></details>
        <details class="faq-item"><summary>Does TuneMind use my microphone to track songs?</summary><p>No. Playback tracking never uses your microphone. Your microphone is only used when you explicitly tap the optional AI Voice Companion orb.</p></details>
        <details class="faq-item"><summary>Does tracking work offline?</summary><p>Yes. Plays are verified and stored locally on your phone in SQLite even offline, and signed-in accounts sync queued events automatically when your connection returns.</p></details>
        <details class="faq-item"><summary>What happens if I cancel Pro or Ultra?</summary><p>You keep your entire listening history, Listening Studio, Wraps, Musical DNA, Dopamine Vault, and Phone Audio player free forever. Only optional AI quotas pause when your Google Play period ends.</p></details>
      </div>
    </div></section>

    <section class="section"><div class="wrap">
      <div class="cta-banner">
        <div>
          <span class="pill live"><span class="dot" aria-hidden="true"></span>Available Now on Android</span>
          <h2 style="margin-top:.85rem">Ready to hear what your <em>listening life</em> says?</h2>
          <p style="margin-top:.6rem">Install TuneMind free on Google Play and bring every supported music player into one studio.</p>
        </div>
        <div class="actions">
          <a class="button" href="${playUrl}" target="_blank" rel="noopener noreferrer">${playIconSvg}<span>Download on Google Play</span></a>
          <a class="button secondary" href="/about">Our Story &amp; Roadmap</a>
        </div>
      </div>
    </div></section>`);
}

export const websitePages = Router();

websitePages.get('/ai', (_req, res) => {
  res.type('html').send(page('/ai', 'TuneMind AI Studio | Voice Companion, Lyrics Research & For You',
    'Explore TuneMind AI: Autonomous Voice Companion, AI Music Research & Lyrics Chat, and daily For You drops with 1960s–now World Wildcards.',
    `<section class="page-hero"><div class="wrap">
      <span class="pill live"><span class="dot" aria-hidden="true"></span>Live in TuneMind Pro &amp; Ultra</span>
      <h1>Meet <em>TuneMind AI</em> Studio.</h1>
      <p class="lead">Built on top of your unified cross-app listening history — three optional AI tools that turn passive music stats into a real-time companion.</p>
      <div class="actions" style="margin-top:1.25rem">
        <a class="button" href="${playUrl}" target="_blank" rel="noopener noreferrer">${playIconSvg}<span>Try in TuneMind on Google Play</span></a>
        <a class="button secondary" href="/subscribe">View Pro &amp; Ultra Plans</a>
      </div>
    </div></section>

    <section class="section"><div class="wrap split-2">
      <div style="display:grid;gap:1.1rem">
        <span class="card-kicker mono">01 · Autonomous AI Voice Companion</span>
        <h2>Talk to your music history <em>hands-free</em>.</h2>
        <p>Tap the glowing ember orb to ask natural questions powered by a real-time server-side voice relay (PyAI Omni) connected to your verified listening records.</p>
        <ul class="check-list">
          <li>Ask for your top tracks, streaks, archived Wraps, or forgotten songs</li>
          <li>Add or remove songs in your Fresh &amp; Resting Dopamine Vault</li>
          <li>Search and play local Phone Audio files directly inside TuneMind</li>
          <li>Launch matching tracks or playlists in your preferred external music player</li>
        </ul>
      </div>
      <div style="display:flex;justify-content:center">
        <a class="phone-frame" style="width:min(100%,255px)" href="/product/voice.jpg"><img src="/product/voice.jpg" width="702" height="1600" alt="TuneMind AI Voice Mode orb"></a>
      </div>
    </div></section>

    <section class="section band"><div class="wrap split-2">
      <div style="display:flex;justify-content:center">
        <a class="phone-frame" style="width:min(100%,255px)" href="/product/chat.jpg"><img src="/product/chat.jpg" width="702" height="1600" alt="TuneMind AI Music Research Chat"></a>
      </div>
      <div style="display:grid;gap:1.1rem">
        <span class="card-kicker mono">02 · AI Music Research &amp; Lyrics Chat</span>
        <h2>Find any song from just <em>a few lyrics</em> you remember.</h2>
        <p>Powered by Gemini and TuneMind’s indexed Music Graph, Research Chat blends global music knowledge with your personal listening library.</p>
        <ul class="check-list">
          <li>Identify tracks from partial lyrics or vague memories</li>
          <li>Explore song stories, producer credits, and artist comparisons</li>
          <li>Ask natural questions about your own listening counts and artist journeys</li>
          <li>Tap playable track cards and follow-up actions right inside the conversation</li>
        </ul>
      </div>
    </div></section>

    <section class="section"><div class="wrap">
      <div class="sec-head">
        <div>
          <span class="card-kicker mono">03 · Personalized Discovery</span>
          <h2>Daily <em>For You</em> drops &amp; 1960s–Now World Wildcards.</h2>
        </div>
        <a class="button sm" href="/subscribe">See Monthly Quotas →</a>
      </div>
      <div class="ai-cards">
        <article class="bento-card">
          <div class="card-kicker mono">Familiar · Balanced · Explore</div>
          <h3>Daily 15-Song Calibrated Drops</h3>
          <p>Switch between staying close to your comfort zone, balancing known favorites with new picks, or exploring fresh artists based on your cross-app history and Vault.</p>
        </article>
        <article class="bento-card accent">
          <div class="card-kicker mono">1960s to Present</div>
          <h3>World Wildcards</h3>
          <p>Every drop unlocks the top 2 most-listened chart tracks from decades back to the 1960s across <strong>Global, Kenya, Nigeria, South Africa, UK, and US</strong>.</p>
        </article>
        <article class="bento-card">
          <div class="card-kicker mono">Honest Guardrails</div>
          <h3>Transparent Fair-Use Quotas</h3>
          <p>Clear daily, weekly, and monthly Voice and Chat allowances with optional 30-day Boost packs so you stay in control. AI answers can occasionally be wrong — verify counts in Listening Studio.</p>
        </article>
      </div>
    </div></section>`));
});

websitePages.get(['/subscribe', '/pricing'], (_req, res) => {
  const boosts = Object.values(PLAY_BOOST_PACKS);
  const html = page('/subscribe', 'TuneMind Plans & Subscriptions | Free, Pro & Ultra',
    'Compare Free, Pro (KSh 249/mo) and Ultra (KSh 499/mo) plus optional 30-day Boost packs in TuneMind for Android.',
    `<section class="page-hero"><div class="wrap">
      <span class="pill live"><span class="dot" aria-hidden="true"></span>Google Play Billing</span>
      <h1>Simple plans. Your stats stay <em>free forever</em>.</h1>
      <p class="lead">Upgrade only if you want optional AI Voice, Lyrics Research Chat, and Daily For You + World Wildcards.</p>
    </div></section>

    <section class="section"><div class="wrap">
      ${planCardsHtml()}
    </div></section>

    <section class="section band"><div class="wrap split-2">
      <div style="display:grid;gap:1.1rem">
        <span class="card-kicker mono">Flexible One-Time Top-Ups</span>
        <h2>Need extra AI usage? Grab a <em>30-day Boost</em>.</h2>
        <p>Available inside TuneMind for Android whenever you want extra Voice minutes or Research Chat requests without changing your monthly tier.</p>
        <div style="display:grid;gap:.85rem">
          ${boosts.map(b => `<article class="bento-card" style="padding:1rem 1.2rem"><strong>${b.title}</strong><p style="font-size:.9rem">${b.subtitle}</p></article>`).join('')}
        </div>
        <div class="actions" style="margin-top:.5rem">
          <a class="button" href="${playUrl}" target="_blank" rel="noopener noreferrer">${playIconSvg}<span>View TuneMind on Google Play</span></a>
          <a class="button secondary" href="https://play.google.com/store/account/subscriptions?package=com.tunemind.app" target="_blank" rel="noopener noreferrer">Manage Subscriptions</a>
        </div>
        <p style="font-size:.88rem;color:var(--muted)">Plans renew monthly unless cancelled in Google Play. See our <a href="/refund-policy">Refunds &amp; Billing Policy</a> or email ${email} for help.</p>
      </div>
      <div style="display:flex;justify-content:center">
        <a class="phone-frame" style="width:min(100%,255px)" href="/product/plans.jpg"><img src="/product/plans.jpg" width="702" height="1600" alt="TuneMind Plans screen showing Pro and Ultra"></a>
      </div>
    </div></section>`);
  const token = process.env.POSTHOG_PROJECT_TOKEN;
  if (process.env.RENDER === 'true' && process.env.POSTHOG_ENVIRONMENT === 'production' && token && /^phc_[\w-]+$/.test(token)) {
    const currentCsp = String(res.getHeader('Content-Security-Policy') || "default-src 'self'");
    const nextCsp = currentCsp.includes('connect-src ')
      ? currentCsp.replace('connect-src ', 'connect-src https://us.i.posthog.com ')
      : `${currentCsp}; connect-src 'self' https://us.i.posthog.com`;
    res.setHeader('Content-Security-Policy', nextCsp);
    res.type('html').send(html.replace('</footer>', `<div class="wrap" style="margin-top:1rem"><label><input type="checkbox" id="tm-analytics"> Allow optional PostHog analytics (US) for page visits and campaign links on this browser</label></div></footer><script src="/subscribe/usage.js?build=9413388" data-project="${token}" data-route="/subscribe"></script>`));
  } else res.type('html').send(html);
});

websitePages.get('/subscribe/usage.js', (_req, res) => {
  res.sendFile(path.resolve(__dirname, '../../../public/usage.js'));
});
websitePages.use('/product', serveStatic(path.resolve(__dirname, '../../../public/product'), { index: false, redirect: false, maxAge: '1h' }));
websitePages.get('/robots.txt', (_, res) => res.type('text/plain').send(`User-agent: *
Allow: /
Disallow: /api/
Sitemap: ${origin}/sitemap.xml
`));
websitePages.get('/sitemap.xml', (_, res) => res.type('application/xml').send(
  `<?xml version="1.0" encoding="UTF-8"?><urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">${pages.map(p => `<url><loc>${origin}${p}</loc></url>`).join('')}</urlset>`
));

websitePages.get('/technology', (_, res) => {
  res.type('html').send(page('/technology', 'TuneMind Technology | Android MediaSession & AI Architecture',
    'Follow a song from an Android media session to a personal listening report, offline SQLite storage, cloud sync, and optional AI.',
    `<section class="page-hero"><div class="wrap">
      <span class="card-kicker mono">Architecture &amp; Privacy</span>
      <h1>How TuneMind <em>works</em> under the hood.</h1>
      <p class="lead">Follow a song from an Android media session to a personal listening report — engineered for accuracy, offline resilience, and privacy.</p>
    </div></section>

    <section class="section"><div class="wrap">
      <div class="bento-6">
        <article class="bento-card col-3">
          <div class="card-kicker mono">01 · On Your Phone</div>
          <h3>Kotlin, Jetpack Compose &amp; MediaSession</h3>
          <p>With notification access, a notification listener connects to Android’s MediaSessionManager. Playback callbacks provide the title, artist, state, and position when the player exposes them — without microphone recording.</p>
        </article>
        <article class="bento-card col-3">
          <div class="card-kicker mono">02 · Verification &amp; Offline Storage</div>
          <h3>From Callbacks to Verified Plays</h3>
          <p>The recorder checks playback progress, filters recognised advertising, and merges duplicates. A normal track qualifies after 15 seconds of observed listening (short tracks can qualify earlier). Room stores play history and an event queue locally in SQLite.</p>
        </article>
        <article class="bento-card col-3">
          <div class="card-kicker mono">03 · Background Reliability</div>
          <h3>Honest Android Observation</h3>
          <p>TuneMind observes supported playback activity on Android through media sessions and Notification Access without requiring external music account connections. WorkManager schedules health checks and sync retries, and Listening Health shows recent checks. Background restrictions, blocked autostart, or system interruptions can still cause missing listening records, and previously missed plays may not be recoverable.</p>
        </article>
        <article class="bento-card col-3">
          <div class="card-kicker mono">04 · Cloud Sync &amp; Optional AI</div>
          <h3>Express, Supabase, Gemini &amp; PyAI Omni</h3>
          <p>When online, Android syncs queued observations to a TypeScript/Express API on Render backed by Supabase Auth &amp; PostgreSQL. Optional Research Chat &amp; For You use model services such as Gemini, while Voice streams through a server-side WebSocket relay to PyAI Omni.</p>
        </article>
      </div>
      <div class="actions" style="margin-top:2rem">
        <a class="button" href="${playUrl}" target="_blank" rel="noopener noreferrer">${playIconSvg}<span>Download on Google Play</span></a>
        <a class="button secondary" href="/privacy">Read Privacy Policy →</a>
        <a class="button secondary" href="/ai">Explore AI Studio →</a>
      </div>
    </div></section>`));
});

websitePages.get('/about', (_, res) => {
  res.type('html').send(page('/about', 'About Tunemind Technologies | Built in Nairobi',
    operatorNotice,
    `<section class="page-hero"><div class="wrap">
      <span class="card-kicker mono">About TuneMind</span>
      <h1>Built in Nairobi for <em>listeners everywhere</em>.</h1>
      <p class="lead">${operatorNotice}</p>
    </div></section>

    <section class="section"><div class="wrap reading-grid">
      <article class="bento-card">
        <div class="card-kicker mono">Why We Built It</div>
        <h3>One History Across Every Player</h3>
        <p>Switching from Spotify or YouTube Music to Boomplay, Audiomack, or a downloaded MP3 splits your listening life. We built TuneMind so Android listeners can look back across those boundaries, protect song freshness, and decide what to play next.</p>
      </article>
      <article class="bento-card">
        <div class="card-kicker mono">Business Information</div>
        <h3>Tunemind Technologies</h3>
        <p>${founder} For business enquiries, partnerships, or press, email ${email}. Provider names describe compatibility and imply no partnership.</p>
      </article>
      <article class="bento-card accent">
        <div class="card-kicker mono">Public Roadmap (Separate From Live Features)</div>
        <h3>What’s Coming Next</h3>
        <ul class="check-list" style="margin-top:.5rem">
          <li><strong>In Review:</strong> Official Spotify extended/business API access for direct hands-free playback control and playlist export.</li>
          <li><strong>In Progress:</strong> Faster Voice AI turn latency, stronger African &amp; Kenyan accent tuning, and deeper multi-player handoff.</li>
          <li><strong>Up Next:</strong> Social Music Circles &amp; shared Musical DNA comparisons with friends.</li>
          <li><strong>Exploring:</strong> TuneMind for Creators &amp; Business tier for artists, DJs, and curators.</li>
        </ul>
      </article>
      <div class="actions" style="margin-top:.5rem">
        <a class="button" href="${playUrl}" target="_blank" rel="noopener noreferrer">${playIconSvg}<span>Get TuneMind on Google Play</span></a>
        <a class="button secondary" href="/contact">Contact the Team →</a>
      </div>
    </div></section>`));
});

websitePages.get('/contact', (_, res) => {
  res.type('html').send(page('/contact', 'Contact & Support | Tunemind Technologies',
    'Get help with TuneMind via live AI customer support chat or email support@tunemind.co.',
    `<section class="page-hero"><div class="wrap">
      <span class="card-kicker mono">Support &amp; Enquiries</span>
      <h1>How can we <em>help</em>?</h1>
      <p class="lead">Start an instant conversation with TuneMind AI Support or reach our team directly by email.</p>
      <div class="actions support-actions">
        <button type="button" class="button" data-open-support>Chat with TuneMind Support</button>
        <a class="button secondary" href="mailto:support@tunemind.co">Email support@tunemind.co</a>
      </div>
      <script>${supportLauncherScript}</script>
    </div></section>

    <section class="section"><div class="wrap">
      <div class="bento-6">
        <article class="bento-card accent col-3">
          <div class="card-kicker mono">Direct Email</div>
          <h3>Support, Privacy &amp; Business</h3>
          <p class="mail-display">${email}</p>
          <p>${founder} <a href="/about">About TuneMind</a>.</p>
        </article>
        <article class="bento-card col-3">
          <div class="card-kicker mono">Troubleshooting</div>
          <h3>Missing a Song?</h3>
          <p>Include your phone model, Android version, music player, and approximate time. You can check the last recorded play inside <strong>Listening Health</strong>. Never send passwords, payment PINs, or private listening history.</p>
        </article>
        <article class="bento-card col-6">
          <div class="card-kicker mono">Account &amp; Billing Help</div>
          <h3>Fast Self-Service &amp; Policies</h3>
          <p>For account requests, write from your registered email. For billing questions, include only your Google Play order reference. Quick links: <a href="/delete-account">Account deletion</a> · <a href="/privacy">Privacy policy</a> · <a href="/refund-policy">Refunds &amp; subscriptions</a>.</p>
        </article>
      </div>
    </div></section>`));
});
