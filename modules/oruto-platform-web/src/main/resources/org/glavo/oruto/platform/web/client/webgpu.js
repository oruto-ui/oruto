// GPU_BATCH uses network byte order for command fields and native little-endian instance payloads.
const formats = ["rgba8unorm", "bgra8unorm", "r8unorm", "rgba16float", "depth32float", "rgb10a2unorm"];
const texelBytes = [4, 4, 1, 8, 4, 4];
const compareOps = ["always", "less", "less-equal", "greater", "greater-equal"];
const cullModes = ["none", "back", "front"];
const filterModes = ["nearest", "linear"];
const addressModes = ["clamp-to-edge", "repeat", "mirror-repeat"];
const vertexFormats = ["float32", "float32x2", "float32x3", "float32x4", "uint32", "unorm8x4", "sint32x4"];
const stepModes = ["vertex", "instance"];
const loadOps = ["clear", "load", "clear"];
const storeOps = ["store", "discard"];
const utf8Decoder = new TextDecoder("utf-8");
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
    wide() { const hi = this.uint(), lo = this.uint(); return hi * 0x100000000 + lo; }
    float() { this.at += 4; return this.view.getFloat32(this.at - 4); }
    rect() { return [this.int(), this.int(), this.int(), this.int()]; }
    vec() { return [this.float(), this.float(), this.float(), this.float()]; }
    payload() {
        const n = this.uint();
        this.at += n;
        return new Uint8Array(this.view.buffer, this.view.byteOffset + this.at - n, n);
    }
    utf8() { return utf8Decoder.decode(this.payload()); }
}

// One renderer owns the resources of one remote device generation.
export class WebGpuRenderer {
    constructor({device, preferredFormat}, canvas, init) {
        this.device = device;
        this.canvas = canvas;
        this.preferredFormat = preferredFormat;
        this.format = preferredFormat;
        this.colorMode = 0;
        this.buffers = new Map();
        this.textures = new Map();
        this.pipelines = new Map();
        this.samplersById = new Map();
        this.bindGroupLayouts = new Map();
        this.bindGroups = new Map();
        this.renderPipelines = new Map();
        this.computePipelines = new Map();
        this.entries = init.entryNames;
        this.module = device.createShaderModule({code: init.wgsl});
        this.module3d = init.wgsl3d ? device.createShaderModule({code: init.wgsl3d}) : null;
        this.pipelines3d = new Map();
        this.layout3d = device.createBindGroupLayout({entries: [
            {binding: 0, visibility: GPUShaderStage.VERTEX | GPUShaderStage.FRAGMENT,
                buffer: {type: "uniform", minBindingSize: 256}},
            {binding: 1, visibility: GPUShaderStage.FRAGMENT, texture: {}},
            {binding: 2, visibility: GPUShaderStage.FRAGMENT, sampler: {}}
        ]});
        this.pipelineLayout3d = device.createPipelineLayout({bindGroupLayouts: [this.layout3d]});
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
        this.configureCanvas(0);
    }

