// This runs at DOCUMENT_START in every matching frame. The WebView itself must
// already be muted. Nothing here controls device volume or talks to Android.
(function install(window) {
  'use strict';
  const property = Object.getOwnPropertyDescriptor;
  const define = Object.defineProperty;
  const call = Reflect.apply;
  const key = Symbol.for('bruma.silence.3');
  if (property(window, key)) return;
  const { document, HTMLMediaElement, EventTarget, RemotePlayback, MediaDevices,
    Navigator, AudioNode, BaseAudioContext, GainNode, AudioParam } = window;
  const lock = (obj, name, value) => define(obj, name, {
    value, configurable: false, writable: false
  });
  const deny = () => Promise.reject(new DOMException('Salida de audio bloqueada', 'NotAllowedError'));
  let ready = true;
  const protect = fn => { try { fn(); } catch (_) { ready = false; } };

  // An iframe can expose its initial empty document synchronously, before
  // WebView dispatches a document-start script. Protect that realm on load
  // and on the first read, even when a page forbids inline scripts.
  protect(() => {
    for (const frame of [window.HTMLIFrameElement, window.HTMLFrameElement]) {
      if (!frame) continue;
      const proto = frame.prototype;
      const childWindow = property(proto, 'contentWindow');
      if (!childWindow || !childWindow.get) continue;
      const check = node => {
        try {
          const child = call(childWindow.get, node, []);
          // Other origins are handled inside their own documents by WebView.
          if (child && child.location.href === 'about:blank' && !property(child, key)) install(child);
        } catch (_) { /* Cross-origin or already detached. */ }
      };
      for (const name of ['contentWindow', 'contentDocument']) {
        const d = property(proto, name);
        if (!d || !d.get || !d.configurable) continue;
        define(proto, name, {
          enumerable: d.enumerable, configurable: false,
          get() { check(this); return call(d.get, this, []); }
        });
      }
      document.addEventListener('load', e => {
        if (e.target instanceof frame) check(e.target);
      }, true);
    }
  });

  // Speech and a remote speaker can be separate from the WebView mixer.
  // Treat each feature separately. A missing optional API is normal.
  protect(() => {
    const voice = window.speechSynthesis;
    if (!voice) return;
    const silent = function() {};
    lock(Object.getPrototypeOf(voice), 'speak', silent);
    lock(voice, 'speak', silent);
  });
  const media = HTMLMediaElement.prototype;
  const audio = window.AudioContext || window.webkitAudioContext;
  const block = (obj, name, fn = deny) => {
    if (obj && name in obj) lock(obj, name, fn);
  };
  protect(() => block(media, 'setSinkId'));
  protect(() => block(audio && audio.prototype, 'setSinkId'));
  protect(() => block(window.RemotePlayback && RemotePlayback.prototype, 'prompt'));
  protect(() => block(window.MediaDevices && MediaDevices.prototype, 'selectAudioOutput'));
  protect(() => block(window.Navigator && Navigator.prototype, 'vibrate', () => false));

  protect(() => {
    const muted = property(media, 'muted');
    const volume = property(media, 'volume');
    const remote = property(media, 'disableRemotePlayback');
    const play = media.play;
    const watched = new WeakSet();
    const watch = EventTarget.prototype.addEventListener;
    function recheck() { quiet(this); }
    function quiet(node) {
      // Use native accessors, including for elements with their own JavaScript fields.
      // Never feed a volumechange loop by writing the same value repeatedly.
      if (!watched.has(node)) {
        watched.add(node);
        // Also catch changes from player controls within a closed shadow root.
        call(watch, node, ['volumechange', recheck, true]);
        call(watch, node, ['play', recheck, true]);
      }
      if (!call(muted.get, node, [])) call(muted.set, node, [true]);
      if (call(volume.get, node, []) !== 0) call(volume.set, node, [0]);
      if (remote && remote.set && !call(remote.get, node, [])) call(remote.set, node, [true]);
    }
    for (const [k, descriptor] of [['muted', muted], ['volume', volume]]) {
      if (!descriptor || !descriptor.get || !descriptor.set) throw Error(k);
      define(media, k, {
        enumerable: descriptor.enumerable, configurable: false, get: descriptor.get,
        set() { quiet(this); }
      });
    }
    if (remote && remote.set && remote.configurable) {
      define(media, 'disableRemotePlayback', {
        enumerable: remote.enumerable, configurable: false, get: remote.get,
        set() { quiet(this); }
      });
    }
    // Detached new Audio(), MediaStreams, recycled players, and autoplay.
    for (const name of ['src', 'srcObject', 'autoplay']) {
      const d = property(media, name);
      if (!d || !d.set || !d.configurable) continue;
      define(media, name, {
        enumerable: d.enumerable, configurable: false, get: d.get,
        set(value) { quiet(this); call(d.set, this, [value]); }
      });
    }
    lock(media, 'play', function playSilently() {
      quiet(this);
      return call(play, this, []);
    });
    const guardEvent = event => {
      if (event.target instanceof HTMLMediaElement) quiet(event.target);
    };
    for (const name of ['loadstart','loadedmetadata','play','playing','volumechange','emptied']) {
      document.addEventListener(name, guardEvent, true);
    }
    const sweep = () => {
      for (const node of document.querySelectorAll('audio,video')) quiet(node);
    };
    document.addEventListener('DOMContentLoaded', sweep, {once:true});
    window.addEventListener('pageshow', sweep, true);
  });

  // Only connections to the real-time speaker take this route. Keep analysis,
  // recording, offline rendering, clocks and WebRTC transport working normally.
  protect(() => {
    if (!audio) return;
    const offline = window.OfflineAudioContext;
    const proto = AudioNode.prototype;
    const context = property(proto, 'context').get;
    const base = BaseAudioContext.prototype;
    const destination = property(base, 'destination').get;
    const createGain = base.createGain;
    const getGain = property(GainNode.prototype, 'gain').get;
    const level = property(AudioParam.prototype, 'value').set;
    const connect = proto.connect, disconnect = proto.disconnect;
    const outputs = new WeakMap();
    const get = WeakMap.prototype.get, set = WeakMap.prototype.set;
    function route(source, args, create) {
      if (!args.length || !args[0] || typeof args[0] !== 'object') return null;
      const ctx = call(context, source, []);
      const speaker = call(destination, ctx, []);
      if (args[0] !== speaker || (offline && ctx instanceof offline))
        return null;
      let sink = call(get, outputs, [ctx]);
      if (!sink && create) {
        sink = call(createGain, ctx, []);
        call(level, call(getGain, sink, []), [0]);
        call(connect, sink, [speaker]);
        call(set, outputs, [ctx, sink]);
      }
      if (sink) args[0] = sink;
      return speaker;
    }
    lock(proto, 'connect', function(target) {
      const speaker = route(this, arguments, true);
      const result = call(connect, this, arguments);
      return speaker || result;
    });
    lock(proto, 'disconnect', function() {
      route(this, arguments, false);
      return call(disconnect, this, arguments);
    });
  });

  // Read-only installation receipt for a liveness check. No page data or Java bridge.
  lock(window, key, ready);
})(window);
