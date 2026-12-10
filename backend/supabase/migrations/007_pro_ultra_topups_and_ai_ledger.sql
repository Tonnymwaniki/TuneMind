-- TuneMind Monetisation V2 Migration: Pro & Ultra Tiers, 90-Day Boost Top-Ups, Durable Quotas & AI Cost Ledger
-- Safe & idempotent to run directly in Supabase SQL Editor on both fresh and existing projects.

BEGIN;

-- 1. Ensure user_subscriptions exists & safely upgrade tier constraint to support FREE, PRO, ULTRA (zero 7-day trials)
CREATE TABLE IF NOT EXISTS public.user_subscriptions (
  user_id TEXT PRIMARY KEY,
  tier TEXT NOT NULL DEFAULT 'FREE',
  plan_id TEXT NULL,
  billing_source TEXT NOT NULL DEFAULT 'none',
  trial_started_at TIMESTAMPTZ NULL,
  trial_ends_at TIMESTAMPTZ NULL,
  current_period_end TIMESTAMPTZ NULL,
  auto_renewing BOOLEAN NOT NULL DEFAULT FALSE,
  purchase_token_hash TEXT NULL,
  verification_mode TEXT NOT NULL DEFAULT 'default_free',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Drop any legacy CHECK constraint on tier (e.g. user_subscriptions_tier_check allowing only TRIAL/PRO)
DO $$
DECLARE
  c_name TEXT;
BEGIN
  FOR c_name IN
    SELECT con.conname
    FROM pg_constraint con
    JOIN pg_class rel ON rel.oid = con.conrelid
    JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace
    WHERE nsp.nspname = 'public'
      AND rel.relname = 'user_subscriptions'
      AND con.contype = 'c'
      AND pg_get_constraintdef(con.oid) ILIKE '%tier%'
  LOOP
    EXECUTE format('ALTER TABLE public.user_subscriptions DROP CONSTRAINT IF EXISTS %I', c_name);
  END LOOP;
END $$;

UPDATE public.user_subscriptions
SET tier = 'PRO',
    trial_started_at = NULL,
    trial_ends_at = NULL
WHERE tier = 'TRIAL';

ALTER TABLE public.user_subscriptions
  ADD COLUMN IF NOT EXISTS linked_purchase_token_hash TEXT NULL,
  ADD COLUMN IF NOT EXISTS play_region_code TEXT NULL,
  ADD CONSTRAINT user_subscriptions_tier_check CHECK (tier IN ('FREE', 'PRO', 'ULTRA'));

CREATE INDEX IF NOT EXISTS idx_user_subscriptions_token_hash
  ON public.user_subscriptions (purchase_token_hash);

-- 2. Consumable Boost / Top-Up Grants (Google Play INAPP, 90-day expiry, token replay protection)
CREATE TABLE IF NOT EXISTS public.ai_topup_grants (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id TEXT NOT NULL,
  pack_id TEXT NOT NULL CHECK (pack_id IN ('tunemind_boost_voice_25', 'tunemind_boost_research_pack', 'tunemind_boost_ai_all_in')),
  token_hash TEXT NOT NULL UNIQUE,
  voice_minutes_initial INTEGER NOT NULL DEFAULT 0,
  voice_minutes_remaining INTEGER NOT NULL DEFAULT 0 CHECK (voice_minutes_remaining >= 0),
  research_initial INTEGER NOT NULL DEFAULT 0,
  research_remaining INTEGER NOT NULL DEFAULT 0 CHECK (research_remaining >= 0),
  deep_research_initial INTEGER NOT NULL DEFAULT 0,
  deep_research_remaining INTEGER NOT NULL DEFAULT 0 CHECK (deep_research_remaining >= 0),
  for_you_initial INTEGER NOT NULL DEFAULT 0,
  for_you_remaining INTEGER NOT NULL DEFAULT 0 CHECK (for_you_remaining >= 0),
  price_usd NUMERIC(8,2) NOT NULL DEFAULT 1.99,
  price_kes INTEGER NOT NULL DEFAULT 259,
  granted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  expires_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '90 days')
);

