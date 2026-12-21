# TuneMind website migration to Cloudflare Pages Free

The deployment notes below describe the December 19 cutover. The Google Play Billing development branch replaces the legacy checkout with a static subscription information page. See the [billing migration report](../TUNEMIND_GOOGLE_PLAY_BILLING_MIGRATION.md) for the pending production routing and release steps.

## Live since 19 December 2026

The nine public pages and their assets can run on Pages without a server. Keep Android, authentication, checkout, callbacks and shared links on Render. **Do not replace the apex with a Pages CNAME.** Existing Android builds use https://tunemind.co and wss://tunemind.co. A static replacement would strand those clients. Cloudflare now serves the public pages through a Worker. The nameserver change was approved and completed. Render and GitHub main were not redeployed.

The live site comes from Express and TypeScript in backend (render.yaml runs npm install --include=dev, npm run build:emit and npm start). The root Vite project is separate. The exporter uses the same websitePages, publicWebsite, legalRoutes and securityHeaders code under Supertest. The only template change separates rendering from the existing server-side plan lookup. Render still calls websitePlans(). Neither the Android app nor its API handlers need a release.

| Location | Serving path |
| --- | --- |
| /, /about, /technology, /contact, /privacy, /terms, /cookies, /refund-policy, /delete-account | Static HTML, original artwork, molten-ember CSS, Organization JSON-LD, legal operator Tunemind Technologies, Kenya BN-DLSZVBDE, canonical and social URLs |
| /product/*, /favicon.svg, /launch.css, /robots.txt, /sitemap.xml | Allowlisted static assets. Unknown pages have a 404 document. |
| Contact | Existing support@tunemind.co mail links including the deletion subject. No live contact submission form was found. |
| /subscribe, /checkout.js and /api/v1/checkout/* | Real forms and credentials stay on the production origin. Preview plan links go directly there. The preview /subscribe redirect preserves the query. Supabase redirects and PayHero callbacks stay unchanged. |
| /waitlist | 302 to home as before. Legacy waitlist endpoints remain on Render. |
| /api/*, /health, /ws/*, /w/*, /s/*, /.well-known/* and other dynamic requests | Render only, including voice upgrades, sync, share previews, Android app links and explicit JSON root requests. The Pages preview is not an Android server. |

Prices and allowances in published-plans.json were transcribed from public Render HTML on 18 December 2026. Pro showed KSh 249 with 20 minutes, 45 chats and 30 drops per month. Ultra showed KSh 599 with 75, 150 and 45 respectively. These values never authorize a purchase. Set the JSON document to null when closed. Keep it synchronized with Render and rebuild on changes. TUNEMIND_PLAY_PRODUCTION_CONFIRMED defaults to false, matching the audited public site. Update only when release status changes. No secret, database or provider configuration belongs on Pages.

## Optional future GitHub integration

Use [Workers & Pages](https://dash.cloudflare.com/) → Create application → Pages → Connect to Git → GitHub. Authorize only Tonnymwaniki/TuneMind. Select the Free plan and a new Pages project. Use the following settings for a stand-alone pages.dev deployment. Do not add a custom domain.

| Setting | Value |
| --- | --- |
| Production branch of this isolated project | codex/cloudflare-pages-preview |
| Framework | None |
| Root | cloudflare-pages |
| Build command | `npm ci --prefix ../backend --include=dev --ignore-scripts --no-audit --no-fund && node build.cjs && node --test edge.test.mjs` |
| Output | dist |
| Build environment | NODE_VERSION=24.18.0 and SKIP_DEPENDENCY_INSTALL=true |
| Other branches | Disable unrelated preview builds. Do not point at main until the website changes have been reviewed and merged. |

Only dist is publishable. The generated pages.dev headers request noindex. Production canonicals remain intact. Do not publish the repository root, backend, an .env file or the optional Worker as Pages content. A Supabase configuration warning at build time is expected because the router imports the checkout module. The exporter never invokes checkout. A Direct Upload project cannot later switch to native Git builds. Prefer Git integration for this project.

## Verification record

Local Node 24 export, TypeScript check and both site suites passed (11 tests). The three Worker tests check sanitization, Render pass-through and fallback. Wrangler dry-run bundled the Worker. Wrangler Pages local accepted two redirects and two header rules. Chrome at 1440, 390 and 320 CSS pixels loaded all nine pages with no broken images, horizontal overflow, missing headings, identity mismatches, missing noindex headers or unresolved same-page links. Waitlist returned 302, subscribe retained tier=PRO, privacy.html returned 308, an unknown path returned 404, robots/sitemap/preview returned 200. No payments, sign-in, mail, authenticated API writes or physical Android sessions were performed.

### Public preview verified on 18 and 19 December 2026

[tunemind-site-preview.pages.dev](https://tunemind-site-preview.pages.dev/) is a Direct Upload preview from GitHub branch codex/cloudflare-pages-preview at commit 671b513. Cloudflare accepted all 21 files. GitHub was not connected in the dashboard. The temporary project does not auto-deploy commits. For continuous builds, use the settings above with a separate Git-connected project and test its hostname before routing any traffic. Alternatively, rebuild and upload the reviewed dist folder for each release.

| Hosted check | Result |
| --- | --- |
| Initial availability | Local Chrome and curl initially received 522 and 523 errors while the W3C service already had the new HTML. Subsequent local requests succeeded with no configuration changes. The cause and longer-term availability remain unconfirmed. |
| Content parity | SHA-256 hashes matched the local export for all 18 normal documents and assets, including all five images. The other three uploaded files are the 404 document and two configuration files. |
| Browser | All nine pages passed at 1440, 390 and 320 CSS pixels, 27 page loads with image decoding, headings, titles, fragment targets, registration number, preview noindex and horizontal overflow checks. Visually reviewed the 390px homepage. |
| HTTPS and redirects | Trusted HTTPS. HTTP /about redirected to HTTPS with 301. /about.html and /privacy.html returned 308 to clean URLs. /waitlist returned 302 to preview home. /subscribe and both tier queries returned 302 to production checkout with the selection intact. Missing paths returned 404. |
| Identity and discovery | Nine pages matched the registration details, contact metadata, Organization JSON-LD and production canonicals. Robots and sitemap returned 200. Simulated Googlebot, generic verifier and browser requests received 200 HTML with no observed challenge. Preview noindex is deliberate. |
| Independent retrieval | W3C retrieved all nine pages with the correct legal name and registration number. Four initial non-JSON responses were resolved on retry on 19 December. A separate web reader could not fetch the preview. No actual Google or Spotify review was tested. |
| Follow-up after one hour | On 19 December at approximately 00:42 Nairobi time all 27 Chrome checks passed again. HTTPS, redirects, the missing-page test, crawler requests, robots.txt and sitemap passed again without the earlier 522 or 523 responses. |
| Production isolation | The apex A, www CNAME, nameservers, Zoho MX preferences, SPF, verification token presence, DKIM presence and DMARC policy matched the prior public inventory. Production /health returned 200. No account login flow, payment, email delivery, device sync, voice session or deployed production Worker was tested. |

The preview host now supplies production content. Treat uploads to it as production releases. Do not delete this project or attach the apex directly to it.

## DNS inventory before any cutover

Google Public DNS observed the following on 18 December 2026. This is a public sample, not a zone export. Preserve all records, including other selectors and verification tokens. The DKIM public key and Zoho token must be copied in full from the authoritative provider.

| Host | Record | Observed value |
| --- | --- | --- |
| @ | NS | dns1.registrar-servers.com and dns2.registrar-servers.com |
| @ | A | 216.24.57.1 |
| www | CNAME | tunemind-backend-iudp.onrender.com |
| @ | MX | 10 mx.zoho.com, 20 mx2.zoho.com, 50 mx3.zoho.com |
| @ | TXT | v=spf1 include:zohomail.com ~all |
| @ | TXT | zoho-verification token present |
| zoho._domainkey | TXT | v=DKIM1, RSA key present |
| _dmarc | TXT | v=DMARC1; p=none; |
| @ | AAAA, CAA, DS | No answers observed. Recheck DS at the parent before changing authority. |

## Live configuration and verification

Namecheap remains the registrar. Custom nameservers are demi.ns.cloudflare.com and leonard.ns.cloudflare.com. DNSSEC was off before the change. The Namecheap dashboard showed 12 records. The Cloudflare scan found nine. I added the missing DNS-only CNAMEs rsend.auth to rsend-euw1.forge.rmta.net and send.auth to send.forge.rmta.net, plus the full resend._domainkey.auth TXT value. Both original and both new nameservers returned identical records before switching. A local snapshot is in backend/dist/tunemind-before-dns.json, outside version control. Export the current zone before any further change.

Cloudflare showed the zone and Universal SSL certificate as active. The apex now uses a proxied, flattened CNAME to tunemind-backend-iudp.onrender.com. The www CNAME remains DNS-only. Cloudflare reported Full origin encryption. No change to the origin TLS mode was made. The public hostname validated over HTTPS. The original apex IP was 216.24.57.1.

The active Worker tunemind-public-router (dashboard version 6b14bb68) uses the Pages deployment at https://tunemind-site-preview.pages.dev. The hosted version inlines the route list and origin and returns 404 for unknown workers.dev paths. The local edge.mjs is a parameterized reference, not the exact dashboard source. The active fail-open routes are https://tunemind.co/about and https://tunemind.co/*. Nine more-specific routes have no Worker assigned. They cover tunemind.co/api/*, /ws/*, /health*, /w/*, /s/*, /.well-known/*, /subscribe*, /checkout.js* and /waitlist*. A direct Pages domain mapping would bypass this design.

| Production check | Result |
| --- | --- |
| DNS | Both Cloudflare authorities, Google Public DNS and 1.1.1.1 returned 104.21.92.203 and 172.67.197.179 with all checked mail records unchanged. A local connection still reported the previous Render IP and returned HTTP 200. |
| Email | The founder confirmed receipt at support@tunemind.co. Gmail received the reply in the same thread. Authentication-Results showed SPF, DKIM and DMARC pass. Post-proxy mail DNS values matched the saved originals. |
| Website | Tested both Cloudflare addresses with curl --resolve while keeping TLS hostname verification. The home and About responses carried X-TuneMind-Site: pages. All nine public pages, CSS, sitemap, robots and social preview passed. HTTP and www redirected to HTTPS. A simulated crawler received HTML without preview noindex. W3C independently retrieved home, About, Contact and Privacy with the correct operator and number. |
| Browser | Chrome used the new Cloudflare address for 30 successful page loads at 1440, 390 and 320 CSS pixels. The nine public pages carried the Pages marker and checkout came from Render. No overflow, decoding errors or missing business number were detected. |
| Android and checkout | Render health, Android app version, Android app links, checkout config, checkout JS, subscription page and explicit JSON root returned 200. Events and checkout plans returned 401 without credentials, as before. Live purchases, authenticated sync, actual client IP at Render and hardware playback were not tested. No ADB device was attached. |
| Voice limitation | The unauthenticated WebSocket upgrade at /ws/pyai-omni returned 404 before proxying, directly on Render and after proxying. The relay can return that status when its provider key or hosted enablement is missing. The exact cause is unconfirmed. No live session was started. |

## Rollback

Remove both HTTPS Worker routes to return public page handling to Render. If the proxy itself fails, restore the apex to the original DNS-only A record 216.24.57.1. Keep the www and mail records and the Render custom domain. Leave Cloudflare nameservers in place for a web-only rollback. Never revert delegation without first rebuilding and verifying the complete former zone and checking DS records. Repeat the browser, mail and API checks above.

Pages static requests are free and unlimited under the documented model. Free Pages allows 500 builds per month. The routing Worker shares the Workers Free budget of 100,000 requests per day. Fail-open restores dependence on Render when the budget runs out. No free hosting arrangement guarantees uptime. Render can still sleep for backend operations.

[Pages and GitHub](https://developers.cloudflare.com/pages/configuration/git-integration/github-integration/) · [Pages custom domains](https://developers.cloudflare.com/pages/configuration/custom-domains/) · [Pages limits](https://developers.cloudflare.com/pages/platform/limits/) · [Worker pricing](https://developers.cloudflare.com/pages/functions/pricing/) · [Route exclusions](https://developers.cloudflare.com/workers/configuration/routing/routes/) · [Render with Cloudflare](https://render.com/docs/configure-cloudflare-dns) · [Nameserver setup](https://developers.cloudflare.com/dns/zone-setups/full-setup/setup/)
