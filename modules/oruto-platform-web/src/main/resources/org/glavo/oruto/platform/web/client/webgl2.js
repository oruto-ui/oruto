// Shared WebGL2 decoder for streamed and browser-local GPU_BATCH commands.
const texelBytes = [4, 4, 1, 8, 4, 4];
const utf8Decoder = new TextDecoder("utf-8");
const EMPTY_FS = "#version 300 es\nprecision highp float;\nvoid main() {}\n";

// Mirrors WebGPU/Oruto GpuBlendState ordinals 0..15.
function resolveBlend(gl, blend) {
    const table = [
        [gl.ONE, gl.ONE_MINUS_SRC_ALPHA], [gl.ONE, gl.ZERO], [gl.ZERO, gl.ZERO],
        [gl.ONE_MINUS_DST_ALPHA, gl.ONE], [gl.DST_ALPHA, gl.ZERO], [gl.ZERO, gl.SRC_ALPHA],
        [gl.ONE_MINUS_DST_ALPHA, gl.ZERO], [gl.ZERO, gl.ONE_MINUS_SRC_ALPHA], [gl.DST_ALPHA, gl.ONE_MINUS_SRC_ALPHA],
        [gl.ONE, gl.ONE], [gl.ONE, gl.ZERO], [gl.ONE, gl.ONE_MINUS_SRC_COLOR], [gl.ONE, gl.ZERO],
        [gl.ONE, gl.ZERO], [gl.ONE, gl.ZERO], [gl.ONE, gl.ONE_MINUS_SRC_ALPHA]
    ];
    const [src, dst] = table[blend] ?? table[0];
    return [src, dst, src, dst === gl.ONE_MINUS_SRC_COLOR ? gl.ONE_MINUS_SRC_ALPHA : dst];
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

// IEC 61966-2-1 linear -> sRGB transfer for GLES 3.0 / WebGL2 glClearColor on SRGB8_ALPHA8 attachments.
function linearToSrgb(c) {
    const v = Math.max(0, Math.min(1, c));
    return v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
}

const BLIT_VS = `#version 300 es
out vec2 v_uv;
void main() {
    vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    v_uv = vec2(p.x, 1.0 - p.y);
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
`;

const BLIT_FS = `#version 300 es
precision highp float;
uniform sampler2D srcTex;
in vec2 v_uv;
out vec4 fragColor;
vec3 linearToSrgb(vec3 c) {
    vec3 lo = c * 12.92;
    vec3 hi = 1.055 * pow(max(c, vec3(0.0)), vec3(1.0 / 2.4)) - 0.055;
    return mix(lo, hi, step(vec3(0.0031308), c));
}
void main() {
    vec4 c = texture(srcTex, v_uv);
    fragColor = vec4(linearToSrgb(c.rgb), c.a);
}
`;

export function probeWebGl2() {
    try {
        const canvas = document.createElement("canvas");
        canvas.width = 1;
        canvas.height = 1;
        const gl = canvas.getContext("webgl2", {
            alpha: false, antialias: false, depth: false, stencil: false,
            preserveDrawingBuffer: false, powerPreference: "high-performance"
        });
        if (!gl) return null;
        const maxTextureDimension = gl.getParameter(gl.MAX_TEXTURE_SIZE) || 2048;
        const colorBufferFloat = !!gl.getExtension("EXT_color_buffer_float");
        gl.getExtension("WEBGL_lose_context")?.loseContext();
        return {maxTextureDimension, colorBufferFloat};
    } catch {
        return null;
    }
}

function compileShader(gl, type, source, label) {
    const shader = gl.createShader(type);
    gl.shaderSource(shader, source);
    gl.compileShader(shader);
    if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
        const log = gl.getShaderInfoLog(shader) || "unknown error";
        gl.deleteShader(shader);
        throw new Error("WebGL2 shader compile failed (" + label + "): " + log);
    }
    return shader;
}

function linkProgram(gl, vsSource, fsSource, label) {
    const vs = compileShader(gl, gl.VERTEX_SHADER, vsSource, label + ".vert");
    const fs = compileShader(gl, gl.FRAGMENT_SHADER, fsSource, label + ".frag");
    const prog = gl.createProgram();
    gl.attachShader(prog, vs);
    gl.attachShader(prog, fs);
    gl.linkProgram(prog);
    gl.deleteShader(vs);
    gl.deleteShader(fs);
    if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) {
        const log = gl.getProgramInfoLog(prog) || "unknown error";
        gl.deleteProgram(prog);
        throw new Error("WebGL2 program link failed (" + label + "): " + log);
    }
    return prog;
}

// One WebGL2 renderer owns the GPU objects for a single remote device generation.
export class WebGl2Renderer {
    constructor(canvas, init) {
        const gl = canvas.getContext("webgl2", {
            alpha: false, antialias: false, depth: false, stencil: false,
            preserveDrawingBuffer: false, powerPreference: "high-performance"
        });
        if (!gl) throw new Error("WebGL2 canvas unavailable");
        this.gl = gl;
        this.pending = new Map();
        this.canvas = canvas;
        this.entries = init.entryNames;
        this.essl = init.essl;
        this.essl3d = init.essl3d || null;
        this.buffers = new Map();
        this.textures = new Map();
        this.programs = new Map();
        this.programs3d = new Map();
        this.samplersById = new Map();
        this.bindGroupLayouts = new Map();
        this.bindGroups = new Map();
        this.renderPipelines = new Map();
        this.snapshots = new Map();
        this.screen = null;
        this.blitProgram = null;
        this.uniformData = new Float32Array(8);
        this.anisoExt = gl.getExtension("EXT_texture_filter_anisotropic");

        gl.getExtension("EXT_color_buffer_float");
        gl.disable(gl.CULL_FACE);
        gl.disable(gl.DEPTH_TEST);
        gl.enable(gl.SCISSOR_TEST);
        gl.enable(gl.BLEND);
        gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);

