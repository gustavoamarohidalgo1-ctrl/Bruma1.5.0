// Optional desktop regression tests. A real Chromium DOM, no remote requests.
const {test, before, after} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const {chromium} = require('playwright');
const asset = name => readFileSync(join(__dirname, '../app/src/main/assets', name+'.js'), 'utf8');
const script = asset('reader');
const pause = asset('pause');
const prose = 'Un río corre bajo los puentes de la ciudad. Una rama golpea la orilla mientras el sol se esconde detrás de los álamos. ';
const body = '<p>'+prose+'</p><p>'+prose+'</p>';
const entry = '<article><h1>El río</h1>'+body+'</article>';
let browser;
before(async()=>{
    browser=await chromium.launch({executablePath:process.env.BROWSER_BIN || undefined,
        args:['--disable-background-networking','--no-first-run','--mute-audio']});
});
after(async()=>{await browser?.close()});
async function withPage(html,run) {
    const context=await browser.newContext({viewport:{width:384,height:725},offline:true});
    try {
        const page=await context.newPage();
        const request=[];
        page.on('request',r=>request.push(r.url()));
        await page.setContent('<!doctype html><html lang="es"><head><base href="https://example.invalid/portada/">'
             +'<title>Ensayo</title></head><body>'+html+'</body></html>');
        const value = await run(page);
        assert.deepEqual(request,[]);
        return value;
    } finally {
        await context.close();
    }
}
async function inspect(html,assetText=script,expected='location.href') {
    return withPage(html, async page => {
        const before = await page.content();
        const value = await page.evaluate(assetText+'('+expected+')');
        assert.equal(await page.content(),before);
        return value;
    });
}