    configureCanvas(mode) {
        const usage = GPUTextureUsage.RENDER_ATTACHMENT | GPUTextureUsage.COPY_SRC | GPUTextureUsage.TEXTURE_BINDING;
        if (mode === 2) {
            try {
                this.context.configure({device: this.device, format: "rgba16float", colorSpace: "srgb",
                    toneMapping: {mode: "extended"}, usage, alphaMode: "opaque"});
                this.format = "rgba16float";
                this.colorMode = 2;
                return;
            } catch {
                this.configureCanvas(1);
                return;
            }
        }
        if (mode === 1) {
            try {
                this.context.configure({device: this.device, format: this.preferredFormat,
                    viewFormats: [this.preferredFormat + "-srgb"], colorSpace: "display-p3", usage, alphaMode: "opaque"});
                this.format = this.preferredFormat;
                this.colorMode = 1;
                return;
            } catch {
                this.configureCanvas(0);
                return;
            }
        }
        this.context.configure({device: this.device, format: this.preferredFormat,
            viewFormats: [this.preferredFormat + "-srgb"], colorSpace: "srgb", usage, alphaMode: "opaque"});
        this.format = this.preferredFormat;
        this.colorMode = 0;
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
        const type = reader.byte(), usageMask = reader.uint();
        const isDepth = type === 4;
        const render = !!(usageMask & 2);
        const storage = !!(usageMask & 32);
        const format = formats[type] + (!isDepth && !storage && render && type < 2 ? "-srgb" : "");
        const usage = isDepth
            ? GPUTextureUsage.RENDER_ATTACHMENT | (usageMask & 1 ? GPUTextureUsage.TEXTURE_BINDING : 0)
            : GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST |
              GPUTextureUsage.COPY_SRC | (render ? GPUTextureUsage.RENDER_ATTACHMENT : 0) |
              (storage && GPUTextureUsage.STORAGE_BINDING ? GPUTextureUsage.STORAGE_BINDING : 0);
        const texture = this.device.createTexture({size, format, usage});
        this.textures.set(id, {texture, format, view: texture.createView(), bpp: texelBytes[type]});
    }

    pipeline3d(kind, blend, depthTest, depthWrite, compareOp, cullMode, topology, format) {
        const key = `${kind}/${blend}/${depthTest}/${depthWrite}/${compareOp}/${cullMode}/${topology}/${format}`;
        if (!this.pipelines3d.has(key)) {
            const [srcFactor, dstFactor] = blendFactors[blend];
            const color = {srcFactor, dstFactor};
            const alpha = {...color, dstFactor: dstFactor === "one-minus-src" ? "one-minus-src-alpha" : dstFactor};
            const vsEntry = kind === 0 ? "vs_mesh3d_lit" : "vs_mesh3d_unlit";
            const fsEntry = kind === 0 ? "fs_mesh3d_lit" : "fs_mesh3d_unlit";
            this.pipelines3d.set(key, this.device.createRenderPipeline({
                layout: this.pipelineLayout3d,
                vertex: {module: this.module3d, entryPoint: vsEntry,
                    buffers: [{arrayStride: 64, stepMode: "vertex",
                        attributes: [0, 1, 2, 3].map(shaderLocation =>
                            ({shaderLocation, format: "float32x4", offset: 16 * shaderLocation}))}]},
                fragment: {module: this.module3d, entryPoint: fsEntry,
                    targets: [{format, blend: {color, alpha}}]},
                primitive: {
                    topology: topology === 1 ? "line-list" : "triangle-list",
                    frontFace: "ccw",
                    cullMode: cullModes[cullMode] || "none"
                },
                depthStencil: {
                    format: "depth32float",
                    depthWriteEnabled: !!depthWrite,
                    depthCompare: depthTest ? (compareOps[compareOp] || "less") : "always"
                }
            }));
        }
        return this.pipelines3d.get(key);
    }

    createProgSampler(reader) {
        const id = reader.uint();
        const minFilter = filterModes[reader.byte()] || "nearest";
        const magFilter = filterModes[reader.byte()] || "nearest";
        const mipmapFilter = filterModes[reader.byte()] || "nearest";
        const addressModeU = addressModes[reader.byte()] || "clamp-to-edge";
        const addressModeV = addressModes[reader.byte()] || "clamp-to-edge";
        const addressModeW = addressModes[reader.byte()] || "clamp-to-edge";
        const compareByte = reader.byte();
        const maxAnisotropy = reader.float();
        const desc = {minFilter, magFilter, mipmapFilter, addressModeU, addressModeV, addressModeW, maxAnisotropy};
        if (compareByte !== 255) {
            desc.compare = compareOps[compareByte] || "less-equal";
        }
        this.samplersById.set(id, this.device.createSampler(desc));
    }

