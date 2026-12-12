const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const fs = require('node:fs/promises');
const path = require('node:path');
const express = require('express');
const { WebSocket } = require('ws');
const { createApp } = require('../src/app.ts');

const directory = require('node:fs').mkdtempSync(path.join(require('node:os').tmpdir(), 'tunemind-layout-'));
process.chdir(directory);
const mock = express();
mock.use(express.json());
let actualEnabled = false;
let payState = 'pending';
let orderSubmissions = 0;
mock.get('/api/v1/checkout/config', (_req, res) => res.json({
  enabled: actualEnabled, authUrl: base, publicKey: 'fixture-anon'
}));
mock.get('/api/v1/checkout/plans', (_req, res) => res.json({
  enabled: true, plans: [{ tier: 'PRO', amountKes: 10 }, { tier: 'ULTRA', amountKes: 20 }]
}));
mock.post('/auth/v1/otp', (req, res) => res.status(req.body.email.startsWith('known') ? 200 : 422).json({}));
mock.get('/api/v1/checkout/orders/open', (_req, res) => res.json({ order: null }));
mock.post('/api/v1/checkout/orders', (_req, res) => {
  orderSubmissions++;
  res.json({ order: { id: 'fixture', state: payState } });
});
mock.get('/api/v1/checkout/orders/fixture', (_req, res) => res.json({ order: { id: 'fixture', state: payState } }));
mock.use(createApp());
const server = mock.listen(0, '127.0.0.1');
let base;
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));

