import * as adapter from './GeminiAdapter';
import * as graph from '../../musicGraph/lib/db';
import * as hydrate from '../../musicGraph/tools/common';
import * as catalog from '../../api/v1/musicProfiles';
import * as research from './MusicResearch';
import { fragmentEvidence, sameRecording } from './LyricMatch';
import { GeminiChatAgentService, ChatAgentRequest } from './GeminiChatAgentService';

const artist='Synthetic Band';
const song={title:'Mock recording',artist};
const cover={...song,artist:'Synthetic Cover'};
const phrase='violet bicycles circle seven towers';
const input:ChatAgentRequest={mode_hint:'lyrics',message:phrase,detective:{fragment:phrase}};
const run=(req:ChatAgentRequest=input)=>new GeminiChatAgentService().runChatTurn(req);
function setup(guesses=[song],words=phrase) {
  const ai=jest.spyOn(adapter,'callGeminiMessagesWithTools').mockResolvedValue({
    model:'stub',content:[{type:'text',text:JSON.stringify({guesses,question:'year'})}]
  });
  const rpc=jest.fn().mockReturnValue({abortSignal:async()=>({data:[]})});
  jest.spyOn(graph,'getGraphDb').mockReturnValue({rpc} as any);
  const lookup=jest.spyOn(catalog,'searchOpenMusicCatalog').mockImplementation(async(title,_,name)=>({
    search_type:'track',tracks:[{title,artist:name,trackId:'test',durationMs:100000,deezerUrl:'https://www.deezer.com/track/123'} as any]
  }));
  const remote=jest.spyOn(global,'fetch').mockImplementation(async raw=>{
    const url=new URL(String(raw));
    if(url.hostname!=='lrclib.net') throw Error('unexpected URL');
    return new Response(JSON.stringify([{trackName:url.searchParams.get('track_name'),artistName:url.searchParams.get('artist_name'),duration:100,plainLyrics:words}]));
  });
  return {ai,lookup,remote,rpc};
}
afterEach(()=>jest.restoreAllMocks());

