// One explicit action on the current document. Never resume, seek, mute,
// change the output or send a transport command to another application.
(function (expected) {
    'use strict';
    if (window !== window.top || location.href !== expected) return ['changed'];
    try {
        const videos = document.getElementsByTagName('video');
        if (videos.length > 64) return ['many'];
        const targets = Array.from(videos);
        let active = 0, paused = 0;
        for (const video of targets) {
            if (location.href !== expected) return ['changed'];
            if (!video.isConnected || video.ownerDocument !== document || video.paused || video.ended) continue;
            active++;
            try {
                HTMLMediaElement.prototype.pause.call(video);
                if (video.paused) paused++;
            } catch (_) { /* A different player may still permit this action. */ }
        }
        return ['paused',targets.length,active,paused];
    } catch (_) { return ['unsupported']; }
})
