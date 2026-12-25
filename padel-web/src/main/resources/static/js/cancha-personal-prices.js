(() => {
    'use strict';
    function start() {
        const marker = document.querySelector('[data-cancha-player-prices], [data-cancha-owner-prices]');
        const ui = window.CanchaBookingUI;
        if (!marker || !ui) return;
        const grid = document.getElementById('dashboardTorneosGrid');
        const owner = marker.hasAttribute('data-cancha-owner-prices');
        const path = owner ? '/api/admin/tournaments/' + marker.dataset.canchaOwnerPrices + '/booking-prices' : '/players/booking-prices';
        let prices = null, failed = false;
        function line(container, value, error = false) {
            let node = container.querySelector('[data-cancha-saved]');
            if (!node) { node = document.createElement('p'); node.dataset.canchaSaved = ''; container.append(node); }
            node.className = owner ? 'cancha-payment-price' : 'cancha-owned-price';
            node.textContent = value; node.dataset.error = String(error);
        }
        function render() {
            if (owner) {
                document.querySelectorAll('tr[data-registration-id]').forEach(row => {
                    const saved = prices?.get(Number(row.dataset.registrationId));
                    const container = row.querySelector('.player-info-line')?.parentElement;
                    if (container && saved) line(container, ui.summary(saved));
                });
                return;
            }
            grid?.querySelectorAll('.torneo-card[data-tournament-id]').forEach(card => {
                const saved = prices?.get(Number(card.dataset.tournamentId));
                const container = card.querySelector('.torneo-info');
                if (!container) return;
                const original = container.querySelector('.fa-tag')?.closest('.torneo-info-item');
                original?.classList.add('cancha-base-price');
                if (saved) {
                    if (original) original.hidden = true;
                    line(container, ui.summary(saved));
                } else if (prices === null && card.dataset.tournamentType === 'CANCHA_ABIERTA' && card.classList.contains('my-tournament')) {
                    if (original) original.hidden = true;
                    line(container, ui.text(failed ? 'owned_error' : 'owned_loading'), failed);
                } else {
                    if (original) original.hidden = false;
                    container.querySelector('[data-cancha-saved]')?.remove();
                }
            });
        }
        async function load() {
            try {
                const data = await ui.request(path);
                prices = new Map(data.map(row => [owner ? row.registrationId : row.eventId, row]));
                failed = false;
            } catch {
                prices = null; failed = true;
            }
            render();
        }
        if (grid) new MutationObserver(render).observe(grid, { childList: true });
        render(); load();
    }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
    else start();
})();
