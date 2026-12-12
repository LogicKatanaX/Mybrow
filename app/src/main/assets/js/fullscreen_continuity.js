(function () {
    'use strict';
    if (window.__mybrowFsContinuityInstalled) return;
    window.__mybrowFsContinuityInstalled = true;

    let fsTransitionUntil = 0;
    let lastUserPointerAt = 0;
    let lastFsChangeAt = 0;
    let lastPlayingVideo = null;
    let lastPlayingAt = 0;
    const trackedVideos = new Set();

    function getEventVideo(e) {
        try {
            if (typeof e.composedPath === 'function') {
                const path = e.composedPath();
                if (path && path.length > 0 && path[0] && path[0].tagName === 'VIDEO') {
                    return path[0];
                }
            }
            if (e.target && e.target.tagName === 'VIDEO') return e.target;
        } catch (_) {}
        return null;
    }

    function collectVideos() {
        const list = [];
        const seen = new Set();
        try {
            document.querySelectorAll('video').forEach(function (v) {
                if (!seen.has(v)) {
                    seen.add(v);
                    list.push(v);
                }
            });
        } catch (_) {}
        trackedVideos.forEach(function (v) {
            if (!v || !v.isConnected) {
                trackedVideos.delete(v);
            } else if (!seen.has(v)) {
                seen.add(v);
                list.push(v);
            }
        });
        return list;
    }

    function snapshotPlayingVideos(windowMs) {
        const now = Date.now();
        const resumeUntil = now + (windowMs || 1500);
        if (resumeUntil > fsTransitionUntil) fsTransitionUntil = resumeUntil;
        const vids = collectVideos();
        for (let i = 0; i < vids.length; i++) {
            const v = vids[i];
            if (!v.paused && !v.ended) {
                v.__mybrowManuallyPaused = false;
                v.__mybrowShouldResume = resumeUntil;
                lastPlayingVideo = v;
                lastPlayingAt = now;
                trackedVideos.add(v);
            }
        }
        // Handle players that momentarily paused right before fullscreen API call
        if (lastPlayingVideo &&
            lastPlayingVideo.isConnected &&
            !lastPlayingVideo.ended &&
            !lastPlayingVideo.__mybrowManuallyPaused &&
            (now - lastPlayingAt) < 700) {
            lastPlayingVideo.__mybrowShouldResume = resumeUntil;
        }
    }

    function tryResumeTransitionVideos() {
        const now = Date.now();
        if (now > fsTransitionUntil) return;
        // Respect explicit user pause if tapped well after the fullscreen transition settled
        if (lastUserPointerAt > lastFsChangeAt + 300) return;

        const vids = collectVideos();
        for (let i = 0; i < vids.length; i++) {
            const v = vids[i];
            if ((v.__mybrowShouldResume || 0) > now &&
                v.paused &&
                !v.ended &&
                !v.__mybrowManuallyPaused) {
                v.play().catch(function () {});
            }
        }
    }

    function scheduleResumes() {
        setTimeout(tryResumeTransitionVideos, 50);
        setTimeout(tryResumeTransitionVideos, 180);
        setTimeout(tryResumeTransitionVideos, 420);
    }

    document.addEventListener('play', function (e) {
        const v = getEventVideo(e);
        if (!v) return;
        v.__mybrowManuallyPaused = false;
        lastPlayingVideo = v;
        lastPlayingAt = Date.now();
        trackedVideos.add(v);
        if (trackedVideos.size > 20) {
            const first = trackedVideos.values().next().value;
            trackedVideos.delete(first);
        }
    }, true);

    document.addEventListener('playing', function (e) {
        const v = getEventVideo(e);
        if (!v) return;
        v.__mybrowManuallyPaused = false;
        lastPlayingVideo = v;
        lastPlayingAt = Date.now();
        trackedVideos.add(v);
    }, true);

    document.addEventListener('pause', function (e) {
        const v = getEventVideo(e);
        if (!v || v.ended) return;
        const now = Date.now();
        const inFsWindow = now <= fsTransitionUntil && (v.__mybrowShouldResume || 0) > now;
        const userTappedAfterFs = lastUserPointerAt > lastFsChangeAt + 300;
        if (inFsWindow && !userTappedAfterFs && !v.__mybrowManuallyPaused) {
            scheduleResumes();
        } else if (!inFsWindow) {
            v.__mybrowManuallyPaused = true;
        }
    }, true);

    document.addEventListener('pointerdown', function () {
        lastUserPointerAt = Date.now();
    }, true);

    const fsTargets = [
        [Element.prototype, 'requestFullscreen'],
        [Element.prototype, 'webkitRequestFullscreen'],
        [Element.prototype, 'webkitRequestFullScreen'],
        [typeof HTMLVideoElement !== 'undefined' ? HTMLVideoElement.prototype : null, 'webkitEnterFullscreen'],
        [typeof HTMLVideoElement !== 'undefined' ? HTMLVideoElement.prototype : null, 'webkitEnterFullScreen'],
        [Document.prototype, 'exitFullscreen'],
        [Document.prototype, 'webkitExitFullscreen'],
        [Document.prototype, 'webkitCancelFullScreen'],
        [typeof HTMLVideoElement !== 'undefined' ? HTMLVideoElement.prototype : null, 'webkitExitFullscreen']
    ];
    fsTargets.forEach(function (pair) {
        const proto = pair[0];
        const fnName = pair[1];
        if (!proto || typeof proto[fnName] !== 'function') return;
        const orig = proto[fnName];
        proto[fnName] = function () {
            lastFsChangeAt = Date.now();
            snapshotPlayingVideos(1500);
            return orig.apply(this, arguments);
        };
    });

    function onFullscreenChange() {
        lastFsChangeAt = Date.now();
        snapshotPlayingVideos(1500);
        scheduleResumes();
    }

    document.addEventListener('fullscreenchange', onFullscreenChange, true);
    document.addEventListener('webkitfullscreenchange', onFullscreenChange, true);

    window.addEventListener('resize', function () {
        if (Date.now() <= fsTransitionUntil) {
            scheduleResumes();
        }
    }, true);

    // Invoked by Android WebChromeClient onShowCustomView / onHideCustomView / exitFullscreenVideo
    window.__mybrowOnFsTransitionStart = function () {
        lastFsChangeAt = Date.now();
        snapshotPlayingVideos(1600);
    };
    window.__mybrowResumeFsPlayback = function () {
        tryResumeTransitionVideos();
    };
})();
