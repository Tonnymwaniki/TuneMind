import { createHash } from 'node:crypto';
import { Router, static as serveStatic } from 'express';
import path from 'node:path';
import { PLAY_PLANS } from '../../domain/billing/GooglePlaySubscriptions';

export const zendeskWidgetSnippet = `<!-- Start of tunemindhelp Zendesk Widget script -->
<script id="ze-snippet" src="https://static.zdassets.com/ekr/snippet.js?key=7a86e0dc-1aea-4bb7-bc02-2ef0b75bc321"></script>
<!-- End of tunemindhelp Zendesk Widget script -->`;

export const supportLauncherScript =
  `document.addEventListener('click',function(e){var t=e.target&&e.target.closest&&e.target.closest('[data-open-support]');if(!t||typeof window.zE!=='function')return;e.preventDefault();window.zE('messenger','open');});`;

export const supportLauncherScriptHash = createHash('sha256').update(supportLauncherScript).digest('base64');

const origin = 'https://tunemind.co';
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
const pages = ['/', '/about', '/technology', '/contact', '/privacy', '/terms', '/cookies', '/refund-policy', '/delete-account', '/subscribe'];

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

function page(url: string, title: string, description: string, content: string) {
  return `<!doctype html><html lang="en"><head><meta charset="utf-8">
${pageHead(url, title, description)}<link rel="stylesheet" href="/launch.css"></head>
<body><a class="skip" href="#main">Skip to content</a>
<header><div class="wrap"><a class="brand" href="/">TuneMind</a>
<nav aria-label="Main"><a href="/#features">App tour</a><a href="/technology">Technology</a><a href="/#pricing">Plans</a><a href="/about">About</a><a href="/contact">Contact</a></nav></div></header>
<main id="main">${content}</main>
<footer><div class="wrap"><a class="brand" href="/">TuneMind</a><nav aria-label="Legal and support"><a href="/privacy">Privacy</a><a href="/terms">Terms</a><a href="/cookies">Cookies</a><a href="/refund-policy">Refunds</a><a href="/delete-account">Delete account</a><a href="/contact">Support</a></nav></div>
<div class="wrap"><small>${operatorNotice} <a href="/about">Business information</a> · ${email}</small></div></footer>
${zendeskWidgetSnippet}
</body></html>`;
}

const screens = [
  ['history', 'Daily Replay', 'History with Today, Yesterday and top songs by play count', 'What was that song yesterday?', 'Compare today with yesterday in Daily Replay. Open a Song Card to see when a track entered your rotation, or use Time Machine to revisit an earlier week.'],
  ['activity', 'Listening Studio', 'Weekly listening activity, play counts and a listening map', 'Which songs took up your week?', 'Switch between play count and listening time. A song you started often might have earned fewer minutes than one you played all the way through.'],
  ['dna', 'Wraps', 'Musical DNA showing the Explorer listening archetype and six listening patterns', 'Do you explore or repeat?', 'Open a Wrap to see your top artists and tracks for the period. Musical DNA turns those patterns into a shareable card. You decide what to share.']
];

const founder = 'Tonny Mwaniki is the founder and CEO of TuneMind, based in Nairobi, Kenya.';
const availability = () =>
  '<a class="button" href="https://play.google.com/store/apps/details?id=com.tunemind.app">Get it on Google Play</a>';

export function renderPublicWebsite() {
  return renderProductPage();
}

function paidPlan(id: keyof typeof PLAY_PLANS, name: string, price: number) {
  const plan = PLAY_PLANS[id];
  return `<article class="plan-card"><div><h3>TuneMind ${name}</h3>
    <p>From KSh ${price}/month in Kenya</p>
    <p>${plan.voice} Voice minutes and ${plan.chat} Research Chat requests per month. One For You drop per day with up to 15 songs, plus World Wildcards.</p></div></article>`;
}

function paidPlans() {
  return paidPlan('tunemind_pro', 'Pro', 249) + paidPlan('tunemind_ultra', 'Ultra', 499);
}

