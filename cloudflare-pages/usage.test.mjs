import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';

const source = readFileSync(new URL('../backend/public/usage.js',import.meta.url),'utf8');
function page(blocked=false, send=()=>Promise.resolve()) {
  const events=[], store=new Map();
  const choice={addEventListener(type,fn){this[type]=fn}};
  const doc={currentScript:{dataset:{project:'phc_test',route:'/'}},querySelector:()=>choice,
    addEventListener(type,fn){this[type]=fn}};
  const ctx={document:doc, navigator:{globalPrivacyControl:blocked}, crypto, URLSearchParams,
    location:{origin:'https://preview.pages.dev',search:'?utm_source=whatsapp&utm_campaign=private_text&token=hidden'},
    localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v),removeItem:k=>store.delete(k)},
    fetch:(url,options)=>{events.push(JSON.parse(options.body));return send(url,options)}};
  vm.runInNewContext(source,ctx);
  return {choice,events,click:()=>doc.click({target:{closest:()=>({hostname:'play.google.com',pathname:'/store/apps/details'})}})};
}
test('opt-in, explicit campaign fields only, no auth URL, revocation, ID rotation',()=>{
  const {choice,events,click}=page();
  click(); assert.equal(events.length,0);
  choice.checked=true;choice.change();click();
  assert.deepEqual(events.map(x=>x.event),['$pageview','tm_store_clicked']);
  assert.equal(events[0].properties.utm_source,'whatsapp');
  assert.equal(events[0].properties.environment,'test');
  assert.doesNotMatch(JSON.stringify(events),/private_text|hidden/);
  choice.checked=false;choice.change();click();assert.equal(events.length,2);
  choice.checked=true;choice.change();assert.notEqual(events[0].properties.distinct_id,events[2].properties.distinct_id);
});
test('global privacy control and network failure',()=>{
  const p=page(true);p.choice.checked=true;p.choice.change();p.click();assert.equal(p.events.length,0);
  const offline=page(false,()=>Promise.reject(new Error()));offline.choice.checked=true;offline.choice.change();offline.click();
});
if(process.env.TM_POSTHOG_SMOKE==='yes') test('one synthetic website preview event',async()=>{
  let pending;
  const p=page(false,(url,options)=>{
    const body=JSON.parse(options.body);
    body.api_key=process.env.POSTHOG_PROJECT_TOKEN;
    assert.equal(body.properties.environment,'test');
    pending=fetch(url,{...options,body:JSON.stringify(body)});
    return pending;
  });
  p.choice.checked=true;p.choice.change();
  assert.equal((await pending).status,200);
});
