import {probeGpu, WebGpuRenderer} from "./webgpu.js";
import {probeWebGl2, WebGl2Renderer} from "./webgl2.js";
import {bindVideo} from "./video.js";
import {
    decodeRasterPacket,
    decodeLZ4Block,
    unfilterPlanarToRGBA,
    ENCODING_RAW_RGBA,
    ENCODING_PLANAR_LZ4,
    ENCODING_PLANAR_DEFLATE
} from "./raster.js";

import {fit, logicalPoint, controllerDelta, nativeViewPlacement} from "./mirror.js";

const role = document.body?.dataset.role;
let mirror = null, scale = 1, interactive = true;

function fitMirror() {
    if (!mirror) return;
    const {width, height} = mirror;
    const layout = fit(width, height, window.innerWidth, window.innerHeight);
    scale = layout.scale || 1;
    Object.assign(document.querySelector("#oruto-stage").style, {
        width: width + "px", height: height + "px",
        transform: `translate(${layout.x}px, ${layout.y}px) scale(${scale})`
    });
}

const nativeViews = new Map();
function removeNativeView(view) {
    view.videoCommand?.({op: "stop"});
    view.remove();
}
function nativeView(m) {
    let view = nativeViews.get(m.id);
    if (m.type === "native_view_remove") {
        if (view) removeNativeView(view);
        nativeViews.delete(m.id);
        return;
    }
    if (!view) {
        const video = m.kind === "VIDEO" || m.type === "native_view_video";
        view = document.createElement(mirror ? "div" : video ? "video" : "iframe");
        view.className = "oruto-native-view";
        if (mirror) view.textContent = "Native embedded view";
        else if (video) {
            view.videoCommand = bindVideo(view, event =>
                send("native_view_video_event", {id: m.id, ...event}, m.surfaceId));
        } else {
            view.referrerPolicy = "no-referrer";
            view.name = String(m.id);
        }
        document.querySelector("#oruto-stage").append(view);
        nativeViews.set(m.id, view);
    }
    if (m.type === "native_view_update") {
        Object.assign(view.style, nativeViewPlacement(m));
        view.title = m.label;
        if (!mirror && m.transparent) view.style.background = "transparent";
    } else if (m.type === "native_view_video") {
        view.videoCommand?.(m);
    } else if (!mirror) {
        if (m.url != null) {
            const url = new URL(m.url, location.origin);
            if (url.href !== "about:blank" && !["http:", "https:"].includes(url.protocol)) return;
            // Keep inline and same-origin pages isolated from the authenticated host document.
            const external = url.origin !== location.origin && url.origin !== "null";
            view.setAttribute("sandbox", external ? "allow-scripts allow-forms allow-same-origin" : "allow-scripts allow-forms");
            view.dataset.origin = external ? url.origin : "null";
            view.src = url.href;
        } else if (m.focus) view.focus();
        else if (typeof m.channel === "string") {
            const origin = view.dataset.origin;
            view.contentWindow?.postMessage({id:m.id, channel:m.channel, payload:m.payload}, origin === "null" ? "*" : origin);
        }
    }
}
window.addEventListener("message", event => {
    const m = event.data;
    if (mirror || !m || typeof m.channel !== "string" || typeof m.payload !== "string") return;
    const view = nativeViews.get(Number(m.id));
    if (view && event.source === view.contentWindow && event.origin === view.dataset.origin)
        send("native_view_message", {id:Number(m.id), channel:m.channel, payload:m.payload});
});

const queryParams = new URLSearchParams(location.search);
const rendererOverride = (() => {
    const explicit = queryParams.get("renderer");
    if (explicit === "webgpu" || explicit === "webgl2" || explicit === "raster") return explicit;
    return queryParams.get("mode") === "raster" ? "raster" : "auto";
})();
// Authentication is carried by the host's HttpOnly cookie after the initial navigation.
history.replaceState(null, "", location.pathname + (role ? "?role=" + role : ""));
let main = document.querySelector("#oruto-main");
const popups = document.querySelector("#oruto-popups");
const singleLine = document.querySelector("#oruto-ime");
const multiLine = document.querySelector("#oruto-multiline");
let ime = singleLine;
const access = document.querySelector("#oruto-access");
const aria = document.querySelector("#oruto-a11y");
const status = document.querySelector("#oruto-status");
const surfaces = new Map();
let socket, primary, active, composing = false, password = false, accessible = false;
let inputSurface = null;
let retry = 300;
let metricsKey = "";

function send(type, fields = {}, surfaceId = primary) {
    if (!interactive && !["client_caps", "gpu_ack", "frame_ack"].includes(type)) return;
    if (socket.readyState === WebSocket.OPEN && surfaceId != null) {
        socket.send(JSON.stringify({type, surfaceId, ...fields}));
    }
}

// Discrete events flush pending samples to preserve click ordering.
const pending = new Map();
let scheduled = false;
function flushInput() {
    for (const {id, sample} of pending.values()) send("pointer", sample, id);
    pending.clear();
}

function pointer(sample, id) {
    const transform = sample.action === "MAGNIFY" || sample.action === "ROTATE";
    const wheel = sample.action === "SCROLL";
    if (sample.action !== "MOVE" && !wheel && !transform) {
        flushInput();
        send("pointer", sample, id);
        return;
    }
    const key = id + "/" + (wheel || transform ? "gesture" : sample.pointerId);
    if ((wheel || transform) && pending.has(key)) {
        const last = pending.get(key).sample;
        if (sample.action === last.action && sample.scrollSource === last.scrollSource &&
                sample.scrollPhase === last.scrollPhase && sample.preciseScroll === last.preciseScroll &&
                sample.momentumScroll === last.momentumScroll) {
            if (sample.action === "MAGNIFY") sample.gestureScale *= last.gestureScale;
            else if (sample.action === "ROTATE") sample.gestureRotationRadians += last.gestureRotationRadians;
            else {
                sample.scrollDeltaX += last.scrollDeltaX;
                sample.scrollDeltaY += last.scrollDeltaY;
            }
        } else {
            flushInput();
        }
    }
    if (sample.action === "MOVE" && pending.has(key)) {
        const last = pending.get(key).sample;
        sample.movementX += last.movementX;
        sample.movementY += last.movementY;
    }
    pending.delete(key);
    pending.set(key, {id, sample});
    if (!scheduled) {
        scheduled = true;
        requestAnimationFrame(() => {
            scheduled = false;
            flushInput();
        });
    }
}

function metrics() {
    if (primary == null) return;
    fitMirror();
    if (mirror && !mirror.allowRemoteResize) return;
    const {width, height} = mirror ? {width: window.innerWidth, height: window.innerHeight}
        : main.getBoundingClientRect();
    const scaleFactor = devicePixelRatio;
    const key = [width, height, scaleFactor].join("/");
    if (width && height && key !== metricsKey) {
        metricsKey = key;
        send("metrics", {width, height, scaleFactor});
    }
}

