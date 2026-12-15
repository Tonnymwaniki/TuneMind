import { getSupabaseAdminClient } from '../../config/supabase';
import { WebsiteAllowance, WebsiteTier } from './WebsitePlans';

export interface SubscriptionWelcomeEmailInput {
  orderId: string;
  userId: string;
  tier: WebsiteTier;
  amountKes: number;
  receipt: string;
  allowance?: WebsiteAllowance | null;
}

const sentOrderIds = new Set<string>();

function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function formatValidUntil(fromMs = Date.now()): string {
  const validUntil = new Date(fromMs + 30 * 24 * 60 * 60 * 1000);
  return validUntil.toLocaleDateString('en-KE', {
    year: 'numeric',
    month: 'long',
    day: 'numeric',
    timeZone: 'Africa/Nairobi',
  });
}

export function buildSubscriptionWelcomeEmail(input: SubscriptionWelcomeEmailInput): {
  subject: string;
  html: string;
  text: string;
} {
  const tierName = input.tier === 'ULTRA' ? 'TuneMind Ultra' : 'TuneMind Pro';
  const validUntil = formatValidUntil();
  const voiceMin = input.allowance?.monthlyVoiceMinutesLimit ?? (input.tier === 'ULTRA' ? 75 : 20);
  const voiceDaily = input.allowance?.dailyVoiceMinutesLimit ?? (input.tier === 'ULTRA' ? 15 : 5);
  const chatMo = input.allowance?.monthlyAgentLimit ?? (input.tier === 'ULTRA' ? 150 : 45);
  const chatDaily = input.allowance?.dailyAgentLimit ?? (input.tier === 'ULTRA' ? 15 : 5);
  const deepMo = input.allowance?.monthlyDeepResearchLimit ?? (input.tier === 'ULTRA' ? 10 : 2);
  const forYouMo = input.allowance?.monthlyForYouLimit ?? (input.tier === 'ULTRA' ? 45 : 30);

  const subject = `Welcome to ${tierName} — Payment Confirmed (KSh ${input.amountKes})`;
  const safeTier = escapeHtml(tierName);
  const safeReceipt = escapeHtml(input.receipt);
  const safeOrder = escapeHtml(input.orderId.slice(0, 8).toUpperCase());

  const html = `<!doctype html>
<html lang="en">
<head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>
<body style="margin:0;padding:0;background:#120c0b;color:#faf0e7;font-family:'Segoe UI',system-ui,-apple-system,sans-serif;">
  <div style="max-width:600px;margin:0 auto;padding:32px 20px;">
    <div style="margin-bottom:24px;">
      <span style="display:inline-block;width:10px;height:10px;border-radius:50%;background:#f5884f;margin-right:8px;vertical-align:middle;"></span>
      <span style="font-size:18px;font-weight:700;color:#faf0e7;letter-spacing:-0.02em;vertical-align:middle;">TuneMind</span>
    </div>

    <div style="background:#211512;border:1px solid rgba(255,177,123,0.22);border-radius:18px;padding:28px 24px;">
      <p style="margin:0 0 8px;font-size:12px;font-weight:700;letter-spacing:0.08em;text-transform:uppercase;color:#ffb17b;">Membership Active</p>
      <h1 style="margin:0 0 12px;font-size:26px;line-height:1.2;color:#faf0e7;">Welcome to ${safeTier}</h1>
      <p style="margin:0 0 22px;font-size:15px;line-height:1.6;color:#d9c4b7;">
        Your M-Pesa payment has been verified and your account is now unlocked on Android. Open TuneMind using this same account to start exploring immediately.
      </p>

      <div style="background:#170f0d;border:1px solid rgba(255,189,145,0.14);border-radius:12px;padding:16px 18px;margin-bottom:24px;">
        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" style="border-collapse:collapse;font-size:14px;">
          <tr>
            <td style="padding:5px 0;color:#b59c8e;">Plan</td>
            <td style="padding:5px 0;color:#faf0e7;font-weight:600;text-align:right;">${safeTier} (30 Days)</td>
          </tr>
          <tr>
            <td style="padding:5px 0;color:#b59c8e;">Amount Paid</td>
            <td style="padding:5px 0;color:#faf0e7;font-weight:600;text-align:right;">KSh ${input.amountKes}</td>
          </tr>
          <tr>
            <td style="padding:5px 0;color:#b59c8e;">M-Pesa Receipt</td>
            <td style="padding:5px 0;color:#ffb17b;font-weight:600;text-align:right;">${safeReceipt}</td>
          </tr>
          <tr>
            <td style="padding:5px 0;color:#b59c8e;">Valid Until</td>
            <td style="padding:5px 0;color:#faf0e7;font-weight:600;text-align:right;">${escapeHtml(validUntil)}</td>
          </tr>
          <tr>
            <td style="padding:5px 0;color:#b59c8e;">Order Ref</td>
            <td style="padding:5px 0;color:#b59c8e;text-align:right;">${safeOrder}</td>
          </tr>
        </table>
      </div>

      <h2 style="margin:0 0 14px;font-size:17px;color:#faf0e7;">What you can enjoy right now</h2>

      <div style="margin-bottom:14px;padding:14px 16px;background:#2a1b16;border-radius:12px;">
        <p style="margin:0 0 4px;font-size:15px;font-weight:700;color:#ffb17b;">1. Autonomous AI Voice (${voiceMin} min/mo · ${voiceDaily} min/day)</p>
        <p style="margin:0;font-size:14px;line-height:1.55;color:#d9c4b7;">
          Talk naturally hands-free. Play your local phone audio files &amp; multi-song mixes natively inside TuneMind without leaving the app, or ask Voice to open your chosen music player (Spotify, YouTube Music, Boomplay, Audiomack &amp; more) straight to any song or artist. Voice also reads your live stats, Song Cards, Fresh &amp; Resting Vault, Streaks, Wraps, and builds playlists on command.
        </p>
      </div>

      <div style="margin-bottom:14px;padding:14px 16px;background:#2a1b16;border-radius:12px;">
        <p style="margin:0 0 4px;font-size:15px;font-weight:700;color:#ffb17b;">2. Music Research Chat (${chatMo} queries/mo · ${chatDaily}/day · ${deepMo} Deep Research)</p>
        <p style="margin:0;font-size:14px;line-height:1.55;color:#d9c4b7;">
          Connected directly with your Voice conversations. Track down half-remembered songs from lyrics or vibes, explore samples and artist journeys, inspect your Song Cards &amp; Resting Vault, and save playable playlists with tappable cards.
        </p>
      </div>

      <div style="margin-bottom:22px;padding:14px 16px;background:#2a1b16;border-radius:12px;">
        <p style="margin:0 0 4px;font-size:15px;font-weight:700;color:#ffb17b;">3. For You Drops &amp; World Chart Wildcards (${forYouMo} drops/mo)</p>
        <p style="margin:0;font-size:14px;line-height:1.55;color:#d9c4b7;">
          Fresh daily song picks calibrated to Familiar, Balanced, or Explore — plus 48-hour World Chart Wildcards across Global, Kenya, Nigeria, South Africa, UK, and US. Save any pick or launch it straight in your preferred music player.
        </p>
      </div>

      <div style="border-top:1px solid rgba(255,189,145,0.14);padding-top:16px;">
        <p style="margin:0 0 8px;font-size:13px;font-weight:700;color:#faf0e7;">Try saying or asking first:</p>
        <ul style="margin:0;padding-left:18px;color:#d9c4b7;font-size:13.5px;line-height:1.65;">
          <li>“Play a chill mix from my phone files.”</li>
          <li>“What are my top songs this week, and what’s resting in my Vault?”</li>
          <li>“Craft 4 late-night love songs and save them to a playlist.”</li>
        </ul>
      </div>
    </div>

    <p style="margin:20px 0 0;font-size:12.5px;line-height:1.6;color:#b59c8e;text-align:center;">
      M-Pesa memberships renew manually — you are never auto-billed. Need help? Reply or email
      <a href="mailto:support@tunemind.co" style="color:#ffb17b;">support@tunemind.co</a> with order ref ${safeOrder}.
    </p>
  </div>
</body>
</html>`;

  const text = [
    `Welcome to ${tierName}!`,
    ``,
    `Your M-Pesa payment has been verified and your account is now unlocked on Android.`,
    ``,
    `Payment Receipt:`,
    `- Plan: ${tierName} (30 Days)`,
    `- Amount Paid: KSh ${input.amountKes}`,
    `- M-Pesa Receipt: ${input.receipt}`,
    `- Valid Until: ${validUntil}`,
    `- Order Ref: ${safeOrder}`,
    ``,
    `What you can enjoy right now:`,
    `1. Autonomous AI Voice (${voiceMin} min/mo, ${voiceDaily} min/day): Hands-free music assistant. Plays local phone audio files & mixes inside TuneMind without leaving the app, opens your preferred player (Spotify, YouTube Music, Boomplay, Audiomack, etc.) straight to your song, and accesses your stats, Song Cards, Resting Vault, Streaks, Wraps & playlists.`,
    `2. Music Research Chat (${chatMo} queries/mo, ${chatDaily}/day, ${deepMo} Deep Research): Shared live context with Voice, lyrics detective, song stories & samples, Vault insights, and tappable Song & Playlist Cards.`,
    `3. For You & World Chart Wildcards (${forYouMo} drops/mo): Daily personalized picks (Familiar / Balanced / Explore) plus 48-hour regional World Chart Wildcards ready to save or open in your preferred player.`,
    ``,
    `Open TuneMind on Android using this same account to get started.`,
    `Support: support@tunemind.co`
  ].join('\n');

  return { subject, html, text };
}

