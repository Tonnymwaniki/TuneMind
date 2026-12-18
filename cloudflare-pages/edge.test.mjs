import { test } from 'node:test';
import assert from 'node:assert/strict';
import worker from './edge.mjs';
const origin = 'https://tunemind.co';
const env = { PAGES_ORIGIN: 'https://example-site.pages.dev' };
test('only static documents use Pages and no client data crosses origins', async t => {
  const mock = t.mock.method(globalThis, 'fetch', async () => new Response('site', {
    headers: {'Content-Type':'text/html', 'X-Robots-Tag':'noindex', 'Set-Cookie':'a=b'}
  }));
  const response = await worker.fetch(new Request(origin+'/about?ref=private', {
    headers: {Authorization:'Bearer example',Cookie:'session=example'}
  }), env);
  assert.deepEqual(mock.mock.calls[0].arguments, [env.PAGES_ORIGIN+'/about',{method:'GET',redirect:'manual'}]);
  assert.equal(response.headers.get('X-Robots-Tag'),null);
  assert.equal(response.headers.get('Set-Cookie'),null);
  assert.equal(await response.text(),'site');
});
test('Render receives original requests for apps, checkout, shares, JSON and upgrades', async t => {
  const mock = t.mock.method(globalThis,'fetch', async () => new Response('origin'));
  for (const route of ['/api/v1/events','/ws/pyai-omni','/subscribe?tier=PRO','/checkout.js',
    '/api/v1/checkout/payhero/callback/example','/w/example','/s/example','/.well-known/assetlinks.json',
    '/health','/unknown','/waitlist','/','/privacy']) {
    const req = new Request(origin+route, route === '/' ? {headers:{Accept:'application/json'}} :
      route === '/privacy' ? {method:'POST',body:'data'} : route.startsWith('/ws/') ? {headers:{Upgrade:'websocket'}} : {});
    await worker.fetch(req,env);
    assert.equal(mock.mock.calls.at(-1).arguments[0],req);
  }
});
test('fall back to the existing origin when Pages fails', async t => {
  const req = new Request(origin+'/');
  t.mock.method(globalThis,'fetch',async input => input === req ? new Response('origin') : new Response(null,{status:503}));
  assert.equal(await (await worker.fetch(req,env)).text(),'origin');
});
