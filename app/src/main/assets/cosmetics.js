(function(key,expected,mask,revision) {
  'use strict';
  if (window.top !== window || location.href !== expected || !document.documentElement) return null;
  const name = Symbol.for('bruma.styles.2');
  const prior = window[name];
  if (prior && prior.key === key) return prior.drain();
  if (prior && mask && prior.expected===expected && prior.mask===mask &&
      prior.revision===revision && typeof prior.resume==='function') return prior.resume(key);
  if (prior && typeof prior.dispose === 'function') prior.dispose();
  if (!mask) { delete window[name]; return null; }

  // The only exchange with WebView is data returned by evaluateJavascript.
  // Observe changes for as long as this document is visible. No JS-to-Java bridge.
  const known = new Set(), hidden = new Set(), queue = new Set();
  let walker = null, rescan = false, styles = null, inserted = 0;
  function sheet() {
    if (!styles || !styles.isConnected) {
      styles = document.createElement('style');
      styles.id = 'bruma-estilos-locales';
      (document.head || document.documentElement).appendChild(styles);
      inserted = 0;
    }
    const target = styles.sheet;
    if (target && target.cssRules.length !== inserted) {
      styles.remove();
      styles = null;
      return sheet();
    }
    return target;
  }
  function apply(values) {
    const target = sheet();
    if (!target) return;
    const include = s => {
      try { target.insertRule(s + '{display:none!important}', target.cssRules.length); inserted++; }
      catch (_) {}
    };
    if (inserted === 0) hidden.forEach(include);
    for (const s of values) {
      if (hidden.size >= 8192) break;
      if (!hidden.has(s)) { hidden.add(s); include(s); }
    }
  }
  function enqueue(el) {
    if (el.nodeType !== 1 || el === styles || rescan) return;
    if (queue.size >= 1024) { queue.clear(); rescan = true; }
    else queue.add(el);
  }
  enqueue(document.documentElement);
  const observer = new MutationObserver(changes => {
    for (const change of changes) {
      if (rescan) break;
      if (change.type === 'attributes') enqueue(change.target);
      else for (const el of change.addedNodes) { enqueue(el); if (rescan) break; }
    }
  });
  function watch() {
    observer.observe(document.documentElement, {
      subtree:true, childList:true, attributes:true, attributeFilter:['id','class']
    });
  }
  watch();
  let rest = [], pos = 0;
  function drain() {
    if (location.href !== expected) return null;
    if (hidden.size && (!styles || !styles.isConnected || !styles.sheet ||
        styles.sheet.cssRules.length !== inserted)) apply([]);
    const out = [[],[]];
    // A UTF-16 unit needs at most six bytes when JSON escaped. Work is split,
    // never rejected for crossing an arbitrary total document size.
    let budget = 24000, steps = 0;
    const until = performance.now() + 6;
    while (steps++ < 900 && budget > 600 && performance.now() < until) {
      if (pos < rest.length) {
        const pair = rest[pos++], value = pair[1];
        if (!value || value.length > 96 || known.has(pair[0]+value)) continue;
        if (known.size >= 24000) known.clear();
        known.add(pair[0]+value);
        out[pair[0]].push(value);
        budget -= 6 * value.length + 4;
        continue;
      }
      if (!walker) {
        if (rescan) { rescan=false; queue.add(document.documentElement); }
        const root=queue.values().next().value;
        if (!root) break;
        queue.delete(root);
        if (!root.isConnected) continue;
        walker=document.createTreeWalker(root,NodeFilter.SHOW_ELEMENT);
      }
      const el=walker.currentNode;
      if (!walker.nextNode()) walker=null;
      rest = []; pos = 0;
      if (el.id) rest.push([1,el.id]);
      if (el.classList) {
        for (let i=0;i<Math.min(256,el.classList.length);i++) rest.push([0,el.classList[i]]);
      }
    }
    if (!out[0].length && !out[1].length) return walker || queue.size || rescan || pos<rest.length ? 'more' : 'idle';
    return JSON.stringify(out);
  }
  function pause() {
    observer.disconnect();
    queue.clear(); known.clear();
    walker = null; rest = []; pos = 0; rescan = false;
  }
  function resume(next) {
    pause();
    window[name].key = next;
    enqueue(document.documentElement);
    watch();
    return drain();
  }
  function dispose() {
    pause();
    if (styles) styles.remove();
    hidden.clear();
  }
  window[name]={ key, expected, mask, revision, drain, apply, pause, resume, dispose };
  return drain();
})
