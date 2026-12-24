// GPU_BATCH uses network byte order for command fields and native little-endian instance payloads.
const formats = ["rgba8unorm", "bgra8unorm", "r8unorm", "rgba16float"];
const texelBytes = [4, 4, 1, 8];
const blendFactors = [
    ["one", "one-minus-src-alpha"], ["one", "zero"], ["zero", "zero"],
    ["one-minus-dst-alpha", "one"], ["dst-alpha", "zero"], ["zero", "src-alpha"],
    ["one-minus-dst-alpha", "zero"], ["zero", "one-minus-src-alpha"], ["dst-alpha", "one-minus-src-alpha"],
    ["one", "one"], ["one", "zero"], ["one", "one-minus-src"], ["one", "zero"],
    ["one", "zero"], ["one", "zero"], ["one", "one-minus-src-alpha"]
];

export async function probeGpu() {
    const adapter = await navigator.gpu?.requestAdapter();
    if (!adapter) return null;
    const device = await adapter.requestDevice();
    return {device, preferredFormat: navigator.gpu.getPreferredCanvasFormat()};
}

class Reader {
    constructor(view) { this.view = view; this.at = 17; }
    byte() { return this.view.getUint8(this.at++); }
    uint() { this.at += 4; return this.view.getUint32(this.at - 4); }
    int() { this.at += 4; return this.view.getInt32(this.at - 4); }
    float() { this.at += 4; return this.view.getFloat32(this.at - 4); }
    rect() { return [this.int(), this.int(), this.int(), this.int()]; }
    vec() { return [this.float(), this.float(), this.float(), this.float()]; }
    payload() {
        const n = this.uint();
        this.at += n;
        return new Uint8Array(this.view.buffer, this.at - n, n);
    }
}

// One renderer owns the resources of one remote device generation.
export class WebGpuRenderer {
    constructor({device, preferredFormat}, canvas, init) {
        this.device = device;
        this.canvas = canvas;
        this.format = preferredFormat;
        this.buffers = new Map();
        this.textures = new Map();
        this.pipelines = new Map();
        this.entries = init.entryNames;
        this.module = device.createShaderModule({code: init.wgsl});
        this.alignment = Math.max(32, device.limits.minUniformBufferOffsetAlignment);
        this.layout = device.createBindGroupLayout({entries: [
            {binding: 0, visibility: GPUShaderStage.VERTEX | GPUShaderStage.FRAGMENT,
                buffer: {type: "uniform", hasDynamicOffset: true, minBindingSize: 32}},
            ...[1, 2, 3].map(binding => ({binding, visibility: GPUShaderStage.FRAGMENT, texture: {}})),
            ...[4, 5].map(binding => ({binding, visibility: GPUShaderStage.FRAGMENT, sampler: {}}))
        ]});
        this.pipelineLayout = device.createPipelineLayout({bindGroupLayouts: [this.layout]});
        this.samplers = ["nearest", "linear"].map(filter =>
            device.createSampler({magFilter: filter, minFilter: filter}));
        this.dummy = device.createTexture({size: [1, 1], format: formats[0], usage: GPUTextureUsage.TEXTURE_BINDING});
        this.empty = this.dummy.createView();
        this.context = canvas.getContext("webgpu");
        if (!this.context) throw new Error("WebGPU canvas unavailable");
        this.context.configure({device, format: preferredFormat, viewFormats: [preferredFormat + "-srgb"],
            usage: GPUTextureUsage.RENDER_ATTACHMENT | GPUTextureUsage.COPY_SRC | GPUTextureUsage.TEXTURE_BINDING,
            alphaMode: "opaque"});
    }