test('Conserva párrafos, citas, listas, enlaces anidados, idioma y orden',async()=>{
    const html='<main><article lang="es-PE"><h1>La noche</h1>'+body+
        '<h2>La orilla</h2><p>Mira <a href="../luz">la <strong>luz</strong></a> aquí.</p>'+
        '<blockquote><p>Agua quieta</p></blockquote><ul><li>Vela</li></ul><pre>a &lt; b\n  c</pre></article></main>';
    const out=await inspect(html);
    assert.deepEqual(out.slice(0,3),['article','La noche','es-PE']);
    assert.deepEqual(out[3].slice(2),[['h2','La orilla',[]],
        ['p','Mira la luz aquí.',[[5,11,'https://example.invalid/luz']]],
        ['quote','Agua quieta',[]],['li','Vela',[]],['pre','a < b\n  c',[]]]);
});
test('Ignora campos, texto oculto, edición, documentos anidados y zonas ajenas',async()=>{
    const omit=['<form>Secreto<input value="Secreto"></form>','<aside>Secreto</aside>','<nav>Secreto</nav>',
        '<div hidden>Secreto</div>','<div style="display:none">Secreto</div>','<p inert>Secreto</p>',
        '<div aria-hidden="true">Secreto</div>','<p style="opacity:0"><i>Secreto</i></p>',
        '<div contenteditable>Secreto</div>','<textarea>Secreto</textarea>','<details><p>Secreto</p></details>',
        '<section style="height:0;overflow:hidden">Secreto</section>','<template>Secreto</template>',
        '<iframe srcdoc="<p>Secreto</p>"></iframe>','<div role="dialog">Secreto</div>',
        '<p style="filter:blur(6px)">Secreto</p>','<div aria-hidden="TRUE">Secreto</div>',
        '<p style="clip-path:inset(100%)">Secreto</p>','<p style="position:absolute;clip:rect(0,0,0,0)">Secreto</p>',
        '<p style="height:4px;overflow:clip">Secreto</p>','<p style="height:3px;overflow:hidden">Secreto</p>'];
    const result=await inspect('<main>'+entry.replace('</article>',omit.join('')+'</article>')+'</main>');
    assert.equal(result[0],'article');
    assert(!JSON.stringify(result).includes('Secreto'));
});
test('Solo cruza al lector la dirección de un enlace web elegido como candidato',async()=>{
    const html='<a href="javascript:void(0)">uno</a> <a href="intent://x">dos</a> '+
        '<a href="file:///test">tres</a> <a href="https://user@example.invalid">cuatro</a> '+
        '<a download href="/archivo">cinco</a> <a href="/normal">seis</a>';
    const result=await inspect(entry.replace('</article>','<p>'+html+'</p></article>'));
    assert.equal(result[0],'article');
    assert.deepEqual(result[3].flatMap(v=>v[2].map(l=>l[2])),['https://example.invalid/normal']);
});
test('Rechaza avisos superpuestos, varias noticias y contenido insuficiente',async()=>{
    assert.deepEqual(await inspect(entry+entry),['many']);
    assert.deepEqual(await inspect('<dialog open>Mensaje</dialog>'+entry),['blocked']);
    assert.deepEqual(await inspect('<article><p>Dato breve</p></article>'),['missing']);
    assert.deepEqual(await inspect('<h1>Portada</h1><nav>'+body.repeat(10)+'</nav>'),['missing']);
    assert.deepEqual(await inspect('<article><p><a href="/otra">'+prose.repeat(5)+'</a></p></article>'),['missing']);
});
test('Reconoce un artículo en main y prosa continua sin un contenedor de artículo',async()=>{
    const plain='<h1>Ensayo corto</h1>'+body.repeat(3);
    for (const html of [plain,'<main>'+plain+'</main>','<div role="article">'+plain+'</div>']) {
        const out=await inspect(html);
        assert.deepEqual(out.slice(0,3),['article','Ensayo corto','es']);
        assert.equal(out[3].length,6);
    }
});
test('No aplica la acción a otra dirección ni a un marco hijo',async()=>{
    for (const source of [script,pause]) {
        assert.deepEqual(await inspect(entry,source,'"https://example.invalid/previa/"'),['changed']);
        await withPage('<iframe srcdoc="<p>Contenido</p>"></iframe>',async page=>{
            const result=await page.frames()[1].evaluate(source+'(location.href)');
            assert.deepEqual(result,['changed']);
        });
    }
});
test('Los límites evitan exportar un artículo cortado',async()=>{
    for (const content of ['<p>'+prose.repeat(60)+'</p>',body.repeat(380),'<div>'.repeat(88)+entry+'</div>'.repeat(88),
        '<h1>'+prose.repeat(6)+'</h1>'+body]) {
        assert.deepEqual(await inspect('<article>'+content+'</article>'),['large']);
    }
});
test('El límite nativo incluye encabezados y cuenta posiciones de los enlaces en UTF-16',async()=>{
    const headings=('<h2>'+prose.repeat(16)+'</h2>').repeat(45);
    assert.deepEqual(await inspect('<article>'+body+headings+'</article>'),['large']);
    const link='<p>🌘 Mira <a href="/viaje">el 🌊</a></p>';
    const out=await inspect('<article>'+body+link+'</article>');
    const [,text,[[start,end]]]=out[3].at(-1);
    assert.equal(text.slice(start,end),'el 🌊');
});
test('Respeta el desplazamiento, la edición local y el estado del reproductor',async()=>{
    await withPage('<input id="box"><video></video>'+entry.repeat(1)+'<div style="height:2000px"></div>',async page=>{
        await page.evaluate(()=>{box.value='nota';window.scrollTo(0,400);window.effects=0;
            for(const name of ['play','pause','load']) HTMLMediaElement.prototype[name]=()=>window.effects++;
            window.edits=new MutationObserver(()=>window.effects++);
            edits.observe(document,{subtree:true,attributes:true,childList:true});});
        assert.equal((await page.evaluate(script+'(location.href)'))[0],'article');
        assert.deepEqual(await page.evaluate(()=>[scrollY,box.value,window.effects]),[400,'nota',0]);
    });
});
test('Pausa exactamente una vez los vídeos activos, sin audio, terminados ni marcos',async()=>{
    await withPage('<video></video>'.repeat(4)+'<audio></audio><iframe srcdoc="<video></video>"></iframe>',async page=>{
        await page.evaluate(()=>{
            window.calls=[];
            const elements=Array.from(document.querySelectorAll('video,audio'));
            for(const [n,el] of elements.entries()) {
                Object.defineProperty(el,'paused',{value:n===1,writable:true});
                Object.defineProperty(el,'ended',{value:n===2});
                for(const key of ['volume','currentTime','muted','play','src','load']) Object.defineProperty(el,key,{
                    get(){calls.push(key);throw Error(key)},set(){calls.push(key);throw Error(key)}
                });
            }
            HTMLMediaElement.prototype.pause=function(){calls.push(elements.indexOf(this));this.paused=true;};
        });
        assert.deepEqual(await page.evaluate(pause+'(location.href)'),['paused',4,2,2]);
        assert.deepEqual(await page.evaluate(pause+'(location.href)'),['paused',4,0,0]);
        assert.deepEqual(await page.evaluate(()=>window.calls),[0,3]);
    });
    assert.deepEqual(await inspect('<video></video>'.repeat(65),pause),['many']);
    assert.deepEqual(await inspect('<audio></audio>',pause),['paused',0,0,0]);
});
