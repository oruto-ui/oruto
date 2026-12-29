// Run with node --test modules/oruto-platform-web/src/test/js/ime.test.mjs.
import assert from "node:assert/strict";
import test from "node:test";

class Element extends EventTarget {
    style = {};
    dataset = {};
    focusCount = 0;
    getBoundingClientRect() { return {left: 0, top: 0, width: 320, height: 480}; }
    contains(el) { return el === this; }
    append(el) { this.child = el; }
    replaceChildren() {}
    remove() {}
    setPointerCapture() {}
    focus() { this.focusCount++; document.activeElement = this; }
    blur() { if (document.activeElement === this) document.activeElement = null; }
    touch() {
        this.dispatchEvent(Object.assign(new Event("pointerdown"), {
            pointerId: 1, pointerType: "touch", button: 0, buttons: 1, clientX: 15, clientY: 32
        }));
    }
}

test("canvas input, browser controls and soft keyboard transitions", async t => {
    const elements = new Map();
    globalThis.document = Object.assign(new EventTarget(), {
        querySelector(id) {
            if (!elements.has(id)) elements.set(id, new Element());
            return elements.get(id);
        },
        createElement: () => new Element(),
        hasFocus: () => true
    });
    globalThis.window = new EventTarget();
    globalThis.location = {search: "", pathname: "/"};
    globalThis.history = {replaceState() {}};
    globalThis.devicePixelRatio = 2;
    globalThis.matchMedia = () => new EventTarget();
    globalThis.ResizeObserver = class { observe() {} };
    let socket;
    const sent = [];
    globalThis.WebSocket = class {
        static OPEN = 1;
        readyState = 1;
        constructor() { socket = this; }
        send(text) { sent.push(JSON.parse(text)); }
    };
    await import("../../main/resources/org/glavo/oruto/platform/web/client/app.js");
    const receive = (type, surfaceId, fields = {}) =>
        socket.onmessage({data: JSON.stringify({type, surfaceId, ...fields})});
    const main = elements.get("#oruto-main"), ime = elements.get("#oruto-ime");
    receive("hello", 1, {webgpu: false});
    await t.test("pointer lock follows browser changes and denial", () => {
        main.requestPointerLock = () => {
            document.pointerLockElement = main;
            document.dispatchEvent(new Event("pointerlockchange"));
        };
        document.exitPointerLock = () => {
            document.pointerLockElement = null;
            document.dispatchEvent(new Event("pointerlockchange"));
        };
        receive("pointer_lock", 1, {enabled: true});
        assert.equal(sent.at(-1).locked, true);
        window.dispatchEvent(new Event("blur"));
        assert.equal(document.pointerLockElement, null);
        assert.equal(sent.findLast(m => m.type === "pointer_lock_change").locked, false);
        main.requestPointerLock = () => { document.dispatchEvent(new Event("pointerlockerror")); };
        receive("pointer_lock", 1, {enabled: true});
        assert.equal(sent.at(-1).locked, false);
    });
    await t.test("fullscreen follows document state", () => {
        main.requestFullscreen = async () => {
            document.fullscreenElement = main;
            document.dispatchEvent(new Event("fullscreenchange"));
        };
        document.exitFullscreen = async () => {
            document.fullscreenElement = null;
            document.dispatchEvent(new Event("fullscreenchange"));
        };
        receive("fullscreen", 1, {enabled: true});
        assert.equal(sent.at(-1).fullscreen, true);
        receive("fullscreen", 1, {enabled: false});
        assert.equal(sent.at(-1).fullscreen, false);
    });
    await t.test("late wake grants are released after cancellation", async () => {
        let grant, released = 0;
        const wakeLock = {request: () => new Promise(resolve => { grant = resolve; })};
        Object.defineProperty(globalThis, "navigator", {value: {wakeLock}, configurable: true});
        receive("wake_lock", 1, {enabled: true});
        receive("wake_lock", 1, {enabled: false});
        grant({release: async () => released++});
        await Promise.resolve();
        assert.equal(released, 1);
    });
    await t.test("coalesced pen motion retains the last axes and all relative movement", () => {
        let frame;
        globalThis.requestAnimationFrame = callback => { frame = callback; };
        for (const dx of [2, 3]) {
            main.dispatchEvent(Object.assign(new Event("pointermove"), {
                pointerId: 7, pointerType: "pen", buttons: 32, clientX: 10, clientY: 8,
                pressure: dx / 4, tiltX: 25, tiltY: -10, twist: 180, movementX: dx, movementY: -1
            }));
        }
        frame();
        const sample = sent.at(-1);
        assert.equal(sample.eraser, true);
        assert.equal(sample.pressure, 0.75);
        assert.equal(sample.tiltY, -10);
        assert.equal(sample.twist, 180);
        assert.equal(sample.movementX, 5);
        assert.equal(sample.movementY, -2);
    });
    await t.test("function keys retain identity without legacy keyCode", () => {
        for (let i = 1; i <= 12; i++) {
            const key = "F" + i;
            const event = Object.assign(new Event("keydown", {cancelable: true}), {key, code: key, keyCode: 0});
            window.dispatchEvent(event);
            assert.equal(sent.at(-1).virtualKeyCode, 111 + i);
            if (i === 12) assert.equal(event.defaultPrevented, false);
        }
    });
    main.touch();
    main.touch();
    assert.equal(sent.filter(m => m.type === "pointer" && m.action === "DOWN").length, 2);
    assert.equal(ime.focusCount, 0);
    const editor = {active: true, mode: "TEXT", orientation: "HORIZONTAL"};
    receive("ime_state", 1, editor);
    assert.equal(document.activeElement, ime);
    assert.equal(ime.inputMode, "text");
    ime.blur();
    receive("ime_state", 1, {...editor, caret: {x: 15, y: 20, width: 2, height: 12}});
    assert.equal(ime.style.left, "15px");
    assert.equal(ime.focusCount, 1);
    receive("ime_state", 1, {active: false});
    main.touch();
    assert.equal(ime.focusCount, 1);
    assert.equal(ime.readOnly, true);
    receive("popup_open", 2, {x: 0, y: 0, width: 100, height: 100});
    elements.get("#oruto-popups").child.touch();
    assert.equal(ime.focusCount, 1);
    receive("ime_state", 2, editor);
    receive("ime_cancel", 1);
    assert.equal(document.activeElement, ime);
    receive("popup_close", 2);
    assert.equal(document.activeElement, null);
    receive("ime_state", 2, editor);
    assert.equal(ime.focusCount, 2);
    receive("ime_state", 1, editor);
    assert.equal(document.activeElement, ime);
    receive("ime_state", 1, {...editor, mode: "PASSWORD", autocorrect: true, autocapitalize: true});
    assert.equal(ime.type, "password");
    assert.equal(ime.spellcheck, false);
    assert.equal(ime.autocapitalize, "off");
    receive("ime_state", 1, {...editor, multiline: true, autocorrect: true, autocapitalize: true});
    const lines = elements.get("#oruto-multiline");
    assert.equal(document.activeElement, lines);
    assert.equal(lines.spellcheck, true);
    assert.equal(lines.autocapitalize, "sentences");
    receive("clipboard_watch", 0, {enabled: true});
    document.dispatchEvent(new Event("copy"));
    document.dispatchEvent(new Event("cut"));
    receive("clipboard_watch", 0, {enabled: false});
    document.dispatchEvent(new Event("copy"));
    assert.equal(sent.filter(m => m.type === "clipboard_changed").length, 2);
    const urls = [];
    window.open = (...args) => urls.push(args);
    receive("open_uri", 0, {uri: "javascript:alert(1)"});
    receive("open_uri", 0, {uri: "https://example.org"});
    assert.deepEqual(urls, [["https://example.org", "_blank", "noopener,noreferrer"]]);
    t.mock.method(globalThis, "setTimeout", () => {});
    socket.onclose();
    assert.equal(document.activeElement, null);
    assert.equal(ime.inputMode, "none");
});
