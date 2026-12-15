(() => {
    'use strict';
    function start() {
        const root = document.querySelector('[data-cancha-site]');
        const ui = window.CanchaBookingUI;
        if (!root || !ui) return;
        const { text, money, label, summary, request } = ui;
        ui.setServerTime(Number(root.dataset.canchaServerNow));
        const id = root.dataset.canchaSite;
        const el = key => root.querySelector('[data-cancha-' + key + ']');
        const oldPanel = document.querySelector('.tournament-booking-panel');
        const oldButton = oldPanel?.querySelector('.btn-register');
        const originallyDisabled = oldButton?.disabled;
        let levelMissing = oldButton?.dataset.registrationLevelMissing === 'true';
        oldPanel?.classList.add('cancha-tariffs-legacy');
        if (oldButton) oldButton.disabled = true;
        const dialog = el('dialog');
        let view = null, selected = null, review = null, busy = false, uncertain = false, refreshPending = false;
        const heading = document.querySelector('.tournament-price .price-value');
        const originalPrice = heading?.textContent;
        const earlyPrice = window.CanchaEarlyPrice(root, expireOffer);
        function expireOffer() {
            earlyPrice.clear();
            review = null;
            if (dialog.open) dialog.close();
            uncertain = true;
            el('fields').hidden = true;
            if (heading) heading.parentElement.hidden = true;
            if (busy) { refreshPending = true; controls(); return; }
            load();
        }
        function finish() {
            busy = false;
            if (refreshPending) { refreshPending = false; expireOffer(); }
            else controls();
        }
        const canBook = () => view?.enabled && oldButton && !originallyDisabled && root.dataset.canchaRegistered !== 'true' && !view.registrationPrices.length;
        function status(key, error = false, detail) {
            el('status').textContent = detail || (key ? text(key) : '');
            el('status').dataset.error = String(error);
            el('login').hidden = key !== 'session';
        }
        function controls() {
            el('fields').disabled = busy || uncertain || !canBook();
            el('continue').disabled = busy || uncertain || !canBook() || !selected;
            el('retry').disabled = busy;
            el('confirm').disabled = busy || !review;
            el('change').disabled = busy;
            if (selected) el('continue').textContent = text('continue', money(selected));
        }
        function showChoices() {
            const choices = el('options');
            choices.replaceChildren();
            for (const price of [...view.tariffs].sort((a, b) => a.durationMinutes - b.durationMinutes)) {
                const wrapper = document.createElement('label'); wrapper.className = 'cancha-site-option';
                const radio = document.createElement('input'); radio.type = 'radio'; radio.name = 'cancha-site-tariff';
                radio.value = price.tariffCode; radio.checked = selected?.tariffCode === price.tariffCode;
                const name = document.createElement('span'); name.textContent = label(price);
                const amount = document.createElement('strong'); amount.textContent = money(price);
                radio.addEventListener('change', () => { selected = price; review = null; earlyPrice.selection(selected); status(''); controls(); });
                wrapper.append(radio, name, amount); earlyPrice.tariffDetails(wrapper, price); choices.append(wrapper);
            }
        }
        function render() {
            root.hidden = !view.configured && !view.registrationPrices.length;
            if (oldPanel) oldPanel.hidden = view.configured && Boolean(oldButton);
            if (oldButton && !view.configured) oldButton.disabled = Boolean(originallyDisabled);
            document.querySelector('.tournament-content')?.classList.toggle('has-cancha-tariffs', view.configured);
            const saved = view.registrationPrices[0];
            el('saved-price').hidden = !saved;
            el('saved-price').textContent = saved ? summary(saved) : '';
            el('saved-price').className = 'cancha-site-saved';
            el('fields').hidden = !view.configured || Boolean(saved);
            el('continue').hidden = !canBook();
            el('family').hidden = !view.familyHint || Boolean(saved && saved.price.tariffCode !== 'FIVE_HOURS');
            if (view.configured && view.tariffs.length) {
                selected = view.tariffs.find(row => row.tariffCode === selected?.tariffCode)
                    || view.tariffs.find(row => row.tariffCode === 'THREE_HOURS') || view.tariffs[0];
                showChoices();
                const ordered = [...view.tariffs].sort((a, b) => Number(a.finalAmount) - Number(b.finalAmount));
                const range = ordered.length === 1 ? money(ordered[0]) : money(ordered[0]) + ' – ' + money(ordered.at(-1));
                if (heading) heading.textContent = range;
            }
            if (heading) {
                if (!view.configured) heading.textContent = originalPrice;
                heading.parentElement.hidden = false;
            }
            earlyPrice.update(view.tariffs, selected, saved);
            controls();
        }
        async function load(checkResult = false) {
            if (busy) return;
            busy = true; root.hidden = false; status('loading'); controls();
            try {
                view = await request('/api/tournaments/' + id + '/booking-prices');
                uncertain = false; review = null; render();
                el('retry').hidden = true;
                if (checkResult && view.registrationPrices.length) { window.location.reload(); return; }
                status(view.configured && !view.enabled ? 'unavailable' : '');
            } catch (error) {
                view = null; selected = null; uncertain = true; earlyPrice.clear();
                if (heading) heading.parentElement.hidden = true;
                el('fields').hidden = true; el('saved-price').hidden = true;
                el('continue').hidden = true; el('family').hidden = true;
                root.hidden = false; status(error.message === 'session' ? 'session' : 'error', true);
                el('retry').hidden = false;
            } finally { finish(); }
        }
        async function prepare() {
            if (busy || uncertain || !canBook() || !selected) return;
            busy = true; status('loading'); controls();
            try {
                review = await request('/players/tournaments/' + id + '/booking-review', {
                    method: 'POST', body: JSON.stringify({ tariffCode: selected.tariffCode }) });
                if (refreshPending) return;
                el('review-context').textContent = Array.from(el('event-context').querySelectorAll('span'), node => node.textContent.trim()).join(' · ');
                el('review-tariff').textContent = label(review.price);
                el('review-amount').textContent = money(review.price);
                el('review-place').textContent = text(review.status === 'WAITLIST' ? 'waiting' : 'main');
                el('review-family').hidden = !view.familyHint || review.price.tariffCode !== 'FIVE_HOURS';
                status(''); dialog.showModal(); el('change').focus();
            } catch (error) {
                review = null; status(error.message in { session: 1, changed: 1, unavailable: 1 } ? error.message : 'error', true, error.detail);
                el('retry').hidden = false;
            } finally { finish(); }
        }
        el('continue').addEventListener('click', () => {
            if (busy || uncertain) return;
            if (levelMissing && typeof LevelCheck !== 'undefined' && LevelCheck.show) {
                LevelCheck.show(id, () => { levelMissing = false; el('continue').focus(); });
                return;
            }
            if (typeof ContactCheck !== 'undefined' && ContactCheck.beforeRegister) ContactCheck.beforeRegister(id, root.dataset.canchaName, prepare);
            else prepare();
        });
        el('change').addEventListener('click', () => { review = null; dialog.close(); controls(); el('continue').focus(); });
        dialog.addEventListener('cancel', event => { if (busy) event.preventDefault(); else { review = null; controls(); } });
        el('confirm').addEventListener('click', async () => {
            if (!review || busy) return;
            busy = true; controls(); window.trackTournamentRegistrationStart?.(Number(id));
            try {
                const result = await request('/players/tournaments/' + id + '/booking-confirm', {
                    method: 'POST', body: JSON.stringify({ token: review.token }) });
                window.trackTournamentRegistrationComplete?.(Number(id), result.status);
                window.location.reload();
            } catch (error) {
                review = null; dialog.close();
                uncertain = !error.status || error.status >= 500;
                status(uncertain ? 'uncertain' : error.message === 'session' ? 'session' : 'changed', true, uncertain ? undefined : error.detail);
                el('retry').hidden = false;
            } finally { finish(); }
        });
        el('retry').addEventListener('click', () => load(true));
        load();
    }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
    else start();
})();
