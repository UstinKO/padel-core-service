import assert from 'node:assert/strict';
import {resolve} from 'node:path';

export async function checkEarlyPrice(context, base, id, snapshot, output) {
    const page = await context.newPage();
    await page.clock.install();
    const deadline = Date.parse(snapshot.tariffs[0].offerDeadline);
    const regular = price => ({...price, earlyBooking:false, discountPercentage:0, discountAmount:0, finalAmount:price.standardAmount});
    let payload = snapshot, serverDate = deadline - 152880000, failure = false, confirmations = 0;
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    page.on('request', request => { if (request.url().endsWith('/booking-confirm')) confirmations++; });
    await page.route(`**/api/tournaments/${id}/booking-prices`, route => route.fulfill({
        status: failure ? 503 : 200, json: failure ? {} : payload,
        headers: {Date: new Date(serverDate).toUTCString()}
    }));
    await page.route(`**/players/tournaments/${id}/booking-review`, async route => {
        const response = await route.fetch();
        await route.fulfill({response,headers:{...response.headers(),date:new Date(serverDate).toUTCString()}});
    });
    const open = async () => {
        await page.goto(new URL(`/torneo/${id}?lang=ru`, base).href);
        await page.waitForFunction(() => !document.querySelector('[data-cancha-continue]').disabled);
    };
    const root = page.locator('[data-cancha-site]');
    try {
        await open();
        const expected = new Intl.DateTimeFormat('ru', {year:'numeric',month:'long',day:'numeric',hour:'2-digit',minute:'2-digit',hourCycle:'h23',timeZone:'America/Argentina/Buenos_Aires'}).format(new Date(deadline));
        assert.ok((await root.locator('[data-cancha-early-until]').innerText()).includes(expected));
        assert.match(await root.locator('[data-cancha-countdown]').innerText(), /^42:\d{2}:\d{2}$/);
        assert.equal(await root.locator('.cancha-site-after-price').count(), 2);
        const before = await root.locator('[data-cancha-countdown]').innerText();
        await page.clock.fastForward(1000);
        assert.notEqual(await root.locator('[data-cancha-countdown]').innerText(), before);
        await root.locator('input[value=FIVE_HOURS]').check();
        assert.match(await root.locator('[data-cancha-saving]').innerText(), /4.?000.*ARS/);
        for (const width of [1440, 390, 320]) {
            await page.setViewportSize({width,height:900});
            assert.equal(await root.evaluate(el => el.scrollWidth <= el.clientWidth + 1), true);
            assert.equal(await root.locator('.cancha-early-clock').evaluate(el => getComputedStyle(el).alignItems), 'center');
            await root.screenshot({path:resolve(output,`early-countdown-${width}.png`)});
        }

        payload = {...snapshot, tariffs:snapshot.tariffs.map(price => price.tariffCode === 'THREE_HOURS' ? regular(price) : price)};
        await open();
        assert.equal(await root.locator('.cancha-site-after-price').count(),1);
        assert.equal(await root.locator('[data-cancha-saving]').isHidden(),true);
        await root.locator('input[value=FIVE_HOURS]').check();
        assert.equal(await root.locator('[data-cancha-saving]').isVisible(),true);
        for (const zero of [false,true]) {
            payload = {...snapshot, tariffs:snapshot.tariffs.map(price => ({...regular(price),earlyBooking:zero}))};
            await open();
            assert.equal(await root.locator('[data-cancha-early]').isHidden(),true);
            assert.equal(await page.locator('[data-cancha-early-marker]').isHidden(),true);
            assert.equal(await root.locator('.cancha-site-after-price').count(),0);
        }

        payload = snapshot;
        serverDate = deadline - 2000;
        await open();
        await root.locator('[data-cancha-continue]').click();
        await root.locator('dialog[open]').waitFor();
        payload = {...snapshot,tariffs:snapshot.tariffs.map(regular)};
        serverDate = deadline + 1000;
        await page.clock.fastForward(3000);
        await page.waitForFunction(() => !document.querySelector('[data-cancha-continue]').disabled && document.querySelector('[data-cancha-early]').hidden);
        assert.equal(await root.locator('dialog[open]').count(),0);
        assert.match(await root.locator('[data-cancha-options]').innerText(),/30.?000.*ARS/);
        assert.equal(confirmations,0);

        payload = snapshot;
        serverDate = deadline - 2000;
        await open();
        failure = true;
        await page.clock.fastForward(3000);
        await root.locator('[data-cancha-retry]:not([hidden])').waitFor();
        assert.equal(await root.locator('[data-cancha-fields]').isHidden(),true);
        assert.equal(await root.locator('[data-cancha-early]').isHidden(),true);
        assert.equal(await page.locator('.tournament-price').isHidden(),true);
        assert.equal(confirmations,0);
        failure = false;
        serverDate = deadline + 1000;
        payload = {...snapshot,tariffs:snapshot.tariffs.map(regular)};
        await root.locator('[data-cancha-retry]').click();
        await page.waitForFunction(() => !document.querySelector('[data-cancha-continue]').disabled);
        assert.match(await root.locator('[data-cancha-options]').innerText(),/40.?000.*ARS/);
        const savedPrice = regular(snapshot.tariffs.find(price => price.tariffCode === 'FIVE_HOURS'));
        payload = {...snapshot,registrationPrices:[{eventId:id,registrationId:1,version:0,price:savedPrice,preliminary:false}]};
        serverDate = deadline - 152880000;
        await page.goto(new URL(`/torneo/${id}?lang=ru`,base).href);
        await root.locator('[data-cancha-saved-price]:not([hidden])').waitFor();
        assert.match(await root.locator('[data-cancha-saved-price]').innerText(),/40.?000.*ARS/);
        assert.equal(await root.locator('[data-cancha-early]').isHidden(),true);
        assert.equal(await root.locator('[data-cancha-fields]').isHidden(),true);
        assert.equal(confirmations,0);
        assert.deepEqual(errors,[]);
        console.log(JSON.stringify({earlyPrice:true,totalHours:true,eventZone:true,partialTariffs:true,zeroDiscount:true,expiryRefresh:true,expiryError:true,noAutomaticConfirmation:true,widths:[1440,390,320]}));
    } finally { await page.close(); }
}
