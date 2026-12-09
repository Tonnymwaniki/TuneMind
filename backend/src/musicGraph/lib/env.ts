import { z } from 'zod';
import { loadEnvironment } from '../../config/env';

loadEnvironment();

const schema = z.object({
  GEMINI_API_KEY: z.string().default(''),
  GEMINI_MODEL: z.string().default('gemini-3.5-flash-lite'),
  GEMINI_EMBED_MODEL: z.string().default('gemini-embedding-001'),
  EMBED_DIM: z.coerce.number().int().positive().default(768),
  SUPABASE_URL: z.string().default(''),
  SUPABASE_SERVICE_ROLE_KEY: z.string().default(''),
  MB_USER_AGENT: z.string().min(5).default('Tunemind/0.1 (hello@tunemind.app)'),
  YOUTUBE_API_KEY: z.string().optional(),
});

export type GraphEnv = z.infer<typeof schema>;

export function getGraphEnv(): GraphEnv {
  return schema.parse({
    GEMINI_API_KEY: (process.env.GEMINI_API_KEY || process.env.GOOGLE_AI_API_KEY || process.env.GOOGLE_API_KEY || '').trim(),
    GEMINI_MODEL: (process.env.GEMINI_MODEL || 'gemini-3.5-flash-lite').trim(),
    GEMINI_EMBED_MODEL: (process.env.GEMINI_EMBED_MODEL || 'gemini-embedding-001').trim(),
    EMBED_DIM: process.env.EMBED_DIM ?? 768,
    SUPABASE_URL: (process.env.SUPABASE_URL || process.env.VITE_SUPABASE_URL || '').trim(),
    SUPABASE_SERVICE_ROLE_KEY: (process.env.SUPABASE_SERVICE_ROLE_KEY || '').trim(),
    MB_USER_AGENT: (process.env.MB_USER_AGENT || 'Tunemind/0.1 (hello@tunemind.app)').trim(),
    YOUTUBE_API_KEY: process.env.YOUTUBE_API_KEY?.trim() || undefined,
  });
}

export function isMusicGraphConfigured(): boolean {
  const e = getGraphEnv();
  return (
    e.SUPABASE_URL.startsWith('https://') &&
    !e.SUPABASE_URL.includes('placeholder.supabase.co') &&
    e.SUPABASE_SERVICE_ROLE_KEY.length > 20 &&
    !e.SUPABASE_SERVICE_ROLE_KEY.includes('placeholder') &&
    e.GEMINI_API_KEY.length > 10
  );
}