export function renderProductPage() {
  return page('/', 'TuneMind | Music history and listening insights for Android',
    'See your listening history across supported Android music players. Find your top songs, revisit old favourites and explore your listening patterns with TuneMind.',
    `<section class="hero"><div class="wrap"><div>
    <div class="kicker">Music intelligence for Android</div>
    <h1>One history for <em>your music.</em></h1>
    <p>You played it on Spotify. Or was it a file on your phone? TuneMind brings plays from supported Android players into one searchable history, so you can find that song again.</p>
    <div class="actions"><a class="button" href="#features">See the app ↓</a><a href="#how">How tracking works</a></div>
    <small id="download">${availability()}</small></div>
    <div class="visual"><div class="record" aria-hidden="true"></div><a href="/product/flow.jpg"><img width="702" height="1600" fetchpriority="high" src="/product/flow.jpg" alt="TuneMind Flow showing a listening streak and the time of day music was played"></a></div>
    </div></section>
    <section class="block strip" id="features"><div class="wrap"><div class="kicker">Inside the Android app</div>
    <h2>From yesterday’s plays to a year in music</h2>
    <p>These screens come from a working Android build. Open any screenshot for a closer look.</p>
    <div class="tour">${screens.map(([file, name, alt, heading, body]) => `<figure><a href="/product/${file}.jpg"><img src="/product/${file}.jpg" loading="lazy" width="702" height="1600" alt="${alt}"></a>
    <figcaption><div class="kicker">${name}</div><h3>${heading}</h3><p>${body}</p></figcaption></figure>`).join('')}</div></div></section>
    <section class="block" id="how"><div class="wrap split"><div><div class="kicker">How it works</div><h2>Keep your player. Take your history with you.</h2></div>
    <div class="story"><h3>Give TuneMind music access</h3><p>With notification access, TuneMind reads track details and playback state from Android media sessions without requiring you to connect external music accounts. Tracking works without a microphone. Some players hide details, and phone battery restrictions can cause gaps.</p>
    <h3>Save plays on your phone</h3><p>TuneMind checks playback progress and filters recognised ads and duplicate events. It stores plays locally, even offline. Signed-in accounts can sync listening events when the connection returns.</p>
    <h3>Give a favourite a break</h3><p>Fresh and Resting group tracks by recent repetition. Put a song in Dopamine Vault when you want a break and revisit it later. Your original playlist stays in your player.</p>
    <p><a href="/technology">Explore the architecture</a> · <a href="/privacy">Privacy and controls</a></p></div></div></section>
    <section class="block strip" id="ai"><div class="wrap split"><div><div class="kicker">Optional AI tools</div><h2>Ask about the music you play.</h2></div>
    <div class="story"><h3>Voice</h3><p>Tap the orb and ask TuneMind to play a song from Phone Audio. It can search by title or artist and play a matching local file in the app. External services may ask you to press play.</p>
    <h3>Research Chat</h3><p>Ask which artists you played most recently or explore a track’s background. AI answers can be wrong. Check listening counts against your history.</p>
    <h3>For You</h3><p>Choose Familiar, Balanced or Explore to change how closely daily suggestions follow your listening. Picks depend on available history and catalogue data.</p></div></div></section>
    <section class="block" id="pricing"><div class="wrap"><div class="kicker">Plans</div><h2>Your stats stay free.</h2>
    <p>Our business model is freemium. Pro and Ultra are optional AI subscriptions. Access to personal listening history does not require a paid plan.</p>
    <div class="plans"><article class="plan-card"><div><h3>Free</h3><p>History, rankings, Song Cards, Wraps, Fresh, Resting and Dopamine Vault.</p></div><span class="state">Included on Android</span></article>
    ${paidPlans()}</div>
    <p class="note">Purchase in TuneMind for Android. Google Play displays your local price. <a href="/subscribe">View subscription plans</a></p></div></section>
    <section class="block strip" id="roadmap"><div class="wrap split"><div><div class="kicker">Business information</div><h2>Built in Nairobi</h2><p>${operatorNotice}</p><p>${founder}</p></div>
    <div class="story"><h3>What’s planned</h3><p>We plan to improve background tracking across phone brands and expand playback control in third-party apps. Direct control depends on each provider’s permissions and APIs.</p>
    <p id="support"><a href="/about">About TuneMind</a> · <a href="/contact">Contact the team</a></p></div></div></section>`);
}

