import { GeminiChatAgentService } from './GeminiChatAgentService';
import * as adapter from './GeminiAdapter';
import * as catalog from '../../api/v1/musicProfiles';
import { parseResearch, researchDate, publicQuery, sourceUrl, withRecordingLinks } from './MusicResearch';

describe('Research Chat', () => {
  const key = process.env.GEMINI_API_KEY;
  afterEach(() => {
    jest.restoreAllMocks();
    if (key === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = key;
  });

  it('limits search to public fields and rejects credential-like queries and unsafe links', () => {
    expect(publicQuery({topic:'Music charts',market:'Kenya',period:'February 2022',user_email:'private'})).toBe('Music charts Kenya February 2022');
    expect(publicQuery({topic:'x@example.org'})).toBe('');
    for (const url of ['https://localhost/', 'http://example.org','https://u:p@example.org','file:///tmp','https://127.0.0.1']) expect(sourceUrl(url)).toBe('');
  });

  it('requires a complete source-backed response and uses the local date', () => {
    expect(publicQuery({topic:'Who released this?'})).toBeTruthy();
    expect(researchDate('Africa/Nairobi',new Date('2024-12-31T22:00:00Z'))).toBe('2025-01-01');
    expect(parseResearch({steps:[{type:'model_output',content:[{type:'text',text:'Uncited'}]}]})).toBeUndefined();
  });

  it('never substitutes a US chart for a missing global feed or passes off an unfiltered list as a genre', async () => {
    const api = jest.spyOn(global, 'fetch').mockResolvedValueOnce(new Response('',{status:503}));
    const unavailable = await catalog.fetchOpenMusicCharts({ country:'global' });
    expect(unavailable.entries).toHaveLength(0);
    expect(api).toHaveBeenCalledTimes(1);
    api.mockResolvedValueOnce(new Response(JSON.stringify({feed:{results:[{
      name:'Jazz',artistName:'Example',genres:[{name:'Rock'}]
    }]}})));
    expect((await catalog.fetchOpenMusicCharts({country:'ke',genre:'Jazz'})).entries).toHaveLength(0);
  });

  it('retains an exact catalog URL and safely encodes fallback searches', async () => {
    const url = 'https://www.deezer.com/track/123';
    const result = await withRecordingLinks({title:'A & B', artist:'C',provider_links:[url]});
    expect(result.provider_links).toHaveLength(9);
    expect(result.provider_links).toContain(url);
    expect(result.provider_links).toContain('https://open.spotify.com/search/A%20%26%20B%20C');
    expect((await withRecordingLinks({title:'Private', artist:'C',is_local_file:true})).provider_links).toBeUndefined();
  });

  it('returns sources and verified cards without swapping artists, versions or executing a web action', async () => {
    process.env.GEMINI_API_KEY = 'fixture';
    const search = jest.spyOn(global, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      status:'completed',steps:[
        {type:'google_search_result',result:[{search_suggestions:'<div>fixture</div>'}]},
        {type:'model_output',content:[{type:'text',text:'Source text',annotations:[{type:'url_citation',url:'https://example.org/archive'}]}]}
      ]
    })));
    jest.spyOn(catalog,'searchOpenMusicCatalog').mockResolvedValue({search_type:'track',tracks:[
      {title:'Example',artist:'First',trackId:'1'}, {title:'Example (Live)',artist:'First',trackId:'2'}
    ]} as any);
    const tool = (name:string,input:any) => ({type:'tool_use',name,id:name,input});
    jest.spyOn(adapter,'callGeminiMessagesWithTools')
      .mockResolvedValueOnce({model:'fixture',content:[
        tool('research_music_web',{purpose:'historical_charts',topic:'music charts',market:'Kenya',period:'February 2022'}),
        tool('search_global_songs_and_charts',{mode:'song_search',query:'Example'})
      ]} as any)
      .mockResolvedValueOnce({model:'fixture',content:[tool('submit_chat_response',{
        reply_text:'Archive [1]',display_mode:'track_cards',action:'PLAY_TRACK_NOW',
        selected_tracks:[{title:'Example',artist:'Other'},{title:'Example',artist:'First'},{title:'Unknown',artist:'Unknown'}]
      })]} as any);
    const result = await new GeminiChatAgentService().runChatTurn({message:'Find the recording',grounding_ui:true, user_id:'fixture',regenerate:true,local_audio_files:[{title:'Private track',artist:'Secret'}]});
    expect(search).toHaveBeenCalledTimes(1);
    expect(result.google_research?.links).toEqual(['https://example.org/archive']);
    expect(result.google_research?.suggestions).toEqual(['<div>fixture</div>']);
    const body = String(search.mock.calls[0][1]?.body);
    expect(body).not.toContain('Private track');
    expect(JSON.parse(body)).toMatchObject({store:false,tools:[{type:'google_search'}]});
    expect(JSON.stringify((adapter.callGeminiMessagesWithTools as jest.Mock).mock.calls)).not.toContain('Source text');
    expect(result.candidate_tracks.map(t=>[t.title,t.artist])).toEqual([['Example','First']]);
    expect(result.candidate_tracks[0].provider_links).toHaveLength(9);
    expect(result.agent_tool_call).toBeNull();
  });

  it('bounds Google Search thinking level and skips the redundant second Gemini call for pure web research', async () => {
    process.env.GEMINI_API_KEY = 'fixture';
    const search = jest.spyOn(global, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      status: 'completed',
      steps: [
        { type: 'google_search_result', result: [{ search_suggestions: '<div>suggestions</div>' }] },
        { type: 'model_output', content: [{ type: 'text', text: 'Spotify launched in Kenya on Feb 23, 2021.', annotations: [{ type: 'url_citation', url: 'https://example.org/launch' }] }] }
      ]
    })));
    const geminiSpy = jest.spyOn(adapter, 'callGeminiMessagesWithTools')
      .mockResolvedValueOnce({
        model: 'gemini-3.8-flash',
        content: [{
          type: 'tool_use',
          name: 'research_music_web',
          id: 'r1',
          input: { purpose: 'verify_claim', topic: 'Spotify launch Kenya', market: 'Kenya', period: '2019' }
        }]
      } as any);

    const result = await new GeminiChatAgentService().runChatTurn({
      message: 'What was #1 on Spotify Kenya in 2019?',
      grounding_ui: true,
      show_summary: true,
      user_id: 'fixture'
    });

    // Must short-circuit after 1 Gemini call (not 2) once Google Search succeeds alone
    expect(geminiSpy).toHaveBeenCalledTimes(1);
    expect(search).toHaveBeenCalledTimes(1);
    const searchBody = JSON.parse(String(search.mock.calls[0][1]?.body));
    expect(searchBody.model).toBe('gemini-3.5-flash-lite');
    expect(searchBody.generation_config).toEqual({ thinking_level: 'low', max_output_tokens: 750 });
    expect(result.google_research?.text).toContain('Feb 23, 2021');
    expect(result.google_research?.links).toEqual(['https://example.org/launch']);
    expect(result.google_research?.suggestions).toEqual(['<div>suggestions</div>']);
    expect(result.approach_summary).toContain('Google Search');
  });

  it('automatically hydrates verified playable song cards when Google Search names specific tracks', async () => {
    process.env.GEMINI_API_KEY = 'fixture';
    jest.spyOn(global, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      status: 'completed',
      steps: [
        { type: 'google_search_result', result: [{ search_suggestions: '<div>suggestions</div>' }] },
        {
          type: 'model_output',
          content: [{
            type: 'text',
            text: 'In December 2016, "Black Beatles" by Rae Sremmurd topped the Billboard Hot 100, alongside "Starboy" by The Weeknd.',
            annotations: [{ type: 'url_citation', url: 'https://example.org/charts-2016' }]
          }]
        }
      ]
    })));
    jest.spyOn(catalog, 'searchOpenMusicCatalog').mockImplementation(async (title, _type, artist) => ({
      search_type: 'track',
      tracks: [{
        title,
        artist: artist || 'Unknown',
        trackId: `id-${title}`,
        album: 'Verified Album',
        deezerUrl: `https://www.deezer.com/track/${title.length}`
      }]
    }) as any);
    jest.spyOn(adapter, 'callGeminiMessagesWithTools').mockResolvedValueOnce({
      model: 'gemini-3.8-flash',
      content: [{
        type: 'tool_use',
        name: 'research_music_web',
        id: 'r2',
        input: { purpose: 'historical_charts', topic: 'trending song December 2016', period: '2016-12' }
      }]
    } as any);

    const result = await new GeminiChatAgentService().runChatTurn({
      message: 'Which song was trending in December 2016?',
      grounding_ui: true,
      user_id: 'fixture'
    });

    expect(result.display_mode).toBe('track_cards');
    expect(result.candidate_tracks.map((t) => [t.title, t.artist])).toEqual([
      ['Black Beatles', 'Rae Sremmurd'],
      ['Starboy', 'The Weeknd']
    ]);
    expect(result.candidate_tracks[0].provider_links?.length).toBeGreaterThan(0);
    expect(result.reasoning_steps.some((s) => s.includes('playable song card'))).toBe(true);
  });
});
