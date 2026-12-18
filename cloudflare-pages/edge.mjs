// OPTIONAL post-approval Worker route on the Render-backed apex.
// Never deploy this file as the Pages site's _worker.js.
import manifest from './routes.json' with { type: 'json' };
const files = new Set([...manifest.routes, ...manifest.images.map(name => '/product/' + name),
  '/launch.css', '/favicon.svg', '/robots.txt', '/sitemap.xml']);

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;
    // Preserve Render's JSON negotiation, non-public requests and all upgrade traffic.
    if (url.origin !== 'https://tunemind.co' || !files.has(path) ||
        !['GET', 'HEAD'].includes(request.method) || request.headers.has('Upgrade') ||
        (path === '/' && /application\/json/i.test(request.headers.get('Accept') || '')) ||
        !/^https:\/\/[a-z0-9-]+\.pages\.dev$/.test(env.PAGES_ORIGIN || '')) {
      return fetch(request);
    }
    try {
      // Fetch only known static paths. Never forward cookies, query parameters or tokens.
      const upstream = await fetch(env.PAGES_ORIGIN + path, {method:request.method, redirect:'manual'});
      const type = upstream.headers.get('content-type') || '';
      if (upstream.status === 200 && (!manifest.routes.includes(path) || type.startsWith('text/html'))) {
        const result = new Response(upstream.body,upstream);
        result.headers.delete('X-Robots-Tag');
        result.headers.delete('Set-Cookie');
        result.headers.delete('Access-Control-Allow-Origin');
        result.headers.delete('Link');
        result.headers.set('X-TuneMind-Site', 'pages');
        if (path === '/') result.headers.append('Vary', 'Accept');
        return result;
      }
    } catch {
      // A failing Pages request can still use the existing Render pages.
    }
    return fetch(request);
  }
};
