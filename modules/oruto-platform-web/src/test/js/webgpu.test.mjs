// Run with node --test modules/oruto-platform-web/src/test/js/webgpu.test.mjs.
import assert from "node:assert/strict";
import test from "node:test";
import {WebGpuRenderer} from "../../main/resources/org/glavo/oruto/platform/web/client/webgpu.js";

globalThis.GPUTextureUsage = {RENDER_ATTACHMENT: 1, TEXTURE_BINDING: 2, COPY_SRC: 4, COPY_DST: 8, STORAGE_BINDING: 16};
globalThis.GPUBufferUsage = {VERTEX: 1, UNIFORM: 2, COPY_DST: 4, INDEX: 16, STORAGE: 128};
globalThis.GPUShaderStage = {VERTEX: 1, FRAGMENT: 2, COMPUTE: 4};

const extent = [1236, 2640];

// Record allocation lifetimes and reject read/write hazards in the actual client decoder.
function fixture() {
    const live = new Set(), buffers = new Set(), bound = [];
    let attachment, offset;
    const stats = {copies: 0, screenReads: 0, snapshots: 0, groups: 0, draws: 0};
    function texture({size, usage, format}) {
        const image = {
            width: size[0], height: size[1], usage, format,
            createView: (options = {}) => ({image, format: options.format ?? format}),
            destroy: () => live.delete(image)
        };
        live.add(image);
        return image;
    }
    const commands = {
        beginRenderPass({colorAttachments}) {
            assert.equal(attachment, undefined);
            attachment = colorAttachments[0].view.image;
            return {
                setViewport() {}, setScissorRect() {}, setPipeline() {}, setVertexBuffer() {},
                draw() { stats.draws++; },
                setBindGroup(_, group, offsets) {
                    assert.deepEqual(offsets, [offset]);
                    offset += device.limits.minUniformBufferOffsetAlignment;
                    assert.ok(buffers.has(group.entries[0].resource.buffer));
                    bound.push(group);
                    for (const {resource} of group.entries.slice(1, 4)) {
                        assert.ok(live.has(resource.image));
                        assert.notEqual(resource.image, attachment);
                        assert.ok(resource.image.usage & GPUTextureUsage.TEXTURE_BINDING);
                        if (resource.image === context.image) {
                            assert.equal(resource.format, "rgba8unorm-srgb");
                            stats.screenReads++;
                        }
                    }
                },
                end() { attachment = undefined; }
            };
        },
        copyTextureToTexture(source, destination) {
            assert.equal(attachment, undefined);
            assert.notEqual(source.texture, destination.texture);
            stats.copies++;
        },
        finish() { assert.equal(attachment, undefined); }
    };
    const device = {
        limits: {minUniformBufferOffsetAlignment: 256},
        createShaderModule() {}, createBindGroupLayout() {}, createPipelineLayout() {},
        createSampler: ({magFilter}) => magFilter,
        createRenderPipeline() {},
        createBindGroup(group) { stats.groups++; return group; },
        createCommandEncoder() { offset = 0; return commands; },
        createBuffer({size}) {
            const buffer = {size, destroy: () => buffers.delete(buffer)};
            buffers.add(buffer);
            return buffer;
        },
        createTexture(spec) {
            if (spec.usage === (GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST)) stats.snapshots++;
            return texture(spec);
        },
        queue: {writeBuffer() {}, writeTexture() {}, submit() {}, async onSubmittedWorkDone() {}}
    };
    const context = {
        configure(spec) { this.image = texture({...spec, size: extent}); },
        getCurrentTexture() { return this.image; },
        unconfigure() { this.image.destroy(); }
    };
    const renderer = new WebGpuRenderer({device, preferredFormat: "rgba8unorm"},
        {getContext: () => context}, {entryNames: []});
    return {renderer, stats, live, buffers, bound};
}

