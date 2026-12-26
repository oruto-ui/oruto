import test from "node:test";
import assert from "node:assert/strict";
import {decodeRasterPacket} from "../../main/resources/org/glavo/oruto/platform/web/client/raster.js";

function encodeSingle({surfaceId = 1n, frameId = 2n, width = 640, height = 360, x = 0, y = 0, w = 32, h = 32, reset = false, png = [1, 2, 3]}) {
    const buf = new ArrayBuffer(42 + png.length);
    const v = new DataView(buf);
    v.setUint8(0, 1);
    v.setBigUint64(1, surfaceId);
    v.setBigUint64(9, frameId);
    v.setUint32(17, width);
    v.setUint32(21, height);
    v.setUint32(25, x);
    v.setUint32(29, y);
    v.setUint32(33, w);
    v.setUint32(37, h);
    v.setUint8(41, reset ? 1 : 0);
    new Uint8Array(buf, 42).set(png);
    return buf;
}

function encodeBatch({surfaceId = 7n, frameId = 9n, width = 640, height = 360, reset = false, rects = []}) {
    let size = 28;
    for (const r of rects) size += 20 + r.png.length;
    const buf = new ArrayBuffer(size);
    const v = new DataView(buf);
    v.setUint8(0, 3);
    v.setBigUint64(1, surfaceId);
    v.setBigUint64(9, frameId);
    v.setUint32(17, width);
    v.setUint32(21, height);
    v.setUint8(25, reset ? 1 : 0);
    v.setUint16(26, rects.length);
    let off = 28;
    for (const r of rects) {
        v.setUint32(off, r.x);
        v.setUint32(off + 4, r.y);
        v.setUint32(off + 8, r.w);
        v.setUint32(off + 12, r.h);
        v.setUint32(off + 16, r.png.length);
        off += 20;
        new Uint8Array(buf, off, r.png.length).set(r.png);
        off += r.png.length;
    }
    return buf;
}

test("decodes valid Opcode 1 packet", () => {
    const pkt = decodeRasterPacket(encodeSingle({x: 16, y: 24, w: 32, h: 48, reset: true, png: [10, 20, 30, 40]}));
    assert.ok(pkt);
    assert.equal(pkt.surfaceId, 1);
    assert.equal(pkt.frameId, 2);
    assert.equal(pkt.width, 640);
    assert.equal(pkt.height, 360);
    assert.equal(pkt.reset, true);
    assert.equal(pkt.rects.length, 1);
    assert.deepEqual({x: pkt.rects[0].x, y: pkt.rects[0].y, w: pkt.rects[0].w, h: pkt.rects[0].h},
        {x: 16, y: 24, w: 32, h: 48});
    assert.deepEqual([...pkt.rects[0].png], [10, 20, 30, 40]);
});

test("decodes valid Opcode 3 batch with 2 and 4 rects", () => {
    for (const count of [2, 4]) {
        const rects = Array.from({length: count}, (_, i) => ({
            x: i * 40, y: i * 20, w: 32, h: 16, png: [i, i + 1, i + 2]
        }));
        const pkt = decodeRasterPacket(encodeBatch({reset: count === 2, rects}));
        assert.ok(pkt);
        assert.equal(pkt.surfaceId, 7);
        assert.equal(pkt.frameId, 9);
        assert.equal(pkt.reset, count === 2);
        assert.equal(pkt.rects.length, count);
        for (let i = 0; i < count; i++) {
            assert.equal(pkt.rects[i].x, rects[i].x);
            assert.equal(pkt.rects[i].y, rects[i].y);
            assert.equal(pkt.rects[i].w, rects[i].w);
            assert.equal(pkt.rects[i].h, rects[i].h);
            assert.deepEqual([...pkt.rects[i].png], rects[i].png);
        }
    }
});

test("rejects invalid and malformed raster packets", () => {
    // Unknown opcode and empty buffer.
    assert.equal(decodeRasterPacket(new ArrayBuffer(0)), null);
    const badOp = new ArrayBuffer(48);
    new DataView(badOp).setUint8(0, 9);
    assert.equal(decodeRasterPacket(badOp), null);

    // Truncated headers and empty PNG payload.
    assert.equal(decodeRasterPacket(encodeSingle({png: []})), null);
    assert.equal(decodeRasterPacket(new ArrayBuffer(27)), null);
    assert.equal(decodeRasterPacket(encodeBatch({rects: []})), null);

    // Out-of-bounds rectangle in Opcode 1 and Opcode 3.
    assert.equal(decodeRasterPacket(encodeSingle({x: 620, y: 0, w: 32, h: 32})), null);
    assert.equal(decodeRasterPacket(encodeBatch({
        rects: [
            {x: 0, y: 0, w: 32, h: 32, png: [1]},
            {x: 620, y: 0, w: 32, h: 32, png: [2]}
        ]
    })), null);

    // Zero dimensions or empty entry payload.
    assert.equal(decodeRasterPacket(encodeSingle({w: 0})), null);
    assert.equal(decodeRasterPacket(encodeBatch({
        rects: [{x: 0, y: 0, w: 32, h: 32, png: []}, {x: 32, y: 0, w: 32, h: 32, png: [1]}]
    })), null);

    // Trailing garbage bytes on Opcode 3.
    const valid = encodeBatch({
        rects: [{x: 0, y: 0, w: 32, h: 32, png: [1, 2]}, {x: 64, y: 0, w: 32, h: 32, png: [3, 4]}]
    });
    const trailing = new ArrayBuffer(valid.byteLength + 1);
    new Uint8Array(trailing).set(new Uint8Array(valid));
    assert.equal(decodeRasterPacket(trailing), null);

    // Truncated entry payload on Opcode 3.
    assert.equal(decodeRasterPacket(valid.slice(0, valid.byteLength - 1)), null);
});
