import { Router, Request, Response } from 'express';

import { pageHead, operatorNotice, zendeskWidgetSnippet } from './websitePages';

const router = Router();

function renderLegalHtml(url: string, title: string, subtitle: string, sections: Array<{ heading: string; body: string }>): string {
  const sectionHtml = sections
    .map(
      (s) => `
      <section class="card">
        <h2>${s.heading}</h2>
        <p>${s.body}</p>
      </section>`
    )
    .join('\n');

  return `<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  ${pageHead(url, title, subtitle)}
  <style>
    :root {
      --bg: #120c0b;
      --card: #211512;
      --border: rgba(255, 255, 255, 0.1);
      --text: #faf0e7;
      --muted: #cbb2a2;
      --accent: #ffb17b;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      padding: 32px 18px 96px;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Inter, sans-serif;
      background: radial-gradient(circle at top, #3b1f14 0%, var(--bg) 60%);
      color: var(--text);
      line-height: 1.65; overflow-wrap: anywhere;
    }
    main {
      max-width: 780px;
      margin: 0 auto;
    }
    header {
      margin-bottom: 24px;
      padding-bottom: 18px;
      border-bottom: 1px solid var(--border);
    }
    .brand {
      display: inline-block;
      font-size: 12px;
      letter-spacing: 0.14em;
      text-transform: uppercase;
      color: var(--accent);
      font-weight: 700;
      margin-bottom: 8px;
    }
    h1 {
      margin: 0 0 6px;
      font-size: 28px;
      letter-spacing: -0.02em;
    }
    .subtitle {
      margin: 0;
      color: var(--muted);
      font-size: 14px;
    }
    .card {
      background: var(--card);
      border: 1px solid var(--border);
      border-radius: 14px;
      padding: 18px 20px;
      margin-bottom: 14px;
    }
    h2 {
      margin: 0 0 8px;
      font-size: 16px;
      color: #faf0e7;
    }
    p {
      margin: 0;
      color: #d9c4b7;
      font-size: 14px;
    }
    footer {
      margin-top: 28px;
      color: var(--muted);
      font-size: 13px;
      display: flex;
      gap: 18px;
      flex-wrap: wrap;
    }
    a {
      color: var(--accent);
      text-decoration: none;
    }
    a:hover { text-decoration: underline; }
  </style>
</head>
<body>
  <main>
    <header>
      <a href="/" class="brand">TuneMind</a>
      <h1>${title}</h1>
      <p class="subtitle">${subtitle}</p>
    </header>
    <p>${operatorNotice} <a href="/about">Business information</a></p>
    ${sectionHtml}
    <footer>
      <a href="/">Home</a>
      <a href="/contact">Contact</a>
      <a href="/privacy">Privacy Policy</a>
      <a href="/terms">Terms of Service</a>
      <a href="/refund-policy">Refund Policy</a>
      <a href="/cookies">Cookie Policy</a>
      <a href="/delete-account">Account Deletion</a>
      <a href="mailto:support@tunemind.co">support@tunemind.co</a>
    </footer>
  </main>
  ${zendeskWidgetSnippet}
</body>
</html>`;
}

/**
 * GET /privacy
 * Public HTML Privacy Policy for Google Play Console & in-app legal links.
 */
