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
*{box-sizing:border-box}html{color-scheme:dark;scroll-behavior:smooth}body{margin:0;background:#120c0b;color:#f9eee4;font:16px/1.65 "Segoe UI",system-ui,sans-serif}
a{color:#ffb17b;text-underline-offset:.23em}a:focus-visible,summary:focus-visible{outline:2px solid #ffb17b;outline-offset:5px}h1,h2,h3,p{margin:0}h1,h2,h3{line-height:1.1;letter-spacing:-.04em}h1{font-size:clamp(3.3rem,7.7vw,7.9rem);font-weight:750;max-width:12ch}h2{font-size:clamp(2.2rem,5vw,4rem)}h3{font-size:1.4rem}p{color:#d8c3b6;max-width:65ch}h2+p,h3+p{margin-top:1rem}
.wrap{width:min(1180px,calc(100% - 3rem));margin:auto}.skip{position:absolute;left:1rem;top:-8rem}.skip:focus{top:1rem;background:#120c0b;z-index:4;padding:.5rem 1rem}
header{border-bottom:1px solid #3d2a23}header .wrap,footer .wrap,nav,.actions{display:flex;align-items:center;gap:1.25rem;flex-wrap:wrap}header .wrap{padding:1.25rem 0;justify-content:space-between}nav a,footer a,.brand{text-decoration:none}nav a,footer a{color:#ecd8cb}.brand{color:#fff0df;font-size:1.35rem;font-weight:750;letter-spacing:-.04em}.brand::before{content:"";display:inline-block;width:.7rem;height:.7rem;background:#f98c53;border-radius:50%;margin-right:.6rem;box-shadow:0 0 15px #bb5625}
.hero{overflow:hidden;background:radial-gradient(ellipse at 76% 38%,#512617 0%,transparent 51%)}.hero .wrap{min-height:590px;display:grid;grid-template-columns:1.23fr 1fr;align-items:center;gap:1.5rem;padding:5.5rem 0}.hero p{font-size:1.2rem;margin:1.6rem 0 1.9rem;max-width:34ch}.button{display:inline-block;border-radius:2rem;padding:.7rem 1.25rem;background:#ffb17b;color:#251107;font-weight:700;text-decoration:none}.secondary{background:transparent;color:#ffe3d1;border:1px solid #775044}.visual{position:relative;aspect-ratio:1;background:radial-gradient(circle at 35% 25%,#90462733,transparent 60%);display:grid;place-items:center;isolation:isolate}.record{position:absolute;width:98%;aspect-ratio:1;border-radius:50%;border:1px solid #c76f4979;background:repeating-radial-gradient(circle,transparent 0px 10px,#ff956a38 11px 12px,transparent 13px 16px),radial-gradient(circle at 65% 60%,#e87b34 0%,#632d1f 27%,#231411 58%,#150e0d 82%);box-shadow:0 0 70px #eb61262e,inset 0 0 45px #100907;transform:rotate(-24deg) scaleY(.79)}.record::after{content:"";position:absolute;inset:43%;border-radius:50%;background:#180d0a;border:1px solid #ffaf73;box-shadow:0 0 18px #ff9965}.meters{z-index:1;height:30%;display:flex;align-items:center;gap:clamp(3px,.8vw,10px)}.meters i{width:clamp(3px,.6vw,7px);height:var(--size);background:#ffd5b4;border-radius:2rem;box-shadow:0 0 13px #ff9064;animation:pulse 3s ease-in-out infinite alternate;animation-delay:var(--delay)}@keyframes pulse{to{transform:scaleY(.58);opacity:.63}}
section.block{padding:5rem 0;border-top:1px solid #3d2a23}.strip{background:#1c1210}.steps,.grid,.plans{margin-top:2.25rem;display:grid;gap:1rem}.steps{grid-template-columns:repeat(5,1fr);padding:0;list-style:none;counter-reset:steps}.steps li,.grid article,.plans article{background:#231714;border:1px solid #50362a;border-radius:1.15rem;padding:1.3rem}.steps li::before{counter-increment:steps;content:"0" counter(steps);color:#ffb17b;display:block;font-size:.85rem;margin-bottom:.6rem}.grid{grid-template-columns:repeat(3,1fr)}.plans{grid-template-columns:repeat(3,1fr)}.plans article:nth-child(2){border-color:#c37951;background:#302017}.state{display:inline-block;margin-top:1.1rem;color:#ffbc92;font-weight:650}details{border-bottom:1px solid #50362a;padding:1rem 0}summary{cursor:pointer;color:#f9eee4;font-weight:650}details p{padding:.6rem 0}footer{padding:2rem 0;border-top:1px solid #3d2a23}footer .wrap{justify-content:space-between}
@media(max-width:830px){.hero .wrap{grid-template-columns:1fr;padding:3.3rem 0;gap:0}.visual{width:min(100%,390px);margin:auto}.grid,.steps{grid-template-columns:repeat(2,1fr)}}
@media(max-width:540px){.wrap{width:calc(100% - 2rem)}.grid,.plans{grid-template-columns:1fr}section.block{padding:3.2rem 0}header .wrap,nav{gap:.85rem}nav{font-size:.9rem}}
@media(prefers-reduced-motion:reduce){html{scroll-behavior:auto}.meters i{animation:none}}
.meters i{animation-duration:2s;animation-iteration-count:2}.steps li:before{display:none}
.checkout{max-width:650px}.checkout form:not([hidden]){display:grid;gap:.6rem;margin:1rem 0 1.5rem;max-width:32rem}.checkout input,.checkout select{min-height:44px;padding:.5rem .8rem;border:1px solid #906250;border-radius:.6rem;background:#261814;color:#f9eee4;font:inherit}.checkout button{cursor:pointer;border:0;font:inherit;font-weight:700}.checkout button.secondary{border:1px solid #906250}.checkout button:disabled{opacity:.7;cursor:wait}.checkout :is(input,select,button):focus-visible{outline:2px solid #ffb17b;outline-offset:4px}.checkout [role=status]{margin:1rem 0}.checkout p:last-child{margin-top:1.25rem}
`;

export function renderPublicWebsite(): string {
  const playUrl = process.env.TUNEMIND_PLAY_PRODUCTION_CONFIRMED === 'true'
    ? 'https://play.google.com/store/apps/details?id=com.tunemind.app' : null;
  const checkoutOpen = process.env.TUNEMIND_PAYHERO_MODE === 'live' && publicCheckoutConfig().enabled;
  const planAction = checkoutOpen
    ? '<a class="state" href="/subscribe">See KES prices and subscribe</a>'
    : '<span class="state">Subscriptions are not yet available</span>';
  return `<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>TuneMind — Music that understands you</title>
<meta name="description" content="Bring your listening across supported Android players together with TuneMind. Explore your listening history, music discoveries and personal stats.">
<meta property="og:title" content="TuneMind — Music that understands you"><meta property="og:description" content="Your listening history, discoveries and personal music intelligence in one place."><meta property="og:type" content="website"><meta property="og:url" content="https://tunemind.co/"><meta name="theme-color" content="#120c0b"><link rel="canonical" href="https://tunemind.co/"><link rel="stylesheet" href="/launch.css"></head>
<body><a class="skip" href="#main">Skip to content</a>
<header><div class="wrap"><a class="brand" href="/">TuneMind</a><nav aria-label="Main"><a href="#how">How it works</a><a href="#features">Features</a><a href="#ai">TuneMind AI</a><a href="#pricing">Pricing</a><a href="#support">Support</a></nav></div></header>
<main id="main"><section class="hero"><div class="wrap"><div><h1>Music that understands you.</h1><p>Your music lives across different players. TuneMind brings your listening together so you can remember what you loved and discover where to go next.</p><div class="actions"><a class="button" href="${playUrl || '#features'}">${playUrl ? 'Get it on Google Play' : 'Explore TuneMind'}</a><a class="button secondary" href="#how">How it works</a></div></div>
<div class="visual" aria-hidden="true"><div class="record"></div><div class="meters">${[16,30,48,22,57,85,63,96,79,45,68,38,57,23,39,14].map((size, i) => `<i style="--size:${size}%;--delay:-${i * .13}s"></i>`).join('')}</div></div></div></section>
<section class="block strip" id="how"><div class="wrap"><h2>From listening to insight</h2><p>Keep using your preferred player. TuneMind observes playback from supported Android apps with your permission and uses those observations to build your listening history. Music plays through your chosen player or supported local audio.</p><ol class="steps"><li>Your music players</li><li>Playback observations</li><li>Personal music memory</li><li>Listening patterns</li><li>Optional TuneMind AI</li></ol></div></section>
<section class="block" id="features"><div class="wrap"><h2>Your listening life</h2><p>Your history and core music intelligence are part of TuneMind Free.</p><div class="grid">${features.map(([name, desc]) => `<article><h3>${name}</h3><p>${desc}</p></article>`).join('')}</div></div></section>
<section class="block strip" id="ai"><div class="wrap"><h2>TuneMind AI</h2><p>Three optional AI features, included in both paid plans when subscriptions open.</p><div class="grid"><article><h3>Autonomous AI Voice</h3><p>Talk through a saved listening journey and play matching audio files on your phone hands-free.</p></article><article><h3>Music Research Chat</h3><p>Investigate a half-remembered song, trace music connections, or turn your findings into a listening journey.</p></article><article><h3>For You</h3><p>Explore daily song picks across Familiar, Balanced and Explore, and reveal a chart pair in Wildcard.</p></article></div></div></section>
<section class="block" id="pricing"><div class="wrap"><h2>Plans</h2><div class="plans"><article><h3>Free</h3><p>Your listening history, stats, stories, music memory and core discovery tools.</p></article><article><h3>Pro</h3><p>Voice, Music Research Chat and For You for everyday use.</p>${planAction}</article><article><h3>Ultra</h3><p>The same three AI features with higher usage capacity.</p>${planAction}</article></div></div></section>
<section class="block strip" id="download"><div class="wrap"><h2>TuneMind for Android</h2>${playUrl ? `<p><a class="button" href="${playUrl}">Get it on Google Play</a></p>` : '<p>Closed testing is complete. The public Google Play listing is pending confirmation.</p>'}</div></section>
<section class="block" id="support"><div class="wrap"><h2>Support</h2><p>Email <a href="mailto:support@tunemind.co">support@tunemind.co</a> for help.</p><details><summary>Will TuneMind replace my music player?</summary><p>Keep listening in your preferred player. Playback control and detection depend on the player and your Android permissions.</p></details><details><summary>How do subscriptions and payments work?</summary><p>${checkoutOpen ? 'Kenyan subscriptions use M-Pesa and renew when you authorise a new payment.' : 'Subscriptions are currently closed.'} For billing help, contact support with your order reference.</p></details><details><summary>How do I manage my account and listening data?</summary><p>Use your TuneMind account on Android. See our <a href="/privacy">Privacy Policy</a> or visit <a href="/delete-account">Delete your account</a>.</p></details></div></section></main>
<footer><div class="wrap"><a class="brand" href="/">TuneMind</a><nav aria-label="Legal"><a href="/privacy">Privacy</a><a href="/terms">Terms</a><a href="/delete-account">Delete account</a><a href="#support">Support</a></nav></div></footer>
</body></html>`;
}

router.get('/launch.css', (_req, res) => {
  res.type('css').set('Cache-Control', 'public, max-age=300').send(style);
});

router.get('/subscribe', (_req, res) => {
  const config = publicCheckoutConfig();
  res.set('Content-Security-Policy', `default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'${config.enabled ? ' ' + config.authUrl : ''}; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`);
  res.set('Cache-Control', 'private, no-store').set('Referrer-Policy', 'no-referrer').type('html').send(`<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex"><title>Subscriptions — TuneMind</title><link rel="stylesheet" href="/launch.css"></head>
<body><header><div class="wrap"><a class="brand" href="/">TuneMind</a></div></header>
<main class="wrap checkout"><section class="block"><h1>Subscriptions</h1>
<p id="status" role="status" aria-live="polite">Checking availability…</p>
<form id="sign-in" hidden><p><label for="email">TuneMind account email</label></p><input id="email" type="email" autocomplete="email" required><button class="button">Send sign-in link</button></form>
<form id="order" hidden><p><label for="plan">Plan</label></p><select id="plan" required></select>
<p><label for="phone">Kenyan M-Pesa number</label></p><input id="phone" type="tel" autocomplete="tel" required><button class="button">Send M-Pesa prompt</button></form>
<button class="button secondary" id="check" hidden>Check payment</button>
<button class="button secondary" id="renew" hidden>Renew</button>
<p><a href="/#support">Contact support</a></p></section></main><script src="/checkout.js" defer></script></body></html>`);
});

router.get('/checkout.js', (_req, res) => {
  res.type('application/javascript').set('Cache-Control', 'no-store').send(`
const status = document.querySelector('#status');
const signIn = document.querySelector('#sign-in');
const orderForm = document.querySelector('#order');
const check = document.querySelector('#check');
const renew = document.querySelector('#renew');
const fragment = new URLSearchParams(location.hash.slice(1));
const token = fragment.get('access_token');
if (location.hash) history.replaceState(null, '', '/subscribe');
let orderId = sessionStorage.getItem('tunemind_order');
let requestId = sessionStorage.getItem('tunemind_checkout_request');
let config;
let checks = 0;
let busy = false;
const orderButton = orderForm.querySelector('button');
const planField = document.querySelector('#plan');

async function api(path, body) {
  const response = await fetch('/api/v1/checkout/' + path, {
    headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
    ...(body ? { method: 'POST', body: JSON.stringify(body) } : {})
  });
  return response.json();
}

function showOrder(order) {
  orderId = order.id;
  sessionStorage.setItem('tunemind_order', orderId);
  orderForm.hidden = true;
  const waiting = ['pending', 'dispatching'].includes(order.state);
  check.hidden = !waiting;
  renew.hidden = order.state !== 'paid';
  if (order.state === 'paid') status.textContent = 'Payment verified. Open TuneMind on Android using the same account.';
  else if (order.state === 'failed') {
    status.textContent = 'Payment did not complete. You can submit a new request.';
    resetOrder();
  } else if (waiting) {
    status.textContent = 'Waiting for M-Pesa confirmation.';
    if (++checks < 20) setTimeout(refreshOrder, 15000);
  } else status.textContent = 'Payment needs reconciliation. Contact support with order ' + order.id + '.';
}

function resetOrder() {
  sessionStorage.removeItem('tunemind_order');
  sessionStorage.removeItem('tunemind_checkout_request');
  orderId = requestId = null;
  checks = 0;
  renew.hidden = check.hidden = true;
  orderForm.hidden = false;
}

renew.addEventListener('click', () => {
  status.textContent = 'Confirm your plan and phone number to renew for another month.';
  resetOrder();
});

async function refreshOrder() {
  if (!orderId || busy) return;
  busy = true;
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
  } finally { busy = false; }
}
check.addEventListener('click', refreshOrder);

signIn.addEventListener('submit', async event => {
  event.preventDefault();
  try {
    const url = new URL(config.authUrl + '/auth/v1/otp');
    url.searchParams.set('redirect_to', location.origin + '/subscribe');
    const response = await fetch(url, {
      method: 'POST', headers: { apikey: config.publicKey, 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: document.querySelector('#email').value, create_user: false })
    });
    status.textContent = response.ok ? 'Check your email for a sign-in link.' : 'Could not send a sign-in link. Check the email used in TuneMind.';
  } catch { status.textContent = 'Sign-in is temporarily unavailable.'; }
});

orderForm.addEventListener('submit', async event => {
  event.preventDefault();
  if (busy) return;
  busy = orderButton.disabled = true;
  requestId ||= crypto.randomUUID();
  sessionStorage.setItem('tunemind_checkout_request', requestId);
  try {
    const result = await api('orders', { tier: planField.value, phone: document.querySelector('#phone').value, requestId });
    document.querySelector('#phone').value = '';
    if (result.order) showOrder(result.order);
    else status.textContent = result.error || 'Checkout is temporarily unavailable.';
  } catch { status.textContent = 'Request unconfirmed. Retrying will check the same order.'; }
  finally { busy = orderButton.disabled = false; }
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
    const result = await api('plans');
    if (!result.enabled) { status.textContent = 'Checkout is unavailable for this account or session.'; return; }
    for (const plan of result.plans) {
      const option = document.createElement('option');
      option.value = plan.tier;
      option.textContent = 'TuneMind ' + (plan.tier === 'PRO' ? 'Pro' : 'Ultra') + ' — KSh ' + plan.amountKes;
      planField.append(option);
    }
    if (orderId) await refreshOrder();
    else {
      const open = await api('orders/open');
      if (open.order) showOrder(open.order);
      else if (open.error) status.textContent = open.error;
      else { status.textContent = 'M-Pesa payments renew manually each month.'; orderForm.hidden = false; }
    }
  } catch { status.textContent = 'Checkout is temporarily unavailable.'; }
}
initialize();
`);
});

export default router;
