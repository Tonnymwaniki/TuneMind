import {discoverCatalog, listeningSnapshot} from './DeepDiscovery';
import {curateRecordings} from './DiscoveryMix';
import {GeminiChatAgentService} from './GeminiChatAgentService';
import * as adapter from './GeminiAdapter';
import {searchMusicSources} from './MusicResearch';

const req = {message:'Find music',rolling_history:[
  {title:'Early',artist:'Artist',playCount:10,lastPlayedAt:'2025-06-01'},
  {title:'New',artist:'Other',playCount:2,lastPlayedAt:'2025-10-01'}
]};
function catalog() {
  return jest.spyOn(global,'fetch').mockImplementation(async raw=>{
    const url=new URL(String(raw));
    const album=(id:number,date:string)=>({id,title:'Edition '+id,record_type:'album',release_date:date});
    const record=(id:number,title:string,rank:number)=>({title,rank,artist:{id:1},id,duration:120});
    let data:any;
    switch(url.pathname){
      case '/search/artist':data={data:[{name:'Artist',id:1,nb_fan:100}]};break;
      case '/artist/1/top':data={data:[{title:'Hit'}]};break;
      case '/artist/1/albums':data={total:101,data:url.searchParams.has('index')?[album(2,'2010-01-01')]:[album(3,'2022-01-01')]};break;
      case '/album/2':data={...album(2,'2010-01-01'),tracks:{data:[record(100,'Early',12),record(101,'Hit',3),record(104,'Mainstream',75)]}};break;
      case '/album/3':data={...album(3,'2022-01-01'),tracks:{data:[record(102,'Rare',4),record(103,'No rank',0)]}};break;
      default:throw Error('unexpected');
    }
    return new Response(JSON.stringify(data));
  });
}
afterEach(()=>{jest.restoreAllMocks()});
test('earliest sampled edition is on a later page and returns the correct track ID',async()=>{
  catalog();
  const report=(await discoverCatalog(req,{mode:'origins',artist:'Artist'})).reports![0];
  expect(report.tracks[0].title).toBe('Early');
  expect(report.tracks[0].card.provider_links).toEqual(['https://www.deezer.com/track/100']);
});
test('rare discoveries exclude hits, missing popularity and played tracks',async()=>{
  catalog();
  const report=(await discoverCatalog(req,{mode:'hidden_gems',artist:'Artist',exclude_recent:true})).reports![0];
  expect(report.tracks.map(t=>t.title)).toEqual(['Rare']);
});
test('release window excludes old items and refuses invalid dates', async()=>{
  catalog();
  expect((await discoverCatalog(req,{mode:'new_releases',artist:'Artist',from:'2024-01-01',to:'2024-03-01'})).reports![0].tracks).toEqual([]);
  expect((await discoverCatalog(req,{mode:'new_releases',artist:'Artist',from:'2024-02-30'})).error).toBeDefined();
});
test('personal sorting is scoped to the supplied listener',()=>{
  expect(listeningSnapshot(req,{mode:'forgotten'}).tracks[0].title).toBe('Early');
  expect(listeningSnapshot({message:'x'},{mode:'artists'}).artists).toHaveLength(0);
});
test('mix enforces time, overplay exclusion, no repeated artists and reports gaps',()=>{
  const pool=['Early','Rare','Another','Resting','Too long','Unknown'].map((title,i)=>({
    title,artist:i<3?'Artist':'Other',duration_ms:[60000,60000,60000,60000,400000,0][i]
  }));
  const result=curateRecordings(pool,{...req,vault_tracks:[pool[3]]},
    {mode:'playlist',no_repeat_artists:true,target_minutes:3,exclude_heard:true,exclude_resting:true});
  expect(result.tracks.map(t=>t.title)).toEqual(['Rare']);
  expect(result.report.shortfall_ms).toBe(120000);
});
test('on timeout, no hidden retries or made-up attribution',async()=>{
  jest.spyOn(adapter,'getGeminiApiKey').mockReturnValue('fixture');
  const call=jest.spyOn(global,'fetch').mockRejectedValue(new DOMException('timeout','TimeoutError'));
  const decision=(name:string,input:any)=>({model:'simulated',content:[{type:'tool_use',id:name,name,input}]});
  const query=decision('research_music_web',{topic:'Music news',purpose:'music_news'});
  jest.spyOn(adapter,'callGeminiMessagesWithTools').mockResolvedValueOnce(query).mockResolvedValueOnce(query)
    .mockResolvedValueOnce(decision('submit_chat_response',{display_mode:'none',reply_text:'I could not verify current news.'}));
  const result=await new GeminiChatAgentService().runChatTurn({message:'News',regenerate:true,grounding_ui:true});
  expect(call).toHaveBeenCalledTimes(1);
  expect(result.google_research).toBeUndefined();
  expect(result.agent_tool_call).toBeNull();
});
test('unsupported purpose never reaches the provider',async()=>{
  const call=jest.spyOn(global,'fetch');
  expect(await searchMusicSources({topic:'Music',purpose:'unrecognized'},'2026-12-30')).toBeUndefined();
  expect(call).not.toHaveBeenCalled();
});
