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

test("WebGL2 decodes programmable opcodes 18..33 including PCF samplers, instancing, depth-only pass, and cleanup", async t => {
    const calls = [];
    const gl = {
        RGBA8: 1, RGBA: 2, UNSIGNED_BYTE: 3, RED: 4, R8: 5, HALF_FLOAT: 6, RGBA16F: 7,
        DEPTH_COMPONENT32F: 8, DEPTH_COMPONENT: 9, FLOAT: 10, RGB10_A2: 11, UNSIGNED_INT_2_10_10_10_REV: 12,
        SRGB8_ALPHA8: 13, UNSIGNED_INT: 14, INT: 15,
        ARRAY_BUFFER: 20, ELEMENT_ARRAY_BUFFER: 21, UNIFORM_BUFFER: 22, STREAM_DRAW: 23, DYNAMIC_DRAW: 24,
        TEXTURE_2D: 30, TEXTURE0: 31, TEXTURE_BASE_LEVEL: 32, TEXTURE_MAX_LEVEL: 33,
        TEXTURE_MIN_FILTER: 34, TEXTURE_MAG_FILTER: 35, TEXTURE_WRAP_S: 36, TEXTURE_WRAP_T: 37, TEXTURE_WRAP_R: 38,
        TEXTURE_COMPARE_MODE: 39, TEXTURE_COMPARE_FUNC: 40, COMPARE_REF_TO_TEXTURE: 41,
        NEAREST: 50, LINEAR: 51, CLAMP_TO_EDGE: 52, REPEAT: 53, MIRRORED_REPEAT: 54,
        ALWAYS: 60, LESS: 61, LEQUAL: 62, GREATER: 63, GEQUAL: 64,
        FRAMEBUFFER: 70, COLOR_ATTACHMENT0: 71, DEPTH_ATTACHMENT: 72, NONE: 0,
        COLOR: 80, DEPTH: 81,
        SCISSOR_TEST: 90, BLEND: 91, DEPTH_TEST: 92, CULL_FACE: 93, BACK: 94, FRONT: 95, CW: 96, CCW: 97,
        TRIANGLES: 100, LINES: 101,
        ONE: 110, ZERO: 111, ONE_MINUS_SRC_ALPHA: 112, ONE_MINUS_DST_ALPHA: 113, DST_ALPHA: 114,
        SRC_ALPHA: 115, ONE_MINUS_SRC_COLOR: 116,
        VERTEX_SHADER: 120, FRAGMENT_SHADER: 121, COMPILE_STATUS: 122, LINK_STATUS: 123, INVALID_INDEX: 0xffffffff,
        UNPACK_ALIGNMENT: 130,
        TIMEOUT_EXPIRED: 1, CONDITION_SATISFIED: 2, ALREADY_SIGNALED: 3, WAIT_FAILED: 4, SYNC_GPU_COMMANDS_COMPLETE: 5,
        getExtension() { return null; },
        disable() {}, enable() {}, pixelStorei() {},
        createVertexArray: () => ({}), bindVertexArray() {}, deleteVertexArray() {},
        createFramebuffer: () => ({}), bindFramebuffer() {}, deleteFramebuffer() {}, framebufferTexture2D() {},
        createBuffer: () => ({id: calls.length}), bindBuffer() {}, bufferData() {}, deleteBuffer() {},
        bindBufferBase() {},
        bindBufferRange(target, slot, _buf, off, size) { calls.push(["bindBufferRange", target, slot, off, size]); },
        createTexture: () => ({}), deleteTexture() {}, activeTexture() {}, bindTexture() {},
        texParameteri() {}, texImage2D() {},
        createSampler: () => ({sampler: true}), deleteSampler() {},
        samplerParameteri(_s, p, v) { calls.push(["samplerParam", p, v]); },
        bindSampler(u, s) { calls.push(["bindSampler", u, !!s]); },
        createShader: () => ({}), shaderSource() {}, compileShader() {}, deleteShader() {},
        getShaderParameter: () => true,
        createProgram: () => ({}), attachShader() {}, linkProgram() {}, deleteProgram() {},
        getProgramParameter: () => true,
        useProgram() {},
        getUniformBlockIndex: (_p, name) => name === "FrameUniforms" ? 0 : 0xffffffff,
        uniformBlockBinding() {},
        getUniformLocation: () => null,
        uniform1i() {},
        drawBuffers(arr) { calls.push(["drawBuffers", arr]); },
        readBuffer(buf) { calls.push(["readBuffer", buf]); },
        viewport() {}, scissor() {}, frontFace() {}, blendFuncSeparate() {},
        depthFunc() {}, depthMask() {}, cullFace() {},
        clearBufferfv(b, i, v) { calls.push(["clearBufferfv", b, i, v]); },
        enableVertexAttribArray() {},
        vertexAttribPointer(loc, size, _type, _norm, stride, offset) { calls.push(["attrib", loc, size, stride, offset]); },
        vertexAttribIPointer() {},
        vertexAttribDivisor(loc, div) { calls.push(["divisor", loc, div]); },
        drawArraysInstanced(...a) { calls.push(["drawArraysInstanced", a]); },
        drawElementsInstanced(...a) { calls.push(["drawElementsInstanced", a]); },
        fenceSync: () => ({}), flush() {}, clientWaitSync: () => 2, deleteSync() {}
    };
    const canvas = {width: 64, height: 64, getContext: () => gl};
    globalThis.requestAnimationFrame = fn => { queueMicrotask(fn); return fn; };
    globalThis.cancelAnimationFrame = () => {};
    t.after(() => {
        delete globalThis.requestAnimationFrame;
        delete globalThis.cancelAnimationFrame;
    });

    const renderer = new WebGl2Renderer(canvas, {entryNames: []});
    const bytes = Buffer.alloc(4096);
    let at = 21, count = 0;
    const op = n => { bytes[at++] = n; count++; };
    const u8 = n => { bytes[at++] = n & 0xff; };
    const u32 = n => { at = bytes.writeUInt32BE(n >>> 0, at); };
    const i32 = n => { at = bytes.writeInt32BE(n, at); };
    const u64 = n => { u32(Math.floor(n / 0x100000000)); u32(n % 0x100000000); };
    const f32 = n => { at = bytes.writeFloatBE(n, at); };
    const utf8 = s => {
        const b = Buffer.from(s, "utf8");
        u32(b.length);
        b.copy(bytes, at);
        at += b.length;
    };

    op(1); u32(1); u32(256); u32(1);
    op(1); u32(2); u32(256); u32(4);
    op(1); u32(3); u32(64); u32(2);
    op(1); u32(4); u32(512); u32(8);
    op(4); u32(5); u32(64); u32(64); u8(0); u32(3);
    op(4); u32(6); u32(64); u32(64); u8(4); u32(17);
    op(18); u32(7); u8(1); u8(1); u8(0); u8(0); u8(0); u8(0); u8(2); f32(1.0);
    op(20); u32(8); u32(1); u32(0); u32(3); u8(1); utf8("FrameUniforms");
    op(22); u32(9); u32(8); u32(1); u32(0); u8(0); u32(4); u64(0); u64(64);
    op(24); u32(10); utf8("k1"); utf8("main"); utf8("#version 300 es\nvoid main(){}");
    u8(1); utf8("main"); utf8("#version 300 es\nvoid main(){}");
    u32(2);
    u32(16); u8(0); u32(1); u32(0); u32(0); u8(3); utf8("POSITION"); u32(0);
    u32(16); u8(1); u32(1); u32(1); u32(0); u8(3); utf8("TEXCOORD"); u32(1);
    u32(1); u32(8);
    u8(0); u8(1); u8(1); u8(1); u8(1);
    u32(1); u8(0); u8(4); u8(0);
    op(24); u32(11); utf8("k2"); utf8("main"); utf8("#version 300 es\nvoid main(){}");
    u8(0);
    u32(1);
    u32(16); u8(0); u32(1); u32(0); u32(0); u8(3); utf8("POSITION"); u32(0);
    u32(0);
    u8(0); u8(2); u8(1); u8(1); u8(2);
    u32(0); u8(4); u8(1);
    // Depth-only pass
    op(26); u32(0); u8(1); u32(6); u8(0); u8(0); f32(1.0); u32(0); u32(0); u32(64); u32(64);
    op(27); u32(11);
    op(29); u32(0); u32(1); u64(0);
    op(31); u32(3); u32(1); u32(0); u32(0);
    op(33);
    // Color + depth instanced pass with dynamic UBO offset 256
    op(26); u32(1); u32(5); u8(0); u8(0); f32(0); f32(0); f32(0); f32(1);
    u8(1); u32(6); u8(1); u8(0); f32(1.0); u32(0); u32(0); u32(64); u32(64);
    op(27); u32(10);
    op(28); u32(0); u32(9); u32(1); u32(256);
    op(29); u32(0); u32(1); u64(0);
    op(29); u32(1); u32(2); u64(16);
    op(30); u32(3); u64(4);
    op(32); u32(6); u32(4); u32(0); i32(2); u32(1);
    op(33);
    op(25); u32(10); op(25); u32(11); op(23); u32(9); op(21); u32(8); op(19); u32(7);
    bytes[0] = 2;
    bytes.writeUInt32BE(count, 17);

    await renderer.batch(new DataView(bytes.buffer, bytes.byteOffset, at));

    assert.ok(calls.some(c => c[0] === "samplerParam" && c[1] === gl.TEXTURE_COMPARE_MODE && c[2] === gl.COMPARE_REF_TO_TEXTURE));
    assert.ok(calls.some(c => c[0] === "drawBuffers" && c[1].length === 1 && c[1][0] === gl.NONE));
    assert.ok(calls.some(c => c[0] === "bindBufferRange" && c[2] === 0 && c[3] === 256 && c[4] === 64));
    assert.ok(calls.some(c => c[0] === "divisor" && c[1] === 1 && c[2] === 1));
    assert.ok(calls.some(c => c[0] === "drawElementsInstanced" && c[1][1] === 6 && c[1][4] === 4));
    assert.equal(renderer.samplersById.size, 0);
    assert.equal(renderer.bindGroupLayouts.size, 0);
    assert.equal(renderer.bindGroups.size, 0);
    assert.equal(renderer.renderPipelines.size, 0);
    renderer.close();
});

