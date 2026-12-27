(() => {
  'use strict';
  const dialog = document.getElementById('ceremony');
  const open = document.getElementById('open-ceremony');
  if (!dialog || !open) return;
  const cards = Array.from(document.querySelectorAll('[data-award]'));
  const previous = document.getElementById('ceremony-prev');
  const next = document.getElementById('ceremony-next');
  let current = 0;
  const render = () => {
    const card = cards[current];
    document.getElementById('ceremony-title').textContent = card.querySelector('h2,h3').textContent;
    document.getElementById('ceremony-name').textContent = card.querySelector('.winner-result strong').textContent;
    document.getElementById('ceremony-short').textContent = card.querySelector('.winner-short').textContent;
    document.getElementById('ceremony-counter').textContent = `${current + 1} / ${cards.length}`;
    previous.disabled = current === 0;
    next.disabled = current === cards.length - 1;
  };
  const step = direction => {
    current = Math.max(0, Math.min(cards.length - 1, current + direction));
    render();
  };
  open.addEventListener('click', () => { render(); dialog.showModal(); });
  document.getElementById('close-ceremony').addEventListener('click', () => dialog.close());
  dialog.addEventListener('close', () => open.focus());
  previous.addEventListener('click', () => step(-1));
  next.addEventListener('click', () => step(1));
  dialog.addEventListener('keydown', event => {
    if (event.key === 'ArrowRight' || event.key === 'ArrowLeft') {
      event.preventDefault();
      step(event.key === 'ArrowRight' ? 1 : -1);
    }
  });
})();
