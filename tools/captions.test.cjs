// Fast contract checks on the actual asset. The Android tests use real text tracks.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const script = new vm.Script(readFileSync(join(__dirname, '../app/src/main/assets/captions.js'), 'utf8'));

function page() {
    const window = {};
    window.top = window;
    const videos = [], writes = [];
    const document = {getElementsByTagName: name => name === 'video' ? videos : []};
    const run = script.runInNewContext({window, document, innerWidth: 380, innerHeight: 640,
        getComputedStyle: el => el.style});
    const call = (command, index = -1, token = 'menu') =>
        JSON.parse(JSON.stringify(run(command, token, index)));
    function video(top = 10) {
        const nodes = [];
        const v = {ownerDocument: document, isConnected: true, textTracks: [], srcObject: null,
            style: {visibility: 'visible', display: 'block', opacity: '1'},
            getElementsByTagName: name => name === 'track' ? nodes : [],
            getBoundingClientRect: () => ({left: 0, top, bottom: top+200, right: 300, width: 300, height: 200}),
            currentSrc: 'https://example.invalid/movie', src: 'movie'};
        // Any attempt to play, seek or change audio makes these tests fail.
        for (const key of ['volume', 'muted', 'defaultMuted', 'currentTime', 'play', 'pause']) {
            Object.defineProperty(v, key, {
                get() { writes.push(key); throw Error(key); },
                set() { writes.push(key); throw Error(key); },
            });
        }
        function add(language, initial = 'disabled', label = '', kind = 'subtitles') {
            let mode = initial;
            const t = {language, label, kind, cues: [{text: 'private text'}],
                get mode() {return mode;},
                set mode(next) {writes.push([language, next]); mode = next;}};
            const node = {track: t, src: 'https://example.invalid/' + language + '.vtt', readyState: 2};
            v.textTracks.push(t);
            nodes.push(node);
            return node;
        }
        videos.push(v);
        return {v, add};
    }
    const first = video();
    return {...first, window, call, writes, videos, video};
}

test('Al listar se excluyen pistas internas, direcciones, texto y controles de dirección', () => {
    const {add, call, writes} = page();
    add('es', 'disabled', '  Español\u202e \n ');
    add('en', 'showing', 'https://example.invalid/', 'captions');
    add('fr', 'hidden', 'metadata', 'chapters');
    const data = call('list');
    assert.deepEqual(data, {s: 'list', own: false, tracks: [
        {lang: 'es', name: 'Español', cc: false, on: false},
        {lang: 'en', name: '', cc: true, on: true},
    ]});
    assert.deepEqual(writes, []);
});

test('No se elige un vídeo ambiguo, oculto, desplazado o de otro marco', () => {
    const {v, add, call, video, window, writes} = page();
    add('es');
    video(640);
    const other = video().v;
    assert.equal(call('list').s, 'many');
    other.style.opacity = '0';
    assert.equal(call('list').s, 'list');
    v.style.visibility = 'hidden';
    assert.equal(call('list').s, 'missing');
    v.style.visibility = 'visible';
    window.top = {};
    assert.equal(call('list').s, 'changed');
    assert.deepEqual(writes, []);
});

test('Un menú anterior no aplica ni cancela una solicitud posterior', () => {
    const {add, call, writes} = page();
    const es = add('es');
    const en = add('en', 'showing');
    es.readyState = 1;
    call('list');
    assert.equal(call('choose', 0).s, 'loading');
    assert.equal(en.track.mode, 'showing');
    call('list', -1, 'new');
    assert.equal(es.track.mode, 'disabled');
    assert.equal(call('choose', 0, 'new').s, 'loading');
    call('close');
    assert.equal(es.track.mode, 'hidden');
    assert.equal(call('poll', 0).s, 'changed');
    es.readyState = 2;
    assert.equal(call('poll', 0, 'new').s, 'on');
    assert.deepEqual(writes, [['es','hidden'], ['es','disabled'], ['es','hidden'],
        ['es','showing'], ['en','disabled']]);
});

test('Deshacer tras dos cambios recupera también las pistas ocultas', () => {
    const {add, call, v, writes} = page();
    add('fr', 'showing');
    add('es', 'hidden');
    add('en');
    call('list');
    assert.equal(call('choose', 1).s, 'on');
    assert.equal(call('list').own, true);
    assert.equal(call('choose', 2).s, 'on');
    assert.equal(call('list').own, true);
    assert.equal(call('undo').s, 'restored');
    assert.deepEqual(v.textTracks.map(t => t.mode), ['showing', 'hidden', 'disabled']);
    assert.equal(call('list').own, false);
    assert(writes.every(item => Array.isArray(item)));
});

test('Una pista fallida o vacía conserva la selección anterior', () => {
    for (const expected of ['failed', 'empty']) {
        const {add, call, writes} = page();
        const es = add('es');
        const en = add('en', 'showing');
        es.readyState = expected === 'failed' ? 3 : 2;
        es.track.cues = [];
        call('list');
        assert.equal(call('choose', 0).s, expected);
        assert.deepEqual(writes, [['es','hidden'], ['es','disabled']]);
        assert.equal(en.track.mode, 'showing');
        assert.equal(call('list').own, false);
    }
});

test('Si el sitio cambia la selección se retira la opción de deshacer', () => {
    const {add, call, writes} = page();
    const es = add('es');
    call('list');
    call('choose', 0);
    es.track.mode = 'hidden';
    assert.equal(call('list').own, false);
    assert.equal(call('undo').s, 'changed');
    assert.equal(es.track.mode, 'hidden');
    assert.equal(writes.length, 3);
});

test('El cambio de pista, fuente, reproductor o flujo invalida una orden pendiente', () => {
    for (const change of [
        (p, n) => n.src = 'new.vtt',
        p => p.v.srcObject = {},
        p => p.v.currentSrc = 'other',
        p => p.v.textTracks.reverse(),
        p => { p.v.isConnected = false; p.video().add('es'); },
    ]) {
        const p = page();
        const es = p.add('es');
        p.add('en');
        p.call('list');
        change(p, es);
        assert.equal(p.call('choose', 0).s, 'changed');
        assert.deepEqual(p.writes, []);
    }
});

test('Los límites y los índices inválidos evitan escrituras', () => {
    const {add, call, writes} = page();
    for (let i=0; i<32; i++) add('es', 'disabled', 'x'.repeat(500));
    assert.equal(call('list').tracks[31].name.length, 48);
    for (const i of [-1, .5, 32, '0']) assert.equal(call('choose', i).s, 'changed');
    add('es');
    assert.equal(call('list').s, 'unsupported');
    assert.deepEqual(writes, []);
});