function luminance(rgb) {
  const channels = rgb.match(/[\d.]+/g).slice(0, 3).map(value => {
    const channel = Number(value) / 255;
    return channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
}

async function until(fn) {
  for (let attempts = 0; attempts < 60; attempts++) {
    try {
      const found = await fn();
      if (found) return found;
    } catch { /* retry until ready */ }
    await delay(150);
  }
  throw new Error('Timed out waiting for the browser fixture');
}

async function main() {
  await new Promise((resolve, reject) => server.once('listening', resolve).once('error', reject));
  base = 'http://127.0.0.1:' + server.address().port;
  const profile = path.join(directory, 'chrome-' + process.pid);
  const chrome = spawn(process.env.CHROME_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe', [
    '--headless=new', '--disable-gpu', '--disable-background-networking', '--no-first-run', '--no-default-browser-check',
    '--remote-debugging-port=0', '--user-data-dir=' + profile, 'about:blank'
  ], { windowsHide: true, stdio: 'ignore' });
  try {
    const port = await until(async () => (await fs.readFile(path.join(profile, 'DevToolsActivePort'), 'utf8')).split('\n')[0]);
    const tabs = await fetch('http://127.0.0.1:' + port + '/json/list').then(r => r.json());
    const ws = new WebSocket(tabs.find(tab => tab.type === 'page').webSocketDebuggerUrl);
    await new Promise((resolve, reject) => ws.once('open', resolve).once('error', reject));
    let sequence = 0;
    const pending = new Map();
    ws.on('message', message => {
      const { id, result, error } = JSON.parse(message.toString());
      if (pending.has(id)) {
        const respond = pending.get(id);
        pending.delete(id);
        respond(error ? Promise.reject(new Error(error.message)) : result);
      }
    });
    const call = (method, params = {}) => new Promise(resolve => {
      pending.set(++sequence, resolve);
      ws.send(JSON.stringify({ id: sequence, method, params }));
    });
    const js = async expression => (await call('Runtime.evaluate', { expression, returnByValue: true })).result.value;
    const visit = async (url, heading) => {
      await call('Page.navigate', { url: base + url });
      await until(async () => await js(`document.readyState === 'complete' && document.querySelector('h1')?.textContent === ${JSON.stringify(heading)}`));
    };
    const status = text => until(async () => await js(`document.querySelector('[role=status]')?.textContent.includes(${JSON.stringify(text)})`));
    const checkContrast = async (label, foreground, background = foreground) => {
      const [ink, surface] = await js(`[
        getComputedStyle(document.querySelector(${JSON.stringify(foreground)})).color,
        getComputedStyle(document.querySelector(${JSON.stringify(background)})).backgroundColor
      ]`);
      const values = [ink, surface].map(luminance);
      const ratio = (Math.max(...values) + 0.05) / (Math.min(...values) + 0.05);
      assert(ratio >= 4.5, `${label} has insufficient text contrast (${ratio.toFixed(2)}:1)`);
      console.log(`${label} text contrast: ${ratio.toFixed(2)}:1`);
    };
    await call('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'reduce' }] });
    for (const width of [320, 390, 768, 1440]) {
      await call('Emulation.setDeviceMetricsOverride', { width, height: 950, deviceScaleFactor: 1, mobile: false });
      await visit('/', 'Music that understands you');
      const home = await js(`({
        horizontalOverflow: document.documentElement.scrollWidth > innerWidth,
        primary: document.querySelectorAll('.hero .button:not(.secondary)').length,
        target: document.querySelector('.hero .button').getBoundingClientRect().height,
        animation: getComputedStyle(document.querySelector('.meters i')).animationName,
        hasSkip: Boolean(document.querySelector('.skip[href="#main"]'))
      })`);
      assert.deepEqual({ ...home, target: home.target >= 44 }, {
        horizontalOverflow: false, primary: 1, target: true, animation: 'none', hasSkip: true
      });
      await visit('/subscribe', 'Subscriptions');
      await status('not yet available');
      await js("document.documentElement.style.fontSize='200%'; document.querySelector('#status').textContent='أغنية🎵É'.repeat(150)");
      assert.equal(await js('document.documentElement.scrollWidth <= innerWidth'), true);
      console.log('Responsive home and closed checkout passed at ' + width + 'px');
    }
    await call('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 1, mobile: false });
    actualEnabled = true;
    await visit('/subscribe?fixture=otp', 'Subscriptions');
    await status('Sign in with the same account');
    await checkContrast('Checkout sign-in status', '#status', '.checkout-panel');
    await checkContrast('Checkout email input', '#email');
    await checkContrast('Checkout sign-in button', '#sign-in button');
    for (const email of ['unknown@example.invalid', 'known@example.invalid']) {
      await js(`document.querySelector('#email').value = ${JSON.stringify(email)}; document.querySelector('#sign-in').requestSubmit()`);
      await status('If the address belongs to a TuneMind account');
    }
    await visit('/subscribe?fixture=order&tier=ULTRA#access_token=fixture', 'Subscriptions');
    await status('renew manually');
    assert.equal(await js("document.querySelector('#plan').value"), 'ULTRA');
    await call('Network.enable');
    await call('Network.emulateNetworkConditions', { offline: true, latency: 0, downloadThroughput: 0, uploadThroughput: 0 });
    await js("document.querySelector('#phone').value='0712345678'; document.querySelector('#order').requestSubmit()");
    await status('Request unconfirmed');
    const retryId = await js("sessionStorage.getItem('tunemind_checkout_request')");
    assert(retryId);
    await call('Network.emulateNetworkConditions', { offline: false, latency: 250, downloadThroughput: 100000, uploadThroughput: 100000 });
    assert.equal(await js(`location.hash === '' && Boolean(document.querySelector('label[for="phone"]')) && document.querySelector('[role=status]').getAttribute('aria-atomic') === 'true'`), true);
    await js(`document.querySelector('#phone').value='0712345678'; document.querySelector('#order button').focus(); document.querySelector('#order').requestSubmit(); document.querySelector('#order').requestSubmit()`);
    await status('Waiting for M-Pesa'); assert.equal(await js("sessionStorage.getItem('tunemind_checkout_request')"), retryId);
    assert.equal(await js("document.querySelector('#status').dataset.state"), undefined);
    assert.equal(orderSubmissions, 1);
    await visit('/', 'Music that understands you');
    await js('history.back()');
    await until(async () => await js("location.pathname === '/subscribe' && !!document.querySelector('#status')"));
    assert.equal(await js("sessionStorage.getItem('tunemind_order')"), 'fixture');
    await visit('/subscribe?fixture=return#access_token=fixture', 'Subscriptions');
    await status('Waiting for M-Pesa');
    assert.equal(orderSubmissions, 1);
    payState = 'paid';
    await js("document.querySelector('#check').click()");
    await status('Payment verified');
    await checkContrast('Verified payment status', '#status');
    assert.equal(await js("document.querySelector('#status').dataset.state"), 'verified');
    assert.equal(await js("getComputedStyle(document.querySelector('#status')).animationName"), 'none');
    await call('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-reduced-motion', value: 'no-preference' }] });
    assert.equal(await js("getComputedStyle(document.querySelector('#status')).animationName"), 'verified-settlement');
    await js("document.querySelector('#renew').click()");
    await status('Confirm your plan');
    assert.equal(await js("document.activeElement.id"), 'plan');
    payState = 'failed';
    await js(`document.querySelector('#phone').value='0712345678'; document.querySelector('#order').requestSubmit()`);
    await status('Payment did not complete');
    await checkContrast('Failed payment status', '#status', '.checkout-panel');
    assert.equal(await js("document.querySelector('#order').hidden"), false);
    const { nodes } = await call('Accessibility.getFullAXTree');
    assert(nodes.some(node => node.role?.value === 'status'));
    assert(nodes.some(node => node.name?.value === 'Kenyan M-Pesa number'));
    console.log('Mock OTP, pending, verified, renewal, failure, focus and accessibility tree passed');
    ws.close();
  } finally {
    chrome.kill();
    server.close();
  }
}
main().catch(error => { console.error(error); process.exitCode = 1; server.closeAllConnections(); });
