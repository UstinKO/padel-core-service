(() => {
    'use strict';
    const dialog = document.querySelector('[data-attendance-review]');
    if (!dialog) return;
    const form = dialog.querySelector('form');
    const confirm = form.querySelector('button[type="submit"]');
    const update = () => {
        confirm.disabled = !form.querySelector('input[type="checkbox"]:checked');
    };
    form.addEventListener('change', update);
    form.addEventListener('submit', event => {
        if (!form.querySelector('input[type="checkbox"]:checked')) event.preventDefault();
    });
    dialog.querySelector('[data-attendance-dismiss]').addEventListener('click', () => dialog.close());
    update();
    if (typeof dialog.showModal === 'function') dialog.showModal();
    else dialog.setAttribute('open', '');
})();
