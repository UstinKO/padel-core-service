(() => {
    'use strict';
    const periods = ['allTime', 'today', 'last7Days', 'last30Days'];
    const keys = ['registrations', 'players', 'mainDraw', 'waitlist'];
    const steps = ['catalogPlayers', 'selectedPlayers', 'attemptPlayers', 'bookedPlayers'];
    const obstacles = ['CONTACT_REQUIRED', 'LEVEL_REQUIRED', 'REGISTRATION_CLOSED', 'EVENT_STARTED',
        'EVENT_UNAVAILABLE', 'CARD_CHANGED', 'TECHNICAL_ERROR'];
    const other = ['ALREADY_REGISTERED', 'PAIRS_ON_SITE'];
    const reasons = [...obstacles, ...other];
    const nonnegative = value => Number.isSafeInteger(value) && value >= 0;
    const envelope = data => data && data.timeZone === 'America/Argentina/Buenos_Aires'
        && Number.isFinite(Date.parse(data.asOf));
    const validBookings = data => envelope(data) && periods.every(key => {
        const counts = data[key];
        return counts && keys.every(name => nonnegative(counts[name]))
            && counts.registrations === counts.mainDraw + counts.waitlist
            && counts.players <= counts.registrations;
    });
    const validJourney = data => envelope(data) && periods.every(key => {
        const counts = data[key];
        return counts && steps.every(name => nonnegative(counts[name])) && Array.isArray(counts.outcomes)
            && counts.outcomes.length === reasons.length
            && reasons.every(reason => counts.outcomes.filter(row => row.reason === reason && nonnegative(row.players)).length === 1);
    });
    document.querySelectorAll('[data-tg-booking-statistics]').forEach(panel => {
        const button = panel.querySelector('[data-tg-booking-refresh]');
        const period = panel.querySelector('[data-tg-booking-period]');
        const values = panel.querySelector('[data-tg-booking-values]');
        const journeyValues = panel.querySelector('[data-tg-journey-values]');
        const status = panel.querySelector('[data-tg-booking-status]');
        const updated = panel.querySelector('[data-tg-booking-updated]');
        const journeyUpdated = panel.querySelector('[data-tg-journey-updated]');
        const locale = document.documentElement.lang || 'es';
        const numbers = new Intl.NumberFormat(locale);
        const formatTime = data => panel.dataset.updated + ' ' + new Intl.DateTimeFormat(locale, {
            dateStyle: 'short', timeStyle: 'short', timeZone: data.timeZone
        }).format(new Date(data.asOf));
        let snapshot;
        const render = () => {
            if (!snapshot || !periods.includes(period.value)) return;
            const counts = snapshot.bookings[period.value];
            const journey = snapshot.journey[period.value];
            panel.querySelectorAll('[data-tg-booking-count]').forEach(element => {
                element.textContent = numbers.format(counts[element.dataset.tgBookingCount]);
            });
            panel.querySelectorAll('[data-tg-journey-count]').forEach(element => {
                element.textContent = numbers.format(journey[element.dataset.tgJourneyCount]);
            });
            const outcomes = Object.fromEntries(journey.outcomes.map(row => [row.reason, row.players]));
            panel.querySelectorAll('[data-tg-journey-reason]').forEach(element => {
                const count = outcomes[element.dataset.tgJourneyReason];
                element.hidden = count === 0;
                element.querySelector('dd').textContent = numbers.format(count);
            });
            panel.querySelector('[data-tg-journey-empty="obstacles"]').hidden = obstacles.some(reason => outcomes[reason] > 0);
            panel.querySelector('[data-tg-journey-empty="other"]').hidden = other.some(reason => outcomes[reason] > 0);
            updated.textContent = formatTime(snapshot.bookings);
            journeyUpdated.textContent = formatTime(snapshot.journey);
            updated.hidden = false;
            values.hidden = false;
            journeyValues.hidden = false;
        };
        const read = async endpoint => {
            const response = await fetch(endpoint, {
                credentials: 'same-origin', cache: 'no-store', headers: { Accept: 'application/json' }
            });
            if (!response.ok || response.redirected) throw new Error('booking-statistics-unavailable');
            return response.json();
        };
        const refresh = async () => {
            if (button.disabled) return;
            button.disabled = true;
            snapshot = undefined;
            values.hidden = true;
            updated.hidden = true;
            journeyValues.hidden = true;
            status.textContent = panel.dataset.loading;
            status.removeAttribute('data-error');
            try {
                const [bookings, journey] = await Promise.all([
                    read('/api/admin/telegram/bookings/statistics'), read('/api/admin/telegram/bookings/journey')
                ]);
                if (!validBookings(bookings) || !validJourney(journey)) throw new Error('invalid-booking-statistics');
                snapshot = { bookings, journey };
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
