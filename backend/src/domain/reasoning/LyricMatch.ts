// Internal similarity scores, never probabilities. Only compare a bounded fragment.
export function normalizeWords(s: string) {
  return s.normalize('NFKD').toLowerCase().replace(/\p{M}/gu, '')
    .replace(/[’']/g, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
}

function sound(word: string) {
  if (!/^[a-z]{4,}$/.test(word)) return word;
  return word.replace(/ph/g,'f').replace(/ck|qu/g,'k').replace(/(.)\1+/g,'$1')
    .replace(/[aeiou]+/g,'a').replace(/a$/,'');
}

function similarity(a:string, b:string) {
  if (a===b) return 1;
  if (Math.min(a.length,b.length)<4) return 0;
  if (sound(a)===sound(b)) return .78;
  if (Math.abs(a.length-b.length)>1) return 0;
  let i=0;
  while (i<a.length && a[i]===b[i]) i++;
  if (a.length===b.length) {
    if (a.slice(i+1)===b.slice(i+1)) return .8;
    return a[i]===b[i+1] && a[i+1]===b[i] && a.slice(i+2)===b.slice(i+2) ? .8 : 0;
  }
  return a.length>b.length ? +(a.slice(i+1)===b.slice(i))*.8 : +(b.slice(i+1)===a.slice(i))*.8;
}

export function fragmentEvidence(fragment:string, text:string) {
  const q=normalizeWords(fragment).split(' ').filter(Boolean).slice(0,24);
  if (!q.length) return {score:0,exact:false,distinct:0};
  const distinct=new Set(q).size;
  const target=normalizeWords(text.slice(0,18000).replace(/\[\d+:\d+(?:[.:]\d+)?\]/g,' '));
  if ((' '+target+' ').includes(' '+q.join(' ')+' ')) return {score:1,exact:true,distinct};
  // Local alignment preserves word order and penalizes gaps. Keep two columns only.
  let prior=new Float32Array(q.length+1), next=new Float32Array(q.length+1), best=0;
  for(const token of target.split(' ').slice(0,3000)){
    for(let j=1;j<=q.length;j++) {
      next[j]=Math.max(0,prior[j-1]+(similarity(q[j-1],token)||-.45),prior[j]-.32,next[j-1]-.32);
      best=Math.max(best,next[j]);
    }
    [prior,next]=[next,prior];
  }
  return {score:best/q.length,exact:false,distinct};
}

export function sameRecording(a:{title:string;artist:string},b:{title:string;artist:string}) {
  // Preserve version suffixes and primary artist. Covers and remixes are separate choices.
  const title=(s:string)=>normalizeWords(s.replace(/\s*[(\[]feat\.? .+?[)\]]/gi,''));
  const artist=(s:string)=>normalizeWords(s.split(/\s+(?:feat\.?|ft\.?|featuring)\s+|\s*,\s*/i)[0]);
  return !!title(a.title) && !!artist(a.artist) && title(a.title)===title(b.title) && artist(a.artist)===artist(b.artist);
}

/**
 * Relaxed catalog matcher used ONLY when exact `sameRecording` misses due to
 * featured-artist tags, "& / x" artist separators, or "(Official Audio)" noise —
 * while STILL rejecting covers (different primary artist) and distinct live/remix editions.
 */
export function relaxedCatalogMatch(lead:{title:string;artist:string}, hit:{title:string;artist:string}): boolean {
  if (sameRecording(lead, hit)) return true;
  const editionRe = /\b(live|acoustic|remix|sped up|slowed|karaoke|instrumental|cover|tribute)\b/i;
  const leadEd = (lead.title.match(editionRe)?.[0] || '').toLowerCase();
  const hitEd = (hit.title.match(editionRe)?.[0] || '').toLowerCase();
  if (leadEd !== hitEd) return false;

  const cleanTitle = (s: string) =>
    normalizeWords(
      s
        .replace(/\s*[(\[](?:feat\.?|ft\.?|featuring|official\s+(?:audio|video|music\s+video|lyric\s+video)|audio|lyrics?|visualizer|radio\s+edit|single\s+version|album\s+version)[^)\]]*[)\]]/gi, '')
        .replace(/\s+(?:feat\.?|ft\.?|featuring)\s+.+$/i, '')
    );
  const splitArtists = (s: string) =>
    s
      .split(/\s+(?:feat\.?|ft\.?|featuring|&|and|x|with)\s+|\s*[,/&]\s*/i)
      .map(normalizeWords)
      .filter((p) => p.length >= 2);

  const lt = cleanTitle(lead.title);
  const ht = cleanTitle(hit.title);
  if (!lt || !ht) return false;
  const titleMatch =
    lt === ht ||
    (Math.min(lt.length, ht.length) >= 5 && (ht.startsWith(lt + ' ') || lt.startsWith(ht + ' ')));
  if (!titleMatch) return false;

  const la = splitArtists(lead.artist);
  const ha = splitArtists(hit.artist);
  if (!la.length || !ha.length) return false;
  // Primary artist of lead must overlap an artist credit on hit (never match an unrelated cover artist)
  const primaryLead = la[0];
  return ha.some((a) => a === primaryLead || (Math.min(a.length, primaryLead.length) >= 4 && (a.includes(primaryLead) || primaryLead.includes(a))));
}