// Encode operations in the same order and byte layout as the Java browser transport.
function packet(encode) {
    const bytes = Buffer.alloc(8192);
    let at = 21, count = 0;
    const op = n => { bytes[at++] = n; count++; };
    const word = n => { at = bytes.writeUInt32BE(n, at); };
    const begin = id => {
        op(7); word(id); at += 17;
        word(0); word(0); word(id ? 256 : extent[0]); word(id ? 256 : extent[1]);
    };
    const draw = (id, {auxiliary = 0, filter = 0, filter1 = 0, feedback = false} = {}) => {
        op(9); bytes[at++] = 5; bytes[at++] = feedback ? 10 : 0;
        word(1); word(0); word(1); word(id); bytes[at++] = filter; word(auxiliary); bytes[at++] = filter1;
        if (feedback) bytes.writeFloatBE(1, at + 8);
        at += 16;
    };
    const texture = id => { op(4); word(id); word(256); word(256); at++; word(2); };
    const release = id => { op(6); word(id); };
    const setup = () => { op(1); word(1); word(64); word(1); texture(2); };
    encode({setup, texture, release, begin, draw, end: () => op(10)});
    op(11); at += 8; word(extent[0]); word(extent[1]);
    bytes[0] = 2;
    bytes.writeUInt32BE(count, 17);
    return new DataView(bytes.buffer, bytes.byteOffset, at);
}

// Reproduce the canvas -> clip layer -> canvas pattern of the Review clip dialog.
function clipPacket(feedback) {
    return packet(({setup, begin, draw, end}) => {
        setup();
        begin(0); end();
        for (let i = 0; i < 14; i++) {
            begin(2); draw(feedback ? 2 : 0xffffffff, {feedback}); end();
            begin(0); draw(2, {feedback}); end();
        }
    });
}

test("clip layers sample the canvas without full-screen snapshots", async () => {
    const {renderer, stats, live, bound} = fixture();
    await renderer.batch(clipPacket(false));
    assert.deepEqual(stats, {copies: 0, screenReads: 14, snapshots: 0, groups: 2, draws: 28});
    assert.equal(bound.length, 28);
    renderer.close();
    assert.equal(live.size, 0);
});

test("feedback is copied once per draw and reuses storage by extent and format", async () => {
    const {renderer, stats, live} = fixture();
    await renderer.batch(clipPacket(true));
    assert.deepEqual(stats, {copies: 28, screenReads: 0, snapshots: 2, groups: 28, draws: 28});
    assert.equal(live.size, 3);
    renderer.close();
    assert.equal(live.size, 0);
});

test("sampling the current attachment bypasses cached bindings", async () => {
    const {renderer, stats, bound, live} = fixture();
    await renderer.batch(packet(({setup, begin, draw, end}) => {
        setup();
        begin(0); draw(2); end();
        begin(2); draw(2); end();
        begin(0); draw(2); end();
    }));
    assert.deepEqual(stats, {copies: 1, screenReads: 0, snapshots: 1, groups: 2, draws: 3});
    assert.equal(bound[0], bound[2]);
    assert.ok(!live.has(bound[1].entries[1].resource.image));
    renderer.close();
    assert.equal(live.size, 0);
});

test("binding reuse distinguishes both samplers and recycled texture handles", async () => {
    const {renderer, stats, live, bound} = fixture();
    await renderer.batch(packet(({setup, texture, release, begin, draw, end}) => {
        setup();
        texture(3);
        begin(0);
        draw(2, {auxiliary: 3});
        draw(2, {auxiliary: 3, filter: 1});
        draw(2, {auxiliary: 3, filter1: 1});
        draw(3, {auxiliary: 2});
        draw(2, {auxiliary: 3});
        end();
        release(3);
        texture(3);
        begin(0);
        draw(2, {auxiliary: 3});
        draw(3, {auxiliary: 2});
        end();
    }));
    assert.equal(stats.groups, 6);
    assert.equal(bound[0], bound[4]);
    assert.deepEqual(bound.slice(0, 3).map(group => group.entries.slice(4).map(entry => entry.resource)),
        [["nearest", "nearest"], ["linear", "nearest"], ["nearest", "linear"]]);
    const oldView = bound[0].entries[2].resource, newView = bound[5].entries[2].resource;
    assert.equal(bound[3].entries[1].resource, oldView);
    assert.equal(bound[6].entries[1].resource, newView);
    assert.ok(!live.has(oldView.image) && live.has(newView.image));
    renderer.close();
    assert.equal(live.size, 0);
});