function watchScale() {
    matchMedia("(resolution: " + devicePixelRatio + "dppx)").addEventListener("change", () => {
        metrics();
        watchScale();
    }, {once: true});
}

function modifiers(e) {
    return +e.shiftKey | (+e.ctrlKey << 1) | (+e.altKey << 2) | (+e.metaKey << 3);
}

function releaseInput(id) {
    if (inputSurface !== id) return;
    inputSurface = null;
    composing = password = false;
    ime.value = "";
    ime.readOnly = true;
    ime.inputMode = "none";
    ime.blur();
}

function updateInput(m) {
    const id = m.surfaceId;
    if (!m.active) return releaseInput(id);
    const surface = surfaces.get(id);
    if (!surface) return;

    // Only the host knows whether a canvas hit actually focused an editor.
    // Caret updates must not reopen a dismissed keyboard or steal screen reader focus.
    const next = m.multiline && m.mode !== "PASSWORD" ? multiLine : singleLine;
    const entering = inputSurface !== id || ime !== next;
    if (entering && inputSurface != null) releaseInput(inputSurface);
    ime = next;
    inputSurface = active = id;
    password = m.mode === "PASSWORD";
    ime.readOnly = false;
    if (ime === singleLine) {
        const type = ["PASSWORD", "EMAIL", "URL", "SEARCH"].includes(m.mode) ? m.mode.toLowerCase() : "text";
        if (ime.type !== type) ime.type = type;
    }
    ime.inputMode = m.mode === "NUMERIC" ? "decimal" : password ? "text" : m.mode.toLowerCase();
    ime.spellcheck = !password && !!m.autocorrect;
    ime.autocorrect = !password && !!m.autocorrect;
    ime.autocapitalize = !password && m.autocapitalize ? "sentences" : "off";
    ime.style.webkitTextSecurity = password ? "disc" : "none";
    if (m.caret) {
        const box = surface.canvas.getBoundingClientRect();
        place(ime, {x: m.caret.x * scale + box.left, y: m.caret.y * scale + box.top,
            width: m.caret.width * scale, height: m.caret.height * scale});
        ime.style.writingMode = m.orientation.toLowerCase().replace("_", "-");
    }
    if (entering && document.hasFocus() && !aria.contains(document.activeElement)) {
        ime.focus({preventScroll: true});
    }
}

const preferences = ["prefers-color-scheme: dark", "prefers-contrast: more", "forced-colors: active",
    "prefers-reduced-motion: reduce"].map(query => matchMedia("(" + query + ")"));

function appearance() {
    const [dark, contrast, forced, reduced] = preferences;
    const rootFontSize = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16;
    const textScale = Math.max(0.5, Math.min(4.0, rootFontSize / 16));
    if (primary != null) send("appearance", {colorScheme: dark.matches ? "DARK" : "LIGHT",
        highContrast: contrast.matches || forced.matches, reducedMotion: reduced.matches, textScale});
}
for (const pref of preferences) pref.addEventListener("change", appearance);

window.addEventListener("popstate", () => {
    if (primary != null) {
        send("history_pop", {location: (location.pathname || "/") + (location.search || "") + (location.hash || "")});
    }
});

const displayQueries = ["(color-gamut: rec2020)", "(color-gamut: p3)", "(dynamic-range: high)"]
    .map(query => matchMedia(query));

function displayCaps() {
    if (primary == null) return;
    const [rec2020, p3, hdr] = displayQueries;
    const colorGamut = rec2020.matches ? "rec2020" : p3.matches ? "p3" : "srgb";
    const dynamicRange = hdr.matches ? "high" : "standard";
    const screenHeadroom = typeof window.screen?.highDynamicRangeHeadroom === "number"
        && Number.isFinite(window.screen.highDynamicRangeHeadroom) && window.screen.highDynamicRangeHeadroom >= 1
        ? window.screen.highDynamicRangeHeadroom : 0;
    const hdrHeadroom = hdr.matches ? Math.max(1.5, screenHeadroom || 2.0) : 1.0;
    send("display_caps", {colorGamut, dynamicRange, hdrHeadroom});
}
for (const query of displayQueries) query.addEventListener("change", displayCaps);

let maxUploadBytes = 0;
async function encodeFiles(files) {
    if (files.length > 128 || files.reduce((total, file) => total + file.size, 0) > maxUploadBytes) {
        throw new Error("Upload exceeds limit");
    }
    return Promise.all(files.map(file => new Promise((resolve, reject) => {
        const reader = new FileReader();
        reader.onload = () => {
            const comma = reader.result.indexOf(",");
            resolve({name: file.name, dataBase64: file.size === 0 || comma < 0 ? "" : reader.result.slice(comma + 1)});
        };
        reader.onerror = reader.onabort = reject;
        reader.readAsDataURL(file);
    })));
}

function pickFile(m) {
    const current = socket;
    const picker = document.createElement("input");
    picker.type = "file";
    picker.accept = m.accept;
    picker.multiple = m.multiple;
    const reply = files => {
        if (socket === current) send("file_dialog_result", {requestId: m.requestId,
            cancelled: !files.length, files}, m.surfaceId);
    };
    picker.oncancel = () => reply([]);
    picker.onchange = async () => {
        try { reply(await encodeFiles([...picker.files])); }
        catch { reply([]); }
    };
    try {
        if (picker.showPicker) picker.showPicker();
        else picker.click();
    } catch { reply([]); }
}

function download(m) {
    const link = document.createElement("a");
    const bytes = Uint8Array.from(atob(m.dataBase64), c => c.charCodeAt(0));
    link.download = m.name;
    link.href = URL.createObjectURL(new Blob([bytes], {type: "application/octet-stream"}));
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 30000);
}

