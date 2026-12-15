import { buildSubscriptionWelcomeEmail } from './SubscriptionEmailService';

describe('SubscriptionEmailService', () => {
  test('renders Pro welcome email with M-Pesa receipt, allowances, and all 3 AI features', () => {
    const email = buildSubscriptionWelcomeEmail({
      orderId: '12345678-aaaa-bbbb-cccc-1234567890ab',
      userId: 'user-1',
      tier: 'PRO',
      amountKes: 249,
      receipt: 'UA98XYZ123',
      allowance: {
        version: 'v3-option-a-249',
        dailyAgentLimit: 5,
        monthlyAgentLimit: 45,
        dailyVoiceMinutesLimit: 5,
        monthlyVoiceMinutesLimit: 20,
        maxContinuousVoiceMinutes: 5,
        monthlyDeepResearchLimit: 2,
        dailyForYouLimit: 1,
        monthlyForYouLimit: 30,
      },
    });

    expect(email.subject).toContain('Welcome to TuneMind Pro');
    expect(email.subject).toContain('KSh 249');
    expect(email.html).toContain('UA98XYZ123');
    expect(email.html).toContain('20 min/mo');
    expect(email.html).toContain('45 queries/mo');
    expect(email.html).toContain('Autonomous AI Voice');
    expect(email.html).toContain('Music Research Chat');
    expect(email.html).toContain('For You Drops');
    expect(email.text).toContain('UA98XYZ123');
  });

  test('renders Ultra welcome email with higher Ultra capacity', () => {
    const email = buildSubscriptionWelcomeEmail({
      orderId: 'abcdef12-aaaa-bbbb-cccc-1234567890ab',
      userId: 'user-2',
      tier: 'ULTRA',
      amountKes: 599,
      receipt: 'UB77ULTRA9',
      allowance: {
        version: 'v3-option-a-599',
        dailyAgentLimit: 15,
        monthlyAgentLimit: 150,
        dailyVoiceMinutesLimit: 15,
        monthlyVoiceMinutesLimit: 75,
        maxContinuousVoiceMinutes: 10,
        monthlyDeepResearchLimit: 10,
        dailyForYouLimit: 2,
        monthlyForYouLimit: 45,
      },
    });

    expect(email.subject).toContain('Welcome to TuneMind Ultra');
    expect(email.subject).toContain('KSh 599');
    expect(email.html).toContain('75 min/mo');
    expect(email.html).toContain('150 queries/mo');
  });
});
