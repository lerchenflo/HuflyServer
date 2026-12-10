// Usage band on the homepage: fetches the totals once and counts up to them. Stays hidden when they cannot be loaded.
(() => {
  const band = document.querySelector('.usage');
  if (!band) return;
  const format = new Intl.NumberFormat('de-AT');
  const duration = 1200;

  fetch('/public/stats', { headers: { Accept: 'application/json' } })
    .then((response) => (response.ok ? response.json() : Promise.reject(new Error(String(response.status)))))
    .then((stats) => {
      const cells = [...band.querySelectorAll('[data-stat]')];
      const targets = cells.map((cell) => {
        const value = stats[cell.dataset.stat];
        if (!Number.isSafeInteger(value) || value < 0) throw new Error('bad number');
        const caption = cell.nextElementSibling;
        caption.textContent = value === 1 ? caption.dataset.one : caption.dataset.many;
        return value;
      });
      const show = (share) => cells.forEach((cell, i) => { cell.textContent = format.format(Math.round(targets[i] * share)); });

      band.hidden = false;
      if (matchMedia('(prefers-reduced-motion: reduce)').matches) { show(1); return; }
      const start = performance.now();
      const frame = (now) => {
        const t = Math.min(1, (now - start) / duration);
        show(1 - Math.pow(1 - t, 3));
        if (t < 1) requestAnimationFrame(frame);
      };
      requestAnimationFrame(frame);
    })
    .catch(() => {});
})();
