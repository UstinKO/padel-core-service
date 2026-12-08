(() => {
    'use strict';
    const periods = ['allTime', 'today', 'last7Days', 'last30Days'];
    const keys = ['registrations', 'players', 'mainDraw', 'waitlist'];
    document.querySelectorAll('[data-tg-booking-statistics]').forEach(panel => {
        const button = panel.querySelector('[data-tg-booking-refresh]');
        const period = panel.querySelector('[data-tg-booking-period]');
        const values = panel.querySelector('[data-tg-booking-values]');
        const status = panel.querySelector('[data-tg-booking-status]');
        const updated = panel.querySelector('[data-tg-booking-updated]');
        const locale = document.documentElement.lang || 'es';
        const numbers = new Intl.NumberFormat(locale);
        let snapshot;
        const render = () => {
            if (!snapshot || !periods.includes(period.value)) return;
            const counts = snapshot[period.value];
            panel.querySelectorAll('[data-tg-booking-count]').forEach(element => {
                element.textContent = numbers.format(counts[element.dataset.tgBookingCount]);
            });
            updated.textContent = panel.dataset.updated + ' ' + new Intl.DateTimeFormat(locale, {
                dateStyle: 'short', timeStyle: 'short', timeZone: snapshot.timeZone
            }).format(new Date(snapshot.asOf));
            updated.hidden = false;
            values.hidden = false;
        };
        const valid = data => data && data.timeZone === 'America/Argentina/Buenos_Aires'
            && Number.isFinite(Date.parse(data.asOf)) && periods.every(key => {
                const counts = data[key];
                return counts && keys.every(name => Number.isSafeInteger(counts[name]) && counts[name] >= 0)
                    && counts.registrations === counts.mainDraw + counts.waitlist
                    && counts.players <= counts.registrations;
            });
        const refresh = async () => {
            if (button.disabled) return;
            button.disabled = true;
            snapshot = undefined;
            values.hidden = true;
            updated.hidden = true;
            status.textContent = panel.dataset.loading;
            status.removeAttribute('data-error');
            try {
                const response = await fetch('/api/admin/telegram/bookings/statistics', {
                    credentials: 'same-origin', cache: 'no-store', headers: { Accept: 'application/json' }
                });
                if (!response.ok || response.redirected) throw new Error('booking-statistics-unavailable');
                const data = await response.json();
                if (!valid(data)) throw new Error('invalid-booking-statistics');
                snapshot = data;
                render();
                status.textContent = '';
            } catch {
                status.textContent = panel.dataset.error;
                status.dataset.error = 'true';
            } finally { button.disabled = false; }
        };
        period.addEventListener('change', render);
        button.addEventListener('click', refresh);
        refresh();
    });
})();
