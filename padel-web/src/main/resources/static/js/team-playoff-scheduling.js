(() => {
    const key = name => t('team_playoff.schedule.' + name);
    const escape = value => {
        const element = document.createElement('span');
        element.textContent = value == null ? '' : String(value);
        return element.innerHTML;
    };
    const minutes = seconds => seconds == null ? key('unknown') : key('minutes').replace('{0}', Math.floor(seconds / 60));
    let snapshot = null;
    let receivedAt = 0;
    let approvalPending = false;

    function waitPair(first, second) {
        return escape(key('both_waits').replace('{0}', minutes(first)).replace('{1}', minutes(second)));
    }

    function pairById(first, second) {
        const wait = id => snapshot?.teams?.find(team => Number(team.teamId) === Number(id))?.currentSeconds;
        return waitPair(wait(first), wait(second));
    }

    function intervalLabel(pause, index) {
        if (pause.previousMatchId == null) return key('first_wait');
        const from = pause.fromStage === 'QUALIFICATION' ? key('match_number').replace('{0}', index)
            : key('stage_' + pause.fromStage);
        if (pause.toStage === 'NEXT') return key('after_match').replace('{0}', from);
        const to = pause.toStage === 'QUALIFICATION' ? key('match_number').replace('{0}', index + 1)
            : key('stage_' + pause.toStage);
        return from + ' → ' + to;
    }

    function boundaries(pause) {
        const time = value => new Intl.DateTimeFormat(document.documentElement.lang, {
            hour: '2-digit', minute: '2-digit'
        }).format(new Date(value));
        return [pause.since && key('since').replace('{0}', time(pause.since)),
            pause.until && key('until').replace('{0}', time(pause.until))].filter(Boolean).join(' · ');
    }

    let selectedTeam = null;
    let selectedPause = null;
    const node = (tag, text, className) => {
        const value = document.createElement(tag);
        if (text != null) value.textContent = text;
        if (className) value.className = className;
        return value;
    };

    function renderHistory() {
        const panel = document.querySelector('[data-wait-history]');
        if (!panel) return;
        panel.replaceChildren();
        const team = snapshot?.teams?.find(item => String(item.teamId) === selectedTeam);
        panel.hidden = !team;
        if (!team) return;
        const details = node('details');
        details.open = true;
        details.dataset.teamDetails = selectedTeam;
        details.append(node('summary', '№' + team.number + ' · ' + key('intervals')));
        details.append(node('p', [key('state_' + team.state), key('reason_' + team.reason)].join(' · ')));
        const intervals = node('ol');
        (team.intervals || []).forEach((pause, index) => {
            const item = node('li');
            if (index === selectedPause) item.className = 'scheduling-selected-pause';
            const duration = node('span');
            duration.dataset.historyPause = String(index);
            const times = node('small', boundaries(pause));
            item.append(intervalLabel(pause, index) + ': ', duration, times);
            intervals.append(item);
        });
        details.append(intervals);
        panel.append(details);
        tick();
    }

    function selectHistory(teamId, index) {
        selectedTeam = selectedTeam === String(teamId) && selectedPause === index ? null : String(teamId);
        selectedPause = index;
        document.querySelectorAll('[data-wait-team]').forEach(button =>
            button.setAttribute('aria-expanded', String(button.dataset.waitTeam === selectedTeam)));
        renderHistory();
    }

    function update(data, courts = [], queue = []) {
        const previousPriority = window.teamPlayoffSchedule.priority;
        const absent = new Set((data?.teams || []).filter(team => team.reason === 'not_arrived').map(team => Number(team.teamId)));
        window.teamPlayoffSchedule.priority = courts.some(court => !court.occupied && court.suggestedNextMatch)
            || queue.some(match => !match.playoffStage && !absent.has(Number(match.team1Id)) && !absent.has(Number(match.team2Id)));
        if (previousPriority !== window.teamPlayoffSchedule.priority) window.teamPlayoffEarly?.refresh();
        snapshot = data;
        receivedAt = performance.now();
        const box = document.getElementById('schedulingWaits');
        if (!box || !data) return;
        const wasOpen = box.querySelector('[data-waits-summary]')?.parentElement.open || false;
        const scrollLeft = box.querySelector('.scheduling-table-scroll')?.scrollLeft || 0;
        const focused = document.activeElement;
        const focusedTeam = box.contains(focused) ? focused.dataset.waitTeam : null;
        const focusedCell = box.contains(focused) ? focused.dataset.waitCell : null;
        const focusedSummary = focused === box.querySelector('[data-waits-summary]');
        box.replaceChildren();
        if (data.completable === false) {
            const warning = node('p', key('manual_required').replace('{0}', (data.affectedTeams || []).join(', ')), 'alert alert-warning');
            warning.dataset.schedulingWarning = '';
            warning.setAttribute('role', 'alert');
            box.append(warning);
        }
        const details = node('details');
        details.open = wasOpen;
        const summary = node('summary', key('wait_title'));
        summary.dataset.waitsSummary = '';
        const help = node('p', key('table_help'));
        const scroll = node('div', null, 'scheduling-table-scroll');
        scroll.setAttribute('role', 'region');
        scroll.setAttribute('aria-label', key('wait_title'));
        scroll.tabIndex = 0;
        const table = node('table', null, 'scheduling-table');
        const head = node('thead');
        const headings = node('tr');
        const count = Math.max(1, ...(data.teams || []).map(team => team.intervals?.length || 0));
        const labels = [key('team_column'), ...Array.from({length: count}, (_, index) => key('before_match').replace('{0}', index + 1)), key('total_column')];
        labels.forEach(label => { const cell = node('th', label); cell.scope = 'col'; headings.append(cell); });
        head.append(headings);
        const body = node('tbody');
        for (const team of data.teams || []) {
            const row = node('tr');
            row.dataset.teamWait = String(team.teamId);
            const title = node('th');
            title.scope = 'row';
            const button = node('button', '№' + team.number);
            button.type = 'button';
            button.dataset.waitTeam = String(team.teamId);
            button.setAttribute('aria-expanded', String(selectedTeam === String(team.teamId)));
            button.title = [key('state_' + team.state), key('reason_' + team.reason)].join(' · ');
            button.addEventListener('click', () => selectHistory(team.teamId, null));
            title.append(button);
            row.append(title);
            for (let index = 0; index < count; index++) {
                const cell = node('td');
                const pause = team.intervals?.[index];
                if (pause) {
                    const value = node('button');
                    value.type = 'button';
                    value.dataset.waitCell = team.teamId + ':' + index;
                    value.dataset.pauseIndex = String(index);
                    value.title = intervalLabel(pause, index) + ' · ' + boundaries(pause);
                    value.addEventListener('click', () => selectHistory(team.teamId, index));
                    cell.append(value);
                } else cell.textContent = '—';
                row.append(cell);
            }
            const total = node('td', null, 'scheduling-total');
            const value = node('span');
            value.dataset.waitTotal = '';
            const timer = node('span');
            timer.dataset.waitTimer = '';
            timer.hidden = true;
            total.append(value, timer);
            row.append(total);
            body.append(row);
        }
        table.append(head, body);
        scroll.append(table);
        const history = node('div', null, 'scheduling-history');
        history.dataset.waitHistory = '';
        history.hidden = true;
        details.append(summary, help, scroll, history);
        box.append(details);
        renderHistory();
        tick();
        scroll.scrollLeft = scrollLeft;
        const focus = focusedSummary ? summary : focusedTeam ? box.querySelector('[data-wait-team="' + focusedTeam + '"]')
            : focusedCell ? box.querySelector('[data-wait-cell="' + focusedCell + '"]') : null;
        focus?.focus({preventScroll: true});
    }

    function tick() {
        if (!snapshot) return;
        const elapsed = Math.max(0, Math.floor((performance.now() - receivedAt) / 1000));
        for (const team of snapshot.teams || []) {
            const row = document.querySelector('[data-team-wait="' + team.teamId + '"]');
            if (!row) continue;
            const active = team.currentSeconds != null && team.state === 'waiting';
            const current = active ? team.currentSeconds + elapsed : null;
            const values = (team.intervals || []).map(pause => pause.seconds == null ? null
                : pause.seconds + (pause.current && active ? elapsed : 0));
            const maximum = Math.max(0, ...values.filter(value => value != null));
            values.forEach((seconds, index) => {
                const cell = row.querySelector('[data-pause-index="' + index + '"]');
                if (cell) {
                    cell.textContent = seconds == null ? '?' : String(Math.floor(seconds / 60));
                    cell.classList.toggle('scheduling-maximum', seconds != null && maximum > 0 && seconds === maximum);
                    cell.setAttribute('aria-label', key('before_match').replace('{0}', index + 1) + ': ' + minutes(seconds)
                        + (team.intervals[index].current && active ? ' · ' + key('current_wait') : '')
                        + (seconds === maximum && maximum > 0 ? ' · ' + key('maximum_wait') : ''));
                }
                const history = document.querySelector('[data-team-details="' + team.teamId + '"] [data-history-pause="' + index + '"]');
                if (history) history.textContent = minutes(seconds);
            });
            const total = row.querySelector('[data-wait-total]');
            const known = values.some(value => value != null);
            total.textContent = !known && team.complete === false ? '?' : String(Math.floor((team.totalSeconds + (active ? elapsed : 0)) / 60)) + (team.complete === false ? '*' : '');
            total.title = team.complete === false ? key('partial') : key('total_column');
            row.querySelector('[data-wait-timer]').textContent = key('metrics').replace('{0}', minutes(current))
                .replace('{1}', minutes(Math.max(team.maximumSeconds, current || 0)))
                .replace('{2}', minutes(team.totalSeconds + (active ? elapsed : 0)));
        }
    }

    function exception(message, affected = []) {
        return new Promise(resolve => {
            const dialog = document.createElement('dialog');
            dialog.className = 'scheduling-dialog';
            const title = document.createElement('h2');
            title.id = 'scheduling-exception-title';
            title.textContent = key('exception_title');
            dialog.setAttribute('aria-labelledby', title.id);
            const warning = document.createElement('p');
            warning.textContent = message;
            const consequence = document.createElement('p');
            consequence.textContent = affected.length ? key('affected').replace('{0}', affected.join(', ')) : key('check_remainder');
            const form = document.createElement('form');
            const label = document.createElement('label');
            label.textContent = key('override_reason');
            const reason = document.createElement('textarea');
            reason.name = 'overrideReason';
            reason.required = true;
            reason.maxLength = 500;
            label.append(reason);
            const confirmLabel = document.createElement('label');
            const confirm = document.createElement('input');
            confirm.type = 'checkbox';
            confirm.required = true;
            confirmLabel.append(confirm, document.createTextNode(key('confirm_exception')));
            const cancel = document.createElement('button');
            cancel.type = 'button';
            cancel.className = 'btn btn-outline';
            cancel.textContent = key('cancel');
            cancel.addEventListener('click', () => dialog.close());
            const save = document.createElement('button');
            save.type = 'submit';
            save.className = 'btn btn-primary';
            save.textContent = key('confirm');
            form.append(label, confirmLabel, cancel, save);
            dialog.append(title, warning, consequence, form);
            let answer = null;
            form.addEventListener('submit', event => {
                event.preventDefault();
                if (!form.reportValidity() || !reason.value.trim()) return;
                answer = {approvedOverride: true, overrideReason: reason.value.trim()};
                dialog.close();
            });
            const previous = document.activeElement;
            dialog.addEventListener('close', () => {
                dialog.remove();
                if (previous?.isConnected) previous.focus();
                resolve(answer);
            }, {once: true});
            document.body.append(dialog);
            dialog.showModal();
            reason.focus();
        });
    }

    async function approval(first, second, matchId) {
        if (approvalPending) return null;
        approvalPending = true;
        const params = new URLSearchParams({firstId: first, secondId: second});
        if (matchId) params.set('matchId', matchId);
        try {
            const response = await fetch('/tournaments/team-playoff/api/' + TOURNAMENT_ID + '/qual-safety?' + params,
                {cache: 'no-store'});
            if (!response.ok) throw new Error();
            const safety = await response.json();
            return safety.safe ? {} : await exception(key(safety.reason), safety.affectedTeams);
        } catch {
            showToast(key('error'));
            return null;
        } finally {
            approvalPending = false;
        }
    }

    async function confirmDraft(matchId, firstNumber, secondNumber) {
        try {
            const send = async approval => {
                const response = await conductFetch('/tournaments/team-playoff/api/matches/' + matchId + '/confirm-pair', {
                    method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(approval)
                });
                return response.json();
            };
            let result = await send({});
            if (!result.success && result.code === 'team_playoff.schedule.playoff_remainder') {
                const approval = await exception(result.message, [firstNumber, secondNumber].filter(Boolean));
                if (!approval) return;
                result = await send(approval);
            }
            if (!result.success) showToast(result.message || key('error'));
            else {
                location.reload();
            }
        } catch { showToast(key('error')); }
    }

    window.teamPlayoffSchedule = {update, approval, exception, confirmDraft, waitPair, pairById, key, escape};
    setInterval(tick, 15000);
})();
