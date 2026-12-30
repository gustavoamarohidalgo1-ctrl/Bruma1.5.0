// Optional tests for the self-contained local guide. No HTTP server required.
const {test, before, after} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const {pathToFileURL} = require('node:url');
const {chromium} = require('playwright');
const guide = process.env.BRUMA_GUIDE || join(__dirname,'..','Guia.html');
const shots = process.env.BRUMA_SHOTS || join(__dirname,'..','pruebas','1.5.0');
let browser;
before(async()=>{
    browser = await chromium.launch({executablePath:process.env.BROWSER_BIN || undefined,
        args:['--disable-background-networking','--no-first-run','--mute-audio']});
});
after(async()=>{ await browser?.close(); });

async function local(fn, hash='', js=true) {
    const context = await browser.newContext({offline:true,javaScriptEnabled:js});
    try {
        const page = await context.newPage();
        const errors = [];
        page.on('pageerror',e=>errors.push(String(e)));
        page.on('request',request=>{if (/^https?:/i.test(request.url())) errors.push(request.url())});
        await page.goto(pathToFileURL(guide).href+hash);
        await page.evaluate(()=>document.fonts.ready);
        await fn(page);
        assert.deepEqual(errors,[]);
    } finally { await context.close(); }
}
test('Las 19 imágenes corresponden a los archivos de la guía',async()=>{
    const html = readFileSync(guide,'utf8');
    const ids = [...html.matchAll(/<section id="([a-z-]+)">/g)].map(v=>v[1]);
    const images = [...html.matchAll(/<img src="data:image\/png;base64,([^"]+)"/g)].map(v=>v[1]);
    assert.equal(ids.length,19);
    assert.equal(new Set(ids).size,ids.length);
    assert.equal(images.length,ids.length);
    ids.forEach((id,i)=>assert.ok(readFileSync(join(shots,id+'.png')).equals(Buffer.from(images[i],'base64')),id));
    await local(async page=>{
        assert.ok(await page.evaluate(()=>[...document.images].every(image=>image.complete && image.naturalWidth>0 && image.alt)));
        assert.equal(await page.locator('.detail:visible').count(),1);
        assert.equal(await page.locator('figure img:visible').count(),1);
    });
});

test('Los temas y sus capturas siguen juntos desde 320 hasta 1440 píxeles',async()=>{
    await local(async page=>{
        for (const width of [320,360,412,720,721,820,1024,1440]) {
            await page.setViewportSize({width,height:width>=720?845:710});
            const problems = await page.evaluate(async()=>{
                const issues = [];
                const check = node=>{
                    if (node.scrollWidth>node.clientWidth+1) issues.push(node.className || node.tagName);
                };
                for (const tab of document.querySelectorAll('.choices button')) {
                    tab.click();
                    const group = document.getElementById(tab.getAttribute('aria-controls'));
                    for (const node of group.querySelectorAll('section button')) {
                        if (node.getAttribute('aria-expanded')!=='true') node.click();
                        const row = node.parentElement;
                        const pic = document.querySelector('figure img:not([hidden])');
                        if (node.getAttribute('aria-expanded')!=='true' || !pic || !pic.offsetHeight ||
                            (innerWidth<=720)!==row.contains(pic)) issues.push(row.id);
                        [document.documentElement,group,node,row.querySelector('.detail')].forEach(check);
                        if (node.offsetHeight<48) issues.push('size '+row.id);
                    }
                }
                return issues;
            });
            assert.deepEqual(problems,[],String(width));
        }
    });
});

test('Enlaces directos, instalación y teclado mantienen un solo tema activo',async()=>{
    await local(async page=>{
        const selected = () => page.locator('section:has(button[aria-expanded=true])').getAttribute('id');
        assert.equal(await selected(),'buscar');
        await page.locator('#buscar button').press('ArrowDown');
        assert.equal(await selected(),'indice');
        await page.keyboard.press('Home');
        assert.equal(await selected(),'articulo');
        await page.keyboard.press('End');
        assert.equal(await selected(),'enlace');
        await page.locator('.choices button').first().press('ArrowRight');
        assert.equal(await selected(),'pausa');
        await page.locator('header a').click();
        assert.equal(await selected(),'inicio');
        assert.equal(await page.locator('button[aria-pressed=true]').textContent(),'Navegación');
        await page.setViewportSize({width:380,height:720});
        await page.locator('#inicio button').click();
        assert.equal(await page.locator('.detail:visible').count(),0);
        assert.equal(await page.locator('figure:visible').count(),0);
        await page.locator('#inicio button').click();
        assert.equal(await selected(),'inicio');
        assert.equal(await page.locator('#inicio img:visible').count(),1);
    }, '#buscar');
});

test('Todo el texto está disponible al imprimir o desactivar JavaScript',async()=>{
    for (const js of [true,false]) await local(async page=>{
        if (js) await page.emulateMedia({media:'print'});
        assert.equal(await page.locator('.detail:visible').count(),19);
        assert.equal(await page.locator('.group:visible').count(),4);
        assert.equal(await page.locator('.choices:visible').count(),0);
    },'',js);
});
