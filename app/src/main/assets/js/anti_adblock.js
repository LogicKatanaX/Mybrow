(function () {
    'use strict';
    if (window.__mybrowAntiAdblockInjected) return;
    window.__mybrowAntiAdblockInjected = true;

    const noop = function () {};
    const trueFn = function () { return true; };

    // 1. Common ad-status globals checked by anti-adblock probes
    const props = {
        canRunAds: true,
        canRunAdvertise: true,
        isAdBlockActive: false,
        adBlockEnabled: false,
        adblock: false,
        adBlocked: false,
        hasAdBlock: false,
        noAdBlock: true,
        google_ad_status: 1,
        __adblock_detected: false
    };
    for (const [key, val] of Object.entries(props)) {
        try {
            Object.defineProperty(window, key, {
                get: function () { return val; },
                set: noop,
                configurable: true
            });
        } catch (_) {}
    }

    // 2. Neutralize BlockAdBlock / FuckAdBlock constructors if scripts try to instantiate them
    function FakeBlockAdBlock() {}
    FakeBlockAdBlock.prototype = {
        check: function () { return this; },
        clearEvent: function () { return this; },
        emitEvent: function (detected) { return this; },
        on: function (detected, fn) {
            if (!detected && typeof fn === 'function') {
                setTimeout(fn, 1);
            }
            return this;
        },
        onDetected: function () { return this; },
        onNotDetected: function (fn) {
            if (typeof fn === 'function') setTimeout(fn, 1);
            return this;
        },
        setOption: function () { return this; }
    };
    try {
        window.BlockAdBlock = FakeBlockAdBlock;
        window.FuckAdBlock = FakeBlockAdBlock;
        window.blockAdBlock = new FakeBlockAdBlock();
        window.fuckAdBlock = new FakeBlockAdBlock();
    } catch (_) {}

    // 3. Safe adsbygoogle / googletag shims if not already created by surrogate
    if (!window.adsbygoogle) {
        window.adsbygoogle = { loaded: true, push: noop };
    }
    if (!window.googletag) {
        window.googletag = {
            apiReady: true,
            cmd: { push: function (fn) { try { if (typeof fn === 'function') fn(); } catch (_) {} } },
            pubads: function () {
                return {
                    addEventListener: noop,
                    enableSingleRequest: noop,
                    collapseEmptyDivs: noop,
                    refresh: noop,
                    setTargeting: function () { return this; }
                };
            },
            defineSlot: function () {
                return {
                    addService: function () { return this; },
                    defineSizeMapping: function () { return this; },
                    setTargeting: function () { return this; }
                };
            },
            enableServices: noop,
            display: noop
        };
    }

    // 4. Overlay & scroll-lock cleaner for modal "Please disable adblock" walls
    const WALL_PATTERNS = [
        /disable\s+(your\s+)?ad\s*-?\s*block/i,
        /turn\s+off\s+(your\s+)?ad\s*-?\s*block/i,
        /ad\s*-?\s*blocker\s+detected/i,
        /we\s+noticed\s+you('?re|\s+are)\s+using\s+an\s+ad\s*-?\s*block/i,
        /whitelist\s+(this|our)\s+(site|website)/i,
        /please\s+allow\s+ads/i
    ];

    function looksLikeAdblockWall(el) {
        if (!el || el.nodeType !== 1) return false;
        const tag = el.tagName;
        if (tag === 'HTML' || tag === 'BODY' || tag === 'HEAD' || tag === 'MAIN') return false;
        const style = window.getComputedStyle(el);
        const isOverlay = (style.position === 'fixed' || style.position === 'sticky' ||
            parseInt(style.zIndex || '0', 10) >= 999);
        if (!isOverlay) return false;
        const text = (el.innerText || '').slice(0, 800);
        if (!text) return false;
        return WALL_PATTERNS.some(function (re) { return re.test(text); });
    }

    let cleanScheduled = false;
    function cleanAdblockWalls() {
        cleanScheduled = false;
        try {
            const candidates = document.querySelectorAll('div, section, aside, dialog');
            let removed = false;
            for (let i = 0; i < candidates.length; i++) {
                const el = candidates[i];
                if (looksLikeAdblockWall(el)) {
                    el.style.setProperty('display', 'none', 'important');
                    el.remove();
                    removed = true;
                }
            }
            if (removed) {
                if (document.documentElement) {
                    document.documentElement.style.setProperty('overflow', 'auto', 'important');
                }
                if (document.body) {
                    document.body.style.setProperty('overflow', 'auto', 'important');
                    document.body.classList.remove('adblock-modal-open', 'modal-open', 'no-scroll', 'noScroll', 'noscroll');
                }
                document.querySelectorAll('.noScroll, .no-scroll, .noscroll').forEach(function (el) {
                    el.classList.remove('noScroll', 'no-scroll', 'noscroll');
                    el.style.setProperty('overflow-y', 'auto', 'important');
                });
                if (window.__mybrowBridge && window.__mybrowBridge.onAntiAdblockTriggered) {
                    window.__mybrowBridge.onAntiAdblockTriggered();
                }
            }
        } catch (_) {}
    }

    function scheduleClean() {
        if (cleanScheduled) return;
        cleanScheduled = true;
        requestAnimationFrame(function () {
            cleanAdblockWalls();
            cleanSlidingAds();
        });
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', scheduleClean, { once: true });
    } else {
        scheduleClean();
    }

    // 5. Block push-notification prompt spam & auto-hide sliding ad overlays
    try {
        if (window.Notification && window.Notification.requestPermission) {
            window.Notification.requestPermission = function () {
                return Promise.resolve('denied');
            };
        }
    } catch (_) {}

    const SLIDING_AD_RE = /(popup|popunder|ad-overlay|ad_overlay|floating-ad|sticky-ad|bottom-ad|slide-ad)/i;
    function cleanSlidingAds() {
        try {
            const vw = window.innerWidth || 360;
            const vh = window.innerHeight || 640;
            const fixedEls = document.querySelectorAll('div, section, aside, a');
            for (let i = 0; i < fixedEls.length; i++) {
                const el = fixedEls[i];
                if (el.tagName === 'VIDEO' || el.querySelector('video')) continue;
                // Preserve reel/shorts swipe layers that sit beside a sibling <video> or inside a feed
                if (el.parentElement && el.parentElement.querySelector('video')) continue;

                const cls = (el.className && typeof el.className === 'string') ? el.className : '';
                const id = el.id || '';
                const st = window.getComputedStyle(el);
                const isFixedOrAbs = st.position === 'fixed' || st.position === 'sticky' || st.position === 'absolute';
                if (!isFixedOrAbs) continue;

                // Hide explicitly named sliding/popup ad containers
                if (SLIDING_AD_RE.test(cls) || SLIDING_AD_RE.test(id)) {
                    el.style.setProperty('display', 'none', 'important');
                    continue;
                }

                // Hide transparent click-trap <a> links, onclick traps, or very high z-index empty full-screen blockers
                const z = parseInt(st.zIndex || '0', 10);
                const isClickTrap = el.tagName === 'A' || el.hasAttribute('onclick') || (el.tagName === 'DIV' && z >= 9999);
                if (!isClickTrap) continue;

                const isInvisible = parseFloat(st.opacity || '1') === 0 ||
                    st.backgroundColor === 'rgba(0, 0, 0, 0)' ||
                    st.backgroundColor === 'transparent';
                if (z >= 999 && isInvisible) {
                    const textLen = (el.innerText || '').trim().length;
                    if (textLen === 0 && !el.querySelector('input, button, img, svg, video')) {
                        const r = el.getBoundingClientRect();
                        if (r.width >= vw * 0.5 && r.height >= vh * 0.4) {
                            el.style.setProperty('display', 'none', 'important');
                            el.style.setProperty('pointer-events', 'none', 'important');
                        }
                    }
                }
            }
        } catch (_) {}
    }

    // 6. JS-level guard against rapid window.open bursts and off-DOM synthetic <a target="_blank">.click() popups
    const AD_POPUP_RE = /(popunder|popads|popcash|adsterra|propeller|exoclick|admaven|ad-maven|monetag|hilltopads|clickadu|galaksion|evadav|rollerads|trafficstars|juicyads|trafficjunky|realsrv|magsrv|tsyndicate|doubleclick|googlesyndication|\/afu\.php|smartlink)/i;
    let lastOpenAt = 0;
    try {
        const origOpen = window.open;
        if (typeof origOpen === 'function') {
            window.open = function (url) {
                const now = Date.now();
                const targetUrl = (url && typeof url === 'string') ? url : '';
                if ((targetUrl && AD_POPUP_RE.test(targetUrl)) || (now - lastOpenAt) < 1000) {
                    return { closed: false, focus: noop, blur: noop, close: noop, location: {} };
                }
                lastOpenAt = now;
                return origOpen.apply(this, arguments);
            };
        }
    } catch (_) {}

    try {
        const origAnchorClick = HTMLAnchorElement.prototype.click;
        if (typeof origAnchorClick === 'function') {
            HTMLAnchorElement.prototype.click = function () {
                try {
                    const href = this.href || '';
                    const isBlank = (this.target || '').toLowerCase() === '_blank';
                    if (href && AD_POPUP_RE.test(href)) return;
                    if (isBlank && !this.isConnected && href.startsWith('http')) {
                        const linkHost = new URL(href).hostname;
                        if (linkHost && linkHost !== window.location.hostname) return;
                    }
                } catch (_) {}
                return origAnchorClick.apply(this, arguments);
            };
        }
    } catch (_) {}

    try {
        const observer = new MutationObserver(scheduleClean);
        observer.observe(document.documentElement || document, {
            childList: true,
            subtree: true
        });
    } catch (_) {}
})();
