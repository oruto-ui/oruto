// Run with node --test modules/oruto-platform-web/src/test/js/webgpu.test.mjs.
import assert from "node:assert/strict";
import test from "node:test";
import {WebGpuRenderer} from "../../main/resources/org/glavo/oruto/platform/web/client/webgpu.js";

globalThis.GPUTextureUsage = {RENDER_ATTACHMENT: 1, TEXTURE_BINDING: 2, COPY_SRC: 4, COPY_DST: 8};
globalThis.GPUBufferUsage = {VERTEX: 1, UNIFORM: 2, COPY_DST: 4};
globalThis.GPUShaderStage = {VERTEX: 1, FRAGMENT: 2};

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
