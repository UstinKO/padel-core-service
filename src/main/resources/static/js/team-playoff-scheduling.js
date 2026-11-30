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
        const wasOpen = box.querySelector('details')?.open || false;
        box.replaceChildren();
        if (data.completable === false) {
            const warning = document.createElement('p');
            warning.className = 'alert alert-warning';
            warning.dataset.schedulingWarning = '';
            warning.setAttribute('role', 'alert');
            warning.textContent = key('manual_required').replace('{0}', (data.affectedTeams || []).join(', '));
            box.append(warning);
        }
        const details = document.createElement('details');
        details.open = wasOpen;
        const summary = document.createElement('summary');
        summary.textContent = key('wait_title');
        const help = document.createElement('p');
        help.textContent = key('wait_help');
        const list = document.createElement('div');
        list.className = 'scheduling-waits';
        for (const team of data.teams || []) {
            const row = document.createElement('div');
            row.className = 'scheduling-wait';
            row.dataset.teamWait = team.teamId;
            const title = document.createElement('strong');
            title.textContent = '№' + team.number;
            const timer = document.createElement('span');
            timer.dataset.waitTimer = '';
            const reason = document.createElement('small');
            reason.textContent = key('reason_' + team.reason);
            row.append(title, timer, reason);
            list.append(row);
        }
        details.append(summary, help, list);
        box.append(details);
        tick();
    }

    function tick() {
        if (!snapshot) return;
        const elapsed = Math.max(0, Math.floor((performance.now() - receivedAt) / 1000));
        for (const team of snapshot.teams || []) {
            const timer = document.querySelector('[data-team-wait="' + team.teamId + '"] [data-wait-timer]');
            if (!timer) continue;
            const current = team.currentSeconds == null ? null : team.currentSeconds + elapsed;
            timer.textContent = key('metrics').replace('{0}', minutes(current))
                .replace('{1}', minutes(Math.max(team.maximumSeconds, current || 0)))
                .replace('{2}', minutes(team.totalSeconds + (current == null ? 0 : elapsed)));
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

    window.teamPlayoffSchedule = {update, approval, exception, confirmDraft, waitPair, key, escape};
    setInterval(tick, 15000);
})();
