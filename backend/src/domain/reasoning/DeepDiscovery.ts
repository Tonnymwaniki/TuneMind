import type { ChatAgentRequest, ChatRichTrackCard } from './GeminiChatAgentService';
import { publicQuery, researchDate } from './MusicResearch';

const modes = ['origins', 'hidden_gems', 'deep_cuts', 'unheard', 'collaborations', 'journey', 'new_releases', 'release_radar'];
export const discoveryTool = {
  name: 'discover_artist_catalog',
  description: 'Find real playable recordings, early releases, collaborations, less exposed album tracks and new music. Use release_radar for recent listening artists. Dates refer to catalog editions. Never claim a debut or chart absence solely from this tool.',
  input_schema: {type:'object', properties:{
    mode:{type:'string',enum:modes},
    artist:{type:'string',description:'One public artist name. Omit for personal release radar.'},
    artist_id:{type:'string',description:'Only an ID returned by a previous Deezer name lookup to disambiguate.'},
    from:{type:'string',description:'Optional inclusive date YYYY-MM-DD'},
    to:{type:'string',description:'Optional inclusive date YYYY-MM-DD'},
    limit:{type:'integer',description:'One to eight'},
    exclude_recent:{type:'boolean'}, exclude_titles:{type:'array',items:{type:'string'}}
  },required:['mode']}
};
export const listeningTool = {
  name:'explore_listening_history',
  description:'Rank observed favourites, forgotten favourites, personal first/last observations, rotation and recent artist seeds from the available private snapshot. Never treat missing observations as lifetime absence.',
  input_schema:{type:'object',properties:{
    mode:{type:'string',enum:['favourites','forgotten','recent','artists','earliest_observation']},
    artist:{type:'string'},title:{type:'string'},limit:{type:'integer'}
  },required:['mode']}
};

const norm = (v:unknown) => String(v ?? '').normalize('NFKC').trim().toLowerCase().replace(/\s+/g,' ');
const id = (v:unknown) => /^\d{1,16}$/.test(String(v)) ? String(v) : '';
const day = (v:unknown) => {
  const s = String(v ?? '');
  return /^\d{4}-\d\d-\d\d$/.test(s) && Number.isFinite(Date.parse(s)) && new Date(s).toISOString().startsWith(s) ? s : '';
};
const size = (n:unknown) => Math.max(1, Math.min(8, Math.floor(Number(n) || 5)));

export function listeningSnapshot(req:ChatAgentRequest, input:Record<string,any>) {
  const rows = (req.rolling_history ?? []).filter(t => t.title &&
    (!input.artist || norm(t.artist) === norm(input.artist)) && (!input.title || norm(t.title) === norm(input.title)))
    .map(t=>({ title:t.title,artist:t.artist || '',plays:Math.max(0,Number(t.playCount)||0),
      last:Date.parse(t.lastPlayedAt || '') || 0 }));
  const artists = new Map<string,{artist:string;plays:number}>();
  for(const t of rows) {
    if (!t.artist || norm(t.artist) === 'unknown artist') continue;
    const key = norm(t.artist);
    artists.set(key,{artist:t.artist,plays:(artists.get(key)?.plays ?? 0)+t.plays});
  }
  const dated = rows.filter(r=>r.last);
  const sorted = input.mode === 'forgotten'
    ? dated.filter(r=>r.plays>1).sort((a,b)=>a.last-b.last || b.plays-a.plays)
    : input.mode === 'recent' ? dated.sort((a,b)=>b.last-a.last)
    : input.mode === 'earliest_observation' ? dated.sort((a,b)=>a.last-b.last)
    : rows.sort((a,b)=>b.plays-a.plays);
  return {
    coverage:'Only supplied recent library rows. Dates are last recorded plays, never first listens.',
    artists:[...artists.values()].sort((a,b)=>b.plays-a.plays).slice(0,size(input.limit)),
    tracks:input.mode === 'artists' ? [] : sorted.slice(0,size(input.limit)).map(t=>({
      title:t.title, artist:t.artist, play_count:t.plays, last_observed:t.last?new Date(t.last).toISOString():null
    }))
  };
}

