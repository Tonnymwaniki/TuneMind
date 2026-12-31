import {
  classifyNewsCategory,
  parseRssXmlItems,
  toVerifiedSourcesFromUrls
} from './MusicNewsDesk';
import { GeminiChatAgentService } from './GeminiChatAgentService';
import * as adapter from './GeminiAdapter';

describe('MusicNewsDesk', () => {
  const originalKey = process.env.GEMINI_API_KEY;

  afterEach(() => {
    jest.restoreAllMocks();
    if (originalKey === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = originalKey;
  });

  it('parses RSS XML items safely and classifies music categories accurately', () => {
    const xml = `<?xml version="1.0" encoding="UTF-8"?>
    <rss version="2.0"><channel>
      <item>
        <title><![CDATA[Bien Announces East Africa Stadium Tour Dates for 2027]]></title>
        <link>https://www.musicinafrica.net/magazine/bien-announces-tour</link>
        <pubDate>Wed, 30 Dec 2026 09:00:00 GMT</pubDate>
        <description><![CDATA[<p>Kenyan star Bien unveils Nairobi and Kampala live dates.</p>]]></description>
      </item>
      <item>
        <title>Burna Boy Drops New Single &amp; Official Video</title>
        <link>https://www.billboard.com/music/burna-boy-new-single</link>
        <pubDate>Tue, 29 Dec 2026 14:00:00 GMT</pubDate>
        <description>Burna Boy releases his first track ahead of his next album.</description>
      </item>
      <item>
        <title>Unsafe HTTP link should be rejected</title>
        <link>http://insecure.example.com/item</link>
      </item>
    </channel></rss>`;

    const items = parseRssXmlItems(xml, {
      name: 'Music In Africa',
      url: 'https://www.musicinafrica.net/rss.xml',
      regions: ['ke', 'africa', 'global']
    });

    expect(items).toHaveLength(2);
    expect(items[0].title).toContain('Bien Announces East Africa Stadium Tour');
    expect(items[0].pubDateLabel).toBe('Dec 30');
    expect(classifyNewsCategory(items[0].title, items[0].summary)).toBe('TOUR ALERT');
    expect(items[1].title).toBe('Burna Boy Drops New Single & Official Video');
    expect(classifyNewsCategory(items[1].title, items[1].summary)).toBe('NEW DROP');
  });

  it('converts verified URLs into clean domain-labelled verified sources', () => {
    const sources = toVerifiedSourcesFromUrls([
      'https://www.billboard.com/charts/hot-100/',
      'https://www.musicinafrica.net/magazine/test',
      'https://www.billboard.com/charts/hot-100/',
      'http://unsafe.local/foo'
    ]);
    expect(sources).toHaveLength(2);
    expect(sources[0].domain).toBe('billboard.com');
    expect(sources[1].domain).toBe('musicinafrica.net');
  });

  it('synthesizes silent background web research directly into reply_text and verified_sources', async () => {
    process.env.GEMINI_API_KEY = 'fixture';
    jest.spyOn(global, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      status: 'completed',
      steps: [
        { type: 'google_search_result', result: [{ search_suggestions: '<div>chips</div>' }] },
        {
          type: 'model_output',
          content: [{
            type: 'text',
            text: 'Spotify launched in Kenya on February 23, 2021, so there was no official 2019 Spotify Kenya chart.',
            annotations: [{ type: 'url_citation', url: 'https://www.businessdailyafrica.com/bd/lifestyle/music/spotify-kenya' }]
          }]
        }
      ]
    })));
    jest.spyOn(adapter, 'callGeminiMessagesWithTools').mockResolvedValueOnce({
      model: 'gemini-3.8-flash',
      content: [{
        type: 'tool_use',
        name: 'research_music_web',
        id: 'r1',
        input: { purpose: 'verify_claim', topic: 'Spotify launch Kenya', market: 'Kenya', period: '2019' }
      }]
    } as any);

    const res = await new GeminiChatAgentService().runChatTurn({
      message: 'What was #1 on Spotify Kenya in 2019?',
      grounding_ui: true,
      user_id: 'fixture'
    });

    expect(res.reply_text).toContain('February 23, 2021');
    expect(res.reply_text).not.toContain('Here’s what I found from live sources');
    expect(res.verified_sources).toHaveLength(1);
    expect(res.verified_sources?.[0].domain).toBe('businessdailyafrica.com');
  });
});
