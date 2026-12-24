import assert from "node:assert/strict";
import test from "node:test";
import {fit, logicalPoint, controllerDelta} from "../../main/resources/cloud/oruto/platform/web/client/mirror.js";

test("letterboxed main and popup pointers share the inverse transform", () => {
    for (const [width, height] of [[400, 800], [1600, 200], [2000, 1000]]) {
        const {scale, x, y} = fit(800, 400, width, height);
        const event = {clientX: width / 2, clientY: height / 2};
        assert.deepEqual(logicalPoint(event, {left: x, top: y}, scale), {x: 400, y: 200});
        assert.deepEqual(logicalPoint(event, {left: x + 300*scale, top: y + 180*scale}, scale), {x: 100, y: 20});
    }
});

test("standard controller snapshots suppress jitter and idle traffic", () => {
    const pad = {index: 3, buttons: [], axes: [0]};
    const first = controllerDelta(pad);
    pad.axes[0] = .003;
    assert.equal(controllerDelta(pad, first), null);
    pad.axes[0] = .005;
    const moved = controllerDelta(pad, first);
    assert.equal(moved.axes[0], .005);
    pad.buttons[0] = {pressed: true};
    pad.buttons[6] = {value: .7};
    const pressed = controllerDelta(pad, moved);
    assert.equal(pressed.buttons[0], 1);
    assert.equal(pressed.buttons[6], .7);
    assert.equal(controllerDelta(pad, pressed), null);
});
