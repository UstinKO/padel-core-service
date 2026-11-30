(function () {
    'use strict';
    const banner = document.querySelector('[data-admin-session]');
    if (!banner) return;
    const ownerId = banner.dataset.ownerId;
    const login = banner.querySelector('[data-admin-session-login]');
    login.href = '/login?expired=true&destination=' + encodeURIComponent(location.pathname + location.search + location.hash);
    window.adminDraftKey = key => ownerId ? 'padel_owner_' + ownerId + ':' + key : null;
    if (banner.dataset.monitorEnabled !== 'true') return;

    const fetchOriginal = window.fetch.bind(window);
    let expired = false;
    let checking = null;
    let checkAgain = false;
    let deadlineTimer;

    function positionBanner() {
        const header = document.querySelector('header.header');
        banner.style.top = (header ? Math.ceil(header.getBoundingClientRect().height) : 0) + 'px';
    }

    function requireLogin() {
        expired = true;
        positionBanner();
        banner.hidden = false;
        clearTimeout(deadlineTimer);
    }

    function schedule(response) {
        clearTimeout(deadlineTimer);
        const deadline = Number(response.headers.get('X-Admin-Session-Expires-At'));
        if (!deadline) return;
        const serverNow = Date.parse(response.headers.get('Date')) || Date.now();
        const remaining = Math.max(1000, Math.min(43200000, deadline - serverNow + 1000));
        deadlineTimer = setTimeout(checkSession, remaining);
    }

    function checkSession() {
        if (!navigator.onLine) return Promise.resolve(null);
        if (checking) { checkAgain = true; return checking; }
        checking = fetchOriginal('/api/auth/session', {
            credentials: 'same-origin', cache: 'no-store', headers: {Accept: 'application/json'}
        }).then(async response => {
            if (response.status === 401) { requireLogin(); return false; }
            if (!response.ok) return null;
            const session = await response.json();
            if (!session.authenticated || session.userType !== 'OWNER' || String(session.id) !== ownerId) {
                requireLogin();
                return false;
            }
            expired = false;
            banner.hidden = true;
            schedule(response);
            return true;
        }).catch(() => null).finally(() => {
            checking = null;
            if (checkAgain) { checkAgain = false; checkSession(); }
        });
        return checking;
    }

    window.fetch = function (input, options) {
        const url = new URL(typeof input === 'string' ? input : (input instanceof URL ? input.href : input.url), location.href);
        const method = (options?.method || input?.method || 'GET').toUpperCase();
        const sameOrigin = url.origin === location.origin;
        const mutation = !['GET', 'HEAD', 'OPTIONS'].includes(method);
        if (sameOrigin && mutation && expired && url.pathname !== '/logout') {
            requireLogin();
            return Promise.resolve(new Response(JSON.stringify({success: false, code: 'SESSION_REQUIRED', message: banner.dataset.message}), {
                status: 401, headers: {'Content-Type': 'application/json'}
            }));
        }
        return fetchOriginal(input, options).then(response => {
            if (!sameOrigin) return response;
            if (response.status === 401 || (response.redirected && new URL(response.url).pathname === '/login')) requireLogin();
            else if (response.status === 403) checkSession();
            else if (expired && response.ok && !mutation) return checkSession().then(() => response);
            return response;
        });
    };

    document.addEventListener('submit', event => {
        if (expired && new URL(event.target.action, location.href).pathname !== '/logout') {
            event.preventDefault();
            event.stopImmediatePropagation();
            requireLogin();
        }
    }, true);
    window.addEventListener('focus', checkSession);
    window.addEventListener('online', checkSession);
    window.addEventListener('pageshow', checkSession);
    window.addEventListener('resize', () => { if (expired) positionBanner(); });
    document.addEventListener('visibilitychange', () => { if (!document.hidden) checkSession(); });
    setInterval(() => { if (!document.hidden) checkSession(); }, 300000);
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', checkSession, {once: true});
    else checkSession();
})();