    createBindGroupLayout(reader) {
        const id = reader.uint();
        const entryCount = reader.uint();
        const entries = [];
        for (let i = 0; i < entryCount; i++) {
            const binding = reader.uint();
            const stageMask = reader.uint();
            const bindingType = reader.byte();
            reader.utf8(); // Name retained for GLSL/WebGL2 program reflection-free binding.
            let visibility = 0;
            if (stageMask & 1) visibility |= GPUShaderStage.VERTEX;
            if (stageMask & 2) visibility |= GPUShaderStage.FRAGMENT;
            if (stageMask & 4) visibility |= GPUShaderStage.COMPUTE ?? 4;
            const entry = {binding, visibility};
            switch (bindingType) {
                case 0: entry.buffer = {type: "uniform", hasDynamicOffset: false}; break;
                case 1: entry.buffer = {type: "uniform", hasDynamicOffset: true}; break;
                case 2: entry.buffer = {type: "read-only-storage"}; break;
                case 3: entry.buffer = {type: "storage"}; break;
                case 4: entry.texture = {sampleType: "float"}; break;
                case 5: entry.texture = {sampleType: "depth"}; break;
                case 6: entry.sampler = {type: "filtering"}; break;
                case 7: entry.sampler = {type: "comparison"}; break;
                case 8: entry.storageTexture = {access: "write-only", format: "rgba8unorm"}; break;
                default: throw new Error("Unknown binding type: " + bindingType);
            }
            entries.push(entry);
        }
        this.bindGroupLayouts.set(id, this.device.createBindGroupLayout({entries}));
    }

    createBindGroup(reader, resolveTexture) {
        const id = reader.uint();
        const layoutId = reader.uint();
        const entryCount = reader.uint();
        const entries = [];
        for (let i = 0; i < entryCount; i++) {
            const binding = reader.uint();
            const kind = reader.byte();
            if (kind === 0) {
                const bufId = reader.uint();
                const offset = reader.wide();
                const size = reader.wide();
                entries.push({binding, resource: {buffer: this.buffers.get(bufId).buffer, offset, size}});
            } else if (kind === 1) {
                const texId = reader.uint();
                entries.push({binding, resource: resolveTexture(texId).view});
            } else if (kind === 2) {
                const samplerId = reader.uint();
                entries.push({binding, resource: this.samplersById.get(samplerId)});
            } else {
                throw new Error("Unknown bind group entry kind: " + kind);
            }
        }
        const layout = this.bindGroupLayouts.get(layoutId);
        this.bindGroups.set(id, this.device.createBindGroup({layout, entries}));
    }

    createRenderPipeline(reader) {
        const id = reader.uint();
        reader.utf8(); // Deterministic cache key for native disk caches.
        const vsEntry = reader.utf8();
        const vsCode = reader.utf8();
        const hasFs = !!reader.byte();
        const fsEntry = hasFs ? reader.utf8() : null;
        const fsCode = hasFs ? reader.utf8() : null;

        const vertexLayoutCount = reader.uint();
        const buffers = [];
        for (let i = 0; i < vertexLayoutCount; i++) {
            const arrayStride = reader.uint();
            const stepMode = stepModes[reader.byte()] || "vertex";
            const attrCount = reader.uint();
            const attributes = [];
            for (let j = 0; j < attrCount; j++) {
                const shaderLocation = reader.uint();
                const offset = reader.uint();
                const format = vertexFormats[reader.byte()] || "float32";
                reader.utf8(); // semanticName
                reader.uint(); // semanticIndex
                attributes.push({shaderLocation, offset, format});
            }
            buffers.push({arrayStride, stepMode, attributes});
        }

        const bindGroupLayoutCount = reader.uint();
        const bindGroupLayouts = [];
        for (let i = 0; i < bindGroupLayoutCount; i++) {
            bindGroupLayouts.push(this.bindGroupLayouts.get(reader.uint()));
        }

        const topology = reader.byte() === 1 ? "line-list" : "triangle-list";
        const cullMode = cullModes[reader.byte()] || "none";
        const depthTest = !!reader.byte();
        const depthWrite = !!reader.byte();
        const depthCompare = compareOps[reader.byte()] || "less";

        const colorFormatCount = reader.uint();
        const colorFormatBytes = [];
        for (let i = 0; i < colorFormatCount; i++) {
            colorFormatBytes.push(reader.byte());
        }
        const depthFormatByte = reader.byte();
        const blendByte = reader.byte();

        const vsModule = this.device.createShaderModule({code: vsCode});
        const desc = {
            layout: this.device.createPipelineLayout({bindGroupLayouts}),
            vertex: {module: vsModule, entryPoint: vsEntry, buffers},
            primitive: {topology, frontFace: "ccw", cullMode}
        };
        if (hasFs) {
            const fsModule = this.device.createShaderModule({code: fsCode});
            const [srcFactor, dstFactor] = blendFactors[blendByte] ?? blendFactors[0];
            const color = {srcFactor, dstFactor};
            const alpha = {...color, dstFactor: dstFactor === "one-minus-src" ? "one-minus-src-alpha" : dstFactor};
            const targets = colorFormatBytes.map(fmt => ({
                format: fmt < 2 ? formats[fmt] + "-srgb" : formats[fmt],
                blend: {color, alpha}
            }));
            desc.fragment = {module: fsModule, entryPoint: fsEntry, targets};
        }
        if (depthFormatByte !== 255) {
            desc.depthStencil = {
                format: formats[depthFormatByte],
                depthWriteEnabled: depthWrite,
                depthCompare: depthTest ? depthCompare : "always"
            };
        }
        this.renderPipelines.set(id, this.device.createRenderPipeline(desc));
    }