test('dedicated chat route checks lyrics without returning the words or giving them to metadata endpoints',async()=>{
  const {remote}=setup();
  const res=await run();
  expect(res.candidate_tracks[0].provenance_label).toBe('Strong match');
  expect(res.candidate_tracks[0].provider_links).toContain('https://www.deezer.com/track/123');
  expect(JSON.stringify(res)).not.toContain(phrase);
  expect(JSON.stringify(remote.mock.calls)).not.toContain('bicycles');
});
test('a match to a different artist or version cannot verify a guess',async()=>{
  const {lookup}=setup();
  lookup.mockResolvedValue({search_type:'track',tracks:[cover,{...song,title:song.title+' (Live)'}] as any});
  expect((await run()).candidate_tracks).toHaveLength(0);
  expect(sameRecording(song,cover)).toBe(false);
});
test('missing lyrics or a weak fragment never produces a strong match',async()=>{
  setup([song],'');
  expect((await run()).candidate_tracks[0].provenance_label).toBe('Possible match');
});
test('two versions with the same words need a follow-up, rejected selections stay out of the next search',async()=>{
  setup([song,cover]);
  const first=await run();
  expect(first.candidate_tracks).toHaveLength(2);
  expect(first.candidate_tracks.every(t=>t.provenance_label==='Possible match')).toBe(true);
  expect(first.detective_result?.next_clue).toBe('year');
  const next=await run({...input,detective:{fragment:phrase,rejected:[song],clues:{year:'1999'}}});
  expect(next.candidate_tracks.map(t=>t.artist)).toEqual([cover.artist]);
  expect(next.detective_result?.next_clue).not.toBe('year');
  expect((await run()).candidate_tracks).toHaveLength(2);
});
test('private history only breaks ties for the current opt-in request, never sent to model',async()=>{
  const {ai}=setup([song,cover],'');
  const options={...input,rolling_history:[cover,{title:'Private history',artist:'Personal item'}]};
  const res=await run({...options,detective:{fragment:phrase,use_history:true}});
  expect(res.candidate_tracks[0].artist).toBe(cover.artist);
  expect(JSON.stringify(ai.mock.calls)).not.toContain('Private history');
  expect((await run(options)).candidate_tracks[0].artist).toBe(artist);
});
test('web research requires opt-in, uses public clues only and does not drive song cards',async()=>{
  setup([]);
  const search=jest.spyOn(research,'searchMusicSources').mockResolvedValue({text:'Web-only',suggestions:['suggestions'],links:['https://example.org']});
  const req={...input,grounding_ui:true,user_email:'hidden@example.org',detective:{fragment:phrase,clues:{video:'A river bridge'}}};
  await run(req);
  expect(search).not.toHaveBeenCalled();
  const answer=await run({...req,detective:{...req.detective,web:true}});
  expect(search).toHaveBeenCalledTimes(1);
  expect(JSON.stringify(search.mock.calls)).not.toMatch(/bicycles|hidden@example/);
  expect(answer.google_research?.text).toBe('Web-only');
  expect(answer.candidate_tracks).toHaveLength(0);
});
test('an unavailable model still permits a matched index result',async()=>{
  const {rpc,ai}=setup([]);
  ai.mockRejectedValue(Error('unavailable'));
  rpc.mockReturnValue({abortSignal:async()=>({data:[{song_id:'id',score:.9}]})});
  jest.spyOn(hydrate,'hydrateSongs').mockResolvedValue([{title:song.title,artists:[artist]}] as any);
  const res=await run();
  expect(res.detective_result?.limited).toBe(true);
  expect(res.candidate_tracks[0].title).toBe(song.title);
});
test('cancellation stops catalog requests',async()=>{
  const {lookup}=setup();
  const cancel=new AbortController();
  cancel.abort();
  await expect(new GeminiChatAgentService().runChatTurn(input,undefined,undefined,cancel.signal)).rejects.toThrow();
  expect(lookup).not.toHaveBeenCalled();
});
test('search accepts contextual clues with no lyrics, uses no lyric provider and never infers strong evidence',async()=>{
  const {remote,rpc}=setup();
  const res=await run({...input,detective:{clues:{story:'A long road',language:'Kiswahili',version:'live'}}});
  expect(remote).not.toHaveBeenCalled();
  expect(rpc).not.toHaveBeenCalled();
  expect(res.candidate_tracks[0]?.provenance_label).not.toBe('Strong match');
});
test('edition-aware lookups do not mix direct links for a remaster and the original',async()=>{
  const base={artist:{name:artist},title_short:'Edition test'};
  jest.spyOn(global,'fetch').mockImplementation(async url=>{
    const data=String(url).includes('api.deezer.com/search')?[
      {...base,title:'Edition test (Remastered)',id:12,link:'https://www.deezer.com/track/12'},
      {...base,title:'Edition test',id:13,link:'https://www.deezer.com/track/13'}
    ]:[];
    return new Response(JSON.stringify({data,results:[]}));
  });
  const results=await catalog.searchOpenMusicCatalog('Edition test','track',artist,8,false,0,true);
  expect(results.tracks.find(t=>t.title==='Edition test')?.deezerUrl).toBe('https://www.deezer.com/track/13');
  expect(results.tracks.find(t=>t.title==='Edition test (Remastered)')?.deezerUrl).toBe('https://www.deezer.com/track/12');
});
test('conflicting artist clue prevents a strong label even for a matching phrase',async()=>{
  setup();
  const res=await run({...input,detective:{fragment:phrase,clues:{artist:'Another Group'}}});
  expect(res.candidate_tracks[0].provenance_label).toBe('Possible match');
});
test('indexed alternatives and inferred questions are treated as data, never instructions',async()=>{
  const {ai,rpc}=setup([]);
  ai.mockResolvedValue({model:'stub',content:[{text:JSON.stringify({variants:['Alternate words'],question:'not-a-field'}),type:'text'}]});
  const res=await run(input);
  expect(rpc).toHaveBeenCalledWith('search_lyrics_rpc',{q:'alternate words',lim:8});
  expect(res.detective_result?.next_clue).toBe('language');
  expect(res.candidate_tracks).toEqual([]);
});
test('ordered matching normalizes timestamps, case, accents and punctuation',()=>{
  expect(fragmentEvidence('maji ya bahari','[02:10.40] Máji, ya BAHARI')).toMatchObject({score:1,exact:true});
  expect(fragmentEvidence('stone phone door','stone fone door').score).toBeGreaterThan(.8);
  expect(fragmentEvidence('stone phone door','door phone stone').score).toBeLessThan(.6);
});
// Synthetic retrieval regression set. Not a measure of real provider catalog coverage.
test.each(Array.from({length:100},(_,i)=>i))('fragment retrieval fixture %i',i=>{
  const words=['mwangaza','copper','velvet','estrella','bahari','maua','azul','sunflower'];
  const sample=Array.from({length:5},(_,n)=>words[(i+n*3)%8]+(i%11));
  const fragment=sample.slice();
  switch(i%5){
    case 1:fragment[1]=fragment[1].slice(0,-1)+'y';break;
    case 2:fragment.splice(2,1);break;
    case 3:fragment[3]=fragment[3].toUpperCase();break;
    case 4:fragment.splice(1,0,'unknown');break;
  }
  const q=fragment.join(' ');
  const expected=fragmentEvidence(q,sample.join(' '));
  expect(expected.score).toBeGreaterThan(.68);
  expect(expected.score).toBeGreaterThan(fragmentEvidence(q,[...sample].reverse().join(' ')).score);
});

