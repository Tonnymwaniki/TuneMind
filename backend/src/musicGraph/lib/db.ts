import { SupabaseClient } from '@supabase/supabase-js';
import { getSupabaseAdminClient } from '../../config/supabase';
import { getGraphEnv } from './env';

export function getGraphDb(): SupabaseClient {
  const env = getGraphEnv();
  const admin = getSupabaseAdminClient(env.SUPABASE_URL || undefined);
  if (!admin) {
    throw new Error('Supabase service-role credentials (SUPABASE_URL & SUPABASE_SERVICE_ROLE_KEY) are required for Music Graph access.');
  }
  return admin;
}
