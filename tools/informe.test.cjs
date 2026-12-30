// Checks the generated report offline, including the exported JSON links.
const {test,before,after} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const {pathToFileURL} = require('node:url');
const {chromium} = require('playwright');
const folder = process.env.BRUMA_RESULTS || join(__dirname,'..','pruebas','1.5.0');
const href = pathToFileURL(join(folder,'Resultados.html')).href;
const read = name => JSON.parse(readFileSync(join(folder,name),'utf8'));
let browser;

before(async () => {
    browser = await chromium.launch({executablePath:process.env.BROWSER_BIN || undefined,
        args:['--disable-background-networking','--no-first-run','--mute-audio']});
});
after(async () => { await browser?.close(); });

async function offline(fn, hash='', js=true) {
    const context = await browser.newContext({offline:true,javaScriptEnabled:js});
    const errors = [];
    try {
        const page = await context.newPage();
        page.on('pageerror',e=>errors.push(e.message));
        page.on('request',req=>{ if (/^https?:/i.test(req.url())) errors.push(req.url()); });
        await page.goto(href+hash);
        await page.evaluate(()=>document.fonts.ready);
        await fn(page);
        assert.deepEqual(errors,[]);
    } finally { await context.close(); }
}

test('Cada cifra principal coincide con su registro y los enlaces apuntan a JSON locales', () => offline(async page => {
    const links = await page.locator('a').evaluateAll(nodes=>nodes.map(n=>n.getAttribute('href')));
    assert.equal(links.length,new Set(links).size);
    assert.ok(links.length>=22);
    for (const path of links) {
        assert.match(path,/^[a-z0-9-]+\.json$/);
        assert.ok(Object.keys(read(path)).length>0);
    }
    let functions=0, layouts=0, readings=0;
    for (const key of ['15','16','17','17-google','17-aosp','11-actualizado']) {
        const data = read('android-'+key+'.json');
        assert.equal(data.functional.failed,0);
        functions += data.functional.tests.length;
        for (const orientation of ['interface','landscape']) {
            layouts += Object.values(data[orientation]).flat().length;
            layouts += Object.values(data.tablet[orientation==='interface'?'portrait':'landscape']).flat().length;
        }
        if (!data.reader) continue;
        const repeat = read('continuidad-'+key+'.json').flat();
        readings += repeat.filter(row=>row.mode!=='solo').length;
        const tracks = [data.simultaneous_reader.normal, data.simultaneous_reader.privada, ...repeat.map(r=>r.trial)];
        const chart = await page.locator('#datos-'+key+' .reading-audio .timeline')
            .evaluateAll(nodes=>nodes.map(n=>[n.querySelector('strong').textContent, n.querySelector('.track div').style.width]));
        assert.equal(chart.length,8);
        const tones = await page.locator('#datos-'+key+' table.tone-windows tbody tr')
            .evaluateAll(rows=>rows.map(row=>[...row.querySelectorAll('td')].map(c=>Number(c.textContent.replace(',','.')))));
        assert.equal(tones.length,tracks.length);
        for (const [idx,record] of tracks.entries()) {
            const a=record.audio;
            assert.deepEqual(tones[idx],[a.drops_3db,a.drops_6db,Number((a.median_dbfs-a.minimum_dbfs).toFixed(2))]);
            assert.equal(a.requested_seconds,14);
            const loss=a.rms_10ms_dbfs.filter(x=>x<a.rms_10ms_median-3).length;
            assert.equal(chart[idx][0].replace(/\s/g,''),String(loss*10)+'ms');
            assert.ok(Math.abs(parseFloat(chart[idx][1])-Math.min(100,a.rms_10ms_dbfs.length/14))<.001);
        }
        const captionRetries = await page.locator('#datos-'+key+' p.cc-retry').allTextContents();
        assert.equal(captionRetries.length,(data.additional_attempts || []).length);
        for (const [i,row] of (data.additional_attempts || []).entries()) {
            assert.ok(captionRetries[i].includes((row.trial.pcm.coverage_fraction*100).toFixed(2).replace('.',',')+' %'));
        }
        const coverage = x => (100*x.coverage_fraction).toFixed(2).replace('.',',')+' %';
        const launches = await page.locator('#datos-'+key+' p.launch-retry').allTextContents();
        const failedLaunches = data.launch_comparison.incomplete;
        assert.equal(launches.length,new Set(failedLaunches.map(row=>row.automatic)).size);
        for (const row of failedLaunches) assert.ok(launches.join(' ').includes(coverage(row.pcm)));
        const shared = read('convivencia-'+key+'.json');
        const omittedFocus = await page.locator('#datos-'+key+' p.focus-retry').allTextContents();
        assert.equal(omittedFocus.length,(shared.incomplete_focus || []).length);
        for (const [i,row] of (shared.incomplete_focus || []).entries()) {
            assert.ok(omittedFocus[i].includes(coverage(row.audio)));
            assert.ok(omittedFocus[i].includes(coverage(shared.focus[row.mode].audio)));
        }
        const controls = await page.locator('#datos-'+key+' p.control-retry').allTextContents();
        assert.equal(controls.length,data.unusable_positive_controls.length);
        for (const [i,row] of data.unusable_positive_controls.entries()) {
            assert.ok(controls[i].includes(coverage(row.measurement.pcm_s16)));
            assert.ok(controls[i].includes(coverage(row.measurement)));
        }
        const log = read('lectura-'+key+'.json');
        const extra = log.rounds.flat();
        const omitted = await page.locator('#datos-'+key+' p.retry').allTextContents();
        assert.equal(omitted.length,log.incomplete.length);
        for (const [i,row] of log.incomplete.entries()) {
            const pcm = row.trial.pcm;
            assert.ok(omitted[i].includes((pcm.coverage_fraction*100).toFixed(2).replace('.',',')+' %'));
            assert.ok(omitted[i].includes(Math.round(pcm.max_packet_gap_s*1000)+' ms'));
        }
        readings += extra.length + Object.keys(data.reader).length + Object.keys(data.reader_reference).length +
                    Object.keys(data.simultaneous_reader).length;
        const byPacket = await page.locator('#datos-'+key+' details table')
            .filter({hasText:'Muestras distintas de cero en las repeticiones'})
            .locator('tbody tr').evaluateAll(rows=>rows.map(r=>[...r.querySelectorAll('td')].map(c=>Number(c.textContent.replace(/\s/g,'')))));
        const wanted = [false,true].map(base=>extra.filter(r=>Boolean(r.reference)===base)
            .reduce((n,r)=>n+r.pcm.nonzero_samples,0));
        assert.equal(byPacket.length,7);
        assert.deepEqual([0,1].map(i=>byPacket.reduce((n,row)=>n+row[i],0)),wanted);
    }
    const memory = read('memoria-17.json');
    const actual = await page.locator('#datos-17 table').filter({hasText:'Memoria proporcional'})
        .locator('tbody tr').evaluateAll(rows=>rows.map(r=>[...r.querySelectorAll('td')].map(c=>Number(c.textContent.replace(',','.')))));
    assert.deepEqual(actual,[1,10,30,60,0].map(n=>['before','after'].map(group=>{
        const run = memory[group];
        const item = n ? run.cycles[n-1].page : run.idle_after_15s;
        return Number((item.pss_kib/1024).toFixed(2));
    })));
    const totals = await page.locator('.counts dd').allTextContents();
    assert.deepEqual(totals.map(value=>Number(value.replace(/\s/g,''))),[functions,layouts,readings]);
}));