    pipeline(kind, blend, format) {
        const key = kind + "/" + blend + "/" + format;
        if (!this.pipelines.has(key)) {
            const [srcFactor, dstFactor] = blendFactors[blend];
            const color = {srcFactor, dstFactor};
            const alpha = {...color, dstFactor: dstFactor === "one-minus-src" ? "one-minus-src-alpha" : dstFactor};
            this.pipelines.set(key, this.device.createRenderPipeline({
                layout: this.pipelineLayout,
                vertex: {module: this.module, entryPoint: this.entries[2 * kind],
                    buffers: [{arrayStride: 64, stepMode: "instance",
                        attributes: [0, 1, 2, 3].map(shaderLocation =>
                            ({shaderLocation, format: "float32x4", offset: 16 * shaderLocation}))}]},
                fragment: {module: this.module, entryPoint: this.entries[2 * kind + 1],
                    targets: [{format, blend: {color, alpha}}]},
                primitive: {topology: "triangle-strip"}
            }));
        }
        return this.pipelines.get(key);
    }

    createTexture(reader) {
        const id = reader.uint(), size = [reader.uint(), reader.uint()];
        const type = reader.byte(), render = !!(reader.uint() & 2);
        const format = formats[type] + (render && type < 2 ? "-srgb" : "");
        const usage = GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST |
            GPUTextureUsage.COPY_SRC | (render ? GPUTextureUsage.RENDER_ATTACHMENT : 0);
        const texture = this.device.createTexture({size, format, usage});
        this.textures.set(id, {texture, format, view: texture.createView(), bpp: texelBytes[type]});
    }

    // WebGPU writes whole words. Keep neighboring bytes intact for arbitrary byte-range updates.
    uploadBuffer(reader) {
        const {buffer, bytes} = this.buffers.get(reader.uint());
        const offset = reader.uint(), data = reader.payload();
        bytes.set(data, offset);
        const first = offset - offset % 4;
        const last = Math.ceil((offset + data.length) / 4) * 4;
        this.device.queue.writeBuffer(buffer, first, bytes, first, last - first);
    }

    // Reserve one aligned slice per draw. Ordered queue writes can reuse the ring across submissions.
    reserve(count) {
        const size = Math.max(1, count) * this.alignment;
        if (this.uniforms && this.uniforms.size >= size) return;
        this.uniforms?.destroy();
        this.uniforms = this.device.createBuffer({size, usage: GPUBufferUsage.UNIFORM | GPUBufferUsage.COPY_DST});
        this.data = new Float32Array(size / 4);
    }