router.get('/privacy', (_req: Request, res: Response) => {
  res.type('html').send(
    renderLegalHtml(
      '/privacy',
      'TuneMind Privacy Policy',
      'How TuneMind uses playback data, account sync, microphone access and optional AI services.',
      [
        {
          heading: 'Listening and sign-in',
          body: 'Tunemind Technologies processes your account email, display name and sign-in provider. TuneMind does not require linking external music accounts to track playback. With notification access, TuneMind reads media session data in the background, including song, artist, player, playback position and time from supported Android players. Music detection does not require audio recording. Phone Audio access lets you browse and play local music.'
        },
        {
          heading: 'Storage and sharing',
          body: 'TuneMind stores listening history in an account-specific database on your device. Signed-in listening events can sync through our API on Render to Supabase, which provides authentication, database and file storage. Your history helps calculate rankings and repetition patterns. Sharing a public Wrap makes its contents accessible to anyone with the link. TuneMind does not sell your personal data or listening history.'
        },
        {
          heading: 'Optional AI features',
          body: 'Chat and recommendations can send prompts, track details and relevant listening history to processing services such as Google Gemini. Starting Voice uses your microphone and streams audio through our server to PyAI Omni. Voice requests can use transcriptions and results from music tools. Avoid sharing confidential information in prompts.'
        },
        {
          heading: 'Optional product analytics',
          body: 'If you opt in, TuneMind sends PostHog (US) a pseudonymous identifier, feature use, app and device details, region setting and verified subscription activity including gross order amounts. The website uses a separate random browser identifier. Network requests expose your IP address to the service. We exclude listening history, track names, artists, recordings and conversation text. Turn off analytics in App Settings or the website footer. Server preferences take effect when synced online.'
        },
        {
          heading: 'Other services',
          body: 'Music searches and playback handoff features can send track queries and identifiers to public metadata catalogues or installed music apps. Firebase Crashlytics can receive device and crash diagnostics. Google Play processes new subscription payments. TuneMind uses purchase identifiers and verified subscription status to provide access. Historical payment records may be retained for reconciliation and support.'
        },
        {
          heading: 'Your controls',
          body: 'Turn on Private Session in Profile to pause new listening history. You can also revoke notification, microphone or audio access in Android settings. To remove account data, follow the <a href="/delete-account">deletion instructions</a>. Contact <a href="mailto:support@tunemind.co">support@tunemind.co</a> with privacy questions.'
        }
      ]
    )
  );

});

/**
 * GET /terms
 * Public HTML Terms of Service for Google Play Console & in-app legal links.
 */
router.get('/terms', (_req: Request, res: Response) => {
  res.type('html').send(
    renderLegalHtml(
      '/terms',
      'TuneMind Terms of Service',
      'Terms for using TuneMind on Android, supported players and personal listening reports.',
      [
        {
          heading: '1. Personal Listening Companion',
          body: 'TuneMind helps you observe listening history, track repetition fatigue, protect song freshness, monitor safe volume headroom, play local phone audio, and open tracks in supported Android music apps for personal, non-commercial use.'
        },
        {
          heading: '2. Third-Party Services & Content Rights',
          body: 'TuneMind interoperates with installed media players on your device using Android media session standards and queries public music metadata catalogs. All audio streaming rights remain with your selected music provider; TuneMind does not bypass DRM or redistribute copyrighted audio.'
        },
        {
          heading: '3. Safe Listening Disclaimer',
          body: 'Decibel headroom and daily exposure estimates are informational heuristics derived from device volume steps and audio route characteristics. They are not medical advice — always adjust playback volume responsibly.'
        },
        {
          heading: '4. Account Termination & Support',
          body: 'You may stop using TuneMind or delete your account and associated cloud data at any time from Profile -> Delete Account & Wipe Data, or reach out through Help & Feedback inside the app.'
        }
      ]
    )
  );
});

/**
 * GET /refund-policy
 * Public HTML Refund & Subscription Policy for Google Play Billing & web links.
 */
router.get('/refund-policy', (_req: Request, res: Response) => {
  res.type('html').send(
    renderLegalHtml(
      '/refund-policy',
      'TuneMind Refund &amp; Subscription Policy',
      'Payment, renewal and support information for TuneMind subscriptions.',
      [
        {
          heading: 'Free and paid features',
          body: 'Listening history and statistics are free. When subscriptions are available, the website displays the monthly price and limits for Pro and Ultra before payment.'
        },
        {
          heading: 'Google Play billing',
          body: 'New subscriptions are purchased inside TuneMind for Android and renew monthly unless cancelled. Manage your plan in Google Play subscriptions.'
        },
        {
          heading: 'Refund requests',
          body: 'For a duplicate charge, missing access or a refund request, email <a href="mailto:support@tunemind.co">support@tunemind.co</a> with the order reference and date. Never send a PIN or password. For Google Play purchases, review your Play order history and Google Play refund options. TuneMind support can help investigate missing access or an earlier website order.'
        }
      ]
    )
  );

});

