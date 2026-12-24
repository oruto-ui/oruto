import assert from "node:assert/strict";
import test from "node:test";
import {fit, logicalPoint} from "../../main/resources/cloud/oruto/platform/web/client/mirror.js";

test("letterboxed main and popup pointers share the inverse transform", () => {
    for (const [width, height] of [[400, 800], [1600, 200], [2000, 1000]]) {
        const {scale, x, y} = fit(800, 400, width, height);
        const event = {clientX: width / 2, clientY: height / 2};
        assert.deepEqual(logicalPoint(event, {left: x, top: y}, scale), {x: 400, y: 200});
        assert.deepEqual(logicalPoint(event, {left: x + 300*scale, top: y + 180*scale}, scale), {x: 100, y: 20});
    }
});