    // The configured canvas view is sampleable for the lifetime of this submission.
    batch(view) {
        const reader = new Reader(view);
        const count = reader.uint();
        const {device, buffers, textures} = this;
        const queue = device.queue;
        const commands = device.createCommandEncoder();
        const retired = [];
        const snapshots = new Map();
        let screen, target, pass, viewport, scissor, offset = 0;
        this.reserve(count);

        const backbuffer = () => {
            if (!screen) {
                const texture = this.context.getCurrentTexture();
                const format = this.format + "-srgb";
                screen = {texture, format, view: texture.createView({format})};
            }
            return screen;
        };
        const start = (loadOp, clearValue = [0, 0, 0, 0]) => {
            pass = commands.beginRenderPass({colorAttachments: [
                {view: target.view, loadOp, storeOp: "store", clearValue}
            ]});
            pass.setViewport(...viewport, 0, 1);
            pass.setScissorRect(...scissor);
        };
        const snapshot = source => {
            const size = [source.texture.width, source.texture.height];
            const key = source.texture.format + "/" + source.format + "/" + size.join("/");
            let copy = snapshots.get(key);
            if (!copy) {
                const viewFormats = source.format !== source.texture.format ? [source.format] : [];
                const texture = device.createTexture({size, format: source.texture.format, viewFormats,
                    usage: GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST});
                copy = {texture, view: texture.createView({format: source.format})};
                snapshots.set(key, copy);
                retired.push(texture);
            }
            // The preceding pass has ended, so its reads precede this overwrite on the same queue.
            commands.copyTextureToTexture({texture: source.texture}, {texture: copy.texture}, size);
            return copy.view;
        };
        const draw = () => {
            const kind = reader.byte(), blend = reader.byte();
            const {buffer} = buffers.get(reader.uint()), first = reader.uint(), instances = reader.uint();
            const tex0 = reader.uint(), filter0 = reader.byte(), tex1 = reader.uint(), filter1 = reader.byte();
            const params = reader.vec();
            const advanced = params[2] > 0;
            // Clip masks often sample the canvas from a different attachment. Only feedback
            // against the current write target needs a copy, shared by all three bindings.
            const resolve = id => id === 0xffffffff ? backbuffer() : id === 0 ? null : textures.get(id);
            const source = resolve(tex0), auxiliary = resolve(tex1);
            const suspend = advanced || source === target || auxiliary === target;
            if (suspend) pass.end();
            const feedback = suspend ? snapshot(target) : null;
            const sample = image => image === target ? feedback : image === null ? this.empty : image.view;
            const views = [sample(source), sample(auxiliary), advanced ? feedback : this.empty,
                this.samplers[filter0], this.samplers[filter1]];
            if (suspend) start("load");
            this.data.set([...params, viewport[2], viewport[3], 0, 0], offset / 4);
            const group = device.createBindGroup({layout: this.layout, entries: [
                {binding: 0, resource: {buffer: this.uniforms, size: 32}},
                ...views.map((resource, index) => ({binding: index + 1, resource}))
            ]});
            pass.setPipeline(this.pipeline(kind, blend, target.format));
            pass.setBindGroup(0, group, [offset]);
            pass.setVertexBuffer(0, buffer, first, instances * 64);
            pass.draw(4, instances);
            offset += this.alignment;
        };

        // Presentation dimensions are in the trailing fixed-size CMD_PRESENT.
        const end = view.byteLength;
        const present = end >= 38 && view.getUint8(end - 17) === 11;
        for (let i = 0; i < count; i++) {
            switch (reader.byte()) {
                case 1: {
                    const id = reader.uint(), size = Math.ceil(reader.uint() / 4) * 4;
                    reader.uint();
                    const buffer = device.createBuffer({size, usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST});
                    buffers.set(id, {buffer, bytes: new Uint8Array(size)});
                    break;
                }
                case 2: this.uploadBuffer(reader); break;
                case 3: {
                    const id = reader.uint();
                    retired.push(buffers.get(id).buffer);
                    buffers.delete(id);
                    break;
                }
                case 4: this.createTexture(reader); break;
                case 5: {
                    const {texture, bpp} = textures.get(reader.uint());
                    const [x, y, w, h] = reader.rect();
                    queue.writeTexture({texture, origin: [x, y]}, reader.payload(), {bytesPerRow: w * bpp}, [w, h]);
                    break;
                }
                case 6: {
                    const id = reader.uint();
                    retired.push(textures.get(id).texture);
                    textures.delete(id);
                    break;
                }
                case 7: {
                    const id = reader.uint(), action = reader.byte(), clear = reader.vec();
                    viewport = scissor = reader.rect();
                    if (id === 0 && !screen) {
                        const width = present ? view.getUint32(end - 8) : viewport[2];
                        const height = present ? view.getUint32(end - 4) : viewport[3];
                        if (this.canvas.width !== width) this.canvas.width = width;
                        if (this.canvas.height !== height) this.canvas.height = height;
                    }
                    target = id ? textures.get(id) : backbuffer();
                    start(action === 1 ? "load" : "clear", clear);
                    break;
                }
                case 8:
                    scissor = reader.rect();
                    pass.setScissorRect(...scissor);
                    break;
                case 9: draw(); break;
                case 10: pass.end(); break;
                case 11: reader.at += 16; break;
                default: throw new Error("Unknown GPU command");
            }
        }
        if (reader.at !== end) throw new Error("Invalid GPU packet length");
        if (offset) queue.writeBuffer(this.uniforms, 0, this.data.buffer, 0, offset);
        queue.submit([commands.finish()]);
        for (const resource of retired) resource.destroy();
        return queue.onSubmittedWorkDone();
    }

    close() {
        this.context.unconfigure();
        for (const {buffer} of this.buffers.values()) buffer.destroy();
        for (const {texture} of this.textures.values()) texture.destroy();
        this.uniforms?.destroy();
        this.dummy.destroy();
        this.pipelines.clear();
        this.buffers.clear();
        this.textures.clear();
    }
}
