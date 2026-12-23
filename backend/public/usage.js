// Only public routes from routes.json. Never read auth state or cross-link a browser to Android.
(() => {
  const script = document.currentScript;
  const environment = location.origin === 'https://tunemind.co' ? 'production' : 'test';
  const prefix = 'tm.optional.' + environment;
  const choice = document.querySelector('#tm-analytics');
  const blocked = navigator.globalPrivacyControl || navigator.doNotTrack === '1';
  const query = new URLSearchParams(location.search);
  const approved = (field, values) => {
    const value = (query.get(field) || '').toLowerCase();
    return values.includes(value) ? value : value ? 'other' : 'direct';
  };
  function capture(event) {
    try {
      if (blocked || localStorage.getItem(prefix) !== 'yes') return;
      const key = prefix + '.id';
      const visitor = localStorage.getItem(key) || crypto.randomUUID();
      localStorage.setItem(key, visitor);
      const properties = {
        distinct_id: 'web_' + environment + '_' + visitor,
        environment, surface: 'website', $geoip_disable: true, $process_person_profile: false,
        $pathname: script.dataset.route,
        utm_source: approved('utm_source', ['reddit','whatsapp','instagram','youtube','google','tiktok','facebook','x','linkedin']),
        utm_medium: approved('utm_medium', ['social','paid','organic','referral','email','share']),
        utm_campaign: approved('utm_campaign', ['launch','playstore','referral','wrap','founder'])
      };
      void fetch('https://us.i.posthog.com/i/v0/e/', {
        method: 'POST', credentials: 'omit', referrerPolicy: 'no-referrer', keepalive: true,
        headers: {'Content-Type':'text/plain;charset=UTF-8'},
        body: JSON.stringify({api_key: script.dataset.project, event, properties})
      }).catch(() => {});
    } catch { /* Blocked storage and networking must never interrupt navigation. */ }
  }
  try {
    choice.disabled = !!blocked;
    choice.checked = !blocked && localStorage.getItem(prefix) === 'yes';
    choice.addEventListener('change', () => {
      try {
        localStorage.setItem(prefix, choice.checked ? 'yes' : 'no');
        if (choice.checked) capture('$pageview');
        else localStorage.removeItem(prefix + '.id');
      } catch { choice.checked = false; }
    });
    capture('$pageview');
    document.addEventListener('click', e => {
      const link = e.target.closest?.('a');
      if (link?.hostname === 'play.google.com' && link.pathname === '/store/apps/details') capture('tm_store_clicked');
    });
  } catch { choice.disabled = true; }
})();
