# TuneMind website migration to Cloudflare Pages Free

## Decision and boundaries

The nine public pages and their assets can run on Pages without a server. Keep Android, authentication, checkout, callbacks and shared links on Render. **Do not replace the apex with a Pages CNAME.** Existing Android builds use https://tunemind.co and wss://tunemind.co. A static replacement would strand those clients. No DNS, hosting plan or Render change is part of the preview.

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

## GitHub preview settings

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

**Cutover remains unapproved.** No production DNS, mail, Render, Worker routes or main branch changes were made. Do not add the apex as a custom domain to this preview. Use the staged procedure below only after explicit approval.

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

## Connecting tunemind.co only after explicit founder approval

1. First verify the temporary Pages site over HTTPS from a second network. Confirm all nine routes, screenshots, contact, policies, canonical URLs, wildcard Accept and crawler user agents, both plan links, 404 and the sitemap. Do not cut over if the free account lacks budget for the routing Worker or the origin and Pages content differ.
2. Export the registrar’s entire current zone, TTLs, nameservers and DNSSEC state. Keep the old zone and Render domain mappings active. Add tunemind.co as a Cloudflare Free zone. Reconcile the imported zone against that export line by line. Start with the **same** apex A and www CNAME in DNS-only mode. Keep mail servers, MX, SPF, DKIM, DMARC, validation and any mail-related CNAMEs DNS-only. Do not add a second SPF policy. If a DS record exists, follow Cloudflare’s DNSSEC transition procedure first.
3. Query both assigned Cloudflare nameservers directly before delegation. In PowerShell run `Resolve-DnsName tunemind.co -Type MX -Server <assigned-nameserver>` and repeat for the apex TXT, zoho._domainkey.tunemind.co TXT, _dmarc.tunemind.co TXT, other selectors and all web records. Compare the complete strings, including every DKIM segment. Stop on any discrepancy.
4. Only when approved, at the registrar change **Nameservers → Custom DNS** to the two exact servers assigned by Cloudflare. Keep the old zone available. Wait for Active status, valid Universal SSL and public DNS convergence. Repeat checks via 1.1.1.1 and 8.8.8.8 and check inbound and outbound Zoho mail, DKIM, DMARC and SPF with permission. Re-enable DNSSEC with the new DS only after the new delegation is stable.
5. Keep Render as the origin of the apex. Verify Render’s custom certificate is active, set Cloudflare SSL/TLS to Full (strict), enable proxying for the web apex only, and leave www on its existing DNS-only Render redirect. Verify HTTPS and WebSocket support. Avoid challenges and cache-everything rules on APIs or payments. Confirm Render still sees correct client IPs for rate limits. Preserve the HTTP to HTTPS redirect. If proxying fails, revert the apex to DNS-only immediately.
6. From cloudflare-pages run `npx wrangler deploy edge.mjs --name tunemind-public-router --compatibility-date 2026-01-01 --var PAGES_ORIGIN:https://PROJECT.pages.dev` with the verified production Pages project hostname substituted, no trailing slash. This is a separate Worker, **not** a Pages custom domain. Do not bind a domain to Pages or to a Worker Custom Domain. Use Workers Routes on the existing proxied Render zone. In the zone’s Workers Routes create more-specific routes with **no Worker** for tunemind.co/api/*, tunemind.co/ws/*, tunemind.co/health*, tunemind.co/w/*, tunemind.co/s/*, tunemind.co/.well-known/*, tunemind.co/subscribe*, tunemind.co/checkout.js* and tunemind.co/waitlist*. Then add https://tunemind.co/* for tunemind-public-router with fail-open on quota exhaustion. Test first with https://tunemind.co/about before widening. If no-script exclusions or fail-open cannot be configured, stop and reassess. Keep the pages.dev site accessible to the Worker.
7. The Worker requests only known public paths, omits user query strings and credentials, removes preview noindex on the apex and falls back to the Render origin on fetch failures. Check X-TuneMind-Site: pages on public HTML and verify no X-Robots-Tag noindex there. Check JSON Accept at /, www and HTTP redirects, /health, app version, Android association, /subscribe?tier=PRO, checkout config, known public links, Android sync and an authorized voice test. Verify dynamic traffic bypasses the Worker and remains uncached. Check the real client IP at Render and confirm login and callback URLs. Stop on any auth, mail or routing regression.
8. Rollback by removing the Worker route first, then setting the web apex DNS-only if required. Retain the original A, www CNAME, all mail records and Render service. For delegation trouble restore the previous NS pair only with the previous complete zone available and DS records reconciled. Allow for DNS caches. Keep the two zones synchronized during the transition.

Pages static requests are free and unlimited under the documented model. Free Pages allows 500 builds per month. The optional routing Worker shares the Workers Free budget of 100,000 requests per day. Fail-open restores dependence on Render when the budget runs out. No free hosting arrangement guarantees uptime. Render can still sleep for backend operations.

[Pages and GitHub](https://developers.cloudflare.com/pages/configuration/git-integration/github-integration/) · [Pages custom domains](https://developers.cloudflare.com/pages/configuration/custom-domains/) · [Pages limits](https://developers.cloudflare.com/pages/platform/limits/) · [Worker pricing](https://developers.cloudflare.com/pages/functions/pricing/) · [Route exclusions](https://developers.cloudflare.com/workers/configuration/routing/routes/) · [Render with Cloudflare](https://render.com/docs/configure-cloudflare-dns) · [Nameserver setup](https://developers.cloudflare.com/dns/zone-setups/full-setup/setup/)