/**
 * GET /cookies
 * Public HTML Cookie Policy for tunemind.co and OAuth web surfaces.
 */
router.get('/cookies', (_req: Request, res: Response) => {
  res.type('html').send(
    renderLegalHtml(
      '/cookies',
      'TuneMind Cookie Policy',
      'How TuneMind uses browser storage.',
      [
        {
          heading: 'Public pages',
          body: 'Public pages work without analytics. Where available, the footer lets you opt in to page, campaign and Play link measurements through PostHog (US). We store your choice and a random identifier in local storage. Switch analytics off to remove the identifier or clear site data to reset your choice.'
        },
        {
          heading: 'Google Play',
          body: 'Our subscription information page links to Google Play. Google Play may use browser storage under its own policies.'
        },
        {
          heading: 'Contact',
          body: 'For browser storage or privacy questions, email <a href="mailto:support@tunemind.co">support@tunemind.co</a>.'
        }
      ]
    )
  );

});

/**
 * GET /delete-account
 * Public web deletion instructions & contact URL required by Google Play Data Safety.
 */
router.get('/delete-account', (_req: Request, res: Response) => {
  res.type('html').send(
    renderLegalHtml(
      '/delete-account',
      'Delete Your TuneMind Account &amp; Data',
      'How to request deletion of a TuneMind account from Android or by email.',
      [
        {
          heading: 'From Android',
          body: 'Open Profile, select <strong>Delete Account &amp; Wipe Data</strong> and confirm. Wait for confirmation. If deletion fails, retry or contact support.'
        },
        {
          heading: 'Without the app',
          body: 'Email <a href="mailto:support@tunemind.co?subject=Delete%20TuneMind%20Account">support@tunemind.co</a> from your registered address with the subject “Delete TuneMind Account”. We verify account ownership before processing requests.'
        },
        {
          heading: 'Cloud and device data',
          body: 'Deletion covers your TuneMind sign-in, profile and associated account records such as synced listening history. Uninstalling alone removes local app data but does not delete your cloud account. Deleting TuneMind does not delete accounts with music providers.'
        }
      ]
    )
  );

});

/**
 * GET /api/v1/app/version
 * Returns current mobile app release metadata for optional / forced update prompts.
 */
router.get('/api/v1/app/version', (_req: Request, res: Response) => {
  const latestVersion = (process.env.TUNEMIND_LATEST_VERSION || '0.1.0').trim();
  const minSupportedVersion = (process.env.TUNEMIND_MIN_VERSION || '0.1.0').trim();
  const latestVersionCode = parseInt(process.env.TUNEMIND_LATEST_VERSION_CODE || '1', 10) || 1;
  const minSupportedVersionCode = parseInt(process.env.TUNEMIND_MIN_VERSION_CODE || '1', 10) || 1;
  const forceUpdate = (process.env.TUNEMIND_FORCE_UPDATE || 'false').trim().toLowerCase() === 'true';
  const playStoreUrl = (
    process.env.TUNEMIND_PLAY_STORE_URL ||
    'https://play.google.com/store/apps/details?id=com.tunemind.app'
  ).trim();

  res.json({
    status: 'ok',
    platform: 'android',
    latest_version: latestVersion,
    min_supported_version: minSupportedVersion,
    latest_version_code: latestVersionCode,
    min_supported_version_code: minSupportedVersionCode,
    force_update: forceUpdate,
    play_store_url: playStoreUrl,
    privacy_url: '/privacy',
    terms_url: '/terms'
  });
});

export default router;
