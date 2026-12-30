// Evaluated on demand in the main document. No URL, cue, media, callback,
// text from a cue or browser capability crosses the WebView boundary.
(function (command, token, index) {
    'use strict';
    const result = s => ({s});
    const stale = () => result('changed');
    try {
        if (window !== window.top) return stale();
        const key = Symbol.for('bruma.captions.1');
        if (!window[key]) {
            if (command !== 'list') return stale();
            Object.defineProperty(window, key, { value: { chosen: new WeakMap(), pending: null } });
        }
        const state = window[key];
        function visible(video) {
            if (!video.isConnected || video.ownerDocument !== document) return false;
            const r = video.getBoundingClientRect();
            if (r.width < 1 || r.height < 1 || r.bottom <= 0 || r.right <= 0 ||
                r.left >= innerWidth || r.top >= innerHeight) return false;
            if (typeof video.checkVisibility === 'function')
                return video.checkVisibility({checkOpacity: true, checkVisibilityCSS: true});
            for (let node = video; node; node = node.parentElement) {
                const style = getComputedStyle(node);
                if (style.visibility !== 'visible' || style.display === 'none' || style.opacity === '0') return false;
            }
            return true;
        }
        function read(video) {
            const tracks = video.textTracks;
            const nodes = video.getElementsByTagName('track');
            if (tracks.length > 64 || nodes.length > 64) return null;
            const entries = [];
            for (let i = 0; i < tracks.length; i++) {
                const t = tracks[i];
                if (t.kind !== 'subtitles' && t.kind !== 'captions') continue;
                let node = null;
                for (let j = 0; j < nodes.length; j++) {
                    if (nodes[j].track === t) { node = nodes[j]; break; }
                }
                entries.push({t, node, src: node && node.src, kind: t.kind,
                    name: t.label, language: t.language, mode: t.mode});
                if (entries.length > 32) return null;
            }
            return {video, source: video.currentSrc || video.src, declared: video.src,
                stream: video.srcObject, entries};
        }
        function matches(old, now) {
            return !!old && !!now && old.video === now.video && old.source === now.source &&
                old.declared === now.declared && old.stream === now.stream &&
                old.entries.length === now.entries.length && old.entries.every((a, i) => {
                    const b = now.entries[i];
                    return a.t === b.t && a.node === b.node && a.src === b.src && a.kind === b.kind &&
                        a.name === b.name && a.language === b.language && a.mode === b.mode;
                });
        }
        function release(q) {
            if (!q || state.pending !== q) return;
            state.pending = null;
            if (q.loading && matches(q.loading, read(q.original.video))) {
                const entry = q.original.entries[q.index];
                entry.t.mode = entry.mode;
            }
        }
        if (command === 'close') {
            if (state.pending && state.pending.token === token) release(state.pending);
            return result('closed');
        }
        if (command === 'list') release(state.pending);
        const videos = document.getElementsByTagName('video');
        if (videos.length > 64) return result('many');
        let video;
        for (let i = 0; i < videos.length; i++) {
            if (!visible(videos[i])) continue;
            if (video) return result('many');
            video = videos[i];
        }
        if (!video) return result('missing');
        const now = read(video);
        if (!now) return result('unsupported');
        const entries = now.entries;
        if (!entries.length) return result('none');
        const owned = state.chosen.get(video);
        if (command === 'list') {
            const canUndo = matches(owned && owned.after, now);
            if (!canUndo) state.chosen.delete(video);
            state.pending = {token, original: now, baseline: canUndo ? owned.before : now};
            // The native UI treats site-provided labels only as short plain text.
            const text = x => String(x || '').slice(0, 48)
                .replace(/[\u0000-\u001f\u007f-\u009f\u200b-\u200f\u202a-\u202e\u2066-\u2069]/g, '').trim();
            return {s: 'list', own: canUndo, tracks: entries.map(e => ({
                lang: /^[a-z0-9-]{1,35}$/i.test(e.language) ? e.language : '',
                name: /[/:?&=\\@]/.test(e.name) ? '' : text(e.name),
                cc: e.kind === 'captions', on: e.mode === 'showing'
            }))};
        }
        const q = state.pending;
        if (!q || q.token !== token || !matches(q.loading || q.original, now)) return stale();
        if (command === 'undo') {
            if (q.loading || !owned || !matches(owned.after, now)) return stale();
            owned.before.entries.forEach(e => { if (e.t.mode !== e.mode) e.t.mode = e.mode; });
            state.chosen.delete(video);
            state.pending = null;
            return result('restored');
        }
        if (!Number.isInteger(index) || index < 0 || index >= entries.length) return stale();
        const entry = entries[index];
        if (command === 'choose' && !q.loading) {
            if (entry.mode === 'showing') return result('on');
            q.index = index;
            // Let the browser load this track only after a human choice.
            // Keep the previous subtitles visible until the new ones are usable.
            if (entry.mode === 'disabled') entry.t.mode = 'hidden';
            if (entry.t.mode !== 'hidden') return stale();
            q.loading = read(video);
        } else if (command !== 'poll' || !q.loading || q.index !== index) return stale();
        if (entry.node && entry.node.readyState === 3) { release(q); return result('failed'); }
        if (entry.node && entry.node.readyState < 2) return result('loading');
        if (!entry.t.cues || !entry.t.cues.length) {
            if (!entry.node && command === 'choose') return result('loading');
            release(q);
            return result('empty');
        }
        entry.t.mode = 'showing';
        if (entry.t.mode !== 'showing') { release(q); return stale(); }
        entries.forEach((other, i) => {
            if (i !== index && other.mode === 'showing') other.t.mode = 'disabled';
        });
        state.chosen.set(video, {before: q.baseline, after: read(video)});
        state.pending = null;
        return result('on');
    } catch (_) { return result('unsupported'); }
})
