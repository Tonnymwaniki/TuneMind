// Source-level regression checks. These do not render Compose or exercise TalkBack.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
const file = path => readFileSync(new URL('./app/src/main/java/com/tunemind/app/' + path, import.meta.url), 'utf8');
const form = file('ui/feedback/ListenerInvitation.kt');
const host = file('ui/components/StudioFeaturePage.kt');
const main = file('MainActivity.kt');
const home = file('ui/screens/PulseAgentScreen.kt');

test('Home invitation follows Chat, precedes mix, and is guarded from offscreen exposure', () => {
  assert.match(home, /\.verticalScroll\(scrollState\)[\s\S]*ListeningHealthPrompt\(\)[\s\S]*Open Chat[\s\S]*listenerFeedback\(\)[\s\S]*SuggestedMixCard\(/);
  assert.match(main, /if \(authSession\.isSupabaseAuthenticated\)[\s\S]{0,250}ListenerInvitation\([\s\S]{0,300}baseVisible && pagerState\.settledPage == 1[\s\S]{0,200}!realtimeState\.isSessionActive/);
  assert.match(form, /home && resumed && !hasStudioWindow\(\)/);
  assert.match(form, /boundsInWindow\(\)\.height/);
});

test('accessibility contracts for choices, dismiss, live notices and touch targets', () => {
  for (const piece of ['selectableGroup()', 'Role.RadioButton', 'Role.Checkbox', 'heading()',
    'Dismiss feedback invitation', 'liveRegion = LiveRegionMode.Polite']) assert.ok(form.includes(piece), piece);
  assert.equal(form.match(/heightIn\(min = 48.dp\)/g)?.length, 2);
  assert.equal(form.match(/liveRegion = LiveRegionMode.Polite/g)?.length, 2);
});

test('small-screen contract uses scrolling and IME insets without fixed text heights', () => {
  assert.match(form, /StudioFeaturePage\("Share feedback", onBack = [^\n]+\) \{/);
  assert.match(host, /fun StudioFeaturePage\([\s\S]{0,200}scroll: Boolean = true/);
  assert.match(host, /fun StudioPageContent[\s\S]*safeDrawing\).imePadding\(\)[\s\S]*if \(scroll\) Modifier.verticalScroll/);
  assert.doesNotMatch(form,/\.requiredWidth\(|\.height\(|maxLines = 1\b/);
  assert.match(form,/minLines = 3, maxLines = 7/);
});

test('consent-gated event names stay separate from submitted text', () => {
  const analytics = file('ProductAnalytics.kt');
  assert.match(analytics, /fun track\([\s\S]*!allowed\(c\)[\s\S]*PostHog.capture\("tm_" \+ event.name/);
  for (const suffix of ['invitation_shown','invitation_dismissed','opened','submitted','submission_failed']) {
    assert.ok(form.includes('Event.feedback_' + suffix));
    assert.ok(analytics.includes('feedback_' + suffix));
  }
  assert.doesNotMatch(form, /PostHog\.|PlayStoreReview|openPlayStoreListing/);
});