        this.vao = gl.createVertexArray();
        this.meshVao = gl.createVertexArray();
        this.progVao = gl.createVertexArray();
        this.blitVao = gl.createVertexArray();
        this.depthFbo = gl.createFramebuffer();
        this.progFbo = gl.createFramebuffer();
        gl.bindVertexArray(this.vao);
        this.ubo = gl.createBuffer();
        gl.bindBuffer(gl.UNIFORM_BUFFER, this.ubo);
        gl.bufferData(gl.UNIFORM_BUFFER, 32, gl.DYNAMIC_DRAW);
        gl.bindBufferBase(gl.UNIFORM_BUFFER, 0, this.ubo);

        this.samplers = [gl.NEAREST, gl.LINEAR].map(filter => {
            const s = gl.createSampler();
            gl.samplerParameteri(s, gl.TEXTURE_MIN_FILTER, filter);
            gl.samplerParameteri(s, gl.TEXTURE_MAG_FILTER, filter);
            gl.samplerParameteri(s, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
            gl.samplerParameteri(s, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
            return s;
        });

        this.dummy = gl.createTexture();
        gl.activeTexture(gl.TEXTURE0);
        gl.bindTexture(gl.TEXTURE_2D, this.dummy);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
        gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(4));
    }

    program(kind) {
        if (!this.programs.has(kind)) {
            const vsName = this.entries[2 * kind];
            const fsName = this.entries[2 * kind + 1];
            const gl = this.gl;
            const prog = linkProgram(gl, this.essl[vsName], this.essl[fsName], vsName);
            const block = gl.getUniformBlockIndex(prog, "FrameUniforms");
            if (block !== gl.INVALID_INDEX) gl.uniformBlockBinding(prog, block, 0);
            gl.useProgram(prog);
            for (const [name, unit] of [["texture0", 0], ["texture1", 1], ["backdrop", 2]]) {
                const loc = gl.getUniformLocation(prog, name);
                if (loc !== null) gl.uniform1i(loc, unit);
            }
            this.programs.set(kind, prog);
        }
        return this.programs.get(kind);
    }