let gpu, gpuApi = "raster";
let serverAllowGpu = false, serverAllowGl2 = false, webgl2Failed = false;
function detectClientPlatform() {
    const raw = ((navigator.userAgentData && navigator.userAgentData.platform)
        || navigator.platform || navigator.userAgent || "").toLowerCase();
    if (raw.includes("iphone") || raw.includes("ipad") || raw.includes("ios")) return "ios";
    if (raw.includes("android")) return "android";
    if (raw.includes("mac") || raw.includes("darwin")) return "macos";
    if (raw.includes("win")) return "windows";
    if (raw.includes("linux") || raw.includes("x11") || raw.includes("wayland") || raw.includes("bsd")) return "linux";
    return "unknown";
}
const clientPlatform = detectClientPlatform();
const deflateRawSupported = typeof DecompressionStream === "function";
let capsPayload = null;
function sendCaps(surfaceId) {
    if (capsPayload) send("client_caps", capsPayload, surfaceId);
}
async function negotiate(ws, id, allowGpu = serverAllowGpu, allowGl2 = serverAllowGl2) {
    capsPayload = null;
    try {
        let candidate = null;
        let selectedApi = "raster";
        if (allowGpu && rendererOverride !== "webgl2" && rendererOverride !== "raster") {
            candidate = await probeGpu();
            if (candidate) selectedApi = "webgpu";
        }
        if (socket !== ws || ws.readyState !== WebSocket.OPEN || primary !== id) {
            candidate?.device?.destroy();
            return;
        }
        const previousGpu = gpu;
        const previousApi = gpuApi;
        if (previousGpu && previousApi === "webgpu" && previousGpu !== candidate) {
            previousGpu.device?.destroy();
        }
        if (selectedApi === "webgpu") {
            gpu = candidate;
            gpuApi = "webgpu";
            const {device, preferredFormat} = gpu;
            device.lost.then(info => {
                if (gpu === candidate) fallback(info.message);
            });
            device.addEventListener("uncapturederror", e => {
                if (gpu === candidate) fallback(e.error);
            });
            capsPayload = {webgpu: true, webgl2: false, gpuApi: "webgpu", preferredFormat,
                maxTextureDimension: device.limits.maxTextureDimension2D, clientPlatform,
                deflateRaw: deflateRawSupported};
            console.info("Browser renderer: WebGPU");
        } else if (allowGl2 && !webgl2Failed && rendererOverride !== "raster" && rendererOverride !== "webgpu") {
            const gl2 = probeWebGl2();
            if (gl2) {
                gpu = gl2;
                gpuApi = "webgl2";
                capsPayload = {webgpu: false, webgl2: true, gpuApi: "webgl2", preferredFormat: "rgba8unorm",
                    maxTextureDimension: gl2.maxTextureDimension, clientPlatform,
                    deflateRaw: deflateRawSupported};
                console.info("Browser renderer: WebGL2");
            } else {
                gpu = null;
                gpuApi = "raster";
                capsPayload = {webgpu: false, webgl2: false, gpuApi: "raster", clientPlatform,
                    deflateRaw: deflateRawSupported};
                console.info("Browser renderer: Raster Planar+LZ4");
            }
        } else {
            gpu = null;
            gpuApi = "raster";
            capsPayload = {webgpu: false, webgl2: false, gpuApi: "raster", clientPlatform,
                deflateRaw: deflateRawSupported};
            console.info("Browser renderer: Raster Planar+LZ4");
        }
        for (const sid of surfaces.keys()) sendCaps(sid);
    } catch (error) {
        if (socket === ws && primary === id) fallback(error);
    }
}

function fallback(error) {
    const failedApi = gpuApi;
    console.warn((failedApi === "webgl2" ? "WebGL2" : "WebGPU") + " unavailable", error);
    const previous = gpu;
    gpu = null;
    gpuApi = "raster";
    if (failedApi === "webgpu") {
        previous?.device?.destroy();
        if (serverAllowGl2 && !webgl2Failed && rendererOverride !== "webgpu" && rendererOverride !== "raster") {
            for (const [id, surface] of surfaces) {
                if (surface.renderer) resetGpu(id);
            }
            negotiate(socket, primary, false, true);
            return;
        }
    } else if (failedApi === "webgl2") {
        webgl2Failed = true;
    }
    capsPayload = {webgpu: false, webgl2: false, gpuApi: "raster", clientPlatform,
        deflateRaw: deflateRawSupported};
    for (const [id, surface] of surfaces) {
        if (surface.renderer || id === primary) {
            resetGpu(id);
            send("client_caps", capsPayload, id);
        }
    }
}

// A canvas cannot switch context types. Replacement also retires queued raster updates.
function browserControls(canvas, report) {
    const listeners = new AbortController();
    const options = {signal: listeners.signal};
    let wantLock = false, wantFull = false, awake = false, sentinel = null, pendingWake = false;
    const locked = () => document.pointerLockElement === canvas;
    const full = () => document.fullscreenElement === canvas;
    function pointerState() {
        if (locked() && !wantLock) document.exitPointerLock();
        else report("pointer_lock_change", {locked: locked()});
    }
    function fullState() {
        if (full() && !wantFull) document.exitFullscreen().catch(() => {});
        else report("fullscreen_change", {fullscreen: full()});
    }
    function pointerLock(enabled) {
        wantLock = enabled;
        try {
            if (!enabled || locked()) pointerState();
            else if (!canvas.requestPointerLock) {
                pointerState();
                return false;
            } else canvas.requestPointerLock()?.catch(pointerState);
            return true;
        } catch {
            pointerState();
            return false;
        }
    }
    function fullscreen(enabled) {
        wantFull = enabled;
        if (!enabled || full() || !canvas.requestFullscreen) fullState();
        else canvas.requestFullscreen().catch(fullState);
    }
    async function refreshWake() {
        if (!awake || document.hidden) {
            const old = sentinel;
            sentinel = null;
            if (old) await old.release().catch(() => {});
        } else if (!sentinel && !pendingWake && navigator.wakeLock) {
            pendingWake = true;
            try {
                const next = await navigator.wakeLock.request("screen");
                if (!awake || document.hidden) await next.release();
                else {
                    sentinel = next;
                    next.addEventListener("release", () => {
                        if (sentinel === next) sentinel = null;
                    }, {once: true});
                }
            } catch {
                // Permissions and power policy may prohibit inhibition.
            } finally {
                pendingWake = false;
            }
        }
    }
    function wake(enabled) {
        awake = enabled;
        refreshWake();
    }
    document.addEventListener("visibilitychange", refreshWake, options);
    document.addEventListener("fullscreenchange", fullState, options);
    document.addEventListener("pointerlockchange", pointerState, options);
    document.addEventListener("pointerlockerror", pointerState, options);
    window.addEventListener("blur", () => {
        if (wantLock || locked()) pointerLock(false);
    }, options);
    return {pointerLock, fullscreen, wake, close() {
        listeners.abort();
        wake(false);
        wantLock = wantFull = false;
        if (locked()) document.exitPointerLock();
        if (full()) document.exitFullscreen().catch(() => {});
    }};
}

let controls = null, keepAwake = false;
function bindControls() {
    controls?.close();
    controls = browserControls(main, send);
    controls.wake(keepAwake);
}

function replaceCanvas(id) {
    const previous = surfaces.get(id).canvas;
    const canvas = previous.cloneNode(false);
    delete canvas.dataset.ready;
    previous.replaceWith(canvas);
    if (previous === main) {
        sizes.unobserve(previous);
        main = canvas;
        if (controls) {
            bindControls();
            send("pointer_lock_change", {locked: false});
            send("fullscreen_change", {fullscreen: false});
        }
        sizes.observe(main);
    }
    register(id, canvas);
    return canvas;
}

