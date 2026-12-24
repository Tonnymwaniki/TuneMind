// Run from the checked-out repository. Only dist/ is published.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const backend = require('node:module').createRequire(path.resolve(__dirname, '../backend/package.json'));
backend('tsx/cjs');
const express = backend('express');
const request = backend('supertest');
const { renderProductPage } = backend('./src/api/v1/websitePages.ts');
const website = backend('./src/api/v1/publicWebsite.ts').default;
const legal = backend('./src/api/v1/legalRoutes.ts').default;
const { securityHeaders } = backend('./src/middleware/securityHeaders.ts');
const { routes, images } = require('./routes.json');
const output = path.join(__dirname, 'dist');
const origin = 'https://tunemind.co';
const app = express();
app.use(securityHeaders, website, legal);
app.get('/', (_, res) => res.type('html').send(renderProductPage()));

async function build() {
  const files = new Map();
  // Keep direct Pages exports in sync with the production Render route.
  const association = '.well-known/assetlinks.json';
  files.set(association, fs.readFileSync(path.join(__dirname, '../backend/src/public', association)));
  const token = process.env.POSTHOG_PROJECT_TOKEN;
  if (token) assert(/^phc_[a-zA-Z0-9_-]+$/.test(token), 'Use only the public project token');
  // The existing production Worker forwards HTML but does not serve new asset paths.
  const usage = fs.readFileSync(path.join(__dirname, '../backend/public/usage.js'), 'utf8').replaceAll('\r\n', '\n');
  const digest = require('node:crypto').createHash('sha256').update(usage).digest('base64');
  let csp;
  for (const route of [...routes, '/launch.css', '/favicon.svg', '/robots.txt', '/sitemap.xml']) {
    const response = await request(app).get(route).expect(200);
    let content = response.text ?? response.body.toString('utf8');
    let name = route.slice(1);
    if (routes.includes(route)) {
      csp ??= response.headers['content-security-policy'];
      assert.equal(response.headers['content-security-policy'], csp);
      const org = JSON.parse(content.match(/<script type="application\/ld\+json">([^<]+)<\/script>/)[1]);
      assert.equal(org.legalName, 'Tunemind Technologies');
      assert.equal(org.identifier.value, 'BN-DLSZVBDE');
      assert.equal(org.address.addressCountry, 'KE');
      assert(content.includes('rel="canonical" href="' + origin + route + '"'));
      assert(content.includes('mailto:support@tunemind.co'));
      assert(content.split(/<body[^>]*>/)[1].includes('BN-DLSZVBDE'));
      // No password, payment or OAuth flow ever runs on a pages.dev hostname.
      content = content.replaceAll('href="/subscribe?', 'href="' + origin + '/subscribe?');
      if (token) {
        content = content.replace('</footer>', () => `<div class="wrap"><label><input type="checkbox" id="tm-analytics"> Allow optional PostHog analytics (US) for page visits and campaign links on this browser</label></div></footer><script data-project="${token}" data-route="${route}">${usage}</script>`);
        assert(content.includes('id="tm-analytics"'));
      }
      name = (name || 'index') + '.html';
    }
    assert(!/sb_secret_|service_role|BEGIN PRIVATE KEY|[A-Z0-9_]+_API_KEY/.test(content));
    files.set(name, content);
  }
  for (const image of images) {
    assert.match(image, /^[a-z]+\.jpg$/);
    files.set('product/' + image, fs.readFileSync(path.join(__dirname,'../backend/public/product',image)));
  }
  const paths = new Set([...routes, ...[...files.keys()].map(f => '/' + f)]);
  const sitemap = [...files.get('sitemap.xml').matchAll(/<loc>(.*?)<\/loc>/g)].map(m => m[1]);
  assert.deepEqual(new Set(sitemap), new Set(routes.map(r => origin + r)));
  for (const [name, html] of files) {
    if (!name.endsWith('.html')) continue;
    for (const [,ref] of html.matchAll(/(?:href|src)="(\/[^"]*)"/g))
      assert(paths.has(new URL(ref,origin).pathname), name + ' links to unknown ' + ref);
  }
  files.set('404.html', '<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>Page unavailable | TuneMind</title><link rel="stylesheet" href="/launch.css"><main class="wrap story"><h1>Page not found</h1><a href="/">Return to TuneMind</a></main></html>');
  files.set('_redirects', '/waitlist / 302\n');
  const headersCsp = token
    ? (csp.includes('script-src ') ? csp.replace('script-src ', `script-src 'sha256-${digest}' `) : `${csp}; script-src 'self' 'sha256-${digest}'`)
    : csp;
  const finalCsp = token
    ? (headersCsp.includes('connect-src ') ? headersCsp.replace('connect-src ', 'connect-src https://us.i.posthog.com ') : `${headersCsp}; connect-src 'self' https://us.i.posthog.com`)
    : headersCsp;
  files.set('_headers', [
    '/*', '  X-Robots-Tag: noindex', '  X-Content-Type-Options: nosniff',
    '  X-Frame-Options: DENY', '  Referrer-Policy: no-referrer',
    '  Content-Security-Policy: ' + finalCsp, '  Cross-Origin-Resource-Policy: cross-origin',
    '  Permissions-Policy: camera=(), microphone=(self), geolocation=()',
    '  Strict-Transport-Security: max-age=31536000', '/product/*', '  Cache-Control: public, max-age=3600', ''
  ].join('\n'));
  // Refuse to publish stray files from earlier builds or untracked local assets.
  fs.mkdirSync(output, {recursive:true});

  for (const name of fs.readdirSync(output,{recursive:true})) {
    assert(name === 'product' || name === '.well-known' || files.has(name.replaceAll('\\','/')), 'Unexpected output: ' + name);
    assert(!fs.lstatSync(path.join(output,name)).isSymbolicLink());
  }
  fs.mkdirSync(path.join(output,'product'),{recursive:true});
  fs.mkdirSync(path.join(output,'.well-known'),{recursive:true});
  for (const [name,data] of files) fs.writeFileSync(path.join(output,name),data);
  console.log('Validated and exported',routes.length,'pages and',images.length,'product images.');
}
build().catch(error => { console.error(error); process.exitCode = 1; });