test("batches bind the current uniform buffer after growth", async () => {
    const {renderer, stats, bound, buffers} = fixture();
    await renderer.batch(packet(({setup, begin, draw, end}) => {
        setup();
        begin(0); draw(2); end();
    }));
    const first = bound[0].entries[0].resource.buffer;
    await renderer.batch(packet(({begin, draw, end}) => {
        begin(0);
        for (let i = 0; i < 8; i++) draw(2);
        end();
    }));
    assert.equal(stats.groups, 2);
    assert.equal(bound.length, 9);
    assert.ok(!buffers.has(first));
    assert.notEqual(bound[1].entries[0].resource.buffer, first);
    renderer.close();
    assert.equal(buffers.size, 0);
});

test("opcode 17 negotiates Display P3, extended rgba16float HDR, fallback, and SDR demotion", async () => {
    const configs = [];
    let rejectHdr = false;
    const context = {
        configure(spec) {
            if (rejectHdr && spec.format === "rgba16float") {
                throw new TypeError("toneMapping unsupported");
            }
            configs.push(spec);
            this.image = {
                width: extent[0], height: extent[1], usage: spec.usage, format: spec.format,
                createView: (options = {}) => ({image: this.image, format: options.format ?? spec.format}),
                destroy() {}
            };
        },
        getCurrentTexture() { return this.image; },
        unconfigure() {}
    };
    const views = [];
    const device = {
        limits: {minUniformBufferOffsetAlignment: 256},
        createShaderModule() {}, createBindGroupLayout() {}, createPipelineLayout() {},
        createSampler: ({magFilter}) => magFilter,
        createRenderPipeline(desc) { views.push(desc.fragment.targets[0].format); },
        createBindGroup(group) { return group; },
        createCommandEncoder() {
            return {
                beginRenderPass({colorAttachments}) {
                    views.push("pass:" + colorAttachments[0].view.format);
                    return {setViewport() {}, setScissorRect() {}, setPipeline() {}, setVertexBuffer() {},
                        setBindGroup() {}, draw() {}, end() {}};
                },
                copyTextureToTexture() {}, finish() {}
            };
        },
        createBuffer({size}) { return {size, destroy() {}}; },
        createTexture(spec) {
            return {width: spec.size[0], height: spec.size[1], usage: spec.usage, format: spec.format,
                createView: (options = {}) => ({format: options.format ?? spec.format}), destroy() {}};
        },
        queue: {writeBuffer() {}, writeTexture() {}, submit() {}, async onSubmittedWorkDone() {}}
    };
    const renderer = new WebGpuRenderer({device, preferredFormat: "bgra8unorm"},
        {getContext: () => context}, {entryNames: ["vs", "ps"]});
    assert.equal(configs.at(-1).colorSpace, "srgb");

    const modePacket = (mode, drawBackbuffer = false) => {
        const bytes = Buffer.alloc(128);
        let at = 21, count = 0;
        bytes[at++] = 17; bytes[at++] = mode; count++;
        if (drawBackbuffer) {
            bytes[at++] = 7; bytes.writeUInt32BE(0, at); at += 4; at += 17;
            bytes.writeUInt32BE(0, at); at += 4; bytes.writeUInt32BE(0, at); at += 4;
            bytes.writeUInt32BE(extent[0], at); at += 4; bytes.writeUInt32BE(extent[1], at); at += 4;
            count++;
            bytes[at++] = 10; count++;
        }
        bytes[0] = 2;
        bytes.writeUInt32BE(count, 17);
        return new DataView(bytes.buffer, bytes.byteOffset, at);
    };

    await renderer.batch(modePacket(1));
    assert.equal(configs.at(-1).colorSpace, "display-p3");
    assert.equal(configs.at(-1).format, "bgra8unorm");

    await renderer.batch(modePacket(2, true));
    assert.equal(configs.at(-1).format, "rgba16float");
    assert.deepEqual(configs.at(-1).toneMapping, {mode: "extended"});
    assert.equal(views.at(-1), "pass:rgba16float");

    rejectHdr = true;
    await renderer.batch(modePacket(2));
    assert.equal(configs.at(-1).colorSpace, "display-p3");
    assert.equal(configs.at(-1).format, "bgra8unorm");

    await renderer.batch(modePacket(0));
    assert.equal(configs.at(-1).colorSpace, "srgb");
    assert.equal(configs.at(-1).format, "bgra8unorm");
    renderer.close();
});

