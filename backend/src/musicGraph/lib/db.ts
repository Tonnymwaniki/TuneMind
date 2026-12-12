import { SupabaseClient } from '@supabase/supabase-js';
import { getSupabaseAdminClient } from '../../config/supabase';

export function getGraphDb(): SupabaseClient {
  const admin = getSupabaseAdminClient();
  if (!admin) {
    throw new Error('Supabase service-role credentials (SUPABASE_URL & SUPABASE_SERVICE_ROLE_KEY) are required for Music Graph access.');
  }
  return admin;
}
