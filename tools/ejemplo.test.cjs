// Real article and silent video, served from this directory inside offline Chromium.
const {test, before, after} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const {chromium} = require('playwright');

const base = 'http://127.0.0.1:18769';
const paths = new Map([['/', 'index.html'], ['/lectura', 'lectura.html'],
    ...['portada.jpg', 'lago.mp4', 'es.vtt', 'en.vtt'].map(name => ['/'+name, name])]);
const script = name => readFileSync(join(__dirname, '../app/src/main/assets', name+'.js'), 'utf8');
const evaluate = (page, name, code) => page.evaluate(script(name)+'('+code+')');
let browser;
before(async () => {
    browser = await chromium.launch({executablePath:process.env.BROWSER_BIN || undefined,
        args:['--disable-background-networking','--no-first-run','--mute-audio']});
});
after(async () => { await browser?.close(); });

async function sample(run) {
    const context = await browser.newContext({viewport:{width:384,height:740},offline:true});
    try {
        const page = await context.newPage();
        const requests = [];
        const errors = [];
        page.on('pageerror', e => errors.push(e.message));
        await page.addInitScript({content:script('silence')});
        await page.route('**/*', route => {
            const url = new URL(route.request().url());
            if (url.origin !== base || !paths.has(url.pathname) || url.search) {
                errors.push(url.href);
                return route.abort();
            }
            requests.push(url.pathname);
            return route.fulfill({path:join(__dirname,'ejemplo',paths.get(url.pathname))});
        });
        await run(page, requests);
        assert.deepEqual(errors, []);
    } finally {
        await context.close();
    }
}

test('El relato y la película caben en vertical, horizontal y ventanas pequeñas', () => sample(async page => {
    for (const target of ['/lectura', '/']) {
        await page.goto(base+target);
        for (const [width,height] of [[320,480],[360,640],[384,742],[412,790],[640,238],[722,270],
                     [853,292],[480,202],[408,171],[1024,768],[1440,960]]) {
            await page.setViewportSize({width,height});
            const layout = await page.evaluate(() => {
                const root = document.documentElement;
                return {overflow:root.scrollWidth - root.clientWidth,
                    invalid:[...document.querySelectorAll('button,a')].filter(node => {
                        const rect = node.getBoundingClientRect();
                        return rect.width < 2 || rect.height < 2 || rect.left < -1 || rect.right > root.clientWidth+1;
                    }).map(node=>node.outerHTML.slice(0,80))};
            });
            assert.equal(layout.overflow, 0, target+' '+width+' × '+height);
            assert.deepEqual(layout.invalid, []);
        }
    }
}));

test('El lector conserva tres secciones, una cita y un enlace local sin descargar el vídeo', () => sample(async (page, requests) => {
    await page.goto(base+'/lectura');
    const [tag,title,language,blocks] = await evaluate(page,'reader','location.href');
    assert.deepEqual([tag,title,language], ['article','La otra orilla','es']);
    assert.deepEqual(blocks.filter(b => b[0]==='h2').map(b => b[1]),
        ['Dos puntos en la noche','La vela pequeña','El regreso']);
    assert.equal(blocks.filter(b => b[0]==='quote').length, 1);
    assert.equal(blocks.flatMap(b => b[2]).length, 1);
    const [,paragraph,[[start,end,link]]] = blocks.at(-1);
    assert.equal(paragraph.slice(start,end),'Una noche en el lago');
    assert.equal(link,base+'/');
    assert.deepEqual(requests,['/lectura','/portada.jpg']);
    await page.getByRole('link',{name:'Una noche en el lago'}).click();
    await page.locator('video').waitFor();
    assert.equal(page.url(),link);
    await page.locator('a[href="/lectura"]').click();
    await page.locator('article').waitFor();
    assert.equal(page.url(),base+'/lectura');
}));

test('Avanza la imagen, se descarga solo la pista elegida y la pausa conserva los subtítulos', () => sample(async (page, requests) => {
    await page.goto(base+'/');
    const video = page.locator('video');
    const capture = () => video.evaluate(v => [v.paused, v.muted, v.volume, v.currentTime, ...Array.from(v.textTracks,t=>t.mode)]);
    assert.deepEqual(await capture(), [true,true,0,0,'disabled','disabled']);
    await page.getByRole('button',{name:'Reproducir'}).click();
    await page.waitForFunction(()=>document.querySelector('video').currentTime > .25, null, {timeout:5000});
    const command = name => evaluate(page,'captions',JSON.stringify(name)+',"local",0');
    const tracks = await command('list');
    assert.deepEqual(tracks.tracks.map(t=>t.lang),['es','en']);
    const subtitles = () => requests.filter(file=>file.endsWith('.vtt'));
    assert.deepEqual(subtitles(),[]);
    let choice = await command('choose');
    if (choice.s === 'loading') {
        await page.waitForFunction(()=>document.querySelector('track').readyState===2, null, {timeout:4000});
        choice = await command('poll');
    }
    assert.equal(choice.s,'on');
    await page.waitForFunction(()=>document.querySelector('video').textTracks[0].activeCues?.length===1);
    assert.deepEqual(await evaluate(page,'pause','location.href'),['paused',1,1,1]);
    await page.getByRole('button',{name:'Reproducir'}).waitFor();
    const frozen = await capture();
    assert.deepEqual(frozen,[true,true,0,frozen[3],'showing','disabled']);
    assert.ok(frozen[3]>.25);
    assert.deepEqual(await evaluate(page,'pause','location.href'),['paused',1,0,0]);
    assert.deepEqual(await capture(),frozen);
    assert.equal((await command('list')).own,true);
    assert.equal((await command('undo')).s,'restored');
    assert.deepEqual(await capture(),[true,true,0,frozen[3],'disabled','disabled']);
    assert.deepEqual(subtitles(),['/es.vtt']);
}));