test('Se puede cambiar de sistema con el teclado, recargar y compartir el enlace', () => offline(async page => {
    const active = async (n) => {
        assert.equal(await page.locator('article:visible').count(),1);
        assert.equal(await page.locator('article:visible').getAttribute('id'),'datos-'+n);
        assert.equal(await page.locator('button[aria-pressed=true]').getAttribute('aria-controls'),'datos-'+n);
        assert.equal(new URL(page.url()).hash,'#android-'+n);
    };
    await active(17);
    await page.locator('button[aria-pressed=true]').focus();
    for (const [key,n] of [['ArrowRight',15],['ArrowLeft',17],['Home',15],['End',17]]) {
        await page.keyboard.press(key);
        await active(n);
    }
    await page.getByRole('button',{name:'Android 16'}).click();
    await active(16);
    await page.reload();
    await active(16);
},'#android-17'));

test('Las tablas, las fases de audio y las líneas de tiempo caben con ambos temas', () => offline(async page => {
    await page.evaluate(()=>document.querySelectorAll('details').forEach(d=>{d.open=true;}));
    for (const [width,height] of [[320,568],[360,682],[390,810],[480,360],[481,820],[600,360],[832,690],[1366,850]]) {
        await page.setViewportSize({width,height});
        await page.emulateMedia({colorScheme:width%3===0?'dark':'light'});
        for (const sys of [15,16,17]) {
            await page.getByRole('button',{name:'Android '+sys}).click();
            const trouble = await page.evaluate(()=>{
                const root=document.documentElement;
                const items = [...document.querySelectorAll('article:not([hidden]) :is(.wide,th,td,summary,.timeline strong),button,.counts dt')];
                return {page:root.scrollWidth-root.clientWidth,
                    overflow:items.filter(n=>n.scrollWidth>n.clientWidth+2).map(n=>n.textContent.trim().slice(0,50)),
                    unlabeled:[...document.querySelectorAll('table')].filter(t=>!t.caption || !t.querySelector('th[scope]')).length};
            });
            assert.deepEqual(trouble,{page:0,overflow:[],unlabeled:0},JSON.stringify({width,sys,trouble}));
        }
    }
}));

test('La vista para imprimir y la página sin JavaScript incluyen los tres sistemas', async () => {
    await offline(async page=>{
        assert.equal(await page.locator('article:visible').count(),3);
        assert.equal(await page.locator('#switch:visible').count(),0);
    },'',false);
    await offline(async page=>{
        const info = page.locator('article:visible details');
        await info.first().locator('summary').click();
        const count = await page.locator('details[open]').count();
        assert.equal(count,1);
        await page.emulateMedia({media:'print'});
        await page.evaluate(()=>window.dispatchEvent(new Event('beforeprint')));
        assert.equal(await page.locator('article:visible').count(),3);
        assert.equal(await page.locator('details:not([open])').count(),0);
        assert.equal(await page.locator('table:visible').count(), await page.locator('table').count());
        await page.evaluate(()=>window.dispatchEvent(new Event('afterprint')));
        assert.equal(await page.locator('details[open]').count(),count);
    });
});
