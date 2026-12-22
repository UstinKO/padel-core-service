(() => {
    'use strict';
    if (window.PlayerNames) return;
    const copies = {
        es: 'Escribí el nombre y apellido con letras latinas. Se permiten tildes, espacios, guiones y apóstrofos.',
        ru: 'Введите имя и фамилию латиницей. Допустимы диакритика, пробелы, дефисы и апострофы.',
        en: 'Use Latin letters for first and last names. Accents, spaces, hyphens and apostrophes are allowed.'
    };
    const message = copies[document.documentElement.lang?.split('-')[0]] || copies.es;
    const canonical = value => value.normalize('NFC').trim();
    function latin(value) {
        if (!value.trim()) return true;
        let letter = false;
        let base = false;
        for (const char of value.normalize('NFC')) {
            if (/\p{L}/u.test(char) && /\p{Script=Latin}/u.test(char)) {
                letter = true;
                base = true;
            } else if (base && /\p{Mn}/u.test(char) && /\p{Script=Inherited}/u.test(char)) {
                continue;
            } else if (" .'’-".includes(char)) {
                base = false;
            } else return false;
        }
        return letter;
    }
    let enabled = false;
    const bound = new WeakMap();
    function update(input, show = false) {
        const detail = bound.get(input);
        if (!detail) return true;
        const unchanged = input.hasAttribute('data-player-name-original')
            && canonical(input.value) === canonical(input.dataset.playerNameOriginal);
        const invalid = enabled && !unchanged && !latin(input.value);
        input.setCustomValidity(invalid ? message : '');
        detail.hint.hidden = !enabled;
        if (show || !invalid) {
            detail.error.textContent = invalid ? message : '';
        }
        if (show || invalid) input.setAttribute('aria-invalid', String(invalid || !input.validity.valid));
        return !invalid;
    }
    function bind(input) {
        if (bound.has(input)) return;
        const hint = document.createElement('small');
        const error = document.createElement('small');
        hint.textContent = message;
        hint.hidden = !enabled;
        error.setAttribute('aria-live', 'polite');
        error.className = 'registration-field-error';
        const id = 'player-name-' + (++sequence);
        hint.id = id + '-hint';
        error.id = id + '-error';
        input.setAttribute('aria-describedby', [input.getAttribute('aria-describedby'), hint.id, error.id].filter(Boolean).join(' '));
        const anchor = input.closest('.auth-entry-inset')
            || (input.parentElement.tagName === 'LABEL' ? input.parentElement : input);
        anchor.after(hint, error);
        bound.set(input, { hint, error });
        input.addEventListener('blur', () => update(input, true));
        update(input);
    }
    let sequence = 0;
    function scan() { document.querySelectorAll('input[data-player-name]').forEach(bind); }
    function validate(...inputs) {
        return inputs.filter(Boolean).map(input => { bind(input); return update(input, true); }).every(Boolean);
    }
    window.PlayerNames = { latin, validate };
    scan();
    new MutationObserver(scan).observe(document.body, { childList: true, subtree: true });
    document.addEventListener('input', event => {
        if (bound.has(event.target)) update(event.target, true);
    });
    document.addEventListener('submit', event => {
        const inputs = [...event.target.querySelectorAll('input[data-player-name]:not(:disabled)')];
        if (!validate(...inputs)) {
            event.preventDefault();
            event.stopImmediatePropagation();
            inputs.find(input => !input.validity.valid)?.reportValidity();
        }
    }, true);
    fetch('/api/public/player-name-policy', { cache: 'no-store' })
        .then(response => response.ok ? response.json() : null)
        .then(policy => {
            enabled = policy?.latinNamesEnabled === true;
            document.querySelectorAll('input[data-player-name]').forEach(input => update(input));
        }).catch(() => { /* Сервер остаётся источником проверки при недоступной конфигурации. */ });
})();
