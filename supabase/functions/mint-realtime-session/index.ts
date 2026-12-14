// Retired endpoint for legacy mobile clients.
Deno.serve(async (req: Request) => {
  const origin = req.headers.get('Origin');
  const allowedOrigins = ['https://tunemind.co', ...(Deno.env.get('CORS_ALLOWED_ORIGIN') ?? '').split(',').map(value => value.trim())];
  const allowedOrigin = origin && allowedOrigins.includes(origin);
  const corsHeaders = {
    'Cache-Control': 'private, no-store',
    Vary: 'Origin',
    ...(allowedOrigin ? {
      'Access-Control-Allow-Origin': origin,
      'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type',
      'Access-Control-Allow-Methods': 'POST, OPTIONS'
    } : {})
  };
  if (req.method === 'OPTIONS') {
    return new Response(null, { status: origin && !allowedOrigin ? 403 : 204, headers: corsHeaders });
  }

  if (req.method !== 'POST') {
    return new Response(JSON.stringify({ error: 'Method not allowed' }), {
      status: 405,
      headers: { ...corsHeaders, 'Content-Type': 'application/json' }
    });
  }

  return new Response(JSON.stringify({ code: 'VOICE_CLIENT_UPGRADE_REQUIRED', error: 'Use TuneMind Voice in the updated app.' }), {
    status: 410,
    headers: { ...corsHeaders, 'Content-Type': 'application/json' }
  });
});