CREATE INDEX IF NOT EXISTS idx_ai_topup_grants_user_active
  ON public.ai_topup_grants (user_id, expires_at ASC);

-- 3. Durable Daily & Monthly Quota Periods (replaces volatile in-memory quota counters)
CREATE TABLE IF NOT EXISTS public.ai_quota_periods (
  user_id TEXT PRIMARY KEY,
  day_key TEXT NOT NULL DEFAULT to_char(timezone('UTC', NOW()), 'YYYY-MM-DD'),
  month_key TEXT NOT NULL DEFAULT to_char(timezone('UTC', NOW()), 'YYYY-MM'),
  agent_daily_used INTEGER NOT NULL DEFAULT 0 CHECK (agent_daily_used >= 0),
  agent_monthly_used INTEGER NOT NULL DEFAULT 0 CHECK (agent_monthly_used >= 0),
  voice_daily_minutes_used INTEGER NOT NULL DEFAULT 0 CHECK (voice_daily_minutes_used >= 0),
  voice_monthly_minutes_used INTEGER NOT NULL DEFAULT 0 CHECK (voice_monthly_minutes_used >= 0),
  deep_research_monthly_used INTEGER NOT NULL DEFAULT 0 CHECK (deep_research_monthly_used >= 0),
  for_you_daily_used INTEGER NOT NULL DEFAULT 0 CHECK (for_you_daily_used >= 0),
  for_you_monthly_used INTEGER NOT NULL DEFAULT 0 CHECK (for_you_monthly_used >= 0),
  monthly_estimated_usd_micros BIGINT NOT NULL DEFAULT 0 CHECK (monthly_estimated_usd_micros >= 0),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 4. Append-Only AI Usage & Gemini Cost Telemetry Ledger (for exact usageMetadata unit-cost tracking)
CREATE TABLE IF NOT EXISTS public.ai_usage_ledger (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id TEXT NOT NULL,
  feature TEXT NOT NULL CHECK (feature IN ('for_you', 'chat_simple', 'chat_std', 'chat_deep', 'voice')),
  model_id TEXT NOT NULL,
  consumed_from TEXT NOT NULL DEFAULT 'plan_allowance' CHECK (consumed_from IN ('plan_allowance', 'boost_wallet')),
  input_tokens INTEGER NOT NULL DEFAULT 0,
  cached_tokens INTEGER NOT NULL DEFAULT 0,
  output_tokens INTEGER NOT NULL DEFAULT 0,
  thinking_tokens INTEGER NOT NULL DEFAULT 0,
  voice_seconds INTEGER NOT NULL DEFAULT 0,
  search_queries INTEGER NOT NULL DEFAULT 0,
  estimated_usd_micros BIGINT NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ai_usage_ledger_user_created
  ON public.ai_usage_ledger (user_id, created_at DESC);

-- 5. Row-Level Security (Strict Server Write, Owner Read-Only)
ALTER TABLE public.user_subscriptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_topup_grants ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_quota_periods ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_usage_ledger ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Service role full access to user_subscriptions" ON public.user_subscriptions;
CREATE POLICY "Service role full access to user_subscriptions"
  ON public.user_subscriptions FOR ALL
  USING (auth.role() = 'service_role')
  WITH CHECK (auth.role() = 'service_role');

DROP POLICY IF EXISTS "Users can read own subscription status" ON public.user_subscriptions;
CREATE POLICY "Users can read own subscription status"
  ON public.user_subscriptions FOR SELECT
  USING (auth.uid()::text = user_id);

DROP POLICY IF EXISTS "Service role manages topup grants" ON public.ai_topup_grants;
CREATE POLICY "Service role manages topup grants"
  ON public.ai_topup_grants FOR ALL
  USING (auth.role() = 'service_role')
  WITH CHECK (auth.role() = 'service_role');

DROP POLICY IF EXISTS "Users can read own topup grants" ON public.ai_topup_grants;
CREATE POLICY "Users can read own topup grants"
  ON public.ai_topup_grants FOR SELECT
  USING (auth.uid()::text = user_id);

DROP POLICY IF EXISTS "Service role manages quota periods" ON public.ai_quota_periods;
CREATE POLICY "Service role manages quota periods"
  ON public.ai_quota_periods FOR ALL
  USING (auth.role() = 'service_role')
  WITH CHECK (auth.role() = 'service_role');

DROP POLICY IF EXISTS "Users can read own quota periods" ON public.ai_quota_periods;
CREATE POLICY "Users can read own quota periods"
  ON public.ai_quota_periods FOR SELECT
  USING (auth.uid()::text = user_id);

DROP POLICY IF EXISTS "Service role manages usage ledger" ON public.ai_usage_ledger;
CREATE POLICY "Service role manages usage ledger"
  ON public.ai_usage_ledger FOR ALL
  USING (auth.role() = 'service_role')
  WITH CHECK (auth.role() = 'service_role');

-- 6. Atomic Boost Grant RPC (Idempotent by token_hash)
CREATE OR REPLACE FUNCTION public.grant_topup_boost_pack(
  p_user_id TEXT,
  p_pack_id TEXT,
  p_token_hash TEXT
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
  v_voice INTEGER := 0;
  v_research INTEGER := 0;
  v_deep INTEGER := 0;
  v_for_you INTEGER := 0;
  v_usd NUMERIC(8,2) := 1.99;
  v_kes INTEGER := 259;
  v_existing UUID;
BEGIN
  SELECT id INTO v_existing FROM public.ai_topup_grants WHERE token_hash = p_token_hash LIMIT 1;
  IF FOUND THEN
    RETURN jsonb_build_object('status', 'already_granted', 'id', v_existing);
  END IF;

  IF p_pack_id = 'tunemind_boost_voice_25' THEN
    v_voice := 25; v_usd := 1.99; v_kes := 259;
  ELSIF p_pack_id = 'tunemind_boost_research_pack' THEN
    v_research := 40; v_deep := 5; v_usd := 1.99; v_kes := 259;
  ELSIF p_pack_id = 'tunemind_boost_ai_all_in' THEN
    v_voice := 30; v_research := 50; v_deep := 6; v_for_you := 15; v_usd := 3.99; v_kes := 519;
  ELSE
    RAISE EXCEPTION 'Unknown Boost pack ID: %', p_pack_id;
  END IF;

  INSERT INTO public.ai_topup_grants (
    user_id, pack_id, token_hash,
    voice_minutes_initial, voice_minutes_remaining,
    research_initial, research_remaining,
    deep_research_initial, deep_research_remaining,
    for_you_initial, for_you_remaining,
    price_usd, price_kes, granted_at, expires_at
  ) VALUES (
    p_user_id, p_pack_id, p_token_hash,
    v_voice, v_voice,
    v_research, v_research,
    v_deep, v_deep,
    v_for_you, v_for_you,
    v_usd, v_kes, NOW(), NOW() + INTERVAL '90 days'
  )
  RETURNING id INTO v_existing;

  RETURN jsonb_build_object('status', 'granted', 'id', v_existing);
END;
$$;

-- 7. Atomic Allowance Waterfall RPC: Daily Cap -> Monthly Base -> FEFO 90-Day Boost Wallet
CREATE OR REPLACE FUNCTION public.consume_ai_allowance(
  p_user_id TEXT,
  p_feature TEXT,
  p_units INTEGER DEFAULT 1
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
  v_sub RECORD;
  v_tier TEXT := 'FREE';
  v_day_key TEXT := to_char(timezone('UTC', NOW()), 'YYYY-MM-DD');
  v_month_key TEXT := to_char(timezone('UTC', NOW()), 'YYYY-MM');
  v_q RECORD;
  v_daily_cap INTEGER := 0;
  v_monthly_cap INTEGER := 0;
  v_grant RECORD;
  v_rem INTEGER := GREATEST(1, p_units);
  v_take INTEGER;
  v_avail_boost INTEGER := 0;
BEGIN
  PERFORM pg_advisory_xact_lock(hashtextextended(p_user_id, 9101));

  SELECT tier, current_period_end INTO v_sub
  FROM public.user_subscriptions
  WHERE user_id = p_user_id;

  IF FOUND AND v_sub.tier IN ('PRO', 'ULTRA') AND (v_sub.current_period_end IS NULL OR v_sub.current_period_end > NOW()) THEN
    v_tier := v_sub.tier;
  END IF;

  IF v_tier = 'FREE' THEN
    RETURN jsonb_build_object('allowed', FALSE, 'code', 'PRO_TRIAL_REQUIRED', 'tier', 'FREE');
  END IF;

  INSERT INTO public.ai_quota_periods (user_id, day_key, month_key)
  VALUES (p_user_id, v_day_key, v_month_key)
  ON CONFLICT (user_id) DO NOTHING;

  SELECT * INTO v_q FROM public.ai_quota_periods WHERE user_id = p_user_id FOR UPDATE;

  IF v_q.month_key <> v_month_key THEN
    UPDATE public.ai_quota_periods
    SET month_key = v_month_key,
        day_key = v_day_key,
        agent_daily_used = 0, agent_monthly_used = 0,
        voice_daily_minutes_used = 0, voice_monthly_minutes_used = 0,
        deep_research_monthly_used = 0,
        for_you_daily_used = 0, for_you_monthly_used = 0,
        monthly_estimated_usd_micros = 0,
        updated_at = NOW()
    WHERE user_id = p_user_id
    RETURNING * INTO v_q;
  ELSIF v_q.day_key <> v_day_key THEN
    UPDATE public.ai_quota_periods
    SET day_key = v_day_key,
        agent_daily_used = 0,
        voice_daily_minutes_used = 0,
        for_you_daily_used = 0,
        updated_at = NOW()
    WHERE user_id = p_user_id
    RETURNING * INTO v_q;
  END IF;

  -- Tier caps (Pro: 45m voice / 120 std / 8 deep / 35 for_you | Ultra: 140m / 350 std / 30 deep / 60 for_you)
  IF p_feature = 'agent' THEN
    v_daily_cap := CASE WHEN v_tier = 'ULTRA' THEN 35 ELSE 12 END;
    v_monthly_cap := CASE WHEN v_tier = 'ULTRA' THEN 350 ELSE 120 END;
    IF v_q.agent_daily_used + v_rem <= v_daily_cap AND v_q.agent_monthly_used + v_rem <= v_monthly_cap THEN
      UPDATE public.ai_quota_periods
      SET agent_daily_used = agent_daily_used + v_rem,
          agent_monthly_used = agent_monthly_used + v_rem,
          updated_at = NOW()
      WHERE user_id = p_user_id;
      RETURN jsonb_build_object('allowed', TRUE, 'consumed_from', 'plan_allowance', 'tier', v_tier);
    END IF;
  ELSIF p_feature = 'deep_research' THEN
    v_monthly_cap := CASE WHEN v_tier = 'ULTRA' THEN 30 ELSE 8 END;
    IF v_q.deep_research_monthly_used + v_rem <= v_monthly_cap THEN
      UPDATE public.ai_quota_periods
      SET deep_research_monthly_used = deep_research_monthly_used + v_rem,
          updated_at = NOW()
      WHERE user_id = p_user_id;
      RETURN jsonb_build_object('allowed', TRUE, 'consumed_from', 'plan_allowance', 'tier', v_tier);
    END IF;
  ELSIF p_feature = 'voice' THEN
    v_daily_cap := CASE WHEN v_tier = 'ULTRA' THEN 20 ELSE 8 END;
    v_monthly_cap := CASE WHEN v_tier = 'ULTRA' THEN 140 ELSE 45 END;
    IF v_q.voice_daily_minutes_used + v_rem <= v_daily_cap AND v_q.voice_monthly_minutes_used + v_rem <= v_monthly_cap THEN
      UPDATE public.ai_quota_periods
      SET voice_daily_minutes_used = voice_daily_minutes_used + v_rem,
          voice_monthly_minutes_used = voice_monthly_minutes_used + v_rem,
          updated_at = NOW()
      WHERE user_id = p_user_id;
      RETURN jsonb_build_object('allowed', TRUE, 'consumed_from', 'plan_allowance', 'tier', v_tier);
    END IF;
  ELSIF p_feature = 'for_you' THEN
    v_daily_cap := CASE WHEN v_tier = 'ULTRA' THEN 4 ELSE 2 END;
    v_monthly_cap := CASE WHEN v_tier = 'ULTRA' THEN 60 ELSE 35 END;
    IF v_q.for_you_daily_used + v_rem <= v_daily_cap AND v_q.for_you_monthly_used + v_rem <= v_monthly_cap THEN
      UPDATE public.ai_quota_periods
      SET for_you_daily_used = for_you_daily_used + v_rem,
          for_you_monthly_used = for_you_monthly_used + v_rem,
          updated_at = NOW()
      WHERE user_id = p_user_id;
      RETURN jsonb_build_object('allowed', TRUE, 'consumed_from', 'plan_allowance', 'tier', v_tier);
    END IF;
  END IF;

  -- Fallback: FEFO consume from unexpired Boost Wallet grants
  SELECT COALESCE(SUM(
    CASE p_feature
      WHEN 'voice' THEN voice_minutes_remaining
      WHEN 'deep_research' THEN deep_research_remaining
      WHEN 'for_you' THEN for_you_remaining
      ELSE research_remaining
    END
  ), 0) INTO v_avail_boost
  FROM public.ai_topup_grants
  WHERE user_id = p_user_id AND expires_at > NOW();

  IF v_avail_boost < v_rem THEN
    RETURN jsonb_build_object('allowed', FALSE, 'code', 'PRO_FAIR_USE_REACHED', 'tier', v_tier);
  END IF;

  FOR v_grant IN
    SELECT id, voice_minutes_remaining, research_remaining, deep_research_remaining, for_you_remaining
    FROM public.ai_topup_grants
    WHERE user_id = p_user_id AND expires_at > NOW()
    ORDER BY expires_at ASC
    FOR UPDATE
  LOOP
    EXIT WHEN v_rem <= 0;
    IF p_feature = 'voice' AND v_grant.voice_minutes_remaining > 0 THEN
      v_take := LEAST(v_rem, v_grant.voice_minutes_remaining);
      UPDATE public.ai_topup_grants SET voice_minutes_remaining = voice_minutes_remaining - v_take WHERE id = v_grant.id;
      v_rem := v_rem - v_take;
    ELSIF p_feature = 'deep_research' AND v_grant.deep_research_remaining > 0 THEN
      v_take := LEAST(v_rem, v_grant.deep_research_remaining);
      UPDATE public.ai_topup_grants SET deep_research_remaining = deep_research_remaining - v_take WHERE id = v_grant.id;
      v_rem := v_rem - v_take;
    ELSIF p_feature = 'for_you' AND v_grant.for_you_remaining > 0 THEN
      v_take := LEAST(v_rem, v_grant.for_you_remaining);
      UPDATE public.ai_topup_grants SET for_you_remaining = for_you_remaining - v_take WHERE id = v_grant.id;
      v_rem := v_rem - v_take;
    ELSIF p_feature = 'agent' AND v_grant.research_remaining > 0 THEN
      v_take := LEAST(v_rem, v_grant.research_remaining);
      UPDATE public.ai_topup_grants SET research_remaining = research_remaining - v_take WHERE id = v_grant.id;
      v_rem := v_rem - v_take;
    END IF;
  END LOOP;

  RETURN jsonb_build_object('allowed', TRUE, 'consumed_from', 'boost_wallet', 'tier', v_tier);
END;
$$;

REVOKE ALL ON FUNCTION public.grant_topup_boost_pack(TEXT, TEXT, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.grant_topup_boost_pack(TEXT, TEXT, TEXT) TO service_role;

REVOKE ALL ON FUNCTION public.consume_ai_allowance(TEXT, TEXT, INTEGER) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.consume_ai_allowance(TEXT, TEXT, INTEGER) TO service_role;

COMMIT;
