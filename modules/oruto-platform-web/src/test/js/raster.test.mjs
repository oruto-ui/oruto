import test from "node:test";
import assert from "node:assert/strict";
import {
    decodeRasterPacket,
    decodeLZ4Block,
    unfilterPlanarToRGBA,
    ENCODING_RAW_RGBA,
    ENCODING_PLANAR_LZ4,
    ENCODING_PLANAR_DEFLATE,
    PLANAR_FLAG_OPAQUE,
    PLANAR_FLAG_GREEN_DECORRELATE,
    PREDICTOR_NONE,
    PREDICTOR_SUB_LEFT,
    PREDICTOR_UP_PREV_ROW
} from "../../main/resources/org/glavo/oruto/platform/web/client/raster.js";

function encodePacket({
    surfaceId = 1n,
    frameId = 2n,
    width = 640,
    height = 360,
    reset = false,
    copyRects = [],
    rects = []
}) {
    let size = 30 + copyRects.length * 24;
    for (const r of rects) {
        if (r.encoding === ENCODING_RAW_RGBA) {
            size += 21 + r.payload.length;
        } else {
            size += 21 + 5 + r.payload.length;
        }
    }
    const buf = new ArrayBuffer(size);
    const v = new DataView(buf);
    v.setUint8(0, 1);
    v.setBigUint64(1, surfaceId);
    v.setBigUint64(9, frameId);
    v.setUint32(17, width);
    v.setUint32(21, height);
    v.setUint8(25, reset ? 1 : 0);
    v.setUint16(26, copyRects.length);
    v.setUint16(28, rects.length);
    let off = 30;
    for (const cr of copyRects) {
        v.setInt32(off, cr.srcX);
        v.setInt32(off + 4, cr.srcY);
        v.setUint32(off + 8, cr.width);
        v.setUint32(off + 12, cr.height);
        v.setInt32(off + 16, cr.dstX);
        v.setInt32(off + 20, cr.dstY);
        off += 24;
    }
    for (const r of rects) {
        const entryPayloadLen = r.encoding === ENCODING_RAW_RGBA ? r.payload.length : 5 + r.payload.length;
        v.setUint32(off, r.x);
        v.setUint32(off + 4, r.y);
        v.setUint32(off + 8, r.w);
        v.setUint32(off + 12, r.h);
        v.setUint8(off + 16, r.encoding);
        v.setUint32(off + 17, entryPayloadLen);
        off += 21;
        if (r.encoding === ENCODING_RAW_RGBA) {
            new Uint8Array(buf, off, r.payload.length).set(r.payload);
            off += r.payload.length;
        } else {
            v.setUint8(off, r.planarFlags);
            v.setUint32(off + 1, r.uncompressedBytes);
            new Uint8Array(buf, off + 5, r.payload.length).set(r.payload);
            off += 5 + r.payload.length;
        }
    }
    return buf;
}

test("decodes unified Opcode 1 packet with RAW_RGBA and CopyRect", () => {
    const raw = new Uint8Array(4 * 4 * 4);
    for (let i = 0; i < raw.length; i++) raw[i] = i & 0xff;
    const pkt = decodeRasterPacket(encodePacket({
        surfaceId: 7n,
        frameId: 11n,
        width: 128,
        height: 96,
        reset: false,
        copyRects: [{srcX: 0, srcY: 16, width: 128, height: 80, dstX: 0, dstY: 0}],
        rects: [{x: 0, y: 80, w: 4, h: 4, encoding: ENCODING_RAW_RGBA, payload: raw}]
    }));
    assert.ok(pkt);
    assert.equal(pkt.surfaceId, 7);
    assert.equal(pkt.frameId, 11);
    assert.equal(pkt.width, 128);
    assert.equal(pkt.height, 96);
    assert.equal(pkt.reset, false);
    assert.deepEqual(pkt.copyRects, [{srcX: 0, srcY: 16, width: 128, height: 80, dstX: 0, dstY: 0}]);
    assert.equal(pkt.rects.length, 1);
    assert.equal(pkt.rects[0].encoding, ENCODING_RAW_RGBA);
    assert.deepEqual(pkt.rects[0].payload, raw);
});

