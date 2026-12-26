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
    const live = new Set();
    let attachment;
    const stats = {copies: 0, screenReads: 0, snapshots: 0};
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
                setViewport() {}, setScissorRect() {}, setPipeline() {}, setVertexBuffer() {}, draw() {},
                setBindGroup(_, group) {
                    for (const {resource} of group.entries.slice(1, 4)) {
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
        createSampler() {}, createRenderPipeline() {}, createBindGroup: group => group,
        createCommandEncoder: () => commands,
        createBuffer: ({size}) => ({size, destroy() {}}),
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
    return {renderer, stats, live};
}

// Reproduce the canvas -> clip layer -> canvas pattern of the Review clip dialog.
function packet(feedback) {
    const bytes = Buffer.alloc(8192);
    let at = 21, count = 0;
    const op = n => { bytes[at++] = n; count++; };
    const word = n => { at = bytes.writeUInt32BE(n, at); };
    const begin = id => {
        op(7); word(id); at += 17;
        word(0); word(0); word(id ? 256 : extent[0]); word(id ? 256 : extent[1]);
    };
    const draw = id => {
        op(9); bytes[at++] = 5; bytes[at++] = feedback ? 10 : 0;
        word(1); word(0); word(1); word(id); at++; word(0); at++;
        if (feedback) bytes.writeFloatBE(1, at + 8);
        at += 16;
    };
    op(1); word(1); word(64); word(1);
    op(4); word(2); word(256); word(256); at++; word(2);
    begin(0); op(10);
    for (let i = 0; i < 14; i++) {
        begin(2); draw(feedback ? 2 : 0xffffffff); op(10);
        begin(0); draw(2); op(10);
    }
    op(11); at += 8; word(extent[0]); word(extent[1]);
    bytes[0] = 2;
    bytes.writeUInt32BE(count, 17);
    return new DataView(bytes.buffer, bytes.byteOffset, at);
}

test("clip layers sample the canvas without full-screen snapshots", async () => {
    const {renderer, stats, live} = fixture();
    await renderer.batch(packet(false));
    assert.deepEqual(stats, {copies: 0, screenReads: 14, snapshots: 0});
    renderer.close();
    assert.equal(live.size, 0);
});

test("feedback is copied once per draw and reuses storage by extent and format", async () => {
    const {renderer, stats, live} = fixture();
    await renderer.batch(packet(true));
    assert.deepEqual(stats, {copies: 28, screenReads: 0, snapshots: 2});
    assert.equal(live.size, 3);
    renderer.close();
    assert.equal(live.size, 0);
});
