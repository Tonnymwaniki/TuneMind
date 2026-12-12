import { normalizeKenyanMobile, PayHero } from './PayHero';

const provider = new PayHero('fixture', 3, 'https://example.com/callback');
const order = { id: 'server-order', reference: 'pay-123', amountKes: 10 };
const success = { success: true, reference: 'pay-123', provider: 'm-pesa', status: 'SUCCESS', provider_reference: 'RECEIPT123' };
const entry = { transaction_reference: 'pay-123', provider_reference: 'RECEIPT123', amount: 10, currency: 'KES', channel_id: 3 };
const reply = (data: object) => new Response(JSON.stringify(data));

afterEach(() => jest.restoreAllMocks());

it('accepts Kenyan mobile formats and rejects foreign numbers', () => {
  expect(normalizeKenyanMobile('+254 (712) 345-678')).toBe('0712345678');
  expect(normalizeKenyanMobile('0112345678')).toBe('0112345678');
  expect(normalizeKenyanMobile('+1 555 555 5555')).toBeNull();
});

it('queues an STK with the server order reference and server price', async () => {
  const fetchMock = jest.spyOn(global, 'fetch').mockResolvedValue(reply({ success: true, status: 'QUEUED', reference: 'pay-123' }));
  await expect(provider.initiate({ id: 'server-order', amountKes: 10, phone: '0712345678' })).resolves.toBe('pay-123');
  expect(fetchMock).toHaveBeenCalledWith('https://backend.payhero.co.ke/api/v2/payments', expect.objectContaining({
    method: 'POST', redirect: 'error', body: expect.stringContaining('"external_reference":"server-order"')
  }));
});

it.each(['QUEUED', 'FAILED'])('does not consult the ledger or activate when status is %s', async status => {
  const fetchMock = jest.spyOn(global, 'fetch').mockResolvedValue(reply({ ...success, status }));
  await expect(provider.verify(order)).resolves.toEqual({ state: status === 'FAILED' ? 'failed' : 'pending' });
  expect(fetchMock).toHaveBeenCalledTimes(1);
});

it('requires the authenticated receipt and exact amount', async () => {
  jest.spyOn(global, 'fetch').mockResolvedValueOnce(reply(success)).mockResolvedValueOnce(reply({ transactions: [entry] }));
  await expect(provider.verify(order)).resolves.toEqual({ state: 'paid', receipt: 'RECEIPT123' });
});

it('verifies the order from authenticated status when PayHero returns its amount and external reference', async () => {
  const fetchMock = jest.spyOn(global, 'fetch').mockResolvedValue(reply({
    ...success, reference: 'RECEIPT123', amount: order.amountKes, external_reference: order.id,
  }));
  await expect(provider.verify(order)).resolves.toEqual({ state: 'paid', receipt: 'RECEIPT123' });
  expect(fetchMock).toHaveBeenCalledTimes(1);
});

it.each([{ amount: 9 }, { external_reference: 'different-order' }, { channel_id: 4 }])('rejects mismatching status fields: %j', async mismatch => {
  const fetchMock = jest.spyOn(global, 'fetch').mockResolvedValue(reply({
    ...success, amount: order.amountKes, external_reference: order.id, ...mismatch,
  }));
  await expect(provider.verify(order)).resolves.toEqual({ state: 'review' });
  expect(fetchMock).toHaveBeenCalledTimes(1);
});

it.each([{ amount: 9 }, { channel_id: 4 }, { currency: 'USD' }])('holds mismatched ledger metadata for review: %j', async mismatch => {
  jest.spyOn(global, 'fetch').mockResolvedValueOnce(reply(success))
    .mockResolvedValueOnce(reply({ transactions: [{ ...entry, ...mismatch }] }));
  await expect(provider.verify(order)).resolves.toEqual({ state: 'review' });
});

it('holds a wrong provider reference without trusting the successful status', async () => {
  jest.spyOn(global, 'fetch').mockResolvedValue(reply({ ...success, reference: 'different' }));
  await expect(provider.verify(order)).resolves.toEqual({ state: 'review' });
});
