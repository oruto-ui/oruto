// Run with node --test oruto-platform-web/src/test/js/ime.test.mjs.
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

test("canvas taps do not open the soft keyboard without an editor transition", async t => {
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
    await import("../../main/resources/cloud/oruto/platform/web/client/app.js");
    const receive = (type, surfaceId, fields = {}) =>
        socket.onmessage({data: JSON.stringify({type, surfaceId, ...fields})});
    const main = elements.get("#oruto-main"), ime = elements.get("#oruto-ime");
    receive("hello", 1, {webgpu: false});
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
    t.mock.method(globalThis, "setTimeout", () => {});
    socket.onclose();
    assert.equal(document.activeElement, null);
    assert.equal(ime.inputMode, "none");
});
