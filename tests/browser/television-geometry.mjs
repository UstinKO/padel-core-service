/** Проверяет читаемое направление TV-сетки и переходы вне чужих карточек. */
export function televisionGraphIssues() {
    const host = document.getElementById('bracketContent');
    const cards = [...host.querySelectorAll('.graph-positioned')];
    const issues = [];
    const stages = ['ROUND_OF_16','QUARTER_FINAL','SEMI_FINAL','FINAL'];
    const boxes = cards.map(card => ({id:card.dataset.graphMatch,stage:card.dataset.graphStage,
        left:parseFloat(card.style.left),top:parseFloat(card.style.top),width:card.offsetWidth,height:card.offsetHeight}));
    let previousRight = -Infinity;
    for (const stage of stages) {
        const current = boxes.filter(box => box.stage === stage);
        if (!current.length) continue;
        if (host.querySelectorAll('.graph-stage-title[data-graph-stage="'+stage+'"]').length !== 1) issues.push('repeated-stage-heading');
        const left = Math.min(...current.map(box => box.left));
        if (left <= previousRight) issues.push('stages-not-left-to-right');
        previousRight = Math.max(...current.map(box => box.left + box.width));
    }
    const first = boxes.filter(box => box.stage === stages[0]);
    if (first.length && new Set(first.map(box => box.left)).size !== 1) issues.push('round16-needs-one-column');
    for (const row of host.querySelectorAll('.graph-team')) {
        const number = row.querySelector(':scope > .tv-team-number');
        const players = [...row.querySelectorAll('.tv-player')];
        const score = row.querySelector('.graph-score');
        if (!players.length) continue;
        if (!number && row.querySelector('.tv-team-number')) issues.push('number-inside-name');
        const boxes = players.map(player => player.getBoundingClientRect());
        if (boxes.some(box => Math.abs(box.left - boxes[0].left) > 1)) issues.push('unaligned-player-names');
        if (number && number.getBoundingClientRect().right >= boxes[0].left) issues.push('number-name-overlap');
        if (score && boxes.some(box => box.right > score.getBoundingClientRect().left + 1)) issues.push('player-score-overlap');
    }
    for (const link of host.querySelectorAll('.graph-connectors [data-graph-source]')) {
        const source = boxes.find(box => box.id === link.dataset.graphSource);
        const target = boxes.find(box => box.id === link.dataset.graphDestination);
        if (!source || !target || target.left <= source.left) issues.push('backward-transition');
        const arrow = link.querySelector('.tv-graph-arrow');
        if (!arrow || arrow.getBoundingClientRect().width < 6 || getComputedStyle(arrow).borderLeftStyle !== 'solid') issues.push('missing-arrowhead');
        if (arrow && Math.abs(parseFloat(arrow.style.left) + arrow.offsetWidth - target.left) > 2) issues.push('arrow-misses-target');
        const lines = [...link.querySelectorAll('.tv-graph-line')];
        if (lines.length !== 3) issues.push('missing-connection-lines');
        for (const line of lines) {
            const x = parseFloat(line.style.left), y = parseFloat(line.style.top);
            const width = parseFloat(line.style.width), height = parseFloat(line.style.height);
            const vertical = height > 0;
            if (getComputedStyle(line).borderTopStyle === 'none' || line.offsetWidth < 1 && line.offsetHeight < 1) issues.push('invisible-connection-line');
            for (const box of boxes) {
                if (box.id === link.dataset.graphSource || box.id === link.dataset.graphDestination) continue;
                const crosses = vertical ? x>box.left+1 && x<box.left+box.width-1 && y+height>box.top+1 && y<box.top+box.height-1
                    : y>box.top+1 && y<box.top+box.height-1 && x+width>box.left+1 && x<box.left+box.width-1;
                if (crosses) issues.push('transition-crosses-match:'+box.id);
            }
        }
    }
    return issues;
}