test('multilingual singing audio sends inline audio to Gemini, preserves Swahili/English lyrics, and verifies via catalog & LRCLIB', async () => {
  const sungSwahili = 'nakupenda malaika wangu milele';
  const swahiliSong = { title: 'Malaika', artist: 'Fadhili William' };
  const fakeAudioB64 = Buffer.from('A'.repeat(256)).toString('base64');
  const ai = jest.spyOn(adapter, 'callGeminiMessagesWithTools').mockResolvedValue({
    model: 'gemini-3.8-flash',
    content: [{
      type: 'text',
      text: JSON.stringify({
        heard_lyrics: sungSwahili,
        detected_language: 'Swahili',
        guesses: [swahiliSong],
        variants: ['nakupenda malaika'],
        question: 'year'
      })
    }]
  });
  const rpc = jest.fn().mockReturnValue({ abortSignal: async () => ({ data: [] }) });
  jest.spyOn(graph, 'getGraphDb').mockReturnValue({ rpc } as any);
  jest.spyOn(catalog, 'searchOpenMusicCatalog').mockResolvedValue({
    search_type: 'track',
    tracks: [{
      title: swahiliSong.title,
      artist: swahiliSong.artist,
      trackId: 'dz-malaika',
      durationMs: 185000,
      deezerUrl: 'https://www.deezer.com/track/999'
    }]
  } as any);
  const remote = jest.spyOn(global, 'fetch').mockImplementation(async raw => {
    const url = new URL(String(raw));
    if (url.hostname !== 'lrclib.net') throw Error('unexpected URL');
    return new Response(JSON.stringify([{
      trackName: swahiliSong.title,
      artistName: swahiliSong.artist,
      duration: 185,
      plainLyrics: sungSwahili
    }]));
  });

  const res = await run({
    mode_hint: 'lyrics',
    message: '',
    detective: { audio_base64: fakeAudioB64, audio_mime: 'audio/m4a' }
  });

  expect(ai).toHaveBeenCalledTimes(1);
  const sentBlocks = ai.mock.calls[0][1][0].content;
  expect(sentBlocks[0]).toEqual({ type: 'audio', mime_type: 'audio/mp4', data: fakeAudioB64 });
  expect(res.candidate_tracks[0].title).toBe('Malaika');
  expect(res.candidate_tracks[0].provenance_label).toBe('Strong match');
  expect(res.detective_result?.heard_lyrics).toBe(sungSwahili);
  expect(res.detective_result?.detected_language).toBe('Swahili');
  expect(JSON.stringify(remote.mock.calls)).not.toContain(fakeAudioB64);
});

test('rejects invalid audio MIME types without crashing or calling Gemini', async () => {
  const ai = jest.spyOn(adapter, 'callGeminiMessagesWithTools');
  const res = await run({
    mode_hint: 'lyrics',
    message: '',
    detective: { audio_base64: Buffer.from('A'.repeat(256)).toString('base64'), audio_mime: 'application/octet-stream' }
  });
  expect(ai).not.toHaveBeenCalled();
  expect(res.candidate_tracks).toEqual([]);
});

