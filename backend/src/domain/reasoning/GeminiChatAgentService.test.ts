import { GeminiChatAgentService } from './GeminiChatAgentService';
import * as GeminiAdapter from './GeminiHydrogen';
import * as OpenAIAdapter from './OpenAIAdapter';
import * as musicProfiles from '../../api/v1/musicProfiles';

describe('GeminiChatAgentService', () => {
  const originalKey = process.env.GEMINI_API_KEY;

  beforeEach(() => {
    process.env.GEMINI_API_KEY = 'test-gemini-key';
  });

  afterEach(() => {
    jest.restoreAllMocks();
    if (originalKey === undefined) {
      delete process.env.GEMINI_API_KEY;
    } else {
      process.env.GEMINI_API_KEY = originalKey;
    }
  });

  it.each(['AbortError', 'TimeoutError'])('stops the research turn after %s during model work', async (reason) => {
    const controller = new AbortController();
    const provider = jest.spyOn(GeminiAdapter, 'callGeminiHydrogenWithTools')
      .mockImplementationOnce(async (_system, _messages, _tools, _limit, options) => {
        expect(options?.signal).toBe(controller.signal);
        controller.abort(new DOMException('Interrupted fixture', reason));
        return { model: 'fixture', content: [{ type: 'text', text: 'Late response' }] };
      });
    await expect(new GeminiChatAgentService().runChatTurn(
      { user_id: 'test-user', message: 'Explain my music' }, undefined, undefined, controller.signal
    )).rejects.toHaveProperty('name', reason);
    expect(provider).toHaveBeenCalledTimes(1);
  });

  it('calls local device library tool and sets display_mode=none when answering pure text question', async () => {
    jest.spyOn(GeminiAdapter, 'callGeminiHydrogenWithTools')
      .mockResolvedValueOnce({
        model: 'gemini-2.5-flash',
        content: [
          {
            type: 'tool_use',
            id: 'c1',
            name: 'query_local_device_library',
            input: { query: 'Burna', limit: 5 }
          }
        ]
      })
      .mockResolvedValueOnce({
        model: 'gemini-2.5-flash',
        content: [
          {
            type: 'tool_use',
            id: 'c2',
            name: 'submit_chat_response',
            input: {
              reply_text: 'You have 1 local Burna Boy track saved on your phone: Last Last.',
              display_mode: 'none'
            }
          }
        ]
      });

    const svc = new GeminiChatAgentService();
    const res = await svc.runChatTurn({
      user_id: 'test-user',
      message: 'How many Burna songs do I have saved on my phone?',
      has_local_audio_permission: true,
      local_audio_files: [
        { title: 'Last Last', artist: 'Burna Boy', album: 'Love, Damini', duration_ms: 172000 },
        { title: 'Water', artist: 'Tyla', duration_ms: 200000 }
      ]
    });

    expect(res.status).toBe('ok');
    expect(res.display_mode).toBe('none');
    expect(res.candidate_tracks).toHaveLength(0);
    expect(res.reasoning_steps.some((s) => s.includes('Searched local phone audio'))).toBe(true);
    expect(res.reply_text).toContain('Last Last');
  });

  it('attaches ranked chart cards when Gemini invokes charts tool and selects chart_cards', async () => {
    jest.spyOn(musicProfiles, 'fetchOpenMusicCharts').mockResolvedValueOnce({
      chartName: 'Global Top Songs · Deezer Charts',
      country: 'global',
      entries: [
        {
          rank: 1,
          trackId: 'tm_track_1',
          title: 'Apt.',
          artist: 'ROSE & Bruno Mars',
          album: 'APT.',
          genre: 'Pop',
          albumArtUrl: 'https://example.com/art1.jpg',
          previewUrl: null,
          url: 'https://www.deezer.com/track/1',
          durationMs: 170000,
          country: 'global',
          chartName: 'Global Top Songs · Deezer Charts'
        }
      ]
    });

    jest.spyOn(GeminiAdapter, 'callGeminiHydrogenWithTools')
      .mockResolvedValueOnce({
        model: 'gemini-2.5-flash',
        content: [
          {
            type: 'tool_use',
            id: 'c1',
            name: 'search_global_songs_and_charts',
            input: { mode: 'charts', country: 'global', limit: 5 }
          }
        ]
      })
      .mockResolvedValueOnce({
        model: 'gemini-2.5-flash',
        content: [
          {
            type: 'tool_use',
            id: 'c2',
            name: 'submit_chat_response',
            input: {
              reply_text: 'Here is the current #1 track on the global charts.',
              display_mode: 'chart_cards',
              show_chart_entries: true
            }
          }
        ]
      });

    const svc = new GeminiChatAgentService();
    const res = await svc.runChatTurn({
      user_id: 'test-user',
      message: 'Show me what is trending #1 globally right now'
    });

    expect(res.status).toBe('ok');
    expect(res.display_mode).toBe('chart_cards');
    expect(res.chart_title).toContain('Global Top Songs');
    expect(res.chart_entries).toHaveLength(1);
    expect(res.chart_entries[0].rank).toBe(1);
    expect(res.chart_entries[0].title).toBe('Apt.');
    expect(res.chart_entries[0].duration_ms).toBe(170000);
  });

  it('streams tool progress events and resolves playlist tracks with duration_ms and follow_up_suggestions', async () => {
    jest.spyOn(musicProfiles, 'searchOpenMusicCatalog').mockResolvedValueOnce({
      search_type: 'track',
      tracks: [
        {
          trackId: 'tm_track_mms',
          title: 'Make Me Sing',
          artist: 'Diamond Platnumz & AKA',
          album: 'A Boy From Tandale',
          genre: 'Bongo Flava',
          popularity: 80,
          explicit: false,
          durationMs: 252000,
          previewUrl: null,
          audiusStreamUrl: null,
          ytmVideoId: null,
          deezerUrl: null,
          spotifyUri: 'spotify:track:mms',
          albumArtUrl: 'https://example.com/mms.jpg',
          artistImageUrl: null,
          source: 'deezer'
        }
      ]
    });

    jest.spyOn(GeminiAdapter, 'callGeminiHydrogenWithTools')
      .mockResolvedValueOnce({
        model: 'gemini-flash-lite-latest',
        content: [
          {
            type: 'tool_use',
            id: 'c1',
            name: 'update_tunemind_memory_and_playlists',
            input: {
              operation: 'create_playlist',
              playlist_name: 'Afro Fusion Gems',
              tracks: [
                { title: 'Last Last', artist: 'Burna Boy' },
                { title: 'Make Me Sing', artist: 'Diamond Platnumz' }
              ]
            }
          }
        ]
      })
      .mockResolvedValueOnce({
        model: 'gemini-flash-lite-latest',
        content: [
          {
            type: 'tool_use',
            id: 'c2',
            name: 'submit_chat_response',
            input: {
              reply_text: 'Created **Afro Fusion Gems** with your two tracks.',
              display_mode: 'playlist',
              playlist_name: 'Afro Fusion Gems',
              selected_tracks: [
                { title: 'Last Last', artist: 'Burna Boy' },
                { title: 'Make Me Sing', artist: 'Diamond Platnumz & AKA' }
              ],
              action: 'CREATE_TUNEMIND_PLAYLIST',
              follow_up_suggestions: ['Add more Bongo Flava', 'Check play history for Last Last']
            }
          }
        ]
      });

    const events: Array<{ type: string; tool?: string; label: string }> = [];
    const svc = new GeminiChatAgentService();
    const res = await svc.runChatTurn(
      {
        user_id: 'test-user',
        message: 'make a playlist for these two songs',
        chat_history: [
          {
            role: 'assistant',
            text: 'Here are the two songs.',
            tracks: [
              { title: 'Last Last', artist: 'Burna Boy', duration_ms: 172000 },
              { title: 'Make Me Sing', artist: 'Diamond Platnumz', duration_ms: 252000 }
            ]
          }
        ],
        local_audio_files: [
          { title: 'Last Last', artist: 'Burna Boy', album: 'Love, Damini', duration_ms: 172000 }
        ]
      },
      (ev) => events.push(ev)
    );

    expect(res.status).toBe('ok');
    expect(res.display_mode).toBe('playlist');
    expect(res.playlist_name).toBe('Afro Fusion Gems');
    expect(res.playlist_tracks).toHaveLength(2);
    expect(res.playlist_tracks[0].duration_ms).toBe(172000);
    expect(res.playlist_tracks[1].duration_ms).toBe(252000);
    expect(res.agent_tool_call?.action).toBe('CREATE_TUNEMIND_PLAYLIST');
    expect(res.follow_up_suggestions).toEqual([
      'Add more Bongo Flava',
      'Check play history for Last Last'
    ]);
    expect(events.some((e) => e.type === 'tool_start' && e.tool === 'update_tunemind_memory_and_playlists')).toBe(true);
    expect(events.some((e) => e.type === 'tool_done' && e.label.includes('Afro Fusion Gems'))).toBe(true);
  });

  it('never falls back to OpenAI when GEMINI_API_KEY is active, even if OPENAI_API_KEY and AI_PROVIDER=openai are set', async () => {
    const origOpenAI = process.env.OPENAI_API_KEY;
    const origAiProvider = process.env.AI_PROVIDER;
    process.env.OPENAI_API_KEY = 'sk-empty-credits-test';
    process.env.AI_PROVIDER = 'openai';
    try {
      const openAiSpy = jest.spyOn(OpenAIAdapter, 'callOpenAIMessagesWithTools');
      jest.spyOn(GeminiAdapter, 'callGeminiHydrogenWithTools').mockRejectedValueOnce(
        new Error('Gemini HTTP 429: rate limit')
      );

      const svc = new GeminiChatAgentService();
      await expect(
        svc.runChatTurn({
          user_id: 'test-user',
          message: 'Find songs by Burna Boy'
        })
      ).rejects.toThrow('Gemini HTTP 429');
      expect(openAiSpy).not.toHaveBeenCalled();
    } finally {
      if (origOpenAI === undefined) {
        delete process.env.OPENAI_API_KEY;
      } else {
        process.env.OPENAI_API_KEY = origOpenAI;
      }
      if (origAiProvider === undefined) {
        delete process.env.AI_PROVIDER;
      } else {
        process.env.AI_PROVIDER = origAiProvider;
      }
    }
  });
});
