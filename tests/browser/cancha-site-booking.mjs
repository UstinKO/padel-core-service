import assert from 'node:assert/strict';
import {resolve} from 'node:path';

export async function checkSiteBooking(browser, admin, base, id, fixture, output) {
    await admin.goto(new URL(`/admin/tournaments/${id}/edit?lang=ru`,base).href);
    await admin.waitForFunction(()=>!document.querySelector('[data-booking-save]').disabled);
    const editor=admin.locator('[data-booking-event]');
    await editor.locator('[data-booking-enabled]').check();
    await editor.locator('[data-booking-three-amount]').fill('30000');
    await editor.locator('[data-booking-five-amount]').fill('40000');
    assert.equal(await editor.locator('[data-booking-publish]').isDisabled(),true);
    const saved=admin.waitForResponse(r=>r.request().method()==='PUT' && r.url().endsWith('/booking-settings'));
    await editor.locator('[data-booking-save]').click();
    assert.equal((await saved).status(),200);
    await admin.waitForFunction(()=>!document.querySelector('[data-booking-publish]').disabled);
    // Сохранение ещё не делает тарифы общими.
    assert.equal((await (await admin.request.get(new URL(`/api/tournaments/${id}/booking-prices`,base).href)).json()).configured,false);
    let confirmationText;
    admin.once('dialog',async dialog=>{confirmationText=dialog.message();await dialog.dismiss();});
    await editor.locator('[data-booking-publish]').click();
    assert.match(confirmationText,/10%/);
    assert.match(confirmationText,/Каналы со скидкой: Telegram/);
    assert.match(confirmationText,/Тарифы со скидкой: .*3 часа|Тарифы со скидкой: .*5 часов/);
    assert.match(confirmationText,/Срок включителен/);
    const savedView=await (await admin.request.get(new URL(`/api/admin/tournaments/${id}/booking-settings`,base).href)).json();
    const localDeadline=new Intl.DateTimeFormat('ru',{dateStyle:'medium',timeStyle:'short',timeZone:savedView.timeZone}).format(new Date(savedView.deadline));
    assert.ok(confirmationText.includes(localDeadline));
    assert.ok(confirmationText.includes(savedView.timeZone));
    assert.equal((await (await admin.request.get(new URL(`/api/tournaments/${id}/booking-prices`,base).href)).json()).configured,false);
    admin.once('dialog',dialog=>dialog.accept());
    const published=admin.waitForResponse(r=>r.url().endsWith('/booking-settings/publish'));
    await editor.locator('[data-booking-publish]').click();
    assert.equal((await published).status(),200);
    await admin.waitForFunction(()=>document.querySelector('[data-booking-badge]').textContent==='Опубликовано');
    assert.equal(await editor.locator('[data-booking-publish]').isDisabled(),true);
    const telegramOnly=await (await admin.request.get(new URL(`/api/tournaments/${id}/booking-prices`,base).href)).json();
    assert.deepEqual(telegramOnly.tariffs.map(row=>Number(row.finalAmount)).sort((a,b)=>a-b),[30000,40000]);
    await editor.locator('[data-booking-web]').check();
    assert.equal(await editor.locator('[data-booking-publish]').isDisabled(),true);
    const webSaved=admin.waitForResponse(r=>r.request().method()==='PUT' && r.url().endsWith('/booking-settings'));
    await editor.locator('[data-booking-save]').click();
    assert.equal((await webSaved).status(),200);
    await admin.waitForFunction(()=>!document.querySelector('[data-booking-publish]').disabled);
    admin.once('dialog',async dialog=>{
        assert.match(dialog.message(),/Каналы со скидкой: .*Сайт/);
        await dialog.accept();
    });
    const webPublished=admin.waitForResponse(r=>r.url().endsWith('/booking-settings/publish'));
    await editor.locator('[data-booking-publish]').click();
    assert.equal((await webPublished).status(),200);
    const website=await (await admin.request.get(new URL(`/api/tournaments/${id}/booking-prices`,base).href)).json();
    assert.deepEqual(website.tariffs.map(row=>Number(row.finalAmount)).sort((a,b)=>a-b),[27000,36000]);

    const context=await browser.newContext({viewport:{width:390,height:844}});
    await context.route('**/*',route=>new URL(route.request().url()).origin===base.origin?route.continue():route.abort());
    await context.addCookies([{name:'cookieConsent',value:'rejected',url:base.href}]);
    const page=await context.newPage();
    const errors=[];page.on('pageerror',e=>errors.push(e.message));
    try {
        await page.goto(new URL(`/torneo/${id}?lang=ru`,base).href);
        await page.locator('[data-cancha-fields]:not([hidden])').waitFor();
        assert.equal(await page.locator('[data-cancha-continue]').isHidden(),true);
        assert.equal(await page.locator('[data-cancha-fields] input').first().isDisabled(),true);
        await page.goto(new URL('/login',base).href);
        await page.locator('#username').fill(fixture.playerEmail);
        await page.locator('#password').fill(fixture.password);
        await Promise.all([page.waitForURL(u=>u.pathname!=='/login'),page.locator('form.auth-form button[type=submit]').click()]);
        for(const [index,language] of ['ru','es','en'].entries()) {
            await page.setViewportSize({width:index===1?1440:390,height:900});
            await page.goto(new URL(`/torneo/${id}?lang=${language}`,base).href);
            const root=page.locator('[data-cancha-site]');
            await page.waitForFunction(()=>!document.querySelector('[data-cancha-continue]').disabled);
            assert.equal((await root.innerText()).includes('cancha.site.'),false);
            assert.equal(await root.locator('input[type=radio]').count(),2);
            await root.locator('input[value=FIVE_HOURS]').check();
            await root.locator('[data-cancha-continue]').click();
            if(index===0) {
                await page.locator('#contactCheckModal:not([hidden])').waitFor();
                await page.locator('#ccCountry').selectOption('AR');
                await page.locator('#ccPhone').fill('+5491123456789');
                await page.locator('#ccSaveBtn').click();
            }
            await root.locator('dialog[open]').waitFor();
            assert.match(await root.locator('[data-cancha-review-amount]').innerText(),/36.?000.*ARS/);
            await root.locator('[data-cancha-change]').click();
            assert.equal(await root.locator('input[value=FIVE_HOURS]').isChecked(),true);
            assert.equal(await root.evaluate(el=>el.scrollWidth<=el.clientWidth+1),true);
            await root.screenshot({path:resolve(output,`site-rates-${language}-${index===1?'desktop':'mobile'}.png`)});
            await page.screenshot({path:resolve(output, `site-event-${language}-${index===1?'desktop':'mobile'}.png`),fullPage:true});
            await root.locator('[data-cancha-continue]').click();
            await root.locator('dialog[open]').waitFor();
            await root.locator('dialog').screenshot({path:resolve(output,`site-review-${language}.png`)});
            const confirmation=page.waitForResponse(r=>r.url().endsWith('/booking-confirm'));
            await root.locator('[data-cancha-confirm]').click();
            const confirmedResponse=await confirmation;
            assert.equal(confirmedResponse.status(),200,confirmedResponse.status()===200 ? undefined : await confirmedResponse.text());
            await page.waitForLoadState('domcontentloaded');
            await page.locator('[data-cancha-saved-price]:not([hidden])').waitFor();
            assert.match(await page.locator('[data-cancha-saved-price]').innerText(),/36.?000.*ARS/);
            const privateResponse=await page.request.get(new URL('/players/booking-prices',base).href);
            const price=(await privateResponse.json()).find(row=>row.eventId===id);
            assert.equal(price.price.tariffCode,'FIVE_HOURS');assert.equal(Number(price.price.finalAmount),36000);
            await admin.goto(new URL(`/admin/tournaments/${id}/payments?lang=ru`,base).href);
            await admin.locator('[data-cancha-saved]').waitFor();
            assert.match(await admin.locator('[data-cancha-saved]').first().innerText(),/36.?000.*ARS/);
            await page.goto(new URL('/players/dashboard?lang='+language,base).href);
            const dashboardCard=page.locator(`.torneo-card[data-tournament-id="${id}"]`);
            await dashboardCard.locator('[data-cancha-saved]').filter({hasText: /36.?000.*ARS/}).waitFor();
            assert.equal(await dashboardCard.locator('.torneo-info-item:has(.fa-tag)').isHidden(),true);
            await page.screenshot({path:resolve(output,`site-personal-price-${language}.png`),fullPage:true});
            await page.goto(new URL(`/torneo/${id}?lang=${language}`,base).href);
            await page.locator('[data-cancha-saved-price]:not([hidden])').waitFor();
            await page.locator('#tournament-registration > button.btn-cancel').click();
            const cancel=page.waitForResponse(r=>r.url().includes('/cancel') && r.request().method()==='POST');
            await page.locator('#confirmCancelBtn').click();
            assert.equal((await cancel).status(),200);
            await page.reload();
            await page.waitForFunction(()=>!document.querySelector('[data-cancha-continue]').disabled);
        }
        assert.deepEqual(errors,[]);
        console.log(JSON.stringify({siteBooking:true,languages:3,guest:true,review:true,change:true,privatePrice:true,cancelRebook:true}));
    } finally {await context.close();}
}
