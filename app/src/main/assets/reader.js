// Evaluated only on request. Read visible prose from the main document without
// cloning a page, executing its markup or creating another browsing context.
(function (expected) {
    'use strict';
    if (window !== window.top || location.href !== expected) return ['changed'];
    const limit = {};
    try {
        const root = document.body;
        if (!root) return ['missing'];
        const excluded = new Set(('SCRIPT STYLE TEMPLATE NOSCRIPT NAV FOOTER ASIDE FORM INPUT TEXTAREA ' +
            'BUTTON SELECT OPTION OUTPUT VIDEO AUDIO PICTURE SVG CANVAS OBJECT IFRAME EMBED DIALOG ' +
            'MAP METER PROGRESS DETAILS SUMMARY TABLE FIGURE').split(' '));
        const ignored = new Set(['banner','complementary','navigation','toolbar','menu','button',
            'search','searchbox','form','dialog','alertdialog','textbox','contentinfo','feed']);
        const boundaries = new Set('DIV SECTION HEADER UL OL DL ADDRESS CENTER'.split(' '));
        const kinds = {P:'p', LI:'li', DD:'p', DT:'sub', H1:'h1', H2:'h2', H3:'sub',
            H4:'sub', H5:'sub', H6:'sub', PRE:'pre', BLOCKQUOTE:'quote'};
        const groups = [];
        let nodes = 0, total = 0, made = 0, urls = 0, links = 0, blocked = false;
        const started = performance.now();
        function group(node, rank) {
            if (groups.length >= 80) throw limit;
            let lang = node.closest('[lang]')?.getAttribute('lang') || '';
            if (!/^[a-z]{2,8}(-[a-z0-9]{1,8}){0,4}$/i.test(lang)) lang = '';
            const g = {lang, rank, blocks:[], title:'', letters:0, linked:0, count:0, headings:0};
            groups.push(g);
            return g;
        }
        const body = group(root, 0);
        function href(node) {
            if (!node.hasAttribute('href') || node.hasAttribute('download') ||
                (node.getAttribute('href') || '').trim().length === 0) return '';
            try {
                const url = new URL(node.href);
                if (!['https:', 'http:'].includes(url.protocol) || url.username || url.password ||
                    url.href.length > 3072) return '';
                return url.href;
            } catch (_) { return ''; }
        }
        let text = '', ranges = [], gap = false;
        function append(raw, link, code) {
            total += raw.length;
            if (total > 360000) throw limit;
            const clean = raw.replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f-\u009f\u202a-\u202e\u2066-\u2069]/g,'');
            let part = code ? clean : clean.replace(/\s+/g,' ');
            if (!code) {
                if (text && (gap || part.startsWith(' ')) && part.trim()) text += ' ';
                gap = part.endsWith(' ') || (gap && !part);
                part = part.trim();
            }
            if (!part) return;
            const from = text.length;
            text += part;
            const previous = ranges[ranges.length - 1];
            if (link && previous && previous[2] === link && previous[1] >= from-1) {
                previous[1] = text.length;
            } else if (link) {
                if (++links > 1200 || (urls += link.length) > 240000) throw limit;
                ranges.push([from,text.length,link]);
            }
        }
        function flush(g, type) {
            const value = text, spans = ranges;
            text = ''; ranges = []; gap = false;
            if (!value.trim()) return;
            if (++made > 2400) throw limit;
            if (type === 'h1' && !g.title) {
                g.title = value;
                return;
            }
            if (type === 'h1' || type === 'h2' || type === 'sub') g.headings++;
            else {
                g.letters += value.length;
                g.linked += spans.reduce((n, pair) => n + pair[1] - pair[0], 0);
                if (value.length >= 28) g.count++;
            }
            g.blocks.push([type,value,spans]);
        }
        function walk(node, owner, kind, link, depth) {
            if (++nodes > 14000 || depth > 80 || (nodes % 256 === 0 && performance.now()-started > 350))
                throw limit;
            if (node.nodeType === 3) {
                append(node.nodeValue || '', link, kind === 'pre');
                return;
            }
            if (node.nodeType !== 1) return;
            const tag = node.tagName;
            const role = (node.getAttribute('role') || '').toLowerCase();
            if (node.hidden || node.inert || node.isContentEditable || (node.getAttribute('aria-hidden') || '').toLowerCase() === 'true') return;
            if ((tag === 'DIALOG' && node.open) || node.getAttribute('aria-modal') === 'true') {
                if (node.getClientRects().length) blocked = true;
                return;
            }
            if (excluded.has(tag) || ignored.has(role) || node.namespaceURI !== 'http://www.w3.org/1999/xhtml') return;
            if (tag === 'BR') { append(kind === 'pre' ? '\n' : ' ', '', kind === 'pre'); return; }
            const style = getComputedStyle(node);
            if (style.display === 'none' || style.visibility !== 'visible' || style.opacity === '0' ||
                style.contentVisibility === 'hidden' || style.fontSize === '0px' ||
                style.filter.includes('blur(') || style.clip !== 'auto' || style.clipPath !== 'none') return;
            if (style.display !== 'contents' && node !== root) {
                const rect = node.getBoundingClientRect();
                if (rect.right <= 0 && rect.width > 0 || rect.width <= 1 && rect.height <= 1 ||
                    ((style.overflowY === 'hidden' || style.overflowY === 'clip') &&
                        (rect.height <= 1 || rect.width <= 1 || node.scrollHeight > node.clientHeight+1))) return;
            }
            let next = owner;
            if (node !== root && (tag === 'ARTICLE' || role === 'article' ||
                (node.getAttribute('itemprop') === 'articleBody' && owner.rank < 2))) next = group(node,2);
            else if (owner === body && (tag === 'MAIN' || role === 'main')) next = group(node,1);
            const boundary = next !== owner || tag in kinds || boundaries.has(tag);
            if (boundary) flush(owner,kind);
            const type = kind === 'quote' || kind === 'pre' || kind === 'li' ? kind : (kinds[tag] || kind);
            const target = tag === 'A' ? href(node) : link;
            for (let child=node.firstChild; child; child=child.nextSibling)
                walk(child,next,type,target,depth+1);
            if (boundary) flush(next,type);
        }
        walk(root,body,'p','',0);
        flush(body,'p');
        if (blocked) return ['blocked'];
        const eligible = groups.filter(g => g.letters >= (g.rank ? 200 : 380) &&
            (g.count >= 2 || g.letters >= 460) && g.linked < g.letters * 0.48 &&
            (g.rank || g.title && g.headings <= 30));
        const rank = Math.max(...eligible.map(g => g.rank));
        const options = eligible.filter(g => g.rank === rank);
        if (!options.length) return ['missing'];
        if (options.length > 1) return ['many'];
        const g = options[0];
        const title = g.title || (g.rank === 2 && groups.length <= 3 && groups.find(v => v.title)?.title) ||
            document.title || '';
        const blocks = g.blocks;
        if (blocks.length > 600 || blocks.reduce((n,b) => n+b[1].length,0) > 80000 || title.length > 512 ||
            blocks.some(b => b[1].length > 6000) || blocks.reduce((n,b) => n+b[2].length,0)>180)
            return ['large'];
        const result = ['article',title,g.lang,blocks];
        if (JSON.stringify(result).length > 200000) return ['large'];
        if (location.href !== expected) return ['changed'];
        return result;
    } catch (e) {
        return [e === limit ? 'large' : 'unsupported'];
    }
})
