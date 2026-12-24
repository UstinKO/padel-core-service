(() => {
    'use strict';
    const root = document.querySelector('[data-cancha-strings]');
    if (!root) return;
    const strings = Object.fromEntries(Array.from(root.querySelectorAll('[data-key]'), node => [node.dataset.key, node.textContent]));
    let serverEpoch, synchronizedAt;
    function setServerTime(value) {
        if (!Number.isFinite(value)) return;
        serverEpoch = value;
        synchronizedAt = performance.now();
    }
    const serverNow = () => serverEpoch === undefined ? Date.now() : serverEpoch + performance.now() - synchronizedAt;
    function text(key, ...args) {
        let result = strings[key] || key;
        args.forEach((value, index) => { result = result.replaceAll('{' + index + '}', String(value)); });
        return result;
    }
    const language = document.documentElement.lang || 'es';
    const money = (price, amount = price.finalAmount) => new Intl.NumberFormat(language, { maximumFractionDigits: 2 }).format(Number(amount)) + ' ' + price.currency;
    const label = price => text(price.tariffCode === 'FIVE_HOURS' ? 'five' : 'three');
    const summary = saved => text(saved.preliminary ? 'preliminary' : 'saved', label(saved.price), money(saved.price));
    async function request(path, options = {}) {
        const headers = new Headers({ Accept: 'application/json', ...options.headers });
        if (options.method && options.method !== 'GET') {
            headers.set('Content-Type', 'application/json');
            const token = window.getCsrfToken?.();
            if (token) headers.set('X-XSRF-TOKEN', token);
        }
        const response = await fetch(path, { ...options, headers, cache: 'no-store', redirect: 'manual',
            credentials: 'same-origin', signal: AbortSignal.timeout(15000) });
        setServerTime(Date.parse(response.headers.get('Date')));
        if (response.status === 401 || response.status === 403 || response.type === 'opaqueredirect') {
            throw Object.assign(new Error('session'), { status: response.status });
        }
        let data;
        try { data = await response.json(); }
        catch { throw new Error('error'); }
        if (!response.ok) throw Object.assign(new Error(response.status === 409 ? 'changed' : response.status === 422 ? 'unavailable' : 'error'),
            { status: response.status, detail: data.detail });
        return data;
    }
    window.CanchaBookingUI = { text, money, label, summary, request, setServerTime, serverNow };
})();