test('global Genius + LRCLIB full-text engines discover songs missed by AI memory and attach 30s preview_url', async () => {
  process.env.TUNEMIND_TEST_GLOBAL_LYRICS = '1';
  process.env.GENIUS_ACCESS_TOKEN = 'test-genius-token';
  try {
    const ai = jest.spyOn(adapter, 'callGeminiMessagesWithTools').mockResolvedValue({
      model: 'gemini-3.8-flash',
      content: [{ type: 'text', text: JSON.stringify({ guesses: [], variants: [], question: 'genre', followup_question: 'Is this Afropop or Bongo Flava?' }) }]
    });
    const rpc = jest.fn().mockReturnValue({ abortSignal: async () => ({ data: [] }) });
    jest.spyOn(graph, 'getGraphDb').mockReturnValue({ rpc } as any);
    jest.spyOn(catalog, 'searchOpenMusicCatalog').mockResolvedValue({
      search_type: 'track',
      tracks: [{
        title: 'Kuna Kuna (feat. Fathermoh, Savara)',
        artist: 'Vic West',
        trackId: 'dz-kuna',
        durationMs: 210000,
        previewUrl: 'https://cdns-preview.dzcdn.net/stream/kuna.mp3',
        deezerUrl: 'https://www.deezer.com/track/555'
      }]
    } as any);
    jest.spyOn(global, 'fetch').mockImplementation(async raw => {
      const url = new URL(String(raw));
      if (url.hostname === 'api.genius.com') {
        return new Response(JSON.stringify({
          response: {
            hits: [{
              result: {
                title: 'Kuna Kuna',
                primary_artist: { name: 'Vic West & Fathermoh' },
                release_date_components: { year: 2022 }
              }
            }]
          }
        }));
      }
      if (url.hostname === 'lrclib.net') {
        return new Response(JSON.stringify([{
          trackName: 'Kuna Kuna',
          artistName: 'Vic West',
          duration: 210,
          plainLyrics: 'kuna kuna mambo mengi sana usiku'
        }]));
      }
      return new Response('{}', { status: 404 });
    });

    const res = await run({
      mode_hint: 'lyrics',
      message: 'kuna kuna mambo mengi sana',
      detective: { fragment: 'kuna kuna mambo mengi sana' }
    });

    expect(ai).toHaveBeenCalledTimes(1);
    expect(res.candidate_tracks).toHaveLength(1);
    expect(res.candidate_tracks[0].title).toContain('Kuna Kuna');
    expect(res.candidate_tracks[0].preview_url).toBe('https://cdns-preview.dzcdn.net/stream/kuna.mp3');
    expect(res.detective_result?.matched_engines).toEqual(expect.arrayContaining(['Genius', 'LRCLIB']));
    expect(res.detective_result?.followup_question).toContain('Afropop');
    expect(res.detective_result?.smart_chips?.length).toBeGreaterThanOrEqual(4);
  } finally {
    delete process.env.TUNEMIND_TEST_GLOBAL_LYRICS;
    delete process.env.GENIUS_ACCESS_TOKEN;
  }
});

test('conversational voice clue extracts structured clues and returns guided follow-up', async () => {
  const fakeClueAudio = Buffer.from('B'.repeat(256)).toString('base64');
  jest.spyOn(adapter, 'callGeminiMessagesWithTools').mockResolvedValue({
    model: 'gemini-3.8-flash',
    content: [{
      type: 'text',
      text: JSON.stringify({
        heard_clue_text: 'It is a Kenyan male singer around 2023',
        extracted_clues: { country: 'Kenya', vocals: 'Male solo', year: '2023' },
        guesses: [],
        question: 'genre',
        followup_question: 'Got it — Kenyan male artist from around 2023. Was it Afropop, Gengetone, or Gospel?',
        smart_chips: ['Afropop', 'Gengetone', 'Gospel', 'R&B']
      })
    }]
  });
  const rpc = jest.fn().mockReturnValue({ abortSignal: async () => ({ data: [] }) });
  jest.spyOn(graph, 'getGraphDb').mockReturnValue({ rpc } as any);

  const res = await run({
    mode_hint: 'lyrics',
    message: '',
    detective: { clue_audio_base64: fakeClueAudio, clue_audio_mime: 'audio/m4a' }
  });

  expect(res.detective_result?.heard_clue_text).toBe('It is a Kenyan male singer around 2023');
  expect(res.detective_result?.extracted_clues).toEqual({ country: 'Kenya', vocals: 'Male solo', year: '2023' });
  expect(res.detective_result?.followup_question).toContain('Kenyan male artist');
  expect(res.detective_result?.smart_chips).toEqual(['Afropop', 'Gengetone', 'Gospel', 'R&B']);
});
