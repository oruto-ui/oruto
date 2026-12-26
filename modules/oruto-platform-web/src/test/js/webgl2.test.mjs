import assert from "node:assert/strict";
import test from "node:test";
import {WebGl2Renderer} from "../../main/resources/org/glavo/oruto/platform/web/client/webgl2.js";

// Drive fence polling independently of a physical GPU.
test("WebGL2 batches wait for completion and release their fences", async t => {
    const frames = new Set();
    const deleted = [];
    let status = 1;
    const gl = {
        TIMEOUT_EXPIRED: 1, CONDITION_SATISFIED: 2, WAIT_FAILED: 3,
        fenceSync: () => ({}), flush() {},
        clientWaitSync(sync, flags, timeout) {
            assert.equal(timeout, 0);
            return status;
        },
        deleteSync: sync => deleted.push(sync)
    };
    globalThis.requestAnimationFrame = fn => { frames.add(fn); return fn; };
    globalThis.cancelAnimationFrame = fn => frames.delete(fn);
    t.after(() => {
        delete globalThis.requestAnimationFrame;
        delete globalThis.cancelAnimationFrame;
    });
    function tick() {
        const callbacks = [...frames];
        frames.clear();
        for (const fn of callbacks) fn();
    }
    const renderer = Object.assign(Object.create(WebGl2Renderer.prototype), {gl, pending: new Map()});
    const first = renderer.submitted();
    tick();
    assert.equal(renderer.pending.size, 1);
    assert.equal(deleted.length, 0);
    status = gl.CONDITION_SATISFIED;
    tick();
    await first;
    assert.equal(renderer.pending.size, 0);
    status = gl.WAIT_FAILED;
    const failed = renderer.submitted();
    tick();
    await assert.rejects(failed, /wait failed/);
    const retired = renderer.submitted();
    for (const cancel of renderer.pending.values()) cancel();
    await assert.rejects(retired, /closed/);
    assert.equal(frames.size, 0);
    assert.equal(new Set(deleted).size, 3);
});
