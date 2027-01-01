import assert from 'node:assert/strict';
import {resolve} from 'node:path';

const labels = {
    ru: {all:'Все уровни', clinic:'Тренировка + игра', cancha:'Cancha Abierta', more:'Ещё 1'},
    es: {all:'Todos los niveles', clinic:'Entrenamiento y partidos', cancha:'Cancha Abierta', more:'1 más'},
    en: {all:'All levels', clinic:'Training and games', cancha:'Open play', more:'1 more'}
};
const formats = ['PADEL_CLINIC','CANCHA_ABIERTA','AMERICANO_INDIVIDUAL','AMERICANO_PAIRS','KING_OF_COURT'];
const events = [
    ['06','13:30','TODOS','PADEL_CLINIC'],
    ['07','15:00','C9_C8','KING_OF_COURT'],
    ['10','13:00','TODOS','CANCHA_ABIERTA'],
    ['10','14:00','C9','AMERICANO_PAIRS'],
    ['16','14:00','SUMA_15','AMERICANO_PAIRS'],
    ['23','13:00','TODOS','PADEL_CLINIC'],
    ['23','14:00','TODOS','AMERICANO_INDIVIDUAL'],
    ['23','15:00','TODOS','AMERICANO_PAIRS'],
    ['23','16:00','C9','KING_OF_COURT']
].map(([day,time,level,format], index) => ({
    id:index+1, date:`2027-01-${day}`, time:`${time}:00`, level, format, gender:'MIXTO',
    club:{id:1,name:'QA Club'}, organizer:{id:2,name:'QA Organizer'},
    status:'REGISTRO_ABIERTO', availability:'AVAILABLE'
}));

async function gridGeometry(page) {
    return page.locator('#pcGrid').evaluate(grid => {
        const days = [...grid.querySelectorAll('.pc-day')];
        const errors = [];
        for (const day of days) {
            const cell = day.getBoundingClientRect();
            let bottom = day.querySelector('.pc-number').getBoundingClientRect().bottom;
            for (const entry of day.querySelectorAll('.pc-short,.pc-more')) {
                if (getComputedStyle(entry).display === 'none') continue;
                const box = entry.getBoundingClientRect();
                const range = document.createRange();
                range.selectNodeContents(entry);
                const textOverflow = [...range.getClientRects()].some(rect =>
                    rect.left < cell.left - 1 || rect.right > cell.right + 1 ||
                    rect.top < cell.top - 1 || rect.bottom > cell.bottom + 1);
                if (textOverflow || box.top < bottom - 1 || box.bottom > cell.bottom + 1) {
                    errors.push({date:day.dataset.day, text:entry.textContent});
                }
                bottom = box.bottom;
            }
        }
        const heights = days.map(day => day.getBoundingClientRect().height);
        return {errors, spread:Math.max(...heights)-Math.min(...heights), overflow:grid.scrollWidth-grid.clientWidth};
    });
}

export async function checkPublicCalendarFormatLabel(browser, base, output) {
    for (const [lang, expected] of Object.entries(labels)) {
        const context = await browser.newContext({viewport:{width:1440,height:1000},locale:lang});
        try {
            await context.addCookies([{name:'cookieConsent',value:'rejected',url:base.href}]);
            await context.route('**/*', route => {
                const url = new URL(route.request().url());
                if (url.origin !== base.origin) return route.abort();
                if (url.pathname !== '/api/public/calendar') return route.continue();
                const level = url.searchParams.get('level');
                return route.fulfill({json:{
                    month:'2027-01', today:'2026-12-30',
                    events:events.filter(event => !level || event.level === level),
                    facets:{
                        levels:['TODOS','C9','C9_C8','SUMA_15'], formats, genders:['MIXTO'],
                        clubs:[{id:1,name:'QA Club'}], organizers:[{id:2,name:'QA Organizer'}]
                    }
                }});
            });
            const page = await context.newPage();
            const errors = [];
            page.on('pageerror', error => errors.push(error.message));
            const response = await page.goto(new URL(`/torneos?view=calendar&month=2027-01&day=2027-01-06&lang=${lang}`,base).href);
            assert.equal(response.status(),200);
            const day = date => page.locator(`[data-day="2027-01-${date}"]`);
            await day('06').waitFor({state:'visible'});
            assert.equal(await day('06').locator('.pc-short').textContent(),`13:30 · ${expected.clinic}`);
            assert.deepEqual(await day('10').locator('.pc-short').allTextContents(),[`13:00 · ${expected.cancha}`,'14:00 · C9']);
            assert.equal(await day('07').locator('.pc-short').textContent(),'15:00 · C9/C8');
            assert.equal(await day('16').locator('.pc-short').textContent(),'14:00 · SUMA 15');
            assert.equal(await day('23').locator('.pc-short').count(),3);
            assert.equal(await page.locator('#pcDayEvents .pc-badge').first().textContent(),expected.all);
            const level = page.locator('[data-filter="level"]');
            assert.equal(await level.locator('option[value="TODOS"]').textContent(),expected.all);

            for (const width of [1440,1280,768,601,390,320]) {
                await page.setViewportSize({width,height:1000});
                if (width > 600) {
                    assert.equal(await day('23').locator('.pc-more').isVisible(),true);
                    assert.equal(await day('23').locator('.pc-more').innerText(),expected.more);
                    assert.equal(await day('23').locator('.pc-mobile-count').isVisible(),false);
                    const geometry = await gridGeometry(page);
                    assert.deepEqual(geometry.errors,[],`${lang}/${width}: выход за границы ячеек`);
                    assert.ok(geometry.spread <= 1 && geometry.overflow <= 1,`${lang}/${width}: ${JSON.stringify(geometry)}`);
                } else {
                    assert.equal(await day('06').locator('.pc-short').isVisible(),false);
                    assert.equal(await day('23').locator('.pc-more').isVisible(),false);
                    assert.equal(await day('23').locator('.pc-mobile-count').innerText(),'4');
                    assert.equal(await day('23').locator('.pc-mobile-count').isVisible(),true);
                }
                if ([1440,768,390].includes(width)) {
                    await page.locator('#pcContent').screenshot({path:resolve(output,`public-calendar-${lang}-${width}.png`)});
                }
            }
            await day('10').click();
            assert.equal(await page.locator('#pcDayEvents h3').first().textContent(),`13:00 · ${expected.cancha}`);
            assert.equal(await page.locator('#pcDayEvents .pc-badge').first().textContent(),expected.all);
            assert.equal(await page.locator('#pcDayEvents .pc-card').count(),2);
            await day('23').click();
            assert.equal(await page.locator('#pcDayEvents .pc-card').count(),4);
            await Promise.all([
                page.waitForResponse(r => new URL(r.url()).pathname === '/api/public/calendar' && new URL(r.url()).searchParams.get('level') === 'TODOS'),
                level.selectOption('TODOS')
            ]);
            await day('23').waitFor({state:'visible'});
            assert.equal(await day('10').locator('.pc-short').count(),1);
            assert.equal(await day('23').locator('.pc-mobile-count').innerText(),'3');
            assert.deepEqual(errors,[]);
            console.log(`Публичный календарь: ${lang}, 6 ширин — успешно`);
        } finally {
            await context.close();
        }
    }
}