export async function sendSubscriptionWelcomeEmail(input: SubscriptionWelcomeEmailInput): Promise<boolean> {
  const apiKey = (process.env.RESEND_API_KEY || '').trim();
  if (!apiKey) return false;
  if (sentOrderIds.has(input.orderId)) return false;

  const db = getSupabaseAdminClient();
  if (!db) return false;

  try {
    const userRes = await db.auth.admin.getUserById(input.userId);
    const email = userRes.data?.user?.email?.trim();
    if (!email) {
      console.warn('[SubscriptionEmailService] No email found for subscriber', { orderId: input.orderId });
      return false;
    }

    const from = (process.env.TUNEMIND_FROM_EMAIL || 'TuneMind <hello@tunemind.co>').trim();
    const rendered = buildSubscriptionWelcomeEmail(input);

    const response = await fetch('https://api.resend.com/emails', {
      method: 'POST',
      signal: AbortSignal.timeout(8_000),
      headers: {
        Authorization: `Bearer ${apiKey}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        from,
        to: [email],
        reply_to: 'support@tunemind.co',
        subject: rendered.subject,
        html: rendered.html,
        text: rendered.text,
      }),
    });

    if (!response.ok) {
      console.warn('[SubscriptionEmailService] Resend API returned non-OK', {
        orderId: input.orderId,
        status: response.status,
      });
      return false;
    }

    sentOrderIds.add(input.orderId);
    if (sentOrderIds.size > 500) {
      const oldest = sentOrderIds.values().next().value;
      if (oldest) sentOrderIds.delete(oldest);
    }
    console.info('[SubscriptionEmailService] Welcome & receipt email sent', {
      orderId: input.orderId,
      tier: input.tier,
    });
    return true;
  } catch (err) {
    console.warn('[SubscriptionEmailService] Email send skipped due to error', {
      orderId: input.orderId,
      error: err instanceof Error ? err.message : String(err),
    });
    return false;
  }
}
