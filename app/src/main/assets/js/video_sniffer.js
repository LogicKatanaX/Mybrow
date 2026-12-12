(function () {
    'use strict';
    if (window.__mybrowSnifferInjected) return;
    window.__mybrowSnifferInjected = true;

    const reported = new Set();
    const VIDEO_EXT_RE = /\.(mp4|m3u8|mpd|webm|mkv|mov)(\?|#|$)/i;
    const CHUNK_RE = /\.(ts|m4s|aac|vtt|srt)(\?|#|$)/i;

    function report(url, mime, sourceTag) {
        try {
            if (!url || typeof url !== 'string') return;
            if (url.startsWith('blob:') || url.startsWith('data:')) return;
            const absUrl = new URL(url, window.location.href).href;
            if (!absUrl.startsWith('http')) return;
            if (CHUNK_RE.test(absUrl)) return;
            if (reported.has(absUrl)) return;

            const m = (mime || '').toLowerCase();
            const isVideo = VIDEO_EXT_RE.test(absUrl) ||
                m.startsWith('video/') ||
                m.includes('mpegurl') ||
                m.includes('dash+xml');
            if (!isVideo) return;

            reported.add(absUrl);
            if (window.__mybrowBridge && window.__mybrowBridge.onVideoDetected) {
                window.__mybrowBridge.onVideoDetected(JSON.stringify({
                    url: absUrl,
                    mimeType: m,
                    pageUrl: window.location.href,
                    title: document.title || '',
                    source: sourceTag || 'js'
                }));
            }
        } catch (_) {}
    }

    // 1. Hook fetch() to capture obfuscated/redirected media URLs & content-types
    if (typeof window.fetch === 'function') {
        const origFetch = window.fetch;
        window.fetch = function (input, init) {
            const reqUrl = (typeof input === 'string') ? input : (input && input.url);
            if (reqUrl && VIDEO_EXT_RE.test(reqUrl)) {
                report(reqUrl, '', 'fetch-req');
            }
            return origFetch.apply(this, arguments).then(function (response) {
                try {
                    const ct = response.headers ? (response.headers.get('content-type') || '') : '';
                    const finalUrl = response.url || reqUrl;
                    report(finalUrl, ct, 'fetch-resp');
                } catch (_) {}
                return response;
            });
        };
    }

    // 2. Hook XMLHttpRequest
    if (window.XMLHttpRequest) {
        const origOpen = XMLHttpRequest.prototype.open;
        const origSend = XMLHttpRequest.prototype.send;
        XMLHttpRequest.prototype.open = function (method, url) {
            this.__mybrowUrl = url;
            return origOpen.apply(this, arguments);
        };
        XMLHttpRequest.prototype.send = function () {
            this.addEventListener('load', function () {
                try {
                    const ct = this.getResponseHeader('content-type') || '';
                    report(this.responseURL || this.__mybrowUrl, ct, 'xhr');
                } catch (_) {}
            });
            return origSend.apply(this, arguments);
        };
    }

    // 3. Hook HTMLMediaElement src & play()
    try {
        const desc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'src');
        if (desc && desc.set) {
            Object.defineProperty(HTMLMediaElement.prototype, 'src', {
                get: desc.get,
                set: function (val) {
                    if (val) report(val, '', 'media-src');
                    return desc.set.call(this, val);
                },
                configurable: true
            });
        }
        const origPlay = HTMLMediaElement.prototype.play;
        HTMLMediaElement.prototype.play = function () {
            try {
                if (this.currentSrc) report(this.currentSrc, '', 'media-play');
                if (this.src) report(this.src, '', 'media-play');
            } catch (_) {}
            return origPlay.apply(this, arguments);
        };
    } catch (_) {}

    // 4. Deep DOM & inline-script regex scan (including Shadow DOM + og:video)
    function scanDomForVideos(root) {
        try {
            const doc = root || document;
            doc.querySelectorAll('video, video source, source').forEach(function (el) {
                if (el.currentSrc) report(el.currentSrc, el.type || '', 'dom-video');
                if (el.src) report(el.src, el.type || '', 'dom-video');
                const ds = el.getAttribute('data-src') || el.getAttribute('data-url');
                if (ds) report(ds, el.type || '', 'dom-data-src');
            });
            doc.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"]').forEach(function (m) {
                if (m.content) report(m.content, '', 'og-video');
            });
            // Scan inline scripts for embedded .m3u8 / .mp4 / .mpd URLs
            if (doc === document) {
                const urlRe = /https?:\/\/[^\s"'<>\\]+\.(?:m3u8|mp4|mpd)(?:\?[^\s"'<>\\]*)?/gi;
                doc.querySelectorAll('script:not([src])').forEach(function (s) {
                    const txt = s.textContent || '';
                    if (txt.length > 0 && txt.length < 150000) {
                        const matches = txt.match(urlRe);
                        if (matches) {
                            for (let i = 0; i < Math.min(matches.length, 20); i++) {
                                report(matches[i], '', 'inline-script');
                            }
                        }
                    }
                });
            }
            // Traverse open shadow roots
            doc.querySelectorAll('*').forEach(function (el) {
                if (el.shadowRoot) scanDomForVideos(el.shadowRoot);
            });
        } catch (_) {}
    }

    window.__mybrowScanVideos = function () {
        scanDomForVideos(document);
    };

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', function () { scanDomForVideos(document); }, { once: true });
    } else {
        scanDomForVideos(document);
    }
    setTimeout(function () { scanDomForVideos(document); }, 1800);
})();
