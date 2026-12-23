import { subject, verifiedAmount, verifiedChange, analyticsConfigured } from './product';

const receipt={orderId:'order',purchaseToken:'token',state:'PROCESSED',createTime:'2026-12-01T00:00:00Z',
  total:{currencyCode:'KES',units:'249',nanos:500000000}};
test('identity is stable and differs between accounts and from raw user IDs',()=>{
  expect(subject('alpha')).toMatch(/^production_[0-9a-f]{64}$/);
  expect(subject('alpha')).not.toBe(subject('beta'));
  expect(subject('alpha')).toBe(subject('alpha'));
});
test('gross charge uses exact verified order money rather than a fixed plan price',()=>{
  expect(verifiedAmount(receipt,'order','token')).toEqual({amount:249.5,currency:'KES',at:Date.parse(receipt.createTime)});
});
test.each([{state:'PENDING'},{state:'REFUNDED'},{orderId:'wrong'},{purchaseToken:'wrong'},
  {total:undefined},{createTime:''}])('rejects non-matching or incomplete order %j',override=>{
  expect(verifiedAmount({...receipt,...override},'order','token')).toBeNull();
});
test('no order lookup from non-production builds',async()=>{
  expect(analyticsConfigured()).toBe(false);
  const lookup=jest.fn();
  await verifiedChange({user:'one',token:'token',hash:'hash',linked:null,plan:'PRO',
    state:'SUBSCRIPTION_STATE_ACTIVE',expiry:Date.now()+5000,checked:new Date().toISOString(),orderId:'order',lookup});
  expect(lookup).not.toHaveBeenCalled();
});