function resetGpu(id) {
    const surface = surfaces.get(id);
    if (!surface?.renderer) return;
    surface.renderer.close();
    replaceCanvas(id);
}

function initializeGpu(init) {
    const id = init.surfaceId;
    if (!gpu || !surfaces.has(id)) return;
    try {
        surfaces.get(id).renderer?.close();
        const canvas = replaceCanvas(id);
        let renderer;
        if (init.api === "webgl2") {
            renderer = new WebGl2Renderer(canvas, init);
            canvas.addEventListener("webglcontextlost", e => {
                e.preventDefault();
                if (surfaces.get(id)?.renderer === renderer) fallback(new Error("WebGL2 context lost"));
            }, {once: true});
        } else {
            renderer = new WebGpuRenderer(gpu, canvas, init);
        }
        surfaces.get(id).renderer = renderer;
    } catch (error) {
        replaceCanvas(id);
        fallback(error);
    }
}

function batch(view) {
    const id = Number(view.getBigUint64(1));
    const fenceId = Number(view.getBigUint64(9));
    if (!fenceId && view.getUint8(21) === 12) return resetGpu(id);
    const renderer = surfaces.get(id)?.renderer;
    if (!renderer) return;
    try {
        renderer.batch(view).then(() => {
            if (surfaces.get(id)?.renderer !== renderer) return;
            send("gpu_ack", {fenceId}, id);
            if (id === primary) status.hidden = true;
        }, error => {
            if (surfaces.get(id)?.renderer === renderer) fallback(error);
        });
    } catch (error) { fallback(error); }
}

function register(id, canvas) {
    const surface = {canvas, queue: Promise.resolve()};
    surfaces.set(id, surface);
    canvas.dataset.surface = String(id);
    if (canvas === main && main.dataset.ready) return;
    canvas.dataset.ready = "true";
    for (const [event, action] of Object.entries({
        dragenter: "ENTER", dragover: "OVER", dragleave: "LEAVE", drop: "DROP"
    })) {
        canvas.addEventListener(event, async e => {
            flushInput();
            e.preventDefault();
            if (!interactive) return;
            const current = socket;
            const surfaceId = Number(canvas.dataset.surface);
            const box = canvas.getBoundingClientRect();
            const fields = {action, ...logicalPoint(e, box, scale), modifiersMask: modifiers(e)};
            if (action === "OVER") e.dataTransfer.dropEffect = "copy";
            if (action === "DROP") {
                fields.text = e.dataTransfer.getData("text/plain");
                const files = [...e.dataTransfer.files];
                if (files.length) delete fields.text;
                else if (new TextEncoder().encode(fields.text).length > maxUploadBytes) return;
                try { fields.files = await encodeFiles(files); }
                catch { return; }
            }
            if (current === socket) send("drop", fields, surfaceId);
        });
    }
    canvas.addEventListener("contextmenu", e => e.preventDefault());
    for (const [event, action] of Object.entries({
        pointerdown: "DOWN", pointermove: "MOVE", pointerup: "UP",
        pointercancel: "CANCEL", pointerenter: "ENTER", pointerleave: "LEAVE", wheel: "SCROLL"
    })) {
        canvas.addEventListener(event, e => {
            const surfaceId = Number(canvas.dataset.surface);
            if (!interactive) return;
            if (action === "DOWN") {
                if (active !== surfaceId) releaseInput(active);
                active = surfaceId;
                canvas.setPointerCapture(e.pointerId);
                if (document.activeElement === access || aria.contains(document.activeElement)) {
                    document.activeElement.blur();
                }
            }
            e.preventDefault();
            const box = canvas.getBoundingClientRect();
            const factor = e.deltaMode === 1 ? 16 : e.deltaMode === 2 ? box.height : 1;
            const sample = {
                pointerId: e.pointerId ?? 1, kind: (e.pointerType || "mouse").toUpperCase(),
                action, ...logicalPoint(e, box, scale),
                pressure: e.pressure, tiltX: e.tiltX, tiltY: e.tiltY, twist: e.twist,
                eraser: (e.buttons & 32) !== 0 || e.button === 5,
                movementX: (e.movementX || 0) / scale, movementY: (e.movementY || 0) / scale,
                scrollDeltaX: (e.deltaX || 0) * factor, scrollDeltaY: (e.deltaY || 0) * factor,
                button: action === "DOWN" || action === "UP" ? ([1, 4, 2, 8, 16][e.button] ?? 0) : 0,
                buttonsMask: e.buttons, modifiersMask: modifiers(e)
            };
            if (action === "SCROLL" && e.ctrlKey) {
                sample.action = "MAGNIFY";
                sample.scrollDeltaX = sample.scrollDeltaY = 0;
                sample.gestureScale = Math.max(0.25, Math.min(4, Math.exp(-e.deltaY * factor * 0.01)));
                sample.gestureRotationRadians = 0;
                sample.scrollSource = "TRACKPAD";
                sample.scrollPhase = "CHANGED";
                sample.preciseScroll = true;
                sample.momentumScroll = false;
            } else if (action === "SCROLL") {
                sample.scrollSource = e.deltaMode === 0 ? "UNKNOWN" : "WHEEL";
                sample.preciseScroll = e.deltaMode === 0;
                sample.scrollPhase = "NONE";
                sample.momentumScroll = false;
            }
            pointer(sample, surfaceId);
        }, {passive: false});
    }
}

let copyScratchCanvas = null;
let planarScratch = new Uint8Array(0);

function ensurePlanarScratch(needed) {
    if (planarScratch.length < needed) planarScratch = new Uint8Array(needed);
    return planarScratch;
}

function rectsOverlap(cr) {
    return cr.srcX < cr.dstX + cr.width && cr.dstX < cr.srcX + cr.width
        && cr.srcY < cr.dstY + cr.height && cr.dstY < cr.srcY + cr.height;
}