type Album = { id:number; title:string; record_type:string; release_date:string; cover_big?:string };
type Row = { title:string; artist:string; date:string; rank:number; album:string; type:string; hit:boolean; seen:boolean; collaboration:boolean; card:ChatRichTrackCard };

export function rankRecordings(rows:Row[], mode:string, limit:number, excludeRecent=false):Row[] {
  const ranks = rows.filter(r=>r.rank>0).map(r=>r.rank).sort((a,b)=>a-b);
  const median = ranks[Math.floor(ranks.length/2)] ?? 0;
  // Measure exposure against the artist sample before applying personal filters.
  const pool = rows.filter(row => {
    if (excludeRecent && row.seen) return false;
    if (mode==='collaborations') return row.collaboration;
    if (mode==='deep_cuts') return row.type === 'album' && !row.hit;
    if (mode==='hidden_gems') return !row.hit && row.rank > 0 && row.rank < median;
    if (mode==='unheard') return !row.seen;
    return true;
  });
  const chronological = ['journey','origins','new_releases','release_radar'].includes(mode);
  const exposure = new Map(ranks.map((rank,index)=>[rank,(ranks.length-index-1)/ranks.length]));
  // Relative exposure within the same artist sample. Unknown rank earns no rarity bonus.
  const score = (r:Row) => (r.seen ? 0 : 0.35) + (r.type==='album'?0.15:0) +
    0.5*(exposure.get(r.rank) ?? 0);
  pool.sort((a,b)=>chronological ?
    (mode==='origins'||mode==='journey'?1:-1)*a.date.localeCompare(b.date) :
    score(b)-score(a) || a.title.localeCompare(b.title));
  const unique = pool.filter((r,i)=>pool.findIndex(t=>norm(t.title)===norm(r.title)&&norm(t.artist)===norm(r.artist))===i);
  if (mode==='journey' && unique.length>limit && limit>1) return Array.from({length:limit},(_,i)=>unique[Math.round(i*(unique.length-1)/(limit-1))]);
  if (chronological) return unique.slice(0,limit);
  const chosen:Row[] = [];
  for(const r of unique) if(!chosen.some(t=>t.album===r.album)) chosen.push(r);
  return [...chosen,...unique.filter(r=>!chosen.includes(r))].slice(0,limit);
}

async function readCatalog(path:string, signal:AbortSignal) {
  try {
    const r=await fetch('https://api.deezer.com/'+path,{signal,redirect:'error'});
    if(!r.ok) return;
    const data:any=await r.json();
    if (!data?.error) return data;
  } catch { /* Partial coverage is reported to the caller. */ }
}

