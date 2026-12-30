import type {ChatAgentRequest, ChatRichTrackCard} from './GeminiChatAgentService';

export const mixTool = {
  name:'curate_verified_music',
  description:'Compare already found recordings with private listening and build a read-only playlist draft. Call after catalog, chart, history or phone searches. Returns only real candidates, actual known duration and any shortfall.',
  input_schema:{type:'object',properties:{
    name:{type:'string'},
    mode:{type:'string',enum:['playlist','compare_history','outside_rotation','personal_matches']},
    target_minutes:{type:'integer'},max_tracks:{type:'integer'},
    no_repeat_artists:{type:'boolean'},exclude_resting:{type:'boolean'},
    exclude_heard:{type:'boolean'},local_only:{type:'boolean'},
    ordered_tracks:{type:'array',description:'Optional exact subset and preferred sequence for the requested energy arc.',
      items:{type:'object',properties:{title:{type:'string'},artist:{type:'string'}},required:['title','artist']}}
  },required:['mode']}
};

const norm=(v:unknown)=>String(v??'').normalize('NFKC').toLowerCase().trim().replace(/\s+/g,' ');
const key=(t:{title:string;artist?:string})=>JSON.stringify([norm(t.title),norm(t.artist)]);

export function curateRecordings(pool:ChatRichTrackCard[],req:ChatAgentRequest,input:Record<string,any>) {
  const recent=new Map((req.rolling_history||[]).map(t=>[key(t),t]));
  const resting=new Set((req.vault_tracks||[]).map(key));
  const fresh=new Set((req.fresh_tracks||[]).map(key));
  const picks=new Set((req.for_you_picks||[]).map(key));
  const counts=new Map<string,number>();
  for(const r of recent.values()) counts.set(norm(r.artist),(counts.get(norm(r.artist))||0)+(Number(r.playCount)||1));
  const preference=(t:ChatRichTrackCard)=>Number(picks.has(key(t)))*3 + Number(fresh.has(key(t)))*2 +
    Math.log1p(counts.get(norm(t.artist))||0) - Number(resting.has(key(t)))*4;
  const order=new Map<string,number>();
  if(Array.isArray(input.ordered_tracks)) input.ordered_tracks.slice(0,60).forEach((t:any,i:number)=>{
    if(t?.title && t.artist) order.set(key(t),i);
  });
  const candidates=pool.filter(t=> t.title && t.artist && (!order.size || order.has(key(t))) &&
    (!input.local_only || t.is_local_file) && (!input.exclude_resting || !resting.has(key(t))) &&
    (!(input.exclude_heard || input.mode==='outside_rotation') || !recent.has(key(t))));
  if(order.size) candidates.sort((a,b)=>order.get(key(a))!-order.get(key(b))!);
  else if(input.mode!=='compare_history') candidates.sort((a,b)=>preference(b)-preference(a));
  const target=Math.max(0,Math.min(360,Number(input.target_minutes)||0))*60000;
  const max=Math.min(60,Math.max(1,Math.floor(Number(input.max_tracks)||(target?60:8))));
  const tracks:ChatRichTrackCard[]=[];
  const used=new Set<string>();
  let total=0;
  for(const t of candidates) {
    if(tracks.length>=max) break;
    if(input.no_repeat_artists && used.has(norm(t.artist))) continue;
    const duration=Number(t.duration_ms)||0;
    if(target && (duration<=0 || duration+total>target)) continue;
    total+=Math.max(duration,0);
    tracks.push(t);
    used.add(norm(t.artist));
  }
  return {tracks,report:{
    coverage:'Available catalog pool and recent listening snapshot only. Absent is not never played.',
    known_duration_ms:total,missing_durations:tracks.filter(t=>!t.duration_ms).length,
    shortfall_ms:Math.max(0,target-total),
    items:tracks.map(t=>({title:t.title,artist:t.artist,plays:recent.get(key(t))?.playCount??null,
      in_snapshot:recent.has(key(t)),resting:resting.has(key(t)),fresh:fresh.has(key(t)),for_you:picks.has(key(t))}))
  }};
}
