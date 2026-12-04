(() => {
    'use strict';
    const link = document.querySelector('[data-asado-cabinet]');
    if (!link) return;
    fetch('/api/players/me/asado', {
        headers: { Accept: 'application/json' }, cache: 'no-store', redirect: 'manual',
        signal: AbortSignal.timeout(12000)
    }).then(response => response.ok ? response.json() : null)
        .then(data => { link.hidden = !data?.signup; })
        .catch(() => { link.hidden = true; });
})();