test("decodes unified Opcode 1 batch with PLANAR_LZ4 and PLANAR_DEFLATE entries", () => {
    const flags = PLANAR_FLAG_OPAQUE | PLANAR_FLAG_GREEN_DECORRELATE | (PREDICTOR_SUB_LEFT << 2);
    const pkt = decodeRasterPacket(encodePacket({
        width: 64,
        height: 64,
        reset: true,
        rects: [
            {x: 0, y: 0, w: 4, h: 4, encoding: ENCODING_PLANAR_LZ4, planarFlags: flags, uncompressedBytes: 48, payload: [1, 2, 3]},
            {x: 32, y: 32, w: 4, h: 4, encoding: ENCODING_PLANAR_DEFLATE, planarFlags: 0, uncompressedBytes: 64, payload: [4, 5]}
        ]
    }));
    assert.ok(pkt);
    assert.equal(pkt.rects.length, 2);
    assert.equal(pkt.rects[0].encoding, ENCODING_PLANAR_LZ4);
    assert.equal(pkt.rects[0].planarFlags, flags);
    assert.equal(pkt.rects[0].uncompressedBytes, 48);
    assert.equal(pkt.rects[1].encoding, ENCODING_PLANAR_DEFLATE);
    assert.equal(pkt.rects[1].uncompressedBytes, 64);
});

test("decodeLZ4Block handles literals, overlapping matches, and rejects invalid streams", () => {
    // 5 literals "abcde", match offset=1, matchLen=4+3=7 => "abcdeeeeeeee" (12 bytes)
    const block = new Uint8Array([0x53, 97, 98, 99, 100, 101, 0x01, 0x00]);
    const out = new Uint8Array(12);
    assert.equal(decodeLZ4Block(block, out, 12), true);
    assert.equal(Buffer.from(out).toString("ascii"), "abcdeeeeeeee");

    // Zero offset rejected.
    assert.equal(decodeLZ4Block(new Uint8Array([0x10, 65, 0x00, 0x00]), new Uint8Array(8), 8), false);
    // Back-reference beyond dstPos rejected.
    assert.equal(decodeLZ4Block(new Uint8Array([0x10, 65, 0x02, 0x00]), new Uint8Array(8), 8), false);
    // Output overflow rejected.
    assert.equal(decodeLZ4Block(block, new Uint8Array(11), 11), false);
    // Short output rejected.
    assert.equal(decodeLZ4Block(block, new Uint8Array(13), 13), false);
    // Truncated extended literal length rejected.
    assert.equal(decodeLZ4Block(new Uint8Array([0xf0, 0xff]), new Uint8Array(512), 512), false);
    // Truncated offset rejected.
    assert.equal(decodeLZ4Block(new Uint8Array([0x10, 65, 0x01]), new Uint8Array(8), 8), false);
});

test("unfilterPlanarToRGBA reverses all predictors and green decorrelation", () => {
    // 2x2 translucent pixels: (10,20,30,100), (12,25,35,200), (50,40,30,255), (55,45,35,128)
    const expected = new Uint8Array([
        10, 20, 30, 100,  12, 25, 35, 200,
        50, 40, 30, 255,  55, 45, 35, 128
    ]);
    for (const opaque of [false, true]) {
        const rgba = Uint8Array.from(expected);
        if (opaque) {
            for (let i = 3; i < rgba.length; i += 4) rgba[i] = 255;
        }
        for (const greenDec of [false, true]) {
            for (const predictor of [PREDICTOR_NONE, PREDICTOR_SUB_LEFT, PREDICTOR_UP_PREV_ROW]) {
                const planeCount = opaque ? 3 : 4;
                const px = 4;
                const planar = new Uint8Array(px * planeCount);
                const c = (p, i) => {
                    const r = rgba[i * 4], g = rgba[i * 4 + 1], b = rgba[i * 4 + 2], a = rgba[i * 4 + 3];
                    if (p === 0) return greenDec ? g : r;
                    if (p === 1) return greenDec ? (r - g) & 0xff : g;
                    if (p === 2) return greenDec ? (b - g) & 0xff : b;
                    return a;
                };
                for (let p = 0; p < planeCount; p++) {
                    for (let y = 0; y < 2; y++) {
                        for (let x = 0; x < 2; x++) {
                            const i = y * 2 + x;
                            const cur = c(p, i);
                            let val = cur;
                            if (predictor === PREDICTOR_SUB_LEFT && x > 0) val = (cur - c(p, i - 1)) & 0xff;
                            else if (predictor === PREDICTOR_UP_PREV_ROW && y > 0) val = (cur - c(p, i - 2)) & 0xff;
                            planar[p * px + i] = val;
                        }
                    }
                }
                const flags = (opaque ? PLANAR_FLAG_OPAQUE : 0)
                    | (greenDec ? PLANAR_FLAG_GREEN_DECORRELATE : 0)
                    | (predictor << 2);
                const out = new Uint8Array(16);
                assert.equal(unfilterPlanarToRGBA(planar, 2, 2, flags, out), true);
                assert.deepEqual(out, rgba);
            }
        }
    }
});

