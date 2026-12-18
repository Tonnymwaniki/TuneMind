import { Router } from 'express';
import { publicCheckoutConfig } from './checkout';

import { websitePages, websitePlans, operatorNotice, organization } from './websitePages';

const router = Router();
export { renderPublicWebsite } from './websitePages';
router.use(websitePages);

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
section.block{padding:var(--space-section) 0}
.strip{background:var(--bg-band)}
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
footer small{margin-top:1.25rem;color:var(--text-secondary);line-height:1.7;overflow-wrap:anywhere}
footer small a{text-decoration:underline;font-size:inherit}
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
.kicker{font-size:.78rem;letter-spacing:.14em;text-transform:uppercase;color:var(--accent);font-weight:700;margin-bottom:1rem}
h1 em{font-family:Georgia,serif;font-weight:400;color:var(--accent)}
.hero small{display:block;max-width:50ch;margin-top:1.6rem;color:var(--text-muted);font-size:.91rem}
.hero .wrap{padding-block:3.6rem}
.visual{aspect-ratio:auto;max-width:100%}
.visual .record{width:116%;transform:rotate(-20deg) scaleY(.88)}
.visual a,.tour a{display:block;position:relative;width:min(100%,245px);border-radius:1.6rem;box-shadow:0 22px 48px #090504a6,0 0 0 1px #ffbb8555;overflow:hidden}
.visual img,.tour img{width:100%;height:auto;display:block}
.tour{display:grid;grid-template-columns:repeat(3,1fr);gap:3rem;margin-top:3.25rem}
figure{margin:0;min-width:0}.tour a{margin:auto;width:min(100%,218px)}figcaption{margin-top:2.5rem}figcaption p,.story p{line-height:1.7}
.split{display:grid;grid-template-columns:1fr 1.25fr;gap:clamp(2rem,7vw,7rem)}
.story p+p{margin-top:1rem}.story p+h3,.reading h2{margin-top:2rem}
.reading{max-width:730px;padding-block:var(--space-section)}
.reading h1{font-size:clamp(2.5rem,6vw,4.3rem);max-width:17ch;margin-bottom:1.5rem}
.reading h2{font-size:1.5rem;max-width:none}.reading p{font-size:1.1rem}
.reading .mail{font-size:clamp(1.15rem,5vw,2rem)}.note{margin-top:1.5rem}
@media(max-width:900px){.hero .wrap{grid-template-columns:1.12fr 1fr;gap:1.5rem;min-height:0}.visual a{width:min(80%,210px)}.tour{gap:1.6rem}}
@media(max-width:720px){.hero .wrap,.split,.plans{grid-template-columns:1fr}.hero .wrap{padding:2.6rem 0;gap:2.5rem}.hero h1{font-size:clamp(2.5rem,12vw,4rem)}.visual .record{width:min(130%,470px)}
header .wrap{gap:.75rem}header nav{gap:.3rem 1.1rem}nav a{display:inline-flex;align-items:center;min-height:38px}
.tour{grid-template-columns:1fr;gap:2.8rem}.tour figure{display:flex;flex-direction:column-reverse;gap:1.6rem}.tour figcaption{margin:0}.tour a{width:min(82%,235px)}
.hero .actions{gap:1rem}.hero p{font-size:1.02rem}.story p,.reading p{font-size:1rem}}
@media(max-width:540px){.wrap{width:calc(100% - 2.4rem)}.tier-compare{grid-template-columns:1fr}section.block{padding:3rem 0}nav a{font-size:.88rem}.checkout-panel,.checkout-benefits{padding:1.25rem}}
@media(prefers-reduced-motion:reduce){html{scroll-behavior:auto}a,.button{transition:none}.button:hover,.button:active:not(:disabled){transform:none}}
`;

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
  const plans = websitePlans();
  res.set('Content-Security-Policy', `default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'${config.enabled ? ' ' + config.authUrl : ''}; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`);
  res.set('Cache-Control', 'private, no-store').set('Referrer-Policy', 'no-referrer').type('html').send(`<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<link rel="canonical" href="https://tunemind.co/subscribe"><script type="application/ld+json">${organization}</script>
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
  <p>Open TuneMind on Android with the same account to use Voice, Music Research Chat and For You.</p>
</div></div>
<section class="checkout-benefits" aria-label="Included in TuneMind Pro and Ultra">
  <h2>Pro and Ultra</h2>
  <p>Both plans cover Voice, Music Research Chat and For You. External playback depends on your player. Your listening history and stats stay free.</p>
  ${plans ? `<div class="tier-compare">${(['PRO','ULTRA'] as const).map(tier => `<div class="tier-pill"><strong>${tier} · KSh ${plans[tier].amountKes}/month</strong><span>${plans[tier].allowance.monthlyVoiceMinutesLimit} voice minutes · ${plans[tier].allowance.monthlyAgentLimit} chat requests · ${plans[tier].allowance.monthlyForYouLimit} For You drops per month</span></div>`).join('')}</div>` : ''}
</section>
<p class="support-link">${operatorNotice} <a href="/about">Business information</a> · <a href="/contact">Contact support</a></p></section></main><script src="/checkout.js" defer></script></body></html>`);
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