test("opcodes 18..33 encode programmable pipelines, bind groups, depth-only passes, and cleanup", async () => {
    const log = [];
    const createdPipelines = [];
    const createdSamplers = [];
    const context = {
        configure(spec) {
            this.image = {
                width: 64, height: 64, usage: spec.usage, format: spec.format,
                createView: (options = {}) => ({image: this.image, format: options.format ?? spec.format}),
                destroy() {}
            };
        },
        getCurrentTexture() { return this.image; },
        unconfigure() {}
    };
    const device = {
        limits: {minUniformBufferOffsetAlignment: 256},
        createShaderModule(desc) { return desc; },
        createBindGroupLayout(desc) { return desc; },
        createPipelineLayout(desc) { return desc; },
        createSampler(desc) { createdSamplers.push(desc); return desc; },
        createRenderPipeline(desc) { createdPipelines.push(desc); return desc; },
        createBindGroup(desc) { return desc; },
        createCommandEncoder() {
            return {
                beginRenderPass(desc) {
                    log.push(["begin", desc.colorAttachments.length, !!desc.depthStencilAttachment]);
                    return {
                        setViewport() {},
                        setScissorRect(...r) { log.push(["scissor", r]); },
                        setPipeline(p) { log.push(["pipeline", !!p.fragment]); },
                        setBindGroup(idx, _g, dyn) { log.push(["bindGroup", idx, dyn]); },
                        setVertexBuffer(slot, _b, off) { log.push(["vb", slot, off]); },
                        setIndexBuffer(_b, fmt, off) { log.push(["ib", fmt, off]); },
                        draw(...a) { log.push(["draw", a]); },
                        drawIndexed(...a) { log.push(["drawIndexed", a]); },
                        end() { log.push(["end"]); }
                    };
                },
                copyTextureToTexture() {}, finish() {}
            };
        },
        createBuffer({size}) { return {size, destroy() {}}; },
        createTexture(spec) {
            return {width: spec.size[0], height: spec.size[1], usage: spec.usage, format: spec.format,
                createView: (options = {}) => ({format: options.format ?? spec.format}), destroy() {}};
        },
        queue: {writeBuffer() {}, writeTexture() {}, submit() {}, async onSubmittedWorkDone() {}}
    };
    const renderer = new WebGpuRenderer({device, preferredFormat: "rgba8unorm"},
        {getContext: () => context}, {entryNames: ["vs", "ps"]});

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

    // Resources: buf 1 (vb), buf 2 (inst), buf 3 (ib), buf 4 (ubo), tex 5 (color), tex 6 (depth)
    op(1); u32(1); u32(256); u32(1);
    op(1); u32(2); u32(256); u32(4);
    op(1); u32(3); u32(64); u32(2);
    op(1); u32(4); u32(512); u32(8);
    op(4); u32(5); u32(64); u32(64); u8(0); u32(3);
    op(4); u32(6); u32(64); u32(64); u8(4); u32(17);

    // Opcode 18: regular sampler 7 + PCF comparison sampler 8
    op(18); u32(7); u8(1); u8(1); u8(1); u8(1); u8(1); u8(1); u8(255); f32(1.0);
    op(18); u32(8); u8(1); u8(1); u8(0); u8(0); u8(0); u8(0); u8(2); f32(1.0);

    // Opcode 20: bind group layout 9
    op(20); u32(9); u32(2);
    u32(0); u32(3); u8(1); utf8("FrameUniforms");
    u32(1); u32(2); u8(7); utf8("shadowSampler");

    // Opcode 22: bind group 10
    op(22); u32(10); u32(9); u32(2);
    u32(0); u8(0); u32(4); u64(0); u64(64);
    u32(1); u8(2); u32(8);

    // Opcode 24: color+depth instanced pipeline 11
    op(24); u32(11); utf8("k1"); utf8("vs_main"); utf8("@vertex fn vs_main() {}");
    u8(1); utf8("fs_main"); utf8("@fragment fn fs_main() {}");
    u32(2);
    u32(16); u8(0); u32(1); u32(0); u32(0); u8(3); utf8("POSITION"); u32(0);
    u32(16); u8(1); u32(1); u32(1); u32(0); u8(3); utf8("TEXCOORD"); u32(1);
    u32(1); u32(9);
    u8(0); u8(1); u8(1); u8(1); u8(1);
    u32(1); u8(0); u8(4); u8(0);

    // Opcode 24: depth-only pipeline 12
    op(24); u32(12); utf8("k2"); utf8("vs_main"); utf8("@vertex fn vs_main() {}");
    u8(0);
    u32(1);
    u32(16); u8(0); u32(1); u32(0); u32(0); u8(3); utf8("POSITION"); u32(0);
    u32(0);
    u8(0); u8(2); u8(1); u8(1); u8(2);
    u32(0); u8(4); u8(1);

    // Opcode 26..33: depth-only pass
    op(26); u32(0); u8(1); u32(6); u8(0); u8(0); f32(1.0); u32(0); u32(0); u32(64); u32(64);
    op(27); u32(12);
    op(29); u32(0); u32(1); u64(0);
    op(8); i32(4); i32(4); i32(32); i32(32);
    op(31); u32(3); u32(1); u32(0); u32(0);
    op(33);

    // Opcode 26..33: color + depth instanced pass
    op(26); u32(1); u32(5); u8(0); u8(0); f32(0); f32(0); f32(0); f32(1);
    u8(1); u32(6); u8(1); u8(0); f32(1.0); u32(0); u32(0); u32(64); u32(64);
    op(27); u32(11);
    op(28); u32(0); u32(10); u32(1); u32(256);
    op(29); u32(0); u32(1); u64(0);
    op(29); u32(1); u32(2); u64(16);
    op(30); u32(3); u64(4);
    op(32); u32(6); u32(4); u32(0); i32(2); u32(1);
    op(33);

    // Close opcodes 25, 23, 21, 19
    op(25); u32(11);
    op(25); u32(12);
    op(23); u32(10);
    op(21); u32(9);
    op(19); u32(7);
    op(19); u32(8);

    bytes[0] = 2;
    bytes.writeUInt32BE(count, 17);
    await renderer.batch(new DataView(bytes.buffer, bytes.byteOffset, at));

    assert.equal(createdSamplers.length, 4); // 2 default + 2 programmable
    assert.equal(createdSamplers[2].compare, undefined);
    assert.equal(createdSamplers[2].addressModeU, "repeat");
    assert.equal(createdSamplers[3].compare, "less-equal");
    assert.equal(createdPipelines.length, 2);
    assert.equal(createdPipelines[0].vertex.buffers[1].stepMode, "instance");
    assert.equal(createdPipelines[0].fragment.targets[0].format, "rgba8unorm-srgb");
    assert.equal(createdPipelines[1].fragment, undefined);
    assert.equal(createdPipelines[1].depthStencil.format, "depth32float");
    assert.deepEqual(log.filter(([k]) => k === "begin" || k === "bindGroup" || k === "draw" || k === "drawIndexed" || k === "end"), [
        ["begin", 0, true],
        ["draw", [3, 1, 0, 0]],
        ["end"],
        ["begin", 1, true],
        ["bindGroup", 0, [256]],
        ["drawIndexed", [6, 4, 0, 2, 1]],
        ["end"]
    ]);
    assert.equal(renderer.samplersById.size, 0);
    assert.equal(renderer.bindGroupLayouts.size, 0);
    assert.equal(renderer.bindGroups.size, 0);
    assert.equal(renderer.renderPipelines.size, 0);
    renderer.close();
});

