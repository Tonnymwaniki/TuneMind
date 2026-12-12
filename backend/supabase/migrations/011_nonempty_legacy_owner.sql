BEGIN;
-- Keep legacy email lookup only for accounts with a nonempty email claim.
DROP POLICY IF EXISTS "Users can manage own agent_interventions" ON public.agent_interventions;
CREATE POLICY "Users can manage own agent_interventions"
    ON public.agent_interventions FOR ALL
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id))
    WITH CHECK (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can manage own listening_events" ON public.listening_events;
CREATE POLICY "Users can manage own listening_events"
    ON public.listening_events FOR ALL
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id))
    WITH CHECK (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can manage own user_taste_genome" ON public.user_taste_genome;
CREATE POLICY "Users can manage own user_taste_genome"
    ON public.user_taste_genome FOR ALL
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id))
    WITH CHECK (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can view own support feedback" ON public.support_feedback;
CREATE POLICY "Users can view own support feedback"
    ON public.support_feedback FOR SELECT
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can manage own ml_user_taste_models" ON public.ml_user_taste_models;
CREATE POLICY "Users can manage own ml_user_taste_models"
    ON public.ml_user_taste_models FOR ALL
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id))
    WITH CHECK (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can manage own discovery_recommendation_outcomes" ON public.discovery_recommendation_outcomes;
CREATE POLICY "Users can manage own discovery_recommendation_outcomes"
    ON public.discovery_recommendation_outcomes FOR ALL
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id))
    WITH CHECK (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can manage own cross_app_track_library" ON public.cross_app_track_library;
CREATE POLICY "Users can manage own cross_app_track_library"
    ON public.cross_app_track_library FOR ALL
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id))
    WITH CHECK (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can manage own track_cards" ON public.track_cards;
CREATE POLICY "Users can manage own track_cards"
    ON public.track_cards FOR ALL
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id))
    WITH CHECK (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can manage own track_play_events" ON public.track_play_events;
CREATE POLICY "Users can manage own track_play_events"
    ON public.track_play_events FOR ALL
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id))
    WITH CHECK (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can manage own user_playlists" ON public.user_playlists;
CREATE POLICY "Users can manage own user_playlists"
    ON public.user_playlists FOR ALL
    TO authenticated
    USING (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id))
    WITH CHECK (auth.uid()::text = user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(user_id));
DROP POLICY IF EXISTS "Users can manage own user_playlist_items" ON public.user_playlist_items;
CREATE POLICY "Users can manage own user_playlist_items"
    ON public.user_playlist_items FOR ALL
    TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.user_playlists p
            WHERE p.id = playlist_id
              AND (auth.uid()::text = p.user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(p.user_id))
        )
    )
    WITH CHECK (
        EXISTS (
            SELECT 1 FROM public.user_playlists p
            WHERE p.id = playlist_id
              AND (auth.uid()::text = p.user_id OR LOWER(NULLIF(auth.jwt() ->> 'email', '')) = LOWER(p.user_id))
        )
    );
COMMIT;