export const websitePages = Router();
websitePages.get(['/subscribe', '/pricing'], (_req, res) => {
  const html = page('/subscribe', 'TuneMind plans and subscriptions',
    'Compare Free, Pro and Ultra and learn how to subscribe in TuneMind for Android.',
    `<section class="block wrap"><h1>TuneMind subscriptions</h1>
      <p>Listening history, rankings, Song Cards, Wraps, Time Machine and the Vault stay free.</p>
      <div class="plans">${paidPlans()}</div>
      <h2>How do I subscribe?</h2><p>Install TuneMind for Android, sign in and open TuneMind Premium. Google Play displays your local price and confirms the purchase inside the app. Availability and prices vary by country.</p>
      <p><a class="button" href="https://play.google.com/store/apps/details?id=com.tunemind.app">View TuneMind on Google Play</a></p>
      <h2>How do I manage my subscription?</h2><p>Plans renew monthly unless you cancel. View your renewal or cancel in Google Play. You can restore access inside TuneMind.</p>
      <p><a href="https://play.google.com/store/account/subscriptions?package=com.tunemind.app">Manage subscriptions in Google Play</a> · <a href="/refund-policy">Refunds and billing support</a></p>
      <p>For help with an earlier website payment, contact ${email} with your order reference.</p>
    </section>`);
  const token = process.env.POSTHOG_PROJECT_TOKEN;
  if (process.env.RENDER === 'true' && process.env.POSTHOG_ENVIRONMENT === 'production' && token && /^phc_[\w-]+$/.test(token)) {
    const currentCsp = String(res.getHeader('Content-Security-Policy') || "default-src 'self'");
    const nextCsp = currentCsp.includes('connect-src ')
      ? currentCsp.replace('connect-src ', 'connect-src https://us.i.posthog.com ')
      : `${currentCsp}; connect-src 'self' https://us.i.posthog.com`;
    res.setHeader('Content-Security-Policy', nextCsp);
    res.type('html').send(html.replace('</footer>', `<div class="wrap"><label><input type="checkbox" id="tm-analytics"> Allow optional PostHog analytics (US) for page visits and campaign links on this browser</label></div></footer><script src="/subscribe/usage.js?build=9413388" data-project="${token}" data-route="/subscribe"></script>`));
  } else res.type('html').send(html);
});
websitePages.get('/subscribe/usage.js', (_req,res) => {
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

function article(url: string, title: string, summary: string, heading: string, body: () => string) {
  websitePages.get(url, (_, res) => res.type('html').send(page(url, title + ' | TuneMind', summary,
    `<article class="wrap story reading"><div class="kicker">TuneMind</div><h1>${heading}</h1><p>${summary}</p>${body()}</article>`)));
}
article('/about', 'About Tunemind Technologies', operatorNotice, 'About TuneMind', () => `
<h2>Business information</h2><p>${founder} For business enquiries, email ${email}.</p>
<h2>Why we built it</h2><p>Switching from a streaming app to a downloaded track splits your listening history. We build an Android companion for listeners who want to look back across those boundaries and decide what to play next.</p>
<h2>Where we are</h2><p>${availability()}</p><p>The current Android build includes cross-player history, Listening Studio, Wraps and optional AI tools. Wider third-party playback control is planned. Provider names describe compatibility and imply no partnership.</p>
<h2>How we fund development</h2><p>Our <a href="/#pricing">freemium model</a> keeps listening statistics free. Pro and Ultra offer monthly allowances for optional AI features.</p><p><a href="/contact">Contact Tunemind Technologies</a></p>`);
article('/technology', 'TuneMind technology', 'Follow a song from an Android media session to a personal listening report.', 'How TuneMind works', () => `
<h2>On the phone</h2><p>Our Android app uses Kotlin and Jetpack Compose. With notification access, a notification listener connects to Android’s MediaSessionManager. Playback callbacks provide the title, artist, state and position when the player exposes them.</p>
<h2>From callbacks to a play</h2><p>One song can send many updates. The recorder checks progress, filters recognised advertising and merges duplicates. A normal track qualifies after 15 seconds of observed listening. Short tracks can qualify earlier. Room stores play history and a queue of events in SQLite.</p>
<h2>Background reliability</h2><p>TuneMind observes supported playback activity on Android through media sessions and Notification Access without requiring external music account connections. WorkManager schedules health checks and sync retries, the listener can reconnect after a process restart, and Listening Health shows recent checks and interruptions. Background restrictions, blocked autostart, or system interruptions can still cause missing listening records, and previously missed plays may not be recoverable.</p>
<h2>Account sync</h2><p>When connected, Android sends queued observations to a TypeScript and Express API hosted on Render. The API verifies the signed-in account using Supabase Auth and stores account data in PostgreSQL through Supabase. Acknowledgements tell the phone which events were accepted.</p>
<h2>Optional intelligence</h2><p>For You ranks tracks using listening signals and available catalogue information. Research Chat uses a model service such as Gemini. Voice streams audio through a server-side WebSocket relay to PyAI Omni. Local file search and playback run on the phone.</p>
<p><a href="/privacy">What information is shared?</a> · <a href="/#features">See Android screenshots</a></p>`);
article('/contact', 'Contact Tunemind Technologies', operatorNotice, 'Contact TuneMind', () => `
<p>Need quick help with TuneMind? Start a conversation with TuneMind Support using the button below or the support launcher in the corner, or email us at</p><p class="mail">${email}</p><div class="actions support-actions"><button type="button" class="button" data-open-support>Chat with TuneMind Support</button></div><script>${supportLauncherScript}</script><h2>Missing a song?</h2><p>Include your phone model, Android version, player and approximate time. You can check the last recorded play in Listening Health. Leave out passwords, payment PINs and private listening history.</p>
<h2>Account and billing help</h2><p>For account requests, write from your registered email. For billing, include only the order reference. See <a href="/delete-account">account deletion</a>, <a href="/privacy">privacy</a> or <a href="/refund-policy">refunds</a>.</p>
<h2>Business information</h2><p>${founder} <a href="/about">About TuneMind</a>.</p>`);
