import { createHash } from 'node:crypto';
import { getSupabaseAdminClient } from '../../config/supabase';

const hash = (s:string) => createHash('sha256').update(s).digest('hex');
export const subject = (user:string) => 'production_' + hash('tunemind:analytics:v1:' + user);
export function analyticsConfigured() {
  return process.env.NODE_ENV === 'production' && process.env.POSTHOG_ENVIRONMENT === 'production'
    && /^phc_[\w-]+$/.test(process.env.POSTHOG_PROJECT_TOKEN || '');
}

export async function setConsent(user:string, enabled:boolean) {
  const db = getSupabaseAdminClient();
  if (!db || (enabled && !analyticsConfigured())) return false;
  const table = db.from('product_analytics_consent');
  if (!enabled) return !(await table.delete().eq('user_id',user)).error;
  const now = new Date().toISOString();
  // Update only the lease on refresh. Never move the original consent date backwards.
  const insert = await table.upsert({user_id:user}, {onConflict:'user_id',ignoreDuplicates:true});
  return !insert.error && !(await table.update({refreshed_at:now}).eq('user_id',user)).error;
}

async function permission(user:string) {
  if (!analyticsConfigured()) return null;
  const db = getSupabaseAdminClient();
  if (!db) return null;
  const row = await db.from('product_analytics_consent').select('opted_in_at')
    .eq('user_id', user).gt('refreshed_at',new Date(Date.now()-86400000).toISOString()).maybeSingle();
  return row.data && !row.error ? Date.parse(row.data.opted_in_at) : null;
}

type Props = {plan?:string; currency?:string; amount?:number};
function eventId(user:string,event:string,key:string) {
  const h = hash([subject(user),event,key].join(':'));
  return [h.slice(0,8),h.slice(8,12),'4'+h.slice(13,16),'8'+h.slice(17,20),h.slice(20,32)].join('-');
}

async function emit(user:string,event:string,key:string,props:Props,at=Date.now()) {
  const since = await permission(user);
  const db = getSupabaseAdminClient();
  if (since == null || !(at >= since) || !db) return;
  const uuid = eventId(user,event,key);
  const ledger = 'product_analytics_sent';
  const claim = await db.from(ledger).insert({event_id:uuid,user_id:user});
  if (claim.error) return;
  try {
    const result = await fetch('https://us.i.posthog.com/i/v0/e/', {
      method:'POST',redirect:'error',signal:AbortSignal.timeout(3500),headers:{'Content-Type':'application/json'},
      body:JSON.stringify({api_key:process.env.POSTHOG_PROJECT_TOKEN,uuid,event,timestamp:new Date(at).toISOString(),
        properties:{...props,distinct_id:subject(user),environment:'production',surface:'backend',
          $geoip_disable:true,$process_person_profile:false}})
    });
    if (result.ok) return;
  } catch { /* Permit a retry on a subsequent verified sync. */ }
  await db.from(ledger).delete().eq('event_id',uuid);
}

export function snapshot(user:string,plan:string) {
  if (!analyticsConfigured() || !['FREE','PRO','ULTRA'].includes(plan)) return;
  void emit(user,'tm_plan_snapshot',plan+new Date().toISOString().slice(0,13),{plan}).catch(()=>{});
}
export function apiFailure(user:string) {
  if (analyticsConfigured()) void emit(user,'tm_api_error',new Date().toISOString().slice(0,13),{}).catch(()=>{});
}

interface Order {
  orderId?:string; purchaseToken?:string; state?:string; createTime?:string;
  total?:{units?:string;nanos?:number;currencyCode?:string};
}
export function verifiedAmount(order:Order,id:string,token:string) {
  const currency = order.total?.currencyCode || '';
  const amount = Number(order.total?.units ?? 0) + Number(order.total?.nanos ?? 0)/1e9;
  const at = Date.parse(order.createTime || '');
  if (order.state !== 'PROCESSED' || order.orderId !== id || order.purchaseToken !== token ||
      !/^[A-Z]{3}$/.test(currency) || !Number.isFinite(amount) || amount<=0 || !Number.isFinite(at)) return null;
  return {currency,amount,at};
}

interface Change {
  user:string; token:string; hash:string; linked:string|null; plan:'PRO'|'ULTRA'; state:string;
  previous?:{state:string;expires_at:string;acknowledged:boolean; product_id:string};
  expiry:number; checked:string; orderId?:string; started?:string;
  lookup:(id:string)=>Promise<unknown>;
}
export async function verifiedChange(change:Change) {
  const {user,token,hash,linked,plan,state,previous,expiry,orderId,checked} = change;
  const since = await permission(user);
  const db = getSupabaseAdminClient();
  if (since == null || !db) return;
  const current = await db.from('play_subscription_purchases').select('verified_at,superseded')
    .eq('token_hash',hash).eq('user_id',user).maybeSingle();
  if (!current.data || current.data.superseded || Date.parse(current.data.verified_at)!==Date.parse(checked)) return;
  if (state==='SUBSCRIPTION_STATE_EXPIRED' || state==='SUBSCRIPTION_STATE_CANCELED') {
    if (previous?.acknowledged && previous.state!==state) {
      await emit(user,state.endsWith('EXPIRED')?'tm_plan_expired':'tm_plan_cancelled',hash+expiry,{plan});
    }
    return;
  }
  if (state!=='SUBSCRIPTION_STATE_ACTIVE' || !(expiry>Date.now()) || !orderId) return;
  const sent = await db.from('product_analytics_sent').select('event_id')
    .eq('event_id',eventId(user,'tm_order_paid',orderId)).maybeSingle();
  if (sent.error || sent.data) return;
  const order = verifiedAmount(await change.lookup(orderId) as Order, orderId, token);
  if (!order || order.at < since) return;
  const {amount,currency,at} = order;
  await emit(user,'tm_order_paid',orderId,{plan,amount,currency},at);
  const start = Date.parse(change.started || '');
  if (linked && !previous?.acknowledged) {
    const old = await db.from('play_subscription_purchases').select('product_id')
      .eq('token_hash',linked).eq('user_id',user).maybeSingle();
    if (old.data?.product_id === (plan==='ULTRA'?'tunemind_pro':'tunemind_ultra')) {
      await emit(user,plan==='ULTRA'?'tm_plan_upgraded':'tm_plan_downgraded',orderId,{plan},at);
    }
  } else if (!previous?.acknowledged && start >= since) {
    await emit(user,'tm_plan_started',orderId,{plan},at);
  } else if (previous?.acknowledged && expiry>Date.parse(previous.expires_at) && at>=Date.parse(previous.expires_at)-86400000) {
    await emit(user,'tm_plan_renewed',orderId,{plan},at);
  }
}