test("opcodes 34..41 encode compute pipelines, storage usages, compute passes, barriers, and cleanup", async () => {
    const log = [];
    const createdBuffers = [];
    const createdTextures = [];
    const createdLayouts = [];
    const createdComputePipelines = [];
    const context = {
        configure(spec) {
            this.image = {
                width: 64, height: 64, usage: spec.usage, format: spec.format,
                createView: (options = {}) => ({image: this.image, format: options.format ?? spec.format}),
                destroy() {}
            };
        },
        getCurrentTexture() { return this.image; },
        unconfigure() {}
    };
    const device = {
        limits: {minUniformBufferOffsetAlignment: 256},
        createShaderModule(desc) { return desc; },
        createBindGroupLayout(desc) { createdLayouts.push(desc); return desc; },
        createPipelineLayout(desc) { return desc; },
        createSampler: ({magFilter}) => magFilter,
        createRenderPipeline(desc) { return desc; },
        createComputePipeline(desc) { createdComputePipelines.push(desc); return desc; },
        createBindGroup(desc) { return desc; },
        createCommandEncoder() {
            return {
                beginComputePass(desc) {
                    log.push(["beginCompute", desc.label]);
                    return {
                        setPipeline(p) { log.push(["setComputePipeline", p.compute.entryPoint]); },
                        setBindGroup(idx, _g, dyn) { log.push(["setComputeBindGroup", idx, dyn]); },
                        dispatchWorkgroups(x, y, z) { log.push(["dispatch", [x, y, z]]); },
                        end() { log.push(["endCompute"]); }
                    };
                },
                copyTextureToTexture() {}, finish() {}
            };
        },
        createBuffer(spec) {
            const buffer = {...spec, destroy() {}};
            createdBuffers.push(buffer);
            return buffer;
        },
        createTexture(spec) {
            const texture = {
                width: spec.size[0], height: spec.size[1], usage: spec.usage, format: spec.format,
                createView: (options = {}) => ({format: options.format ?? spec.format}), destroy() {}
            };
            createdTextures.push(texture);
            return texture;
        },
        queue: {writeBuffer() {}, writeTexture() {}, submit() {}, async onSubmittedWorkDone() {}}
    };
    const renderer = new WebGpuRenderer({device, preferredFormat: "rgba8unorm"},
        {getContext: () => context}, {entryNames: ["vs", "ps"]});

    const bytes = Buffer.alloc(4096);
    let at = 21, count = 0;
    const op = n => { bytes[at++] = n; count++; };
    const u8 = n => { bytes[at++] = n & 0xff; };
    const u32 = n => { at = bytes.writeUInt32BE(n >>> 0, at); };
    const u64 = n => { u32(Math.floor(n / 0x100000000)); u32(n % 0x100000000); };
    const utf8 = s => {
        const b = Buffer.from(s, "utf8");
        u32(b.length);
        b.copy(bytes, at);
        at += b.length;
    };

    // buf 1: STORAGE_READ (16), buf 2: STORAGE (32), buf 3: UNIFORM (8)
    op(1); u32(1); u32(256); u32(16);
    op(1); u32(2); u32(256); u32(32);
    op(1); u32(3); u32(512); u32(8);
    // tex 4: SAMPLED | STORAGE (1 | 32 = 33), tex 5: RENDER_TARGET | STORAGE (2 | 32 = 34)
    op(4); u32(4); u32(32); u32(32); u8(0); u32(33);
    op(4); u32(5); u32(32); u32(32); u8(0); u32(34);
    // layout 6: read-only storage, read-write storage, storage texture, dynamic uniform
    op(20); u32(6); u32(4);
    u32(0); u32(4); u8(2); utf8("inBuf");
    u32(1); u32(4); u8(3); utf8("outBuf");
    u32(2); u32(4); u8(8); utf8("outTex");
    u32(3); u32(4); u8(1); utf8("params");
    // bind group 7
    op(22); u32(7); u32(6); u32(4);
    u32(0); u8(0); u32(1); u64(0); u64(256);
    u32(1); u8(0); u32(2); u64(0); u64(256);
    u32(2); u8(1); u32(4);
    u32(3); u8(0); u32(3); u64(0); u64(64);
    // compute pipeline 8
    op(34); u32(8); utf8("cs-key"); utf8("cs_main"); utf8("@compute @workgroup_size(8) fn cs_main() {}");
    u32(1); u32(6);
    // compute pass opcodes 36..40 + barrier opcode 41
    op(36); utf8("fill-pass");
    op(37); u32(8);
    op(38); u32(0); u32(7); u32(1); u32(256);
    op(39); u32(4); u32(2); u32(1);
    op(40);
    op(41); u8(1);
    // close compute pipeline 35
    op(35); u32(8);

    bytes[0] = 2;
    bytes.writeUInt32BE(count, 17);
    await renderer.batch(new DataView(bytes.buffer, bytes.byteOffset, at));

    // createdBuffers[0] is the per-batch uniform ring buffer reserved before decoding commands.
    assert.ok((createdBuffers[1].usage & GPUBufferUsage.STORAGE) !== 0);
    assert.ok((createdBuffers[2].usage & GPUBufferUsage.STORAGE) !== 0);
    assert.ok((createdBuffers[3].usage & GPUBufferUsage.UNIFORM) !== 0);
    // createdTextures[0] is dummy texture created in constructor.
    assert.ok((createdTextures[1].usage & GPUTextureUsage.STORAGE_BINDING) !== 0);
    assert.equal(createdTextures[1].format, "rgba8unorm");
    assert.ok((createdTextures[2].usage & GPUTextureUsage.STORAGE_BINDING) !== 0);
    assert.equal(createdTextures[2].format, "rgba8unorm");
    // createdLayouts[0..1] are built-in 3D and 2D layouts.
    assert.deepEqual(createdLayouts[2].entries.map(e => ({
        binding: e.binding,
        visibility: e.visibility,
        buffer: e.buffer,
        storageTexture: e.storageTexture
    })), [
        {binding: 0, visibility: 4, buffer: {type: "read-only-storage"}, storageTexture: undefined},
        {binding: 1, visibility: 4, buffer: {type: "storage"}, storageTexture: undefined},
        {binding: 2, visibility: 4, buffer: undefined, storageTexture: {access: "write-only", format: "rgba8unorm"}},
        {binding: 3, visibility: 4, buffer: {type: "uniform", hasDynamicOffset: true}, storageTexture: undefined}
    ]);
    assert.equal(createdComputePipelines.length, 1);
    assert.equal(createdComputePipelines[0].compute.entryPoint, "cs_main");
    assert.deepEqual(log, [
        ["beginCompute", "fill-pass"],
        ["setComputePipeline", "cs_main"],
        ["setComputeBindGroup", 0, [256]],
        ["dispatch", [4, 2, 1]],
        ["endCompute"]
    ]);
    assert.equal(renderer.computePipelines.size, 0);
    renderer.close();
});
