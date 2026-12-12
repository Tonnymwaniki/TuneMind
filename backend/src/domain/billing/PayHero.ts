interface PaymentOrderReference {
  id: string;
  reference: string;
  amountKes: number;
}

export interface PaymentProvider {
  initiate(order: { id: string; amountKes: number; phone: string }): Promise<string>;
  verify(order: PaymentOrderReference): Promise<
    { state: 'paid'; receipt: string } | { state: 'pending' | 'failed' | 'review' }
  >;
}

export function normalizeKenyanMobile(value: string): string | null {
  const match = value.trim().replace(/[ ()-]/g, '').match(/^(?:\+?254|0)([17]\d{8})$/);
  return match ? '0' + match[1] : null;
}

const base = 'https://backend.payhero.co.ke/api/v2';
const validReference = /^[A-Za-z0-9_-]{1,100}$/;

export class PayHero implements PaymentProvider {
  constructor(private token: string, private channel: number, private callback: string) {}

  private async request(path: string, body?: object): Promise<any> {
    const response = await fetch(base + path, {
      method: body ? 'POST' : 'GET', redirect: 'error', signal: AbortSignal.timeout(12_000),
      headers: { Authorization: 'Basic ' + this.token, 'Content-Type': 'application/json' },
      ...(body ? { body: JSON.stringify(body) } : {})
    });
    if (!response.ok) throw new Error('PayHero request unsuccessful');
    return response.json();
  }

  async initiate(order: { id: string; amountKes: number; phone: string }): Promise<string> {
    const result = await this.request('/payments', {
      amount: order.amountKes, phone_number: order.phone, channel_id: this.channel,
      provider: 'm-pesa', external_reference: order.id, callback_url: this.callback
    });
    if (result.success !== true || result.status !== 'QUEUED' || typeof result.reference !== 'string' ||
        !validReference.test(result.reference)) throw new Error('Unconfirmed STK initiation');
    return result.reference;
  }

  async verify({ id, reference, amountKes }: PaymentOrderReference) {
    const status = await this.request('/transaction-status?reference=' + encodeURIComponent(reference));
    const receipt = status.provider_reference;
    const externalRef = status.external_reference;
    const alternateReference = externalRef === id && status.reference === receipt && typeof receipt === 'string';
    if ((status.reference !== reference && !alternateReference) || status.provider !== 'm-pesa' ||
        (externalRef != null && externalRef !== '' && externalRef !== id)) return { state: 'review' as const };
    if (status.status === 'FAILED') return { state: 'failed' as const };
    if (status.status !== 'SUCCESS' || status.success !== true) return { state: 'pending' as const };
    if (typeof receipt !== 'string' || !validReference.test(receipt)) return { state: 'review' as const };
    if ((status.amount != null && status.amount !== amountKes) || (status.currency != null && status.currency !== 'KES') ||
        (status.channel_id != null && status.channel_id !== this.channel)) return { state: 'review' as const };
    if (externalRef === id && status.amount === amountKes) return { state: 'paid' as const, receipt };
    // Older status payloads may omit the amount or external reference. Require the matching account ledger entry.
    for (let page = 1; page <= 3; page++) {
      const ledger = await this.request('/transactions?page=' + page + '&per=50');
      if (!Array.isArray(ledger.transactions)) return { state: 'review' as const };
      const entries = ledger.transactions.filter((entry: any) =>
        entry.transaction_reference === reference && entry.provider_reference === receipt
      );
      if (entries.length) {
        const exact = entries.length === 1 && entries[0].amount === amountKes &&
          (entries[0].currency == null || entries[0].currency === 'KES') &&
          (entries[0].channel_id == null || entries[0].channel_id === this.channel);
        return exact ? { state: 'paid' as const, receipt } : { state: 'review' as const };
      }
      if (ledger.pagination?.next_page !== page + 1) break;
    }
    return { state: 'pending' as const };
  }
}
