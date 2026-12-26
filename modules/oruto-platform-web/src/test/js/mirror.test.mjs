import assert from "node:assert/strict";
import test from "node:test";
import {fit, logicalPoint, controllerDelta, nativeViewPlacement} from "../../main/resources/org/glavo/oruto/platform/web/client/mirror.js";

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

test("native placeholders share the stage transform and clip to the owner", () => {
    const m = {x:10, y:20, w:100, h:60, clipX:15, clipY:22, clipW:90, clipH:50, visible:true};
    const css = nativeViewPlacement(m);
    assert.equal(css.clipPath, "inset(2px 5px 8px 5px)");
    const stage = fit(400, 300, 1000, 600);
    assert.equal(stage.x + parseFloat(css.left) * stage.scale, 120);
    assert.equal(nativeViewPlacement({...m, occluded:true}).display, "none");
});
