import { getSupabaseAdminClient } from '../../config/supabase';
import { playAccount, syncPlayPurchase } from './GooglePlaySubscriptions';

const mockRequest = jest.fn();
jest.mock('google-auth-library', () => ({
  GoogleAuth: class { getClient() { return { request: mockRequest }; } },
  OAuth2Client: class {},
}));
jest.mock('../../config/supabase', () => ({ getSupabaseAdminClient: jest.fn() }));

describe('Play purchase verification', () => {
  const buyer = '36b2117e-0672-4a01-a172-9fd0b8d5b7aa';
  const token = 'test_purchase_token_accepted';
  const configuration = {
    GOOGLE_PLAY_SERVICE_ACCOUNT_JSON: '{}',
    GOOGLE_PLAY_TOKEN_ENCRYPTION_KEY: '31'.repeat(32),
  };
  const previous = new Map(Object.keys(configuration).map(name => [name, process.env[name]]));
  const storedRecord = jest.fn();
  const row = jest.fn();
  const googlePurchase = (state: string, account = playAccount(buyer)) => ({
    status: 200,
    data: {
      subscriptionState: 'SUBSCRIPTION_STATE_' + state,
      acknowledgementState: 'ACKNOWLEDGEMENT_STATE_PENDING',
      externalAccountIdentifiers: { obfuscatedExternalAccountId: account },
      lineItems: [{ productId: 'tunemind_ultra', offerDetails: { basePlanId: 'ultra-monthly' },
        expiryTime: '2099-01-01T00:00:00Z' }],
    },
  });

  beforeEach(() => {
    Object.assign(process.env, configuration);
    jest.resetAllMocks();
    row.mockResolvedValue({ data: null });
    storedRecord.mockResolvedValue({ data: true });
    jest.mocked(getSupabaseAdminClient).mockReturnValue({
      from: () => ({ select: () => ({ eq: () => ({ maybeSingle: row }) }) }),
      rpc: storedRecord,
    } as unknown as ReturnType<typeof getSupabaseAdminClient>);
  });
  afterAll(() => {
    for (const [name, value] of previous) {
      if (value === undefined) delete process.env[name];
      else process.env[name] = value;
    }
  });

  test('rejects an invalid token and an account mismatch without recording or acknowledging a purchase', async () => {
    mockRequest.mockResolvedValueOnce({ status: 400 })
      .mockResolvedValueOnce(googlePurchase('ACTIVE', playAccount('different_account')));
    await expect(syncPlayPurchase(token, buyer)).resolves.toBe(false);
    await expect(syncPlayPurchase(token, buyer)).resolves.toBe(false);
    expect(storedRecord).not.toHaveBeenCalled();
    expect(mockRequest.mock.calls.every(([request]) => request.method === 'GET')).toBe(true);
  });

  test('records an owned token before acknowledging and enables it only after acknowledgement', async () => {
    mockRequest.mockResolvedValueOnce(googlePurchase('ACTIVE')).mockResolvedValueOnce({ status: 204 });
    await expect(syncPlayPurchase(token, buyer)).resolves.toBe(true);
    expect(storedRecord.mock.calls.map(([, record]) => record.p_acknowledged)).toEqual([false, true]);
    expect(storedRecord.mock.calls[0][1]).toMatchObject({ p_user: buyer, p_product: 'tunemind_ultra' });
    expect(JSON.stringify(storedRecord.mock.calls)).not.toContain(token);
    expect(mockRequest.mock.calls[1][0].url).toMatch(/:acknowledge$/);
  });

  test.each(['ON_HOLD', 'EXPIRED', 'PENDING'])('does not acknowledge or grant access for %s', async state => {
    mockRequest.mockResolvedValueOnce(googlePurchase(state));
    await expect(syncPlayPurchase(token, buyer)).resolves.toBe(false);
    expect(storedRecord).toHaveBeenCalledTimes(1);
    expect(mockRequest).toHaveBeenCalledTimes(1);
  });
});
