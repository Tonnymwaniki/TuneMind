import { GeminiChatAgentService } from './GeminiChatAgentService';
import * as GeminiAdapter from './GeminiAdapter';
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

  it('calls local device library tool and sets display_mode=none when answering pure text question', async () => {
    jest.spyOn(GeminiAdapter, 'callGeminiMessagesWithTools')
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
          country: 'global',
          chartName: 'Global Top Songs · Deezer Charts'
        }
      ]
    });

    jest.spyOn(GeminiAdapter, 'callGeminiMessagesWithTools')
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
  });
});