test("WebGL2 ignores opcode 41 memoryBarrier and rejects compute opcodes 34..40", async t => {
    const gl = {
        RGBA8: 1, RGBA: 2, UNSIGNED_BYTE: 3,
        UNIFORM_BUFFER: 22, DYNAMIC_DRAW: 24,
        TEXTURE_2D: 30, TEXTURE0: 31, TEXTURE_MIN_FILTER: 34, TEXTURE_MAG_FILTER: 35,
        TEXTURE_WRAP_S: 36, TEXTURE_WRAP_T: 37, NEAREST: 50, LINEAR: 51, CLAMP_TO_EDGE: 52,
        SCISSOR_TEST: 90, BLEND: 91, DEPTH_TEST: 92, CULL_FACE: 93, UNPACK_ALIGNMENT: 130,
        TIMEOUT_EXPIRED: 1, CONDITION_SATISFIED: 2, ALREADY_SIGNALED: 3, WAIT_FAILED: 4, SYNC_GPU_COMMANDS_COMPLETE: 5,
        getExtension() { return null; },
        disable() {}, enable() {}, pixelStorei() {},
        createVertexArray: () => ({}), bindVertexArray() {}, deleteVertexArray() {},
        createFramebuffer: () => ({}), deleteFramebuffer() {},
        createBuffer: () => ({}), bindBuffer() {}, bufferData() {}, deleteBuffer() {},
        bindBufferBase() {},
        createTexture: () => ({}), deleteTexture() {}, activeTexture() {}, bindTexture() {},
        texParameteri() {}, texImage2D() {},
        createSampler: () => ({}), deleteSampler() {}, samplerParameteri() {},
        fenceSync: () => ({}), flush() {}, clientWaitSync: () => 2, deleteSync() {}
    };
    const canvas = {width: 64, height: 64, getContext: () => gl};
    globalThis.requestAnimationFrame = fn => { queueMicrotask(fn); return fn; };
    globalThis.cancelAnimationFrame = () => {};
    t.after(() => {
        delete globalThis.requestAnimationFrame;
        delete globalThis.cancelAnimationFrame;
    });

    const renderer = new WebGl2Renderer(canvas, {entryNames: []});

    // Opcode 41 (memoryBarrier) consumes its 1-byte scope ordinal as a no-op.
    const barrierPacket = Buffer.alloc(23);
    barrierPacket[0] = 2;
    barrierPacket.writeUInt32BE(1, 17);
    barrierPacket[21] = 41;
    barrierPacket[22] = 5;
    await renderer.batch(new DataView(barrierPacket.buffer, barrierPacket.byteOffset, barrierPacket.length));

    // Opcodes 34..40 must throw an explicit error on WebGL2.
    for (const op of [34, 35, 36, 37, 38, 39, 40]) {
        const packet = Buffer.alloc(22);
        packet[0] = 2;
        packet.writeUInt32BE(1, 17);
        packet[21] = op;
        assert.throws(
            () => renderer.batch(new DataView(packet.buffer, packet.byteOffset, packet.length)),
            /Compute commands are not supported on WebGL2/
        );
    }

    renderer.close();
});