async function inflateDeflateRaw(payload, expectedLength) {
    if (!deflateRawSupported) throw new Error("DecompressionStream unavailable");
    const stream = new Blob([payload]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
    const reader = stream.getReader();
    const out = new Uint8Array(expectedLength);
    let pos = 0;
    while (true) {
        const {value, done} = await reader.read();
        if (done) break;
        if (pos + value.byteLength > expectedLength) {
            await reader.cancel();
            throw new Error("Deflate output overrun");
        }
        out.set(value, pos);
        pos += value.byteLength;
    }
    if (pos !== expectedLength) throw new Error("Deflate output truncated");
    return out;
}

function ensureImageData(surface, w, h) {
    const needed = w * h * 4;
    if (!surface.rgbaBacking || surface.rgbaBacking.length < needed) {
        surface.rgbaBacking = new Uint8ClampedArray(needed);
    }
    const view = surface.rgbaBacking.byteLength === needed
        ? surface.rgbaBacking
        : surface.rgbaBacking.subarray(0, needed);
    return {view, imageData: new ImageData(view, w, h)};
}

function commitRasterFrame(surface, ctx, width, height, reset, copyRects, decodedRects) {
    const {canvas} = surface;
    if (canvas.width !== width || canvas.height !== height) {
        canvas.width = width;
        canvas.height = height;
    } else if (reset) {
        ctx.clearRect(0, 0, width, height);
    }
    for (const cr of copyRects) {
        if (rectsOverlap(cr)) {
            if (!copyScratchCanvas) copyScratchCanvas = document.createElement("canvas");
            if (copyScratchCanvas.width < cr.width) copyScratchCanvas.width = cr.width;
            if (copyScratchCanvas.height < cr.height) copyScratchCanvas.height = cr.height;
            const sctx = copyScratchCanvas.getContext("2d");
            sctx.clearRect(0, 0, cr.width, cr.height);
            sctx.drawImage(canvas, cr.srcX, cr.srcY, cr.width, cr.height, 0, 0, cr.width, cr.height);
            ctx.clearRect(cr.dstX, cr.dstY, cr.width, cr.height);
            ctx.drawImage(copyScratchCanvas, 0, 0, cr.width, cr.height, cr.dstX, cr.dstY, cr.width, cr.height);
        } else {
            ctx.clearRect(cr.dstX, cr.dstY, cr.width, cr.height);
            ctx.drawImage(canvas, cr.srcX, cr.srcY, cr.width, cr.height, cr.dstX, cr.dstY, cr.width, cr.height);
        }
    }
    for (const entry of decodedRects) {
        ctx.putImageData(entry.imageData, entry.x, entry.y);
    }
}

// Decode in submission order per surface. A retired stream cannot acknowledge a new session.
function tile(data) {
    const view = new DataView(data);
    if (data.byteLength >= 1 && view.getUint8(0) === 2) return batch(view);
    const pkt = decodeRasterPacket(data);
    if (!pkt) return socket.close(4001);
    const {surfaceId: id, frameId, width, height, reset, copyRects, rects} = pkt;
    const surface = surfaces.get(id);
    if (!surface || surface.renderer) return;
    const {canvas} = surface;
    const session = socket;
    const hasDeflate = rects.some(r => r.encoding === ENCODING_PLANAR_DEFLATE);
    const apply = async () => {
        if (surfaces.get(id) !== surface) return;
        // Inflate all deflate-raw payloads before touching the canvas so CopyRect + rects commit atomically.
        const inflated = hasDeflate ? new Array(rects.length) : null;
        if (hasDeflate) {
            for (let i = 0; i < rects.length; i++) {
                const r = rects[i];
                if (r.encoding === ENCODING_PLANAR_DEFLATE) {
                    inflated[i] = await inflateDeflateRaw(r.payload, r.uncompressedBytes);
                }
            }
            if (surfaces.get(id) !== surface) return;
        }
        const ctx = canvas.getContext("2d");
        const needsSeparateBuffers = rects.length > 1;
        const decodedRects = new Array(rects.length);
        for (let i = 0; i < rects.length; i++) {
            const r = rects[i];
            const rgbaLen = r.w * r.h * 4;
            let imageData;
            let target;
            if (needsSeparateBuffers) {
                target = new Uint8ClampedArray(rgbaLen);
                imageData = new ImageData(target, r.w, r.h);
            } else {
                const reused = ensureImageData(surface, r.w, r.h);
                target = reused.view;
                imageData = reused.imageData;
            }
            if (r.encoding === ENCODING_RAW_RGBA) {
                target.set(r.payload);
            } else if (r.encoding === ENCODING_PLANAR_LZ4) {
                const planar = ensurePlanarScratch(r.uncompressedBytes).subarray(0, r.uncompressedBytes);
                if (!decodeLZ4Block(r.payload, planar, r.uncompressedBytes)) {
                    throw new Error("Invalid LZ4 block");
                }
                if (!unfilterPlanarToRGBA(planar, r.w, r.h, r.planarFlags, target)) {
                    throw new Error("Invalid planar payload");
                }
            } else if (r.encoding === ENCODING_PLANAR_DEFLATE) {
                if (!unfilterPlanarToRGBA(inflated[i], r.w, r.h, r.planarFlags, target)) {
                    throw new Error("Invalid planar deflate payload");
                }
            } else {
                throw new Error("Unsupported raster encoding");
            }
            decodedRects[i] = {x: r.x, y: r.y, imageData};
        }
        commitRasterFrame(surface, ctx, width, height, reset, copyRects, decodedRects);
        send("frame_ack", {frameId}, id);
        if (id === primary) status.hidden = true;
    };
    surface.queue = surface.queue.then(apply).catch(() => session.close(4002, "Frame decode failed"));
}

function place(element, bounds) {
    for (const [prop, field] of [["left", "x"], ["top", "y"], ["width", "width"], ["height", "height"]]) {
        element.style[prop] = bounds[field] + "px";
    }
}

function compose(kind, text) {
    flushInput();
    if (inputSurface != null && !password) send("ime", {kind, text, selectionStartUtf16: text.length,
        selectionEndUtf16: text.length}, inputSurface);
}

for (const field of [singleLine, multiLine]) {
    field.addEventListener("compositionstart", () => {
        if (field !== ime) return;
        composing = inputSurface != null && !password;
        compose("START_COMPOSITION", "");
    });
    field.addEventListener("compositionupdate", e => {
        if (field !== ime) return;
        if (composing) compose("UPDATE_PREEDIT", e.data);
    });
    field.addEventListener("compositionend", e => {
        if (field !== ime) return;
        if (composing) compose(e.data ? "COMMIT" : "CANCEL", e.data);
        composing = false;
        ime.value = "";
    });
    field.addEventListener("input", () => {
        if (field !== ime) return;
        if (!composing) {
            const text = ime.value;
            if (text && inputSurface != null) {
                flushInput();
                send("ime", {kind: "COMMIT", text, selectionStartUtf16: text.length,
                    selectionEndUtf16: text.length}, inputSurface);
            }
            ime.value = "";
        }
    });
}

function setAccessibility(enabled) {
    accessible = enabled;
    access.setAttribute("aria-pressed", String(enabled));
    if (!enabled) {
        aria.replaceChildren();
        elements.clear();
    }
    send(enabled ? "a11y_attach" : "a11y_detach");
}
access.addEventListener("click", () => setAccessibility(!accessible));

const HID_BY_CODE = {
    KeyA: 0x04, KeyB: 0x05, KeyC: 0x06, KeyD: 0x07, KeyE: 0x08, KeyF: 0x09, KeyG: 0x0A,
    KeyH: 0x0B, KeyI: 0x0C, KeyJ: 0x0D, KeyK: 0x0E, KeyL: 0x0F, KeyM: 0x10, KeyN: 0x11,
    KeyO: 0x12, KeyP: 0x13, KeyQ: 0x14, KeyR: 0x15, KeyS: 0x16, KeyT: 0x17, KeyU: 0x18,
    KeyV: 0x19, KeyW: 0x1A, KeyX: 0x1B, KeyY: 0x1C, KeyZ: 0x1D,
    Digit1: 0x1E, Digit2: 0x1F, Digit3: 0x20, Digit4: 0x21, Digit5: 0x22,
    Digit6: 0x23, Digit7: 0x24, Digit8: 0x25, Digit9: 0x26, Digit0: 0x27,
    Enter: 0x28, Escape: 0x29, Backspace: 0x2A, Tab: 0x2B, Space: 0x2C,
    Minus: 0x2D, Equal: 0x2E, BracketLeft: 0x2F, BracketRight: 0x30, Backslash: 0x31,
    Semicolon: 0x33, Quote: 0x34, Backquote: 0x35, Comma: 0x36, Period: 0x37, Slash: 0x38,
    CapsLock: 0x39, PrintScreen: 0x46, ScrollLock: 0x47, Pause: 0x48,
    Insert: 0x49, Home: 0x4A, PageUp: 0x4B, Delete: 0x4C, End: 0x4D, PageDown: 0x4E,
    ArrowRight: 0x4F, ArrowLeft: 0x50, ArrowDown: 0x51, ArrowUp: 0x52, NumLock: 0x53,
    NumpadDivide: 0x54, NumpadMultiply: 0x55, NumpadSubtract: 0x56, NumpadAdd: 0x57,
    NumpadEnter: 0x58, Numpad1: 0x59, Numpad2: 0x5A, Numpad3: 0x5B, Numpad4: 0x5C,
    Numpad5: 0x5D, Numpad6: 0x5E, Numpad7: 0x5F, Numpad8: 0x60, Numpad9: 0x61,
    Numpad0: 0x62, NumpadDecimal: 0x63, IntlBackslash: 0x64, ContextMenu: 0x65,
    NumpadEqual: 0x67, NumpadComma: 0x85, IntlRo: 0x87, KanaMode: 0x88, IntlYen: 0x89,
    Convert: 0x8A, NonConvert: 0x8B,
    ControlLeft: 0xE0, ShiftLeft: 0xE1, AltLeft: 0xE2, MetaLeft: 0xE3,
    ControlRight: 0xE4, ShiftRight: 0xE5, AltRight: 0xE6, MetaRight: 0xE7,
    AudioVolumeMute: 0x0C00E2, AudioVolumeDown: 0x0C00EA, AudioVolumeUp: 0x0C00E9,
    MediaTrackNext: 0x0C00B5, MediaTrackPrevious: 0x0C00B6, MediaStop: 0x0C00B7,
    MediaPlayPause: 0x0C00CD, BrowserSearch: 0x0C0221, BrowserHome: 0x0C0223,
    BrowserBack: 0x0C0224, BrowserForward: 0x0C0225, BrowserStop: 0x0C0226,
    BrowserRefresh: 0x0C0227, BrowserFavorites: 0x0C022A
};
function hidUsageFromCode(code) {
    if (HID_BY_CODE[code] !== undefined) return HID_BY_CODE[code];
    const fn = /^F([1-9]|1[0-9]|2[0-4])$/.exec(code);
    if (fn) {
        const n = Number(fn[1]);
        return n <= 12 ? 0x39 + n : 0x67 + (n - 12);
    }
    return 0;
}

function keyboard(e) {
    if (!interactive) return;
    flushInput();
    if (e.isComposing || e.keyCode === 229 || composing || e.target === access || aria.contains(e.target)) return;
    // Closing one browser tab should not terminate every mirrored session.
    if (e.altKey && e.shiftKey && e.code === "KeyQ") {
        e.preventDefault();
        if (e.type === "keydown" && !e.repeat) send("close_request", {}, active);
        return;
    }
    if (e.altKey && e.shiftKey && e.code === "KeyA") {
        e.preventDefault();
        if (e.type === "keydown" && !e.repeat) setAccessibility(!accessible);
        return;
    }
    const down = e.type === "keydown";
    const altGraph = typeof e.getModifierState === "function" && e.getModifierState("AltGraph");
    const singleChar = [...e.key].length === 1 && !/^[\p{C}\p{Zl}\p{Zp}]$/u.test(e.key);
    const printable = singleChar && (!e.ctrlKey && !e.metaKey || altGraph);
    // Browser F12 remains available. Alt+Shift+D provides the in-app shortcut.
    const code = /^F([1-9]|1[0-9]|2[0-4])$/.test(e.code) ? 111 + Number(e.code.slice(1))
        : /^Key[A-Z]$/.test(e.code) ? e.code.charCodeAt(3) : e.keyCode;
    if (e.key === "Dead" || e.key === "Process") return;
    if (e.key !== "F5" && e.key !== "F12") e.preventDefault();
    const logicalCharacter = singleChar ? e.key : null;
    const shiftedLogicalCharacter = singleChar && e.shiftKey ? e.key : null;
    send("key", {action: down ? (e.repeat ? "REPEAT" : "DOWN") : "UP",
        virtualKeyCode: code, scanCode: e.which, text: down && printable ? e.key : null,
        modifiersMask: modifiers(e), hidUsageCode: hidUsageFromCode(e.code),
        logicalCharacter, shiftedLogicalCharacter, altGraph}, active);
}
window.addEventListener("keydown", keyboard);
window.addEventListener("keyup", keyboard);

const roles = {
    WINDOW: "application", RADIO_GROUP: "radiogroup", PROGRESS_BAR: "progressbar",
    TAB_LIST: "tablist", TAB_PANEL: "tabpanel", COMBO_BOX: "combobox", MENU_ITEM: "menuitem",
    TEXT: "paragraph", TEXT_FIELD: "textbox", LIST_ITEM: "listitem", LIVE_REGION: "status",
    TREE_ITEM: "treeitem", GRID_CELL: "gridcell", COLUMN_HEADER: "columnheader", LINK: "link"
};

// Preserve accessible element identities per surface across animation frames.
const elements = new Map();
function tree(message) {
    if (!accessible) return;
    const prefix = message.surfaceId + ":";
    const surface = surfaces.get(message.surfaceId);
    const box = surface?.canvas.getBoundingClientRect();
    const live = new Set();
    for (const n of message.nodes) {
        const key = prefix + String(n.id);
        live.add(key);
        const role = roles[n.role] || n.role.toLowerCase();
        const wantTag = role === "textbox" || role === "slider" ? "INPUT" : "DIV";
        const wantType = role === "slider" ? "range" : role === "textbox" ? (n.flags & 24 ? "password" : "text") : "";
        let el = elements.get(key);
        if (el && (el.tagName !== wantTag || (wantTag === "INPUT" && el.type !== wantType))) {
            el.remove();
            el = null;
        }
        if (!el) {
            const action = (action, value) => send("a11y_action", {nodeId: n.id, action, value}, message.surfaceId);
            el = document.createElement(wantTag.toLowerCase());
            if (wantType) el.type = wantType;
            el.dataset.role = role;
            el.addEventListener("focus", () => action("focus"));
            el.addEventListener("click", () => {
                if (el.tagName !== "INPUT") action("invoke");
            });
            el.addEventListener("change", () => {
                if (el.dataset.role === "slider") action("set_number", el.valueAsNumber);
                else action("set_text", el.value);
            });
            el.addEventListener("keydown", e => {
                if (el.tagName !== "INPUT" && ["Enter", " "].includes(e.key)) {
                    e.preventDefault();
                    action("invoke");
                }
            });
            elements.set(key, el);
        }
        el.id = "oruto-node-" + message.surfaceId + "-" + n.id;
        place(el, box ? {
            x: n.bounds.x * scale + box.left, y: n.bounds.y * scale + box.top,
            width: n.bounds.width * scale, height: n.bounds.height * scale
        } : n.bounds);
        el.setAttribute("role", role);
        el.setAttribute("aria-label", n.name || "");
        el.setAttribute("aria-disabled", String(!(n.flags & 1)));
        el.tabIndex = (n.flags & 3) === 3 ? 0 : -1;
        if (role === "textbox") {
            el.type = n.flags & 24 ? "password" : "text";
            el.readOnly = !!(n.flags & 64);
            if (el !== document.activeElement) el.value = n.flags & 24 ? "" : n.value ?? "";
        }
        if (["checkbox", "switch", "radio"].includes(role)) {
            el.setAttribute("aria-checked", n.flags & 256 ? "mixed" : String(!!(n.flags & 128)));
        }
        if (["tab", "row", "treeitem", "gridcell"].includes(role)) {
            el.setAttribute("aria-selected", String(!!(n.flags & 512)));
        }
        if (["treeitem", "combobox"].includes(role)) el.setAttribute("aria-expanded", String(!!(n.flags & 1024)));
        if (n.valueNow != null) {
            el.setAttribute("aria-valuemin", n.valueMin);
            el.setAttribute("aria-valuemax", n.valueMax);
            el.setAttribute("aria-valuenow", n.valueNow);
            if (role === "slider") {
                el.min = n.valueMin;
                el.max = n.valueMax;
                el.step = "any";
                el.value = n.valueNow;
            }
        }
        if (n.childIds?.length) el.setAttribute("aria-owns", n.childIds.map(id => "oruto-node-" + message.surfaceId + "-" + id).join(" "));
        else el.removeAttribute("aria-owns");
        if (!el.isConnected) aria.append(el);
    }
    for (const [key, el] of elements) if (key.startsWith(prefix) && !live.has(key)) {
        el.remove();
        elements.delete(key);
    }
}

function clipboardChanged() {
    send("clipboard_changed");
}

function watchClipboard(enabled) {
    for (const type of ["copy", "cut"]) {
        if (enabled) document.addEventListener(type, clipboardChanged);
        else document.removeEventListener(type, clipboardChanged);
    }
}

async function clipboard(m) {
    const current = socket;
    try {
        if (m.type === "clipboard_write") {
            if ((m.html || m.pngBase64) && window.ClipboardItem && navigator.clipboard.write) {
                const types = {};
                if (m.text != null) types["text/plain"] = new Blob([m.text], {type: "text/plain"});
                if (m.html) types["text/html"] = new Blob([m.html], {type: "text/html"});
                if (m.pngBase64 && m.pngBase64.length <= Math.ceil(maxUploadBytes / 3) * 4) {
                    const bytes = Uint8Array.from(atob(m.pngBase64), c => c.charCodeAt(0));
                    if (bytes.length <= maxUploadBytes) types["image/png"] = new Blob([bytes], {type: "image/png"});
                }
                if (Object.keys(types).length) await navigator.clipboard.write([new ClipboardItem(types)]);
            } else if (m.text != null) await navigator.clipboard.writeText(m.text);
        } else {
            const reply = {requestId: m.requestId};
            if (navigator.clipboard.read) {
                for (const item of await navigator.clipboard.read()) {
                    if (item.types.includes("text/plain")) reply.text = await (await item.getType("text/plain")).text();
                    if (item.types.includes("text/html")) reply.html = await (await item.getType("text/html")).text();
                    if (item.types.includes("image/png")) {
                        const blob = await item.getType("image/png");
                        if (blob.size <= maxUploadBytes) reply.pngBase64 = (await encodeFiles([blob]))[0].dataBase64;
                    }
                }
            } else reply.text = await navigator.clipboard.readText();
            if (current === socket) send("clipboard_data", reply, m.surfaceId);
        }
    } catch {
        // The host retains its local snapshot when browser permissions are denied.
    }
}

function message(m) {
    const id = m.surfaceId;
    switch (m.type) {
        case "pointer_lock":
            controls?.pointerLock(m.enabled);
            break;
        case "fullscreen":
            controls?.fullscreen(m.enabled);
            break;
        case "wake_lock":
            keepAwake = m.enabled;
            controls?.wake(keepAwake);
            break;
        case "mirror_metrics":
            if (mirror) {
                Object.assign(mirror, m);
                fitMirror();
            }
            break;
        case "native_view_update":
        case "native_view_iframe":
        case "native_view_video":
        case "native_view_remove":
            nativeView(m);
            break;
        case "hello":
            if (m.mirror) {
                mirror = m;
                interactive = m.interactive;
                document.body.classList.add("oruto-mirror");
                const badge = document.querySelector("#oruto-mirror-badge");
                badge.hidden = false;
                badge.textContent = interactive ? "Remote Control" : "Observing";
            }
            if (primary !== id) {
                surfaces.delete(primary);
                metricsKey = "";
            }
            primary = active = id;
            maxUploadBytes = m.maxUploadBytes || 0;
            for (const view of nativeViews.values()) removeNativeView(view);
            nativeViews.clear();
            register(id, main);
            bindControls();
            serverAllowGpu = m.webgpu !== false;
            serverAllowGl2 = m.webgl2 === true;
            webgl2Failed = false;
            if (!serverAllowGpu && !serverAllowGl2) {
                const previousGpu = gpu;
                const previousApi = gpuApi;
                gpu = null;
                gpuApi = "raster";
                if (previousApi === "webgpu") previousGpu?.device?.destroy();
                capsPayload = {webgpu: false, webgl2: false, gpuApi: "raster", clientPlatform,
        deflateRaw: deflateRawSupported};
                sendCaps(id);
            } else negotiate(socket, id, serverAllowGpu, serverAllowGl2);
            appearance();
            displayCaps();
            send("history_state", {location: (location.pathname || "/") + (location.search || "") + (location.hash || "")});
            document.title = m.title || "Oruto";
            metrics();
            send("visibility", {visible: !document.hidden});
            send("focus", {focused: document.hasFocus()});
            if (accessible) setAccessibility(true);
            break;
        case "gpu_init": initializeGpu(m); break;
        case "cursor":
            if (surfaces.has(id)) surfaces.get(id).canvas.style.cursor = m.cursor;
            break;
        case "file_dialog_open":
            pickFile(m);
            break;
        case "file_download":
            download(m);
            break;
        case "window_title":
            document.title = m.title;
            break;
        case "history_push":
            if (typeof m.location === "string" && ((m.location.startsWith("/") && !m.location.startsWith("//")) || m.location.startsWith("#"))) {
                history.pushState(null, "", m.location);
            }
            break;
        case "history_replace":
            if (typeof m.location === "string" && ((m.location.startsWith("/") && !m.location.startsWith("//")) || m.location.startsWith("#"))) {
                history.replaceState(null, "", m.location);
            }
            break;
        case "popup_open": {
            const canvas = document.createElement("canvas");
            canvas.className = "oruto-popup";
            place(canvas, m);
            register(id, canvas);
            popups.append(canvas);
            sendCaps(id);
            break;
        }
        case "popup_reposition":
            if (surfaces.has(id)) place(surfaces.get(id).canvas, m);
            break;
        case "popup_close":
            releaseInput(id);
            if (id === active) active = primary;
            surfaces.get(id)?.renderer?.close();
            surfaces.get(id)?.canvas.remove();
            surfaces.delete(id);
            for (const [key, el] of elements) {
                if (key.startsWith(id + ":")) {
                    el.remove();
                    elements.delete(key);
                }
            }
            break;
        case "ime_state": updateInput(m); break;
        case "ime_cancel": releaseInput(id); break;
        case "open_uri":
            if (interactive && /^(?:https?:|mailto:)/i.test(m.uri)) window.open(m.uri, "_blank", "noopener,noreferrer");
            break;
        case "controller_watch":
            watchGamepads(interactive && m.enabled);
            break;
        case "controller_rumble":
            if (interactive && activeGamepads.has(m.id)) {
                const actuator = navigator.getGamepads()[m.id]?.vibrationActuator;
                const effect = m.durationMs === 0 ? actuator?.reset?.() : actuator?.playEffect?.("dual-rumble",
                    {duration: m.durationMs, weakMagnitude: m.high, strongMagnitude: m.low});
                effect?.catch(() => {});
            }
            break;
        case "clipboard_watch":
            watchClipboard(interactive && m.enabled);
            break;
        case "clipboard_read":
        case "clipboard_write":
            clipboard(m);
            break;
        case "a11y_tree":
            tree(m);
            break;
    }
}

const activeGamepads = new Map();
let padFrame = null;
function sampleGamepads() {
    padFrame = null;
    const pads = navigator.getGamepads();
    for (const [index, last] of activeGamepads) {
        const pad = pads[index];
        if (!pad?.connected) {
            forgetPad(index);
            continue;
        }
        const next = controllerDelta(pad, last);
        if (next) {
            send("controller_state", next);
            activeGamepads.set(index, next);
        }
    }
    if (activeGamepads.size) padFrame = requestAnimationFrame(sampleGamepads);
}
function addPad(pad) {
    if (!pad?.connected || pad.mapping !== "standard" || activeGamepads.has(pad.index)) return;
    activeGamepads.set(pad.index, null);
    send("controller_connected", {id: pad.index, name: pad.id, mapping: pad.mapping,
        hasRumble: !!pad.vibrationActuator?.playEffect});
    if (padFrame === null) padFrame = requestAnimationFrame(sampleGamepads);
}
function forgetPad(id) {
    if (activeGamepads.delete(id)) send("controller_disconnected", {id});
    if (!activeGamepads.size && padFrame !== null) {
        cancelAnimationFrame(padFrame);
        padFrame = null;
    }
}
const padConnected = e => addPad(e.gamepad);
const padDisconnected = e => forgetPad(e.gamepad.index);
function watchGamepads(enabled) {
    if (enabled && navigator.getGamepads) {
        try { Array.from(navigator.getGamepads()).forEach(addPad); }
        catch { return; }
        window.addEventListener("gamepadconnected", padConnected);
        window.addEventListener("gamepaddisconnected", padDisconnected);
    } else {
        window.removeEventListener("gamepadconnected", padConnected);
        window.removeEventListener("gamepaddisconnected", padDisconnected);
        activeGamepads.clear();
        if (padFrame !== null) cancelAnimationFrame(padFrame);
        padFrame = null;
    }
}

function connect() {
    const ws = new WebSocket((location.protocol === "https:" ? "wss://" : "ws://") + location.host + "/ws" + (role ? "?role=" + role : ""));
    socket = ws;
    ws.binaryType = "arraybuffer";
    ws.onmessage = e => {
        if (typeof e.data === "string") message(JSON.parse(e.data));
        else tile(e.data);
        retry = 300;
    };
    ws.onclose = () => {
        controls?.close();
        controls = null;
        keepAwake = false;
        for (const view of nativeViews.values()) removeNativeView(view);
        nativeViews.clear();
        watchGamepads(false);
        watchClipboard(false);
        status.textContent = "Disconnected · Reconnecting…";
        status.hidden = false;
        aria.replaceChildren();
        elements.clear();
        popups.replaceChildren();
        pending.clear();
        resetGpu(primary);
        const previous = gpu;
        gpu = null;
        previous?.device.destroy();
        surfaces.clear();
        releaseInput(inputSurface);
        primary = active = null;
        metricsKey = "";
        setTimeout(connect, retry);
        retry = Math.min(10000, retry * 2);
    };
}

document.addEventListener("visibilitychange", () => send("visibility", {visible: !document.hidden}));
window.addEventListener("focus", () => send("focus", {focused: true}, active));
window.addEventListener("blur", () => send("focus", {focused: false}, active));
window.addEventListener("pagehide", () => socket.close(1000));
const sizes = new ResizeObserver(metrics);
sizes.observe(main);
window.addEventListener("resize", metrics);
watchScale();
if (document.querySelector('link[rel="manifest"]') && "serviceWorker" in navigator
    && (location.protocol === "https:" || location.hostname === "localhost"
        || location.hostname === "127.0.0.1" || location.hostname === "[::1]")) {
    navigator.serviceWorker.register("/sw.js").catch(() => {});
}
connect();