export async function discoverCatalog(req:ChatAgentRequest,input:Record<string,any>,parent?:AbortSignal) {
  const mode = String(input.mode);
  if (!modes.includes(mode)) return {error:'Unsupported discovery mode'};
  const today = researchDate(req.time_zone);
  const recent = mode==='new_releases'||mode==='release_radar';
  const from = input.from ? day(input.from) : recent ? new Date(Date.parse(today)-6*86400000).toISOString().slice(0,10) : '0001-01-01';
  const to = input.to ? day(input.to) : today;
  if(!from || !to || from>to) return {error:'Use a valid calendar interval.'};
  const names = mode==='release_radar'
    ? listeningSnapshot(req,{mode:'artists',limit:3}).artists.map(a=>a.artist)
    : [input.artist];
  const artists = names.map(name=>publicQuery({topic:name})).filter(v=>v && v.length<=80);
  if(!artists.length) return {error:'Ask for an artist name. No usable public artist was supplied.'};
  const deadline = AbortSignal.timeout(11500);
  const signal = parent ? AbortSignal.any([parent,deadline]):deadline;
  const read = (path:string)=>readCatalog(path,signal);
  const exclude = new Set((Array.isArray(input.exclude_titles)?input.exclude_titles:[]).map(norm));
  const reports = await Promise.all(artists.map(async name=>{
    const lookup = await read('search/artist?q='+encodeURIComponent(name)+'&limit=12');
    const matches:any[] = (lookup?.data || []).filter((a:any)=>id(a.id)&&norm(a.name)===norm(name));
    matches.sort((a,b)=>Number(b.nb_fan)-Number(a.nb_fan));
    const artist = input.artist_id ? matches.find(a=>String(a.id)===String(input.artist_id)) :
      matches.length===1 || (matches.length>1 && matches[0].nb_fan>10*Math.max(1,matches[1].nb_fan)) ? matches[0] : undefined;
    if(!artist) return {name, reason:matches.length?'Ambiguous artist. Ask for a known song before choosing.':'No exact artist or provider unavailable.',
      alternatives:matches.slice(0,4).map(a=>({name:a.name,id:a.id})), tracks:[] as Row[]};
    const base = 'artist/'+id(artist.id);
    const [first,top] = await Promise.all([read(base+'/albums?limit=100'),read(base+'/top?limit=20')]);
    const pages = Math.min(4,Math.ceil((Number(first?.total)||0)/100));
    const more = await Promise.all(Array.from({length:Math.max(0,pages-1)},(_,i)=>read(base+'/albums?limit=100&index='+100*(i+1))));
    const albums:Album[] = [first,...more].flatMap(p=>p?.data || []).filter(a=>id(a.id)&&day(a.release_date));
    const filtered = albums.filter(a=>a.release_date>=from && a.release_date<=to && a.release_date<=today)
      .sort((a,b)=>a.release_date.localeCompare(b.release_date));
    const select = recent? [...filtered].reverse() :
      ['hidden_gems','deep_cuts','unheard'].includes(mode)?filtered.filter(a=>a.record_type==='album') : filtered;
    const count = mode==='release_radar'?2:5;
    const choices = select.length?select:filtered;
    const batch = choices.length<=count || recent || mode==='origins' ? choices.slice(0,count) :
      Array.from({length:count},(_,i)=>choices[Math.round(i*(choices.length-1)/(count-1))]);
    const popular = new Set((top?.data || []).map((t:any)=>norm(t.title)));
    const details = await Promise.all(batch.map(a=>read('album/'+a.id)));
    const rows:Row[] = [];
    for(const album of details) {
      if(!album?.tracks?.data || !day(album.release_date) || album.release_date<from || album.release_date>to || album.release_date>today) continue;
      for(const t of album.tracks.data) {
        if(!id(t.id) || !t.title || String(t.artist?.id)!==String(artist.id) || t.readable===false ||
           (req.kids_mode_enabled && t.explicit_lyrics) || exclude.has(norm(t.title))) continue;
        const seen = (req.rolling_history||[]).some(h=>norm(h.title)===norm(t.title)&&norm(h.artist)===norm(name));

        const hit = popular.has(norm(t.title));
        const type=album.record_type;
        const date=album.release_date;
        const link='https://www.deezer.com/track/'+id(t.id);
        const collaboration = /\b(feat\.?|ft\.?|featuring|with)\s/i.test(t.title) || (t.contributors?.length||0)>1;
        const reason=[album.title,date,mode==='hidden_gems'?'Lower relative exposure in this sample':undefined,
          mode==='unheard'?'Absent from recent history':undefined].filter(Boolean).join(' · ');
        rows.push({title:t.title,artist:artist.name,date,album:album.title,type,rank:Number(t.rank)||0,hit,seen,collaboration,
          card:{title:t.title,artist:artist.name,album:album.title,track_id:'deezer:'+t.id,reason,provider_links:[link],
            duration_ms:Number(t.duration)*1000||undefined,album_art_url:album.cover_big?.startsWith('https://')?album.cover_big:undefined}});
      }
    }
    const tracks = mode==='hidden_gems' && !popular.size ? [] : rankRecordings(rows,mode,size(input.limit),input.exclude_recent===true);
    return {name,artist_id:artist.id,assumption:matches.length>1?'Most followed exact-name profile. Check artist identity.':undefined,
      albums_checked:details.filter(Boolean).length,editions_listed:albums.length,total:first?.total,tracks,
      top_list_available:popular.size>0,ranked_tracks_sampled:rows.filter(r=>r.rank>0).length};
  }));
  parent?.throwIfAborted();
  return {mode, from,to, reports,coverage:'Deezer catalog sample, edition dates, artist-relative rank and top list where available. No proof of debut, never charting or never played. Recent history is partial.'};
}