    createTexture(reader) {
        const id = reader.uint(), w = reader.uint(), h = reader.uint();
        const type = reader.byte(), render = !!(reader.uint() & 2);
        const gl = this.gl;
        let internalFormat, format, glType;
        if (type === 2) {
            internalFormat = gl.R8; format = gl.RED; glType = gl.UNSIGNED_BYTE;
        } else if (type === 3) {
            internalFormat = gl.RGBA16F; format = gl.RGBA; glType = gl.HALF_FLOAT;
        } else if (type === 4) {
            internalFormat = gl.DEPTH_COMPONENT32F; format = gl.DEPTH_COMPONENT; glType = gl.FLOAT;
        } else if (type === 5) {
            internalFormat = gl.RGB10_A2; format = gl.RGBA; glType = gl.UNSIGNED_INT_2_10_10_10_REV;
        } else {
            internalFormat = render ? gl.SRGB8_ALPHA8 : gl.RGBA8;
            format = gl.RGBA; glType = gl.UNSIGNED_BYTE;
        }
        const texture = gl.createTexture();
        gl.activeTexture(gl.TEXTURE0);
        gl.bindTexture(gl.TEXTURE_2D, texture);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_BASE_LEVEL, 0);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAX_LEVEL, 0);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
        gl.texImage2D(gl.TEXTURE_2D, 0, internalFormat, w, h, 0, format, glType, null);
        let fbo = null;
        if (render && type !== 4) {
            fbo = gl.createFramebuffer();
            gl.bindFramebuffer(gl.FRAMEBUFFER, fbo);
            gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, texture, 0);
        }
        this.textures.set(id, {texture, fbo, w, h, type, internalFormat, format, glType, bpp: texelBytes[type]});
    }

    program3d(kind) {
        if (!this.programs3d.has(kind)) {
            const vsName = kind === 0 ? "vs_mesh3d_lit" : "vs_mesh3d_unlit";
            const fsName = kind === 0 ? "fs_mesh3d_lit" : "fs_mesh3d_unlit";
            const gl = this.gl;
            const prog = linkProgram(gl, this.essl3d[vsName], this.essl3d[fsName], vsName);
            const block = gl.getUniformBlockIndex(prog, "Mesh3dUniforms");
            if (block !== gl.INVALID_INDEX) gl.uniformBlockBinding(prog, block, 0);
            gl.useProgram(prog);
            const loc = gl.getUniformLocation(prog, "albedoTex");
            if (loc !== null) gl.uniform1i(loc, 0);
            this.programs3d.set(kind, prog);
        }
        return this.programs3d.get(kind);
    }

    ensureScreen(width, height) {
        if (this.screen && this.screen.w === width && this.screen.h === height) return this.screen;
        const gl = this.gl;
        if (this.screen) {
            gl.deleteFramebuffer(this.screen.fbo);
            gl.deleteTexture(this.screen.texture);
        }
        const texture = gl.createTexture();
        gl.activeTexture(gl.TEXTURE0);
        gl.bindTexture(gl.TEXTURE_2D, texture);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_BASE_LEVEL, 0);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAX_LEVEL, 0);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
        gl.texImage2D(gl.TEXTURE_2D, 0, gl.SRGB8_ALPHA8, width, height, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);
        const fbo = gl.createFramebuffer();
        gl.bindFramebuffer(gl.FRAMEBUFFER, fbo);
        gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, texture, 0);
        this.screen = {texture, fbo, w: width, h: height, type: 0, internalFormat: gl.SRGB8_ALPHA8,
            format: gl.RGBA, glType: gl.UNSIGNED_BYTE, bpp: 4};
        return this.screen;
    }

    snapshot(target) {
        const gl = this.gl;
        const key = target.internalFormat + "/" + target.w + "/" + target.h;
        let copy = this.snapshots.get(key);
        if (!copy) {
            const texture = gl.createTexture();
            gl.activeTexture(gl.TEXTURE2);
            gl.bindTexture(gl.TEXTURE_2D, texture);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_BASE_LEVEL, 0);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAX_LEVEL, 0);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
            gl.texImage2D(gl.TEXTURE_2D, 0, target.internalFormat, target.w, target.h,
                0, target.format, target.glType, null);
            copy = {texture};
            this.snapshots.set(key, copy);
        }
        gl.bindFramebuffer(gl.READ_FRAMEBUFFER, target.fbo);
        gl.activeTexture(gl.TEXTURE2);
        gl.bindTexture(gl.TEXTURE_2D, copy.texture);
        gl.copyTexSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 0, 0, target.w, target.h);
        gl.bindFramebuffer(gl.FRAMEBUFFER, target.fbo);
        return copy.texture;
    }

    presentScreen() {
        const gl = this.gl;
        const screen = this.screen;
        if (!screen) return;
        const w = screen.w, h = screen.h;
        if (!this.blitProgram) {
            this.blitProgram = linkProgram(gl, BLIT_VS, BLIT_FS, "screen_blit");
            gl.useProgram(this.blitProgram);
            gl.uniform1i(gl.getUniformLocation(this.blitProgram, "srcTex"), 0);
        }
        // Sample SRGB8_ALPHA8 (hardware sRGB -> linear) and re-encode linear -> sRGB into linear Canvas FBO 0.
        gl.disable(gl.SCISSOR_TEST);
        gl.disable(gl.BLEND);
        gl.bindFramebuffer(gl.FRAMEBUFFER, null);
        gl.viewport(0, 0, w, h);
        gl.bindVertexArray(this.blitVao);
        gl.useProgram(this.blitProgram);
        gl.activeTexture(gl.TEXTURE0);
        gl.bindTexture(gl.TEXTURE_2D, screen.texture);
        gl.bindSampler(0, this.samplers[0]);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        gl.bindVertexArray(this.vao);
        gl.enable(gl.BLEND);
        gl.enable(gl.SCISSOR_TEST);
    }

    uploadTexture(reader) {
        const tex = this.textures.get(reader.uint());
        const [x, y, w, h] = reader.rect();
        let data = reader.payload();
        if (tex.type === 1) {
            // Swap BGRA -> RGBA without mutating the shared wire buffer.
            const swapped = new Uint8Array(data.length);
            for (let i = 0; i < data.length; i += 4) {
                swapped[i] = data[i + 2];
                swapped[i + 1] = data[i + 1];
                swapped[i + 2] = data[i];
                swapped[i + 3] = data[i + 3];
            }
            data = swapped;
        } else if (tex.glType === this.gl.HALF_FLOAT) {
            const aligned = data.byteOffset % 2 === 0
                ? data : new Uint8Array(data);
            data = new Uint16Array(aligned.buffer, aligned.byteOffset, aligned.byteLength / 2);
        }
        const gl = this.gl;
        gl.activeTexture(gl.TEXTURE0);
        gl.bindTexture(gl.TEXTURE_2D, tex.texture);
        gl.texSubImage2D(gl.TEXTURE_2D, 0, x, y, w, h, tex.format, tex.glType, data);
    }

    createProgSampler(reader) {
        const gl = this.gl;
        const id = reader.uint();
        const minFilter = reader.byte() === 1 ? gl.LINEAR : gl.NEAREST;
        const magFilter = reader.byte() === 1 ? gl.LINEAR : gl.NEAREST;
        reader.byte(); // Textures allocate base level only; mip filtering follows minFilter.
        const wrapModes = [gl.CLAMP_TO_EDGE, gl.REPEAT, gl.MIRRORED_REPEAT];
        const wrapS = wrapModes[reader.byte()] ?? gl.CLAMP_TO_EDGE;
        const wrapT = wrapModes[reader.byte()] ?? gl.CLAMP_TO_EDGE;
        const wrapR = wrapModes[reader.byte()] ?? gl.CLAMP_TO_EDGE;
        const compareByte = reader.byte();
        const maxAnisotropy = reader.float();

        const sampler = gl.createSampler();
        gl.samplerParameteri(sampler, gl.TEXTURE_MIN_FILTER, minFilter);
        gl.samplerParameteri(sampler, gl.TEXTURE_MAG_FILTER, magFilter);
        gl.samplerParameteri(sampler, gl.TEXTURE_WRAP_S, wrapS);
        gl.samplerParameteri(sampler, gl.TEXTURE_WRAP_T, wrapT);
        gl.samplerParameteri(sampler, gl.TEXTURE_WRAP_R, wrapR);
        if (compareByte !== 255) {
            const compareFuncs = [gl.ALWAYS, gl.LESS, gl.LEQUAL, gl.GREATER, gl.GEQUAL];
            gl.samplerParameteri(sampler, gl.TEXTURE_COMPARE_MODE, gl.COMPARE_REF_TO_TEXTURE);
            gl.samplerParameteri(sampler, gl.TEXTURE_COMPARE_FUNC, compareFuncs[compareByte] ?? gl.LEQUAL);
        } else {
            gl.samplerParameteri(sampler, gl.TEXTURE_COMPARE_MODE, gl.NONE);
        }
        if (this.anisoExt && maxAnisotropy > 1.0) {
            gl.samplerParameterf(sampler, this.anisoExt.TEXTURE_MAX_ANISOTROPY_EXT, maxAnisotropy);
        }
        this.samplersById.set(id, sampler);
    }

    createBindGroupLayout(reader) {
        const id = reader.uint();
        const entryCount = reader.uint();
        const entries = [];
        const dynamicBindings = [];
        for (let i = 0; i < entryCount; i++) {
            const binding = reader.uint();
            const stageMask = reader.uint();
            const type = reader.byte();
            const name = reader.utf8();
            entries.push({binding, stageMask, type, name});
            if (type === 1) dynamicBindings.push(binding);
        }
        dynamicBindings.sort((a, b) => a - b);
        this.bindGroupLayouts.set(id, {entries, dynamicBindings});
    }

    createBindGroup(reader) {
        const id = reader.uint();
        const layoutId = reader.uint();
        const entryCount = reader.uint();
        const entries = [];
        for (let i = 0; i < entryCount; i++) {
            const binding = reader.uint();
            const kind = reader.byte();
            if (kind === 0) {
                const bufferId = reader.uint();
                const offset = reader.wide();
                const size = reader.wide();
                entries.push({binding, kind, bufferId, offset, size});
            } else if (kind === 1) {
                entries.push({binding, kind, textureId: reader.uint()});
            } else if (kind === 2) {
                entries.push({binding, kind, samplerId: reader.uint()});
            } else {
                throw new Error("Unknown bind group entry kind: " + kind);
            }
        }
        this.bindGroups.set(id, {layoutId, entries});
    }

    createRenderPipeline(reader) {
        const gl = this.gl;
        const id = reader.uint();
        const cacheKey = reader.utf8();
        reader.utf8(); // GLSL ES 3.00 always enters at main().
        const vsSource = reader.utf8();
        const hasFs = !!reader.byte();
        if (hasFs) reader.utf8();
        const fsSource = hasFs ? reader.utf8() : EMPTY_FS;

        const vertexLayoutCount = reader.uint();
        const vertexLayouts = [];
        for (let i = 0; i < vertexLayoutCount; i++) {
            const strideBytes = reader.uint();
            const stepMode = reader.byte();
            const attrCount = reader.uint();
            const attributes = [];
            for (let j = 0; j < attrCount; j++) {
                const location = reader.uint();
                const offsetBytes = reader.uint();
                const format = reader.byte();
                reader.utf8(); // semanticName
                reader.uint(); // semanticIndex
                attributes.push({location, offsetBytes, format});
            }
            vertexLayouts.push({strideBytes, stepMode, attributes});
        }

        const bindGroupLayoutCount = reader.uint();
        const layoutIds = [];
        for (let i = 0; i < bindGroupLayoutCount; i++) {
            layoutIds.push(reader.uint());
        }

        const topology = reader.byte();
        const cullMode = reader.byte();
        const depthTest = !!reader.byte();
        const depthWrite = !!reader.byte();
        const depthCompare = reader.byte();

        const colorFormatCount = reader.uint();
        for (let i = 0; i < colorFormatCount; i++) reader.byte();
        reader.byte(); // depthFormatOrMinus1
        const blendState = reader.byte();

        const program = linkProgram(gl, vsSource, fsSource, cacheKey);
        gl.useProgram(program);

        let uboSlot = 0;
        let texUnit = 0;
        const samplerUnits = [];
        const groupSlots = [];
        for (let g = 0; g < layoutIds.length; g++) {
            const layout = this.bindGroupLayouts.get(layoutIds[g]);
            const sortedEntries = [...layout.entries].sort((a, b) => a.binding - b.binding);
            const slots = new Map();
            const groupTexUnits = [];
            for (const entry of sortedEntries) {
                if (entry.type === 0 || entry.type === 1) {
                    const blockIndex = gl.getUniformBlockIndex(program, entry.name);
                    if (blockIndex !== gl.INVALID_INDEX) {
                        gl.uniformBlockBinding(program, blockIndex, uboSlot);
                    }
                    slots.set(entry.binding, {kind: "ubo", uboSlot, isDynamic: entry.type === 1});
                    uboSlot++;
                } else if (entry.type === 4 || entry.type === 5 || entry.type === 8) {
                    const loc = gl.getUniformLocation(program, entry.name);
                    if (loc !== null) gl.uniform1i(loc, texUnit);
                    slots.set(entry.binding, {kind: "tex", texUnit});
                    groupTexUnits.push(texUnit);
                    samplerUnits.push(texUnit);
                    texUnit++;
                }
            }
            let localSamplerIdx = 0;
            for (const entry of sortedEntries) {
                if (entry.type === 6 || entry.type === 7) {
                    const pairedUnit = groupTexUnits[localSamplerIdx] ?? samplerUnits[localSamplerIdx] ?? 0;
                    slots.set(entry.binding, {kind: "sampler", texUnit: pairedUnit});
                    localSamplerIdx++;
                }
            }
            groupSlots.push(slots);
        }

        this.renderPipelines.set(id, {
            program, vertexLayouts, topology, cullMode, depthTest, depthWrite,
            depthCompare, blendState, groupSlots, maxTexUnit: texUnit
        });
    }

    syncProgVertexAttribs(pipeline, vertexBuffers, vertexOffsetAdjust, instanceOffsetAdjust) {
        const gl = this.gl;
        for (let slot = 0; slot < pipeline.vertexLayouts.length; slot++) {
            const bound = vertexBuffers.get(slot);
            if (!bound) continue;
            const layout = pipeline.vertexLayouts[slot];
            const isInstance = layout.stepMode === 1;
            const adjust = isInstance ? instanceOffsetAdjust : vertexOffsetAdjust;
            const baseOffset = bound.offset + adjust * layout.strideBytes;
            gl.bindBuffer(gl.ARRAY_BUFFER, bound.buffer);
            for (const attr of layout.attributes) {
                gl.enableVertexAttribArray(attr.location);
                const attrOffset = baseOffset + attr.offsetBytes;
                switch (attr.format) {
                    case 0: case 1: case 2: case 3:
                        gl.vertexAttribPointer(attr.location, attr.format + 1, gl.FLOAT, false,
                            layout.strideBytes, attrOffset);
                        break;
                    case 4:
                        gl.vertexAttribIPointer(attr.location, 1, gl.UNSIGNED_INT,
                            layout.strideBytes, attrOffset);
                        break;
                    case 5:
                        gl.vertexAttribPointer(attr.location, 4, gl.UNSIGNED_BYTE, true,
                            layout.strideBytes, attrOffset);
                        break;
                    case 6:
                        gl.vertexAttribIPointer(attr.location, 4, gl.INT,
                            layout.strideBytes, attrOffset);
                        break;
                    default:
                        throw new Error("Unknown vertex attribute format: " + attr.format);
                }
                gl.vertexAttribDivisor(attr.location, isInstance ? 1 : 0);
            }
        }
    }

    batch(view) {
        const reader = new Reader(view);
        const count = reader.uint();
        const gl = this.gl;
        const {buffers, textures} = this;
        let target = null, viewport = null, scissor = null;
        let activeProgPipeline = null, activeIndexBuffer = null, activeIndexOffset = 0;
        let progColorCount = 0;
        const activeProgVertexBuffers = new Map();
        const end = view.byteLength;
        const hasPresent = end >= 38 && view.getUint8(end - 17) === 11;

        gl.bindVertexArray(this.vao);
        gl.bindBuffer(gl.UNIFORM_BUFFER, this.ubo);

        for (let i = 0; i < count; i++) {
            switch (reader.byte()) {
                case 1: {
                    const id = reader.uint(), size = reader.uint(), usage = reader.uint();
                    const bindTarget = (usage & 2) ? gl.ELEMENT_ARRAY_BUFFER
                        : (usage & 8) ? gl.UNIFORM_BUFFER : gl.ARRAY_BUFFER;
                    const buffer = gl.createBuffer();
                    gl.bindBuffer(bindTarget, buffer);
                    gl.bufferData(bindTarget, size, gl.STREAM_DRAW);
                    if (bindTarget === gl.UNIFORM_BUFFER) gl.bindBufferBase(gl.UNIFORM_BUFFER, 0, this.ubo);
                    buffers.set(id, {buffer, size, target: bindTarget});
                    break;
                }
                case 2: {
                    const entry = buffers.get(reader.uint());
                    const offset = reader.uint(), data = reader.payload();
                    gl.bindBuffer(entry.target, entry.buffer);
                    gl.bufferSubData(entry.target, offset, data);
                    if (entry.target === gl.UNIFORM_BUFFER) gl.bindBufferBase(gl.UNIFORM_BUFFER, 0, this.ubo);
                    break;
                }
                case 3: {
                    const id = reader.uint();
                    gl.deleteBuffer(buffers.get(id).buffer);
                    buffers.delete(id);
                    break;
                }
                case 4: this.createTexture(reader); break;
                case 5: this.uploadTexture(reader); break;
                case 6: {
                    const id = reader.uint();
                    const entry = textures.get(id);
                    if (entry.fbo) gl.deleteFramebuffer(entry.fbo);
                    gl.deleteTexture(entry.texture);
                    textures.delete(id);
                    break;
                }
                case 7: {
                    const id = reader.uint(), action = reader.byte(), clear = reader.vec();
                    viewport = scissor = reader.rect();
                    if (id === 0) {
                        const width = hasPresent ? view.getUint32(end - 8) : viewport[2];
                        const height = hasPresent ? view.getUint32(end - 4) : viewport[3];
                        if (this.canvas.width !== width) this.canvas.width = width;
                        if (this.canvas.height !== height) this.canvas.height = height;
                        target = this.ensureScreen(width, height);
                    } else {
                        target = textures.get(id);
                    }
                    gl.bindFramebuffer(gl.FRAMEBUFFER, target.fbo);
                    gl.viewport(...viewport);
                    if (action !== 1) {
                        gl.disable(gl.SCISSOR_TEST);
                        if (target.internalFormat === gl.SRGB8_ALPHA8) {
                            // WebGL2 glClear does not apply linear->sRGB encoding on SRGB8_ALPHA8 attachments.
                            gl.clearColor(linearToSrgb(clear[0]), linearToSrgb(clear[1]),
                                linearToSrgb(clear[2]), clear[3]);
                        } else {
                            gl.clearColor(...clear);
                        }
                        gl.clear(gl.COLOR_BUFFER_BIT);
                        gl.enable(gl.SCISSOR_TEST);
                    }
                    gl.scissor(...scissor);
                    break;
                }
                case 8:
                    scissor = reader.rect();
                    gl.scissor(...scissor);
                    break;
                case 9: {
                    const kind = reader.byte(), blend = reader.byte();
                    const {buffer} = buffers.get(reader.uint()), first = reader.uint(), instances = reader.uint();
                    const tex0 = reader.uint(), filter0 = reader.byte(), tex1 = reader.uint(), filter1 = reader.byte();
                    const params = reader.vec();
                    const advanced = params[2] > 0;
                    const resolve = id => id === 0xffffffff ? this.screen : id === 0 ? null : textures.get(id);
                    const source = resolve(tex0), auxiliary = resolve(tex1);
                    const feedback = (advanced || source === target || auxiliary === target)
                        ? this.snapshot(target) : null;

                    this.uniformData[0] = params[0];
                    this.uniformData[1] = params[1];
                    this.uniformData[2] = params[2];
                    this.uniformData[3] = params[3];
                    this.uniformData[4] = viewport[2];
                    this.uniformData[5] = viewport[3];
                    this.uniformData[6] = 0;
                    this.uniformData[7] = 0;
                    gl.bindBufferBase(gl.UNIFORM_BUFFER, 0, this.ubo);
                    gl.bufferSubData(gl.UNIFORM_BUFFER, 0, this.uniformData);

                    gl.useProgram(this.program(kind));
                    gl.blendFuncSeparate(...resolveBlend(gl, blend));
                    gl.bindSampler(0, this.samplers[filter0]);
                    gl.bindSampler(1, this.samplers[filter1]);
                    gl.activeTexture(gl.TEXTURE0);
                    gl.bindTexture(gl.TEXTURE_2D, source === target ? feedback : source ? source.texture : this.dummy);
                    gl.activeTexture(gl.TEXTURE1);
                    gl.bindTexture(gl.TEXTURE_2D, auxiliary === target ? feedback : auxiliary ? auxiliary.texture : this.dummy);
                    gl.activeTexture(gl.TEXTURE2);
                    gl.bindTexture(gl.TEXTURE_2D, advanced ? feedback : this.dummy);

                    gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
                    for (let loc = 0; loc < 4; loc++) {
                        gl.enableVertexAttribArray(loc);
                        gl.vertexAttribPointer(loc, 4, gl.FLOAT, false, 64, first + 16 * loc);
                        gl.vertexAttribDivisor(loc, 1);
                    }
                    gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, instances);
                    break;
                }
                case 10: break;
                case 11:
                    reader.at += 16;
                    this.presentScreen();
                    break;
                case 13: {
                    const colorId = reader.uint(), depthId = reader.uint(), action = reader.byte();
                    const clear = reader.vec(), clearDepth = !!reader.byte(), clearDepthVal = reader.float();
                    viewport = scissor = reader.rect();
                    target = colorId ? textures.get(colorId) : this.ensureScreen(viewport[2], viewport[3]);
                    const depth = textures.get(depthId);
                    gl.bindFramebuffer(gl.FRAMEBUFFER, this.depthFbo);
                    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, target.texture, 0);
                    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.TEXTURE_2D, depth.texture, 0);
                    gl.viewport(...viewport);
                    gl.bindVertexArray(this.meshVao);
                    gl.frontFace(gl.CW); // GlslEmitter flips clip-space Y into top-left FBO row 0.
                    let mask = 0;
                    if (action !== 1) {
                        if (target.internalFormat === gl.SRGB8_ALPHA8) {
                            gl.clearColor(linearToSrgb(clear[0]), linearToSrgb(clear[1]),
                                linearToSrgb(clear[2]), clear[3]);
                        } else {
                            gl.clearColor(...clear);
                        }
                        mask |= gl.COLOR_BUFFER_BIT;
                    }
                    if (clearDepth) {
                        gl.depthMask(true);
                        gl.clearDepth(clearDepthVal);
                        mask |= gl.DEPTH_BUFFER_BIT;
                    }
                    if (mask) {
                        gl.disable(gl.SCISSOR_TEST);
                        gl.clear(mask);
                        gl.enable(gl.SCISSOR_TEST);
                    }
                    gl.scissor(...scissor);
                    break;
                }
                case 14:
                    scissor = reader.rect();
                    gl.scissor(...scissor);
                    break;
                case 15: {
                    const kind = reader.byte(), blend = reader.byte();
                    const dTest = reader.byte(), dWrite = reader.byte(), cmpOp = reader.byte();
                    const cull = reader.byte(), topo = reader.byte();
                    const vbId = reader.uint(), vbOff = reader.uint(), vCount = reader.uint();
                    const ibId = reader.uint(), ibOff = reader.uint(), iCount = reader.uint();
                    const ubId = reader.uint(), ubOff = reader.uint();
                    const texId = reader.uint(), filter = reader.byte();
                    gl.useProgram(this.program3d(kind));
                    gl.blendFuncSeparate(...resolveBlend(gl, blend));
                    if (dTest) {
                        gl.enable(gl.DEPTH_TEST);
                        const funcs = [gl.ALWAYS, gl.LESS, gl.LEQUAL, gl.GREATER, gl.GEQUAL];
                        gl.depthFunc(funcs[cmpOp] ?? gl.LESS);
                    } else {
                        gl.disable(gl.DEPTH_TEST);
                    }
                    gl.depthMask(!!dWrite);
                    if (cull === 0) {
                        gl.disable(gl.CULL_FACE);
                    } else {
                        gl.enable(gl.CULL_FACE);
                        gl.cullFace(cull === 1 ? gl.BACK : gl.FRONT);
                    }
                    gl.bindBufferRange(gl.UNIFORM_BUFFER, 0, buffers.get(ubId).buffer, ubOff, 256);
                    gl.bindBuffer(gl.ARRAY_BUFFER, buffers.get(vbId).buffer);
                    for (let loc = 0; loc < 4; loc++) {
                        gl.enableVertexAttribArray(loc);
                        gl.vertexAttribPointer(loc, 4, gl.FLOAT, false, 64, vbOff + 16 * loc);
                        gl.vertexAttribDivisor(loc, 0);
                    }
                    gl.activeTexture(gl.TEXTURE0);
                    gl.bindTexture(gl.TEXTURE_2D, texId === 0 ? this.dummy
                        : texId === 0xffffffff ? this.screen.texture : textures.get(texId).texture);
                    gl.bindSampler(0, this.samplers[filter]);
                    const glMode = topo === 1 ? gl.LINES : gl.TRIANGLES;
                    if (ibId) {
                        gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, buffers.get(ibId).buffer);
                        gl.drawElements(glMode, iCount, gl.UNSIGNED_INT, ibOff);
                    } else {
                        gl.drawArrays(glMode, 0, vCount);
                    }
                    break;
                }
                case 16:
                    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, null, 0);
                    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.TEXTURE_2D, null, 0);
                    gl.bindVertexArray(this.vao);
                    gl.bindBufferBase(gl.UNIFORM_BUFFER, 0, this.ubo);
                    gl.disable(gl.DEPTH_TEST);
                    gl.disable(gl.CULL_FACE);
                    gl.depthMask(true);
                    gl.frontFace(gl.CCW);
                    break;
                case 17:
                    reader.byte();
                    break;
                case 18: this.createProgSampler(reader); break;
                case 19: {
                    const id = reader.uint();
                    const sampler = this.samplersById.get(id);
                    if (sampler) gl.deleteSampler(sampler);
                    this.samplersById.delete(id);
                    break;
                }
                case 20: this.createBindGroupLayout(reader); break;
                case 21: this.bindGroupLayouts.delete(reader.uint()); break;
                case 22: this.createBindGroup(reader); break;
                case 23: this.bindGroups.delete(reader.uint()); break;
                case 24: this.createRenderPipeline(reader); break;
                case 25: {
                    const id = reader.uint();
                    const pipeline = this.renderPipelines.get(id);
                    if (pipeline) gl.deleteProgram(pipeline.program);
                    this.renderPipelines.delete(id);
                    break;
                }
                case 26: {
                    const colorCount = reader.uint();
                    const colorSpecs = [];
                    let needsCanvasResize = false;
                    for (let c = 0; c < colorCount; c++) {
                        const texId = reader.uint();
                        const loadAction = reader.byte();
                        reader.byte(); // storeOp is advisory on WebGL2.
                        const clear = reader.vec();
                        if (texId === 0) needsCanvasResize = true;
                        colorSpecs.push({texId, loadAction, clear});
                    }
                    const hasDepth = !!reader.byte();
                    let depthSpec = null;
                    if (hasDepth) {
                        const texId = reader.uint();
                        const loadAction = reader.byte();
                        reader.byte(); // storeOp
                        const clearDepth = reader.float();
                        depthSpec = {texId, loadAction, clearDepth};
                    }
                    viewport = scissor = reader.rect();
                    if (needsCanvasResize) {
                        const width = hasPresent ? view.getUint32(end - 8) : viewport[2];
                        const height = hasPresent ? view.getUint32(end - 4) : viewport[3];
                        if (this.canvas.width !== width) this.canvas.width = width;
                        if (this.canvas.height !== height) this.canvas.height = height;
                    }
                    gl.bindFramebuffer(gl.FRAMEBUFFER, this.progFbo);
                    for (let slot = 0; slot < 4; slot++) {
                        gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0 + slot, gl.TEXTURE_2D, null, 0);
                    }
                    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.TEXTURE_2D, null, 0);
                    const resolvedColors = [];
                    if (colorSpecs.length === 0) {
                        gl.drawBuffers([gl.NONE]);
                        gl.readBuffer(gl.NONE);
                    } else {
                        const drawBuffers = [];
                        for (let c = 0; c < colorSpecs.length; c++) {
                            const spec = colorSpecs[c];
                            const tex = spec.texId ? textures.get(spec.texId) : this.ensureScreen(viewport[2], viewport[3]);
                            resolvedColors.push(tex);
                            gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0 + c, gl.TEXTURE_2D, tex.texture, 0);
                            drawBuffers.push(gl.COLOR_ATTACHMENT0 + c);
                        }
                        gl.drawBuffers(drawBuffers);
                        gl.readBuffer(gl.COLOR_ATTACHMENT0);
                    }
                    if (depthSpec) {
                        const depthTex = textures.get(depthSpec.texId);
                        gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.TEXTURE_2D, depthTex.texture, 0);
                    }
                    gl.viewport(...viewport);
                    gl.bindVertexArray(this.progVao);
                    gl.frontFace(gl.CW); // Match GlslEmitter top-left FBO row-0 convention.
                    gl.disable(gl.SCISSOR_TEST);
                    for (let c = 0; c < colorSpecs.length; c++) {
                        const spec = colorSpecs[c];
                        if (spec.loadAction !== 1) {
                            const clear = spec.clear;
                            const value = resolvedColors[c].internalFormat === gl.SRGB8_ALPHA8
                                ? [linearToSrgb(clear[0]), linearToSrgb(clear[1]), linearToSrgb(clear[2]), clear[3]]
                                : clear;
                            gl.clearBufferfv(gl.COLOR, c, value);
                        }
                    }
                    if (depthSpec && depthSpec.loadAction !== 1) {
                        gl.depthMask(true);
                        gl.clearBufferfv(gl.DEPTH, 0, [depthSpec.clearDepth]);
                    }
                    gl.enable(gl.SCISSOR_TEST);
                    gl.scissor(...scissor);
                    progColorCount = colorSpecs.length;
                    activeProgPipeline = null;
                    activeIndexBuffer = null;
                    activeIndexOffset = 0;
                    activeProgVertexBuffers.clear();
                    break;
                }
                case 27: {
                    const pipeline = this.renderPipelines.get(reader.uint());
                    activeProgPipeline = pipeline;
                    gl.useProgram(pipeline.program);
                    gl.blendFuncSeparate(...resolveBlend(gl, pipeline.blendState));
                    if (pipeline.depthTest) {
                        gl.enable(gl.DEPTH_TEST);
                        const funcs = [gl.ALWAYS, gl.LESS, gl.LEQUAL, gl.GREATER, gl.GEQUAL];
                        gl.depthFunc(funcs[pipeline.depthCompare] ?? gl.LESS);
                    } else {
                        gl.disable(gl.DEPTH_TEST);
                    }
                    gl.depthMask(pipeline.depthWrite);
                    if (pipeline.cullMode === 0) {
                        gl.disable(gl.CULL_FACE);
                    } else {
                        gl.enable(gl.CULL_FACE);
                        gl.cullFace(pipeline.cullMode === 1 ? gl.BACK : gl.FRONT);
                    }
                    break;
                }
                case 28: {
                    const groupIndex = reader.uint();
                    const groupId = reader.uint();
                    const dynamicCount = reader.uint();
                    const dynamicOffsets = new Array(dynamicCount);
                    for (let d = 0; d < dynamicCount; d++) dynamicOffsets[d] = reader.uint();
                    const group = this.bindGroups.get(groupId);
                    const layout = this.bindGroupLayouts.get(group.layoutId);
                    const dynamicOffsetByBinding = new Map();
                    for (let d = 0; d < layout.dynamicBindings.length; d++) {
                        dynamicOffsetByBinding.set(layout.dynamicBindings[d], dynamicOffsets[d] ?? 0);
                    }
                    const slots = activeProgPipeline.groupSlots[groupIndex];
                    for (const entry of group.entries) {
                        const slot = slots?.get(entry.binding);
                        if (!slot) continue;
                        if (entry.kind === 0 && slot.kind === "ubo") {
                            const dynamicOffset = slot.isDynamic ? (dynamicOffsetByBinding.get(entry.binding) ?? 0) : 0;
                            gl.bindBufferRange(gl.UNIFORM_BUFFER, slot.uboSlot,
                                buffers.get(entry.bufferId).buffer, entry.offset + dynamicOffset, entry.size);
                        } else if (entry.kind === 1 && slot.kind === "tex") {
                            const tex = entry.textureId === 0 ? this.dummy
                                : entry.textureId === 0xffffffff ? this.screen.texture
                                    : textures.get(entry.textureId).texture;
                            gl.activeTexture(gl.TEXTURE0 + slot.texUnit);
                            gl.bindTexture(gl.TEXTURE_2D, tex);
                        } else if (entry.kind === 2 && slot.kind === "sampler") {
                            gl.bindSampler(slot.texUnit, this.samplersById.get(entry.samplerId));
                        }
                    }
                    break;
                }
                case 29: {
                    const slot = reader.uint();
                    const bufId = reader.uint();
                    const bufOffset = reader.wide();
                    activeProgVertexBuffers.set(slot, {buffer: buffers.get(bufId).buffer, offset: bufOffset});
                    break;
                }
                case 30: {
                    const bufId = reader.uint();
                    activeIndexOffset = reader.wide();
                    activeIndexBuffer = buffers.get(bufId).buffer;
                    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, activeIndexBuffer);
                    break;
                }
                case 31: {
                    const vertexCount = reader.uint();
                    const instanceCount = reader.uint();
                    const firstVertex = reader.uint();
                    const firstInstance = reader.uint();
                    this.syncProgVertexAttribs(activeProgPipeline, activeProgVertexBuffers, 0, firstInstance);
                    const mode = activeProgPipeline.topology === 1 ? gl.LINES : gl.TRIANGLES;
                    gl.drawArraysInstanced(mode, firstVertex, vertexCount, instanceCount);
                    break;
                }
                case 32: {
                    const indexCount = reader.uint();
                    const instanceCount = reader.uint();
                    const firstIndex = reader.uint();
                    const baseVertex = reader.int();
                    const firstInstance = reader.uint();
                    this.syncProgVertexAttribs(activeProgPipeline, activeProgVertexBuffers, baseVertex, firstInstance);
                    const mode = activeProgPipeline.topology === 1 ? gl.LINES : gl.TRIANGLES;
                    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, activeIndexBuffer);
                    gl.drawElementsInstanced(mode, indexCount, gl.UNSIGNED_INT,
                        activeIndexOffset + firstIndex * 4, instanceCount);
                    break;
                }
                case 33: {
                    for (let slot = 0; slot < progColorCount; slot++) {
                        gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0 + slot, gl.TEXTURE_2D, null, 0);
                    }
                    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.TEXTURE_2D, null, 0);
                    if (activeProgPipeline) {
                        for (let u = 0; u < activeProgPipeline.maxTexUnit; u++) {
                            gl.bindSampler(u, null);
                        }
                    }
                    gl.drawBuffers([gl.COLOR_ATTACHMENT0]);
                    gl.readBuffer(gl.COLOR_ATTACHMENT0);
                    gl.bindVertexArray(this.vao);
                    gl.bindBufferBase(gl.UNIFORM_BUFFER, 0, this.ubo);
                    gl.disable(gl.DEPTH_TEST);
                    gl.disable(gl.CULL_FACE);
                    gl.depthMask(true);
                    gl.frontFace(gl.CCW);
                    activeProgPipeline = null;
                    activeIndexBuffer = null;
                    activeIndexOffset = 0;
                    activeProgVertexBuffers.clear();
                    progColorCount = 0;
                    break;
                }
                case 34:
                case 35:
                case 36:
                case 37:
                case 38:
                case 39:
                case 40:
                    throw new Error("Compute commands are not supported on WebGL2");
                case 41:
                    reader.byte(); // Explicit barrier scope marker; no-op on WebGL2.
                    break;
                default: throw new Error("Unknown GPU command");
            }
        }
        if (reader.at !== end) throw new Error("Invalid GPU packet length");
        return this.submitted();
    }

    // Let the browser flush the queue without blocking the UI thread on a GPU wait.
    submitted() {
        const gl = this.gl;
        const sync = gl.fenceSync(gl.SYNC_GPU_COMMANDS_COMPLETE, 0);
        if (!sync) return Promise.reject(new Error("WebGL2 fence creation failed"));
        gl.flush();
        return new Promise((resolve, reject) => {
            const poll = () => {
                const status = gl.clientWaitSync(sync, 0, 0);
                if (status === gl.TIMEOUT_EXPIRED) {
                    frame = requestAnimationFrame(poll);
                    return;
                }
                this.pending.delete(sync);
                gl.deleteSync(sync);
                if (status === gl.ALREADY_SIGNALED || status === gl.CONDITION_SATISFIED) resolve();
                else reject(new Error("WebGL2 fence wait failed"));
            };
            let frame = requestAnimationFrame(poll);
            this.pending.set(sync, () => {
                cancelAnimationFrame(frame);
                gl.deleteSync(sync);
                reject(new Error("WebGL2 renderer closed"));
            });
        });
    }

    close() {
        const gl = this.gl;
        for (const cancel of this.pending.values()) cancel();
        this.pending.clear();
        for (const {buffer} of this.buffers.values()) gl.deleteBuffer(buffer);
        for (const entry of this.textures.values()) {
            if (entry.fbo) gl.deleteFramebuffer(entry.fbo);
            gl.deleteTexture(entry.texture);
        }
        for (const copy of this.snapshots.values()) gl.deleteTexture(copy.texture);
        for (const prog of this.programs.values()) gl.deleteProgram(prog);
        for (const prog of this.programs3d.values()) gl.deleteProgram(prog);
        for (const sampler of this.samplersById.values()) gl.deleteSampler(sampler);
        for (const pipeline of this.renderPipelines.values()) gl.deleteProgram(pipeline.program);
        if (this.blitProgram) gl.deleteProgram(this.blitProgram);
        if (this.screen) {
            gl.deleteFramebuffer(this.screen.fbo);
            gl.deleteTexture(this.screen.texture);
        }
        for (const s of this.samplers) gl.deleteSampler(s);
        gl.deleteTexture(this.dummy);
        gl.deleteBuffer(this.ubo);
        gl.deleteFramebuffer(this.depthFbo);
        gl.deleteFramebuffer(this.progFbo);
        gl.deleteVertexArray(this.meshVao);
        gl.deleteVertexArray(this.progVao);
        gl.deleteVertexArray(this.blitVao);
        gl.deleteVertexArray(this.vao);
        this.buffers.clear();
        this.textures.clear();
        this.snapshots.clear();
        this.programs.clear();
        this.programs3d.clear();
        this.samplersById.clear();
        this.bindGroupLayouts.clear();
        this.bindGroups.clear();
        this.renderPipelines.clear();
        this.screen = null;
    }
}
