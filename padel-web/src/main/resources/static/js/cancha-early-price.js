(() => {
    'use strict';
    window.CanchaEarlyPrice = function (root, refresh) {
        const { text, money, serverNow } = window.CanchaBookingUI;
        const el = name => root.querySelector('[data-cancha-' + name + ']');
        const marker = document.querySelector('[data-cancha-early-marker]');
        const headerDeadline = document.querySelector('[data-cancha-header-deadline]');
        const zone = root.dataset.canchaTimeZone || 'America/Argentina/Buenos_Aires';
        const formatter = new Intl.DateTimeFormat(document.documentElement.lang || 'es', {
            year: 'numeric', month: 'long', day: 'numeric', hour: '2-digit', minute: '2-digit',
            hourCycle: 'h23', timeZone: zone
        });
        let timer, deadline = 0;
        const discounted = price => price.earlyBooking && Number(price.discountAmount) > 0
            && Number(price.finalAmount) < Number(price.standardAmount) && Number.isFinite(Date.parse(price.offerDeadline));
        const date = value => formatter.format(new Date(value));
        const zoneLabel = zone === 'America/Argentina/Buenos_Aires' ? text('early_buenos_aires') : zone.replaceAll('_', ' ');

        function clear() {
            clearInterval(timer);
            timer = undefined;
            el('early').hidden = true;
            el('saving').hidden = true;
            if (marker) marker.hidden = true;
            if (headerDeadline) headerDeadline.hidden = true;
        }

        function tick() {
            const remaining = deadline - serverNow();
            if (remaining < 0) {
                clear();
                refresh();
                return;
            }
            const seconds = Math.ceil(remaining / 1000);
            el('countdown').textContent = [Math.floor(seconds / 3600), Math.floor(seconds % 3600 / 60), seconds % 60]
                .map(value => String(value).padStart(2, '0')).join(':');
        }

        function update(tariffs, selected, saved) {
            clear();
            const prices = tariffs.filter(discounted);
            if (!prices.length) return;
            deadline = Math.min(...prices.map(price => Date.parse(price.offerDeadline)));
            const percentage = new Intl.NumberFormat(document.documentElement.lang || 'es')
                .format(Math.max(...prices.map(price => Number(price.discountPercentage))));
            if (marker) {
                marker.textContent = text('early_header', percentage);
                marker.hidden = false;
            }
            if (headerDeadline) {
                headerDeadline.textContent = text('early_until', date(deadline)) + ' · ' + zoneLabel;
                headerDeadline.hidden = false;
            }
            el('early').hidden = Boolean(saved);
            el('early-percent').textContent = '−' + percentage + '%';
            el('early-until').textContent = text('early_until', date(deadline));
            el('early-zone').textContent = zoneLabel;
            selection(selected, saved);
            timer = setInterval(tick, 1000);
            queueMicrotask(tick);
        }

        function selection(price, saved = false) {
            el('saving').hidden = saved || !price || !discounted(price);
            if (!el('saving').hidden) el('saving').textContent = text('early_saving', money(price, price.discountAmount));
        }

        function tariffDetails(wrapper, price) {
            if (!discounted(price)) return;
            const details = document.createElement('small');
            details.className = 'cancha-site-after-price';
            const when = document.createElement('span');
            when.textContent = text('early_after', date(price.offerDeadline));
            const amount = document.createElement('b');
            amount.textContent = money(price, price.standardAmount);
            details.append(when, amount);
            wrapper.append(details);
        }

        window.addEventListener('pagehide', clear);
        const resume = () => { if (timer && !document.hidden) refresh(); };
        document.addEventListener('visibilitychange', resume);
        window.addEventListener('focus', resume);
        window.addEventListener('pageshow', event => { if (event.persisted) refresh(); });
        return { update, selection, tariffDetails, clear };
    };
})();
