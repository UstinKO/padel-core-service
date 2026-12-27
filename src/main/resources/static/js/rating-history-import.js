(() => {
    const form = document.getElementById('rating-import-form');
    if (!form) return;
    const file = form.elements.file;
    const apply = form.querySelector('button[value="true"]');
    const preview = form.querySelector('button[value="false"]');
    const status = document.getElementById('rating-import-status');
    const report = document.getElementById('rating-import-report');
    const table = document.getElementById('rating-import-table');
    let url;
    file.addEventListener('change', () => { apply.disabled = true; report.hidden = true; table.hidden = true; status.textContent = ''; });
    form.addEventListener('submit', async event => {
        event.preventDefault();
        const commit = event.submitter.value === 'true';
        const data = new FormData(form);
        data.set('apply', String(commit));
        apply.disabled = true;
        preview.disabled = true;
        file.disabled = true;
        report.hidden = true;
        table.hidden = true;
        try {
            const response = await fetch(form.action, {method: 'POST', body: data});
            if (!response.ok) throw new Error('Import rejected');
            const result = await response.json();
            if (url) URL.revokeObjectURL(url);
            url = URL.createObjectURL(new Blob([JSON.stringify(result, null, 2)], {type: 'application/json'}));
            report.href = url;
            report.hidden = false;
            const before = new Map(result.before.rows.map((row, index) => [row.id, {...row, place: index + 1}]));
            const after = result.after.rows.map((row, index) => ({...row, place: index + 1}));
            const body = table.tBodies[0];
            body.replaceChildren();
            for (const row of after) {
                const old = before.get(row.id);
                if (old && Math.abs(row.elo - old.elo) < 0.005 && row.place === old.place && row.category === old.category) continue;
                const tr = body.insertRow();
                const values = [row.id, row.name, `${old ? old.elo.toFixed(2) : '—'} → ${row.elo.toFixed(2)}`,
                    `${old?.category ?? '—'} → ${row.category}`, `${old?.place ?? '—'} → ${row.place}`];
                for (const value of values) tr.insertCell().textContent = value;
            }
            table.hidden = false;
            status.textContent = `${status.dataset.success} (${result.matches})`;
            apply.disabled = commit;
        } catch (error) {
            status.textContent = status.dataset.error;
        } finally {
            preview.disabled = false;
            file.disabled = false;
        }
    });
})();