    createComputePipeline(reader) {
        const id = reader.uint();
        reader.utf8(); // Deterministic cache key for native disk caches.
        const entryPoint = reader.utf8();
        const code = reader.utf8();
        const layoutCount = reader.uint();
        const bindGroupLayouts = [];
        for (let i = 0; i < layoutCount; i++) {
            bindGroupLayouts.push(this.bindGroupLayouts.get(reader.uint()));
        }
        const module = this.device.createShaderModule({code});
        const pipeline = this.device.createComputePipeline({
            layout: this.device.createPipelineLayout({bindGroupLayouts}),
            compute: {module, entryPoint}
        });
        this.computePipelines.set(id, pipeline);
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
        let screen, target, pass, computePass, viewport, scissor, progPassSize = null, offset = 0;
        this.reserve(count);

        const backbuffer = () => {
            if (!screen) {
                const texture = this.context.getCurrentTexture();
                const isFloat = this.format === "rgba16float";
                const format = isFloat ? "rgba16float" : this.format + "-srgb";
                screen = {texture, format, view: isFloat ? texture.createView() : texture.createView({format})};
            }
            return screen;
        };
        const resolveTex = id => id === 0xffffffff ? backbuffer() : id === 0 ? null : textures.get(id);
        const clampScissor = rect => {
            const w = progPassSize ? progPassSize[0] : target.texture.width;
            const h = progPassSize ? progPassSize[1] : target.texture.height;
            const x0 = Math.max(0, Math.min(w, rect[0]));
            const y0 = Math.max(0, Math.min(h, rect[1]));
            const x1 = Math.max(x0, Math.min(w, rect[0] + rect[2]));
            const y1 = Math.max(y0, Math.min(h, rect[1] + rect[3]));
            return [x0, y0, x1 - x0, y1 - y0];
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
        // Canvas views and the current uniform buffer are stable only within this batch.
        // Texture objects distinguish resources even when a handle is recycled.
        const groups = new Map();
        const bindGroup = (source, auxiliary, filter0, filter1, feedback, advanced) => {
            let byAuxiliary;
            if (feedback === null) {
                const filters = (filter0 << 8) | filter1;
                let bySource = groups.get(filters);
                if (!bySource) groups.set(filters, bySource = new Map());
                byAuxiliary = bySource.get(source);
                if (!byAuxiliary) bySource.set(source, byAuxiliary = new Map());
                const cached = byAuxiliary.get(auxiliary);
                if (cached) return cached;
            }
            const sample = image => image === target ? feedback : image === null ? this.empty : image.view;
            const group = device.createBindGroup({layout: this.layout, entries: [
                {binding: 0, resource: {buffer: this.uniforms, size: 32}},
                {binding: 1, resource: sample(source)},
                {binding: 2, resource: sample(auxiliary)},
                {binding: 3, resource: advanced ? feedback : this.empty},
                {binding: 4, resource: this.samplers[filter0]},
                {binding: 5, resource: this.samplers[filter1]}
            ]});
            byAuxiliary?.set(auxiliary, group);
            return group;
        };
        const draw = () => {
            const kind = reader.byte(), blend = reader.byte();
            const {buffer} = buffers.get(reader.uint()), first = reader.uint(), instances = reader.uint();
            const tex0 = reader.uint(), filter0 = reader.byte(), tex1 = reader.uint(), filter1 = reader.byte();
            const params = reader.vec();
            if (scissor[2] === 0 || scissor[3] === 0) return;
            const advanced = params[2] > 0;
            // Clip masks often sample the canvas from a different attachment. Only feedback
            // against the current write target needs a copy, shared by all three bindings.
            const resolve = id => id === 0xffffffff ? backbuffer() : id === 0 ? null : textures.get(id);
            const source = resolve(tex0), auxiliary = resolve(tex1);
            const suspend = advanced || source === target || auxiliary === target;
            if (suspend) pass.end();
            const feedback = suspend ? snapshot(target) : null;
            if (suspend) start("load");
            this.data.set([...params, viewport[2], viewport[3], 0, 0], offset / 4);
            const group = bindGroup(source, auxiliary, filter0, filter1, feedback, advanced);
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
                    const usageMask = reader.uint();
                    let usage = GPUBufferUsage.COPY_DST;
                    if (usageMask & 1 || usageMask & 4) usage |= GPUBufferUsage.VERTEX;
                    if (usageMask & 2) usage |= GPUBufferUsage.INDEX;
                    if (usageMask & 8) usage |= GPUBufferUsage.UNIFORM;
                    if ((usageMask & (16 | 32)) && GPUBufferUsage.STORAGE) usage |= GPUBufferUsage.STORAGE;
                    if (usage === GPUBufferUsage.COPY_DST) usage |= GPUBufferUsage.VERTEX;
                    const buffer = device.createBuffer({size, usage});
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
                    scissor = clampScissor(reader.rect());
                    pass.setScissorRect(...scissor);
                    break;
                case 9: draw(); break;
                case 10: pass.end(); break;
                case 11: reader.at += 16; break;
                case 13: {
                    const colorId = reader.uint(), depthId = reader.uint(), action = reader.byte();
                    const clear = reader.vec(), clearDepth = !!reader.byte(), clearDepthVal = reader.float();
                    viewport = scissor = reader.rect();
                    if (colorId === 0 && !screen) {
                        const width = present ? view.getUint32(end - 8) : viewport[2];
                        const height = present ? view.getUint32(end - 4) : viewport[3];
                        if (this.canvas.width !== width) this.canvas.width = width;
                        if (this.canvas.height !== height) this.canvas.height = height;
                    }
                    target = colorId ? textures.get(colorId) : backbuffer();
                    const depth = textures.get(depthId);
                    pass = commands.beginRenderPass({
                        colorAttachments: [{view: target.view, loadOp: action === 1 ? "load" : "clear",
                            storeOp: "store", clearValue: clear}],
                        depthStencilAttachment: {view: depth.view,
                            depthLoadOp: clearDepth ? "clear" : "load",
                            depthStoreOp: "store", depthClearValue: clearDepthVal}
                    });
                    pass.setViewport(...viewport, 0, 1);
                    pass.setScissorRect(...scissor);
                    break;
                }
                case 14:
                    scissor = clampScissor(reader.rect());
                    pass.setScissorRect(...scissor);
                    break;
                case 15: {
                    const kind = reader.byte(), blend = reader.byte();
                    const dTest = reader.byte(), dWrite = reader.byte(), cmpOp = reader.byte();
                    const cull = reader.byte(), topo = reader.byte();
                    const vbId = reader.uint(), vbOff = reader.uint(), vCount = reader.uint();
                    const ibId = reader.uint(), ibOff = reader.uint(), iCount = reader.uint();
                    const ubId = reader.uint(), ubOff = reader.uint();
                    const texId = reader.uint(), filter = reader.byte();
                    if (scissor[2] === 0 || scissor[3] === 0) break;
                    const vb = buffers.get(vbId).buffer;
                    const ub = buffers.get(ubId).buffer;
                    const texView = texId === 0 ? this.empty
                        : texId === 0xffffffff ? backbuffer().view : textures.get(texId).view;
                    const group = device.createBindGroup({layout: this.layout3d, entries: [
                        {binding: 0, resource: {buffer: ub, offset: ubOff, size: 256}},
                        {binding: 1, resource: texView},
                        {binding: 2, resource: this.samplers[filter]}
                    ]});
                    pass.setPipeline(this.pipeline3d(kind, blend, dTest, dWrite, cmpOp, cull, topo, target.format));
                    pass.setBindGroup(0, group);
                    pass.setVertexBuffer(0, vb, vbOff);
                    if (ibId) {
                        pass.setIndexBuffer(buffers.get(ibId).buffer, "uint32", ibOff);
                        pass.drawIndexed(iCount);
                    } else {
                        pass.draw(vCount);
                    }
                    break;
                }
                case 16: pass.end(); break;
                case 17: {
                    const mode = reader.byte();
                    this.configureCanvas(mode);
                    screen = null;
                    break;
                }
                case 18: this.createProgSampler(reader); break;
                case 19: this.samplersById.delete(reader.uint()); break;
                case 20: this.createBindGroupLayout(reader); break;
                case 21: this.bindGroupLayouts.delete(reader.uint()); break;
                case 22: this.createBindGroup(reader, resolveTex); break;
                case 23: this.bindGroups.delete(reader.uint()); break;
                case 24: this.createRenderPipeline(reader); break;
                case 25: this.renderPipelines.delete(reader.uint()); break;
                case 26: {
                    const colorCount = reader.uint();
                    const colorSpecs = [];
                    let needsCanvasResize = false;
                    for (let c = 0; c < colorCount; c++) {
                        const texId = reader.uint();
                        const loadAction = reader.byte();
                        const storeOp = reader.byte();
                        const clearValue = reader.vec();
                        if (texId === 0 && !screen) needsCanvasResize = true;
                        colorSpecs.push({texId, loadAction, storeOp, clearValue});
                    }
                    const hasDepth = !!reader.byte();
                    let depthSpec = null;
                    if (hasDepth) {
                        depthSpec = {
                            texId: reader.uint(),
                            loadAction: reader.byte(),
                            storeOp: reader.byte(),
                            clearDepth: reader.float()
                        };
                    }
                    viewport = scissor = reader.rect();
                    if (needsCanvasResize) {
                        const width = present ? view.getUint32(end - 8) : viewport[2];
                        const height = present ? view.getUint32(end - 4) : viewport[3];
                        if (this.canvas.width !== width) this.canvas.width = width;
                        if (this.canvas.height !== height) this.canvas.height = height;
                    }
                    const colorAttachments = colorSpecs.map(spec => {
                        const att = spec.texId ? textures.get(spec.texId) : backbuffer();
                        return {
                            view: att.view,
                            loadOp: loadOps[spec.loadAction] || "clear",
                            storeOp: storeOps[spec.storeOp] || "store",
                            clearValue: spec.clearValue
                        };
                    });
                    const passDesc = {colorAttachments};
                    let refTex = colorSpecs.length > 0
                        ? (colorSpecs[0].texId ? textures.get(colorSpecs[0].texId) : backbuffer())
                        : null;
                    if (depthSpec) {
                        const depthTex = textures.get(depthSpec.texId);
                        passDesc.depthStencilAttachment = {
                            view: depthTex.view,
                            depthLoadOp: loadOps[depthSpec.loadAction] || "clear",
                            depthStoreOp: storeOps[depthSpec.storeOp] || "store",
                            depthClearValue: depthSpec.clearDepth
                        };
                        if (!refTex) refTex = depthTex;
                    }
                    target = refTex;
                    progPassSize = [refTex.texture.width, refTex.texture.height];
                    pass = commands.beginRenderPass(passDesc);
                    pass.setViewport(...viewport, 0, 1);
                    pass.setScissorRect(...scissor);
                    break;
                }
                case 27: pass.setPipeline(this.renderPipelines.get(reader.uint())); break;
                case 28: {
                    const groupIndex = reader.uint();
                    const groupId = reader.uint();
                    const dynamicCount = reader.uint();
                    const group = this.bindGroups.get(groupId);
                    if (dynamicCount > 0) {
                        const dynamicOffsets = new Array(dynamicCount);
                        for (let d = 0; d < dynamicCount; d++) dynamicOffsets[d] = reader.uint();
                        pass.setBindGroup(groupIndex, group, dynamicOffsets);
                    } else {
                        pass.setBindGroup(groupIndex, group);
                    }
                    break;
                }
                case 29: {
                    const slot = reader.uint();
                    const bufId = reader.uint();
                    const bufOffset = reader.wide();
                    pass.setVertexBuffer(slot, buffers.get(bufId).buffer, bufOffset);
                    break;
                }
                case 30: {
                    const bufId = reader.uint();
                    const bufOffset = reader.wide();
                    pass.setIndexBuffer(buffers.get(bufId).buffer, "uint32", bufOffset);
                    break;
                }
                case 31: {
                    const vertexCount = reader.uint();
                    const instanceCount = reader.uint();
                    const firstVertex = reader.uint();
                    const firstInstance = reader.uint();
                    if (scissor[2] > 0 && scissor[3] > 0) {
                        pass.draw(vertexCount, instanceCount, firstVertex, firstInstance);
                    }
                    break;
                }
                case 32: {
                    const indexCount = reader.uint();
                    const instanceCount = reader.uint();
                    const firstIndex = reader.uint();
                    const baseVertex = reader.int();
                    const firstInstance = reader.uint();
                    if (scissor[2] > 0 && scissor[3] > 0) {
                        pass.drawIndexed(indexCount, instanceCount, firstIndex, baseVertex, firstInstance);
                    }
                    break;
                }
                case 33:
                    pass.end();
                    pass = null;
                    progPassSize = null;
                    break;
                case 34: this.createComputePipeline(reader); break;
                case 35: this.computePipelines.delete(reader.uint()); break;
                case 36: {
                    const label = reader.utf8();
                    computePass = commands.beginComputePass({label});
                    break;
                }
                case 37: computePass.setPipeline(this.computePipelines.get(reader.uint())); break;
                case 38: {
                    const groupIndex = reader.uint();
                    const groupId = reader.uint();
                    const dynamicCount = reader.uint();
                    const group = this.bindGroups.get(groupId);
                    if (dynamicCount > 0) {
                        const dynamicOffsets = new Array(dynamicCount);
                        for (let d = 0; d < dynamicCount; d++) dynamicOffsets[d] = reader.uint();
                        computePass.setBindGroup(groupIndex, group, dynamicOffsets);
                    } else {
                        computePass.setBindGroup(groupIndex, group);
                    }
                    break;
                }
                case 39: {
                    const x = reader.uint();
                    const y = reader.uint();
                    const z = reader.uint();
                    if (x > 0 && y > 0 && z > 0) {
                        computePass.dispatchWorkgroups(x, y, z);
                    }
                    break;
                }
                case 40:
                    computePass.end();
                    computePass = null;
                    break;
                case 41:
                    reader.byte(); // Explicit barrier scope marker; WebGPU tracks per-pass hazards automatically.
                    break;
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
        this.samplersById.clear();
        this.bindGroupLayouts.clear();
        this.bindGroups.clear();
        this.renderPipelines.clear();
        this.computePipelines.clear();
        this.buffers.clear();
        this.textures.clear();
    }
}