test("rejects malformed unified Opcode 1 packets", () => {
    assert.equal(decodeRasterPacket(new ArrayBuffer(0)), null);
    assert.equal(decodeRasterPacket(new ArrayBuffer(29)), null);
    // Legacy Opcode 3 is retired.
    const legacy = new ArrayBuffer(48);
    new DataView(legacy).setUint8(0, 3);
    assert.equal(decodeRasterPacket(legacy), null);
    // Empty frame (0 copy, 0 rect).
    assert.equal(decodeRasterPacket(encodePacket({copyRects: [], rects: []})), null);
    // Out-of-bounds CopyRect.
    assert.equal(decodeRasterPacket(encodePacket({
        width: 64, height: 64,
        copyRects: [{srcX: 32, srcY: 0, width: 40, height: 10, dstX: 0, dstY: 0}]
    })), null);
    // Negative CopyRect coordinate.
    assert.equal(decodeRasterPacket(encodePacket({
        width: 64, height: 64,
        copyRects: [{srcX: -1, srcY: 0, width: 10, height: 10, dstX: 0, dstY: 0}]
    })), null);
    // Out-of-bounds dirty rect.
    assert.equal(decodeRasterPacket(encodePacket({
        width: 64, height: 64,
        rects: [{x: 62, y: 0, w: 4, h: 1, encoding: ENCODING_RAW_RGBA, payload: new Uint8Array(16)}]
    })), null);
    // Wrong RAW_RGBA byte length.
    assert.equal(decodeRasterPacket(encodePacket({
        width: 64, height: 64,
        rects: [{x: 0, y: 0, w: 4, h: 1, encoding: ENCODING_RAW_RGBA, payload: new Uint8Array(12)}]
    })), null);
    // Unknown encoding.
    assert.equal(decodeRasterPacket(encodePacket({
        width: 64, height: 64,
        rects: [{x: 0, y: 0, w: 4, h: 1, encoding: 9, planarFlags: 0, uncompressedBytes: 16, payload: [1]}]
    })), null);
    // Invalid planar uncompressedBytes mismatch.
    assert.equal(decodeRasterPacket(encodePacket({
        width: 64, height: 64,
        rects: [{x: 0, y: 0, w: 4, h: 1, encoding: ENCODING_PLANAR_LZ4, planarFlags: 0, uncompressedBytes: 12, payload: [1]}]
    })), null);
    // Invalid predictor == 3.
    assert.equal(decodeRasterPacket(encodePacket({
        width: 64, height: 64,
        rects: [{x: 0, y: 0, w: 4, h: 1, encoding: ENCODING_PLANAR_LZ4, planarFlags: 0x0c, uncompressedBytes: 16, payload: [1]}]
    })), null);
    // Trailing garbage byte.
    const valid = encodePacket({
        width: 64, height: 64,
        rects: [{x: 0, y: 0, w: 2, h: 2, encoding: ENCODING_RAW_RGBA, payload: new Uint8Array(16)}]
    });
    const trailing = new ArrayBuffer(valid.byteLength + 1);
    new Uint8Array(trailing).set(new Uint8Array(valid));
    assert.equal(decodeRasterPacket(trailing), null);
    // Truncated packet.
    assert.equal(decodeRasterPacket(valid.slice(0, valid.byteLength - 1)), null);
});
