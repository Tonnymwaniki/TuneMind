import { Router } from 'express';
import { websitePages } from './websitePages';

const router = Router();
export { renderPublicWebsite } from './websitePages';
router.use(websitePages);

const style = `
:root{
  --surface:#120c0b;
  --surface-low:#1a110f;
  --surface-card:#211512;
  --surface-high:#2c1d19;
  --surface-highest:#382621;
  --text:#faf0e7;
  --text-2:#d9c4b7;
  --muted:#b59c8e;
  --primary:#f5884f;
  --secondary:#ffb17b;
  --on-primary:#120c0b;
  --primary-container:#4a1f0a;
  --on-primary-container:#ffdbcc;
  --success:#6ee7b7;
  --border:rgba(255,189,145,.14);
  --border-strong:rgba(245,136,79,.48);
  --radius-sm:10px;
  --radius-md:16px;
  --radius-lg:22px;
  --radius-pill:9999px;
  --ease:cubic-bezier(.22,1,.36,1);
}
*{box-sizing:border-box}
[hidden]{display:none!important}
html{color-scheme:dark;scroll-behavior:smooth}
body{margin:0;background:var(--surface);color:var(--text);font:16px/1.6 "Segoe UI",system-ui,-apple-system,Roboto,sans-serif;-webkit-font-smoothing:antialiased;min-height:100vh;display:flex;flex-direction:column}
main{flex:1}
a{color:var(--secondary);text-underline-offset:.22em;transition:color 150ms var(--ease)}
a:hover{color:#ffd2b2}
a:focus-visible,button:focus-visible,summary:focus-visible,input:focus-visible{outline:2px solid var(--secondary);outline-offset:3px}
h1,h2,h3,h4,p,ul,ol{margin:0}
h1,h2,h3{line-height:1.12;font-weight:700;letter-spacing:-.025em;color:var(--text)}
h1{font-size:clamp(2.25rem,4.6vw,3.5rem)}
h2{font-size:clamp(1.75rem,3.2vw,2.45rem)}
h3{font-size:1.15rem;line-height:1.28;letter-spacing:-.01em}
h1 em,h2 em{font-family:Georgia,"Times New Roman",serif;font-weight:400;font-style:italic;color:var(--secondary)}
p{color:var(--text-2);max-width:64ch}
.mono{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;font-size:.76rem;letter-spacing:.08em;text-transform:uppercase}
.tabular{font-variant-numeric:tabular-nums}
.wrap{width:min(1220px,calc(100% - 2.5rem));margin:0 auto}
.wrap,.wrap :is(h1,h2,h3,p,a,button,li){overflow-wrap:anywhere}
.skip{position:absolute;left:1rem;top:-8rem;border-radius:var(--radius-sm)}
.skip:focus{top:1rem;background:var(--surface-high);color:var(--text);z-index:50;padding:.55rem 1rem;border:1px solid var(--border-strong)}

/* Sticky Studio Header */
.site-header{position:sticky;top:0;z-index:30;background:rgba(18,12,11,.92);backdrop-filter:blur(14px);-webkit-backdrop-filter:blur(14px);border-bottom:1px solid var(--border)}
.header-inner{min-height:74px;display:flex;align-items:center;justify-content:space-between;gap:1.25rem;flex-wrap:wrap;padding:.75rem 0}
.brand{display:inline-flex;align-items:center;gap:.65rem;color:var(--text);font-size:1.18rem;font-weight:700;letter-spacing:-.02em;text-decoration:none;flex-shrink:0}
.brand-mark{width:34px;height:34px;border-radius:10px;background:var(--primary-container);border:1px solid var(--border-strong);display:inline-flex;align-items:center;justify-content:center}
.site-nav{display:flex;align-items:center;gap:1.45rem;flex-wrap:wrap}
.site-nav a{color:var(--text-2);text-decoration:none;font-size:.92rem;font-weight:500}
.site-nav a:hover,.site-nav a[aria-current="page"]{color:var(--text)}
.site-nav a[aria-current="page"]{color:var(--secondary);font-weight:600}

/* Buttons & Pills */
.button{display:inline-flex;align-items:center;justify-content:center;gap:.5rem;border:0;cursor:pointer;font:inherit;font-size:.94rem;font-weight:700;border-radius:var(--radius-pill);min-height:44px;padding:.68rem 1.35rem;background:var(--primary);color:var(--on-primary);text-decoration:none;transition:transform 150ms var(--ease),background 150ms var(--ease),border-color 150ms var(--ease);white-space:nowrap}
.button:hover{background:var(--secondary);color:var(--on-primary);transform:translateY(-1px)}
.button:active{transform:translateY(0)}
.button.sm{min-height:38px;padding:.48rem 1.05rem;font-size:.86rem}
.button.secondary{background:var(--surface-high);color:var(--text);border:1px solid var(--border)}
.button.secondary:hover{background:var(--surface-highest);color:var(--text);border-color:var(--border-strong)}
.pill{display:inline-flex;align-items:center;gap:.45rem;border-radius:var(--radius-pill);padding:.34rem .82rem;background:var(--surface-card);border:1px solid var(--border);color:var(--secondary);font-size:.74rem;font-weight:600;letter-spacing:.08em;text-transform:uppercase;width:fit-content}
.pill .dot{width:7px;height:7px;border-radius:50%;background:var(--primary);display:inline-block}
.pill.live{color:var(--success);border-color:rgba(110,231,183,.3);background:rgba(110,231,183,.09)}
.pill.live .dot{background:var(--success)}
.actions{display:flex;align-items:center;gap:.85rem;flex-wrap:wrap}

/* Sections & Asymmetric Bento Hero */
.section{padding:clamp(3rem,5.5vw,4.75rem) 0}
.section.band{background:var(--surface-low);border-top:1px solid var(--border);border-bottom:1px solid var(--border)}
.hero{padding:clamp(2.75rem,5vw,4.5rem) 0 clamp(2rem,4vw,3.25rem);background:radial-gradient(ellipse 62% 52% at 76% 32%,rgba(245,136,79,.16) 0%,rgba(86,32,0,.08) 46%,transparent 72%)}
.hero-grid{display:grid;grid-template-columns:1.08fr .96fr;gap:clamp(2rem,4vw,3.25rem);align-items:center}
.hero-copy{display:flex;flex-direction:column;gap:1.25rem}
.hero-copy p.lead{font-size:1.08rem;line-height:1.62;max-width:52ch}
.hero-trust{display:flex;flex-wrap:wrap;gap:1rem;padding-top:.35rem;font-size:.86rem;color:var(--muted)}
.hero-trust span{display:inline-flex;align-items:center;gap:.38rem}
.hero-trust strong{color:var(--text-2);font-weight:600}

/* Right Hero Bento Spotlight */
.hero-bento{display:grid;grid-template-columns:1fr 1fr;gap:1rem}
.bento-card{background:var(--surface-card);border:1px solid var(--border);border-radius:var(--radius-lg);padding:1.35rem;display:flex;flex-direction:column;justify-content:space-between;gap:.9rem;transition:border-color 180ms var(--ease)}
.bento-card:hover{border-color:var(--border-strong)}
.bento-card.span-2{grid-column:span 2}
.bento-card.accent{background:linear-gradient(150deg,#2d1b13 0%,var(--surface-card) 100%);border-color:var(--border-strong)}
.dna-row{display:flex;align-items:center;justify-content:space-between;gap:1.25rem}
.bars{display:flex;align-items:flex-end;gap:6px;height:52px;flex-shrink:0}
.bars span{width:8px;border-radius:999px;background:var(--primary)}
.bars span:nth-child(1){height:22px;background:#6f5a51}
.bars span:nth-child(2){height:42px}
.bars span:nth-child(3){height:30px;background:var(--secondary)}
.bars span:nth-child(4){height:52px}
.bars span:nth-child(5){height:34px;background:var(--secondary)}
.meter{width:100%;height:7px;border-radius:999px;background:var(--surface-highest);overflow:hidden}
.meter>span{display:block;height:100%;width:82%;border-radius:999px;background:linear-gradient(90deg,var(--primary),var(--secondary))}
.orb-mini{display:flex;align-items:center;gap:.85rem}
.orb-thumb{width:54px;height:54px;border-radius:50%;object-fit:cover;border:1.5px solid var(--secondary);box-shadow:0 0 22px rgba(245,136,79,.36);flex-shrink:0}

/* Players Strip */
.players-strip{background:var(--surface-low);border:1px solid var(--border);border-radius:var(--radius-lg);padding:1.25rem 1.5rem;display:flex;align-items:center;justify-content:space-between;gap:1.25rem;flex-wrap:wrap}
.player-pills{display:flex;flex-wrap:wrap;gap:.5rem}
.player-chip{padding:.38rem .82rem;border-radius:var(--radius-pill);background:var(--surface-card);border:1px solid var(--border);color:var(--text);font-size:.82rem;font-weight:500}
.player-chip.local{background:var(--primary-container);border-color:var(--border-strong);color:var(--on-primary-container)}

/* Section Header */
.sec-head{display:flex;align-items:flex-end;justify-content:space-between;gap:1.5rem;flex-wrap:wrap;margin-bottom:2rem}
.sec-head>div{display:flex;flex-direction:column;gap:.55rem}

/* 6-Column Bento Grid */
.bento-6{display:grid;grid-template-columns:repeat(6,1fr);gap:1.15rem}
.col-3{grid-column:span 3}
.col-2{grid-column:span 2}
.col-4{grid-column:span 4}
.col-6{grid-column:span 6}
.card-kicker{color:var(--secondary);font-size:.73rem;font-weight:700;letter-spacing:.1em;text-transform:uppercase}
.card-link{display:inline-flex;align-items:center;gap:.35rem;font-size:.9rem;font-weight:600;text-decoration:none;margin-top:.25rem}
.card-link:hover{text-decoration:underline}

/* Phone Mockup Gallery */
.phone-gallery{display:grid;grid-template-columns:repeat(4,1fr);gap:1.35rem;margin-top:2rem}
.phone-item{display:flex;flex-direction:column;align-items:center;gap:.85rem;text-align:center}
.phone-frame{display:block;background:#090504;border:1.5px solid rgba(255,177,123,.28);border-radius:26px;padding:6px;box-shadow:0 20px 44px rgba(0,0,0,.48);overflow:hidden;width:min(100%,228px);transition:transform 180ms var(--ease),border-color 180ms var(--ease)}
.phone-frame:hover{transform:translateY(-3px);border-color:var(--secondary)}
.phone-frame img{width:100%;height:auto;display:block;border-radius:20px}
.phone-item strong{display:block;font-size:.98rem;color:var(--text)}
.phone-item span{display:block;font-size:.86rem;color:var(--muted);max-width:26ch}

/* AI Spotlight & Two-Column Splits */
.split-2{display:grid;grid-template-columns:1.15fr .85fr;gap:2rem;align-items:center}
.ai-cards{display:grid;grid-template-columns:repeat(3,1fr);gap:1.15rem}
.prompt-chip{background:var(--surface-high);border:1px solid var(--border);border-radius:var(--radius-sm);padding:.65rem .85rem;font-size:.82rem;color:var(--secondary);font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace}
.dual-phones{display:flex;justify-content:center;gap:1.1rem;flex-wrap:wrap}
.dual-phones .phone-frame{width:min(46%,220px)}

/* Plans Grid */
.plans-3{display:grid;grid-template-columns:repeat(3,1fr);gap:1.25rem;align-items:stretch}
.plan-price{font-size:2rem;font-weight:800;letter-spacing:-.025em;color:var(--text);margin:.35rem 0}
.plan-price span{font-size:.92rem;font-weight:500;color:var(--muted)}
.check-list{list-style:none;padding:0;display:grid;gap:.5rem;font-size:.9rem;color:var(--text-2)}
.check-list li{padding-left:1.25rem;position:relative}
.check-list li::before{content:"✓";position:absolute;left:0;color:var(--success);font-weight:700}

/* FAQ Accordion */
.faq-list{display:grid;gap:.75rem;max-width:780px}
details.faq-item{background:var(--surface-card);border:1px solid var(--border);border-radius:var(--radius-md);padding:1rem 1.25rem}
details.faq-item summary{cursor:pointer;font-weight:600;color:var(--text);list-style-position:outside}
details.faq-item p{margin-top:.65rem;font-size:.93rem}

/* Closing CTA Banner */
.cta-banner{background:linear-gradient(135deg,#2e1a11 0%,var(--surface-card) 60%,#1c120f 100%);border:1px solid var(--border-strong);border-radius:var(--radius-lg);padding:clamp(2rem,4vw,3rem);display:flex;align-items:center;justify-content:space-between;gap:2rem;flex-wrap:wrap}

/* Reading / Inner Pages */
.page-hero{padding:clamp(2.5rem,4.5vw,3.75rem) 0 1.75rem;border-bottom:1px solid var(--border);background:radial-gradient(ellipse 55% 60% at 80% 20%,rgba(245,136,79,.12) 0%,transparent 70%)}
.page-hero h1{margin-top:.85rem;font-size:clamp(2rem,4vw,3.1rem)}
.page-hero p.lead{margin-top:.85rem;font-size:1.05rem}
.reading-grid{display:grid;gap:1.15rem;max-width:860px}
.mail-display{font-size:clamp(1.2rem,3.5vw,1.8rem);font-weight:700;margin:.35rem 0}
.support-actions{margin-top:1rem}

/* Footer (extra bottom padding clears floating Zendesk launcher on desktop & mobile) */
.site-footer{border-top:1px solid var(--border);background:var(--surface-low);padding:2.5rem 0 5.75rem}
.footer-top{display:flex;align-items:center;justify-content:space-between;gap:1.5rem;flex-wrap:wrap;padding-bottom:1.5rem;border-bottom:1px solid var(--border)}
.footer-nav{display:flex;align-items:center;gap:1.25rem;flex-wrap:wrap}
.footer-nav a{color:var(--text-2);text-decoration:none;font-size:.9rem}
.footer-nav a:hover{color:var(--text)}
.footer-meta{margin-top:1.25rem;font-size:.86rem;color:var(--muted);line-height:1.7}
.footer-meta a{color:var(--secondary)}

@media(max-width:980px){
  .hero-grid,.split-2{grid-template-columns:1fr}
  .phone-gallery{grid-template-columns:repeat(2,1fr)}
  .ai-cards,.plans-3{grid-template-columns:1fr}
  .col-3,.col-2,.col-4{grid-column:span 6}
}
@media(max-width:640px){
  .wrap{width:calc(100% - 1.75rem)}
  .header-inner{gap:.75rem}
  .site-nav{gap:.85rem;width:100%;order:3;padding-top:.35rem;border-top:1px solid var(--border)}
  .site-nav a{font-size:.86rem}
  .hero-bento{grid-template-columns:1fr}
  .bento-card.span-2{grid-column:span 1}
  .phone-gallery{grid-template-columns:1fr}
  .dual-phones .phone-frame{width:min(82%,230px)}
}
@media(prefers-reduced-motion:reduce){
  html{scroll-behavior:auto}
  a,.button,.phone-frame,.bento-card{transition:none}
  .button:hover,.phone-frame:hover{transform:none}
}
`;

router.get('/favicon.svg', (_req, res) => {
  res.type('image/svg+xml').set('Cache-Control', 'public, max-age=86400').send(
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32"><rect width="32" height="32" rx="8" fill="#120c0b"/><circle cx="16" cy="16" r="9" fill="#f5884f"/><circle cx="16" cy="16" r="3.5" fill="#120c0b"/></svg>'
  );
});

router.get('/launch.css', (_req, res) => {
  res.type('css').set('Cache-Control', 'public, max-age=300').send(style);
});

export default router;
