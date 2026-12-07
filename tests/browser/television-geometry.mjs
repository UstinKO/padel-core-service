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
    for (const path of host.querySelectorAll('.graph-connectors path[data-graph-source]')) {
        const source = boxes.find(box => box.id === path.dataset.graphSource);
        const target = boxes.find(box => box.id === path.dataset.graphDestination);
        if (!source || !target || target.left <= source.left) issues.push('backward-transition');
        const tokens = path.getAttribute('d').match(/[MHV]|[-+]?(?:\d*\.?\d+)(?:e[-+]?\d+)?/gi) || [];
        let point;
        for (let i=0; i<tokens.length;) {
            const command = tokens[i++];
            const next = command === 'M' ? {x:Number(tokens[i++]),y:Number(tokens[i++])}
                : command === 'H' ? {x:Number(tokens[i++]),y:point.y} : {x:point.x,y:Number(tokens[i++])};
            if (point) for (const box of boxes) {
                if (box.id === path.dataset.graphSource || box.id === path.dataset.graphDestination) continue;
                const vertical = Math.abs(next.x-point.x)<.1;
                const crosses = vertical ? point.x>box.left+1 && point.x<box.left+box.width-1
                    && Math.max(point.y,next.y)>box.top+1 && Math.min(point.y,next.y)<box.top+box.height-1
                    : point.y>box.top+1 && point.y<box.top+box.height-1
                    && Math.max(point.x,next.x)>box.left+1 && Math.min(point.x,next.x)<box.left+box.width-1;
                if (crosses) issues.push('transition-crosses-match:'+box.id);
            }
            point = next;
        }
    }
    return issues;
}
