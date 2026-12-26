// Capture the application's swap chain before the browser presents each submitted frame.
probe.install = () => {
    if (!navigator.gpu || !window.GPUCanvasContext) throw new Error("WebGPU is unavailable in this browser.");
    const state = probe.gpu = {draws: 0, indexed: 0, frames: 0, pending: new Set(),
        devices: 0, retiring: new WeakSet(), expectGpu: true};
    let current;
    probe.status = () => JSON.stringify({
        stage: state.stage, renderer: document.getElementById("oruto")?.dataset.renderer,
        devices: state.devices, draws: state.draws, indexed: state.indexed,
        frames: state.frames, pending: state.pending.size, latest: state.latest,
        alert: document.querySelector('[role="alert"]')?.textContent
    });
    const configure = GPUCanvasContext.prototype.configure;
    GPUCanvasContext.prototype.configure = function (config) {
        // A replacement canvas can be configured before it is attached to the document.
        if (this.canvas.isConnected && this.canvas.id !== "oruto") return configure.call(this, config);
        state.canvas = this.canvas;
        if (state.device !== config.device) {
            const device = state.device = config.device;
            state.devices++;
            state.latest = current = null;
            device.addEventListener("uncapturederror", e => state.error = e.error.message);
            device.lost.then(info => {
                if (!state.retiring.has(device)) state.error = "Unexpected device loss: " + info.message;
            });
        }
        return configure.call(this, config);
    };
    const getTexture = GPUCanvasContext.prototype.getCurrentTexture;
    GPUCanvasContext.prototype.getCurrentTexture = function () {
        const texture = getTexture.call(this);
        if (this.canvas === state.canvas) current = texture;
        return texture;
    };
    for (const name of ["draw", "drawIndexed"]) {
        const draw = GPURenderPassEncoder.prototype[name];
        GPURenderPassEncoder.prototype[name] = function (...args) {
            state.draws++;
            if (name === "drawIndexed") state.indexed++;
            return draw.apply(this, args);
        };
    }

    const submit = GPUQueue.prototype.submit;
    GPUQueue.prototype.submit = function (commands) {
        submit.call(this, commands);
        const device = state.device;
        if (!current || this !== device?.queue || state.retiring.has(device)) return;
        const texture = current;
        current = null;
        const {width, height, format} = texture;
        if (format !== "bgra8unorm" && format !== "rgba8unorm") throw new Error("Unexpected format: " + format);
        const frame = ++state.frames;
        const indexed = state.indexed;
        const stride = Math.ceil(width * 4 / 256) * 256;
        const buffer = state.device.createBuffer({
            size: stride * height, usage: GPUBufferUsage.COPY_DST | GPUBufferUsage.MAP_READ
        });
        const encoder = state.device.createCommandEncoder();
        encoder.copyTextureToBuffer({texture}, {buffer, bytesPerRow: stride}, [width, height]);
        submit.call(this, [encoder.finish()]);
        const pending = buffer.mapAsync(GPUMapMode.READ).then(() => {
            if (device !== state.device || frame <= state.latest?.frame) return;
            const data = new Uint8Array(buffer.getMappedRange());
            const scale = devicePixelRatio;
            const offset = (x, y) => Math.floor(y * scale) * stride + Math.floor(x * scale) * 4;
            const red = format === "bgra8unorm" ? 2 : 0;
            const selected = (y, x = 13) => {
                if (x * scale >= width) return false;
                const i = offset(x, y);
                return data[i + 3] === 255 && data[i + 2 - red] > data[i + red] + 60;
            };
            const green = (x, y) => {
                const i = offset(x, y);
                return data[i + 1] > data[i + 2 - red] + 20 && data[i + 1] > data[i + red] + 60;
            };
            // Look inside the editable project name, away from the border and caret.
            let ink = 0, hash = 0;
            for (let y = 136; y < 155; y++) for (let x = 285; x < 405; x++) {
                const i = offset(x, y);
                if (data[i + 3] === 255 && data[i + red] < 120) ink++;
            }
            // Exclude the navigation rail so a changing selection alone cannot pass.
            for (let y = 20; y < 500; y += 5) for (let x = 240; x < 940; x += 5) {
                hash = Math.imul(hash, 31) + data[offset(x, y) + red] | 0;
            }
            // Exclude the axes, legend, color bar and controls surrounding the surface.
            let colored = 0;
            for (let y = 370; y < 600; y += 5) for (let x = 440; x < 840; x += 5) {
                const i = offset(x, y);
                if (Math.abs(data[i + 2] - data[i]) > 30) colored++;
            }
            const rail = offset(90, 350);
            state.latest = {frame, width, height, ink, hash, colored, indexed, surface: selected(110, 1000),
                controls: selected(88), collections: selected(132),
                charts: selected(176), graphics: selected(220), overview: selected(264),
                handle: green(292, 250), moved: green(320, 174),
                tone: data[rail + red], alpha: data[rail + 3]};
        }).catch(error => state.error = String(error)).finally(() => {
            buffer.destroy();
            state.pending.delete(pending);
        });
        state.pending.add(pending);
    };
};

async function probe(canvas, _context, frame) {
    const state = probe.gpu;
    const scale = devicePixelRatio;
    async function waitFor(stage, condition) {
        state.stage = stage;
        const deadline = performance.now() + 15000;
        while (true) {
            if (state.error) throw new Error(state.error);
            if (state.expectGpu && document.getElementById("oruto")?.dataset.renderer === "cpu") {
                throw new Error("Unexpected fallback to CPU.");
            }
            if (condition()) return;
            if (performance.now() >= deadline) throw new Error("Timed out waiting for " + stage);
            await frame();
        }
    }

    function pointer(target, type, x, y) {
        const rect = target.getBoundingClientRect();
        target.dispatchEvent(new PointerEvent(type, {
            pointerType: "mouse", pointerId: 1, isPrimary: true, bubbles: true, cancelable: true,
            button: type === "pointermove" ? -1 : 0, buttons: type === "pointerup" ? 0 : 1,
            clientX: rect.left + x, clientY: rect.top + y
        }));
    }

    function click(target, y, x = 90) {
        pointer(target, "pointerdown", x, y);
        pointer(target, "pointerup", x, y);
    }

    function ready() {
        const image = state.latest;
        const target = document.getElementById("oruto");
        return target && target === state.canvas && target.dataset.renderer === "webgpu" && image?.alpha === 255
            && image.width === Math.round(target.clientWidth * scale)
            && image.height === Math.round(target.clientHeight * scale);
    }

    canvas.style.width = "1100px";
    canvas.style.height = "760px";
    await waitFor("WebGPU Controls and glyphs", () => ready() && state.latest.controls
        && state.latest.ink > 30 && state.latest.ink < 1000 && state.latest.tone > 200);
    const first = state.latest;
    for (const [name, y] of [["charts", 176], ["graphics", 220], ["overview", 264], ["collections", 132]]) {
        const draws = state.draws;
        const previous = state.latest.hash;
        click(canvas, y);
        await waitFor("WebGPU " + name, () => ready() && state.latest[name]
            && state.latest.hash !== previous && state.draws > draws);
        if (name === "charts") {
            const before = state.indexed;
            click(canvas, 98, 1010);
            await waitFor("indexed 3D chart surface", () => ready() && state.latest.charts
                && state.latest.indexed > before && state.latest.colored > 100);
        }
        if (name === "graphics") {
            if (!state.latest.handle) throw new Error("Missing WebGPU curve handle.");
            pointer(canvas, "pointerdown", 292, 250);
            pointer(canvas, "pointermove", 320, 174);
            pointer(canvas, "pointerup", 320, 174);
            await waitFor("updated WebGPU curve", () => state.latest.moved && !state.latest.handle);
        }
    }
    click(canvas, 308);
    await waitFor("WebGPU dark theme", () => ready() && state.latest.tone < 100);
    canvas.style.width = "1000px";
    canvas.style.height = "620px";
    await waitFor("resized WebGPU frame", () => ready() && state.latest.width !== first.width
        && state.latest.height !== first.height && state.latest.collections && state.latest.tone < 100);
    click(canvas, 308);
    await waitFor("WebGPU light theme", () => ready() && state.latest.tone > 200);
    click(canvas, 88);
    await waitFor("WebGPU return to Controls", () => ready() && state.latest.controls && state.latest.ink > 30);

    click(canvas, 145, 320);
    await waitFor("focused project name", () => document.activeElement instanceof HTMLInputElement);
    const editor = document.activeElement;

    // Ignore expected loss only for this generation. Recovery must produce new readbacks.
    async function drainDevice() {
        state.expectGpu = false;
        state.retiring.add(state.device);
        await waitFor("pending GPU readbacks", () => !state.pending.size);
    }
    const originalDevice = state.device;
    await drainDevice();
    originalDevice.destroy();
    let replacement;
    function cpuReady(previous) {
        replacement = document.getElementById("oruto");
        return replacement && replacement !== previous && replacement.dataset.renderer === "cpu"
            && replacement.width === Math.round(replacement.clientWidth * scale)
            && replacement.height === Math.round(replacement.clientHeight * scale);
    }
    function cpuSelected(y, previous = canvas) {
        if (!cpuReady(previous)) return false;
        const context = replacement.getContext("2d");
        const [r, , b, a] = context.getImageData(13 * scale, y * scale, 1, 1).data;
        if (a !== 255 || b <= r + 60) return false;
        if (y !== 88) return true;
        const data = context.getImageData(285 * scale, 136 * scale, 120 * scale, 19 * scale).data;
        let ink = 0;
        for (let i = 0; i < data.length; i += 4) if (data[i + 3] === 255 && data[i] < 120) ink++;
        return ink > 30;
    }
    await waitFor("CPU Controls and glyphs after device loss", () => cpuSelected(88));
    if (document.activeElement !== editor) throw new Error("Lost active editor while changing renderers.");
    click(replacement, 132);
    await waitFor("CPU navigation after device loss", () => cpuSelected(132));
    replacement.style.width = "1100px";
    replacement.style.height = "760px";
    await waitFor("restored CPU size", () => cpuSelected(132) && replacement.width === first.width);
    click(replacement, 176);
    await waitFor("CPU charts", () => cpuSelected(176));
    click(replacement, 98, 1010);
    await waitFor("software 3D surface", () => cpuSelected(176)
        && probe.hasSoftwareSurface(replacement.getContext("2d")));

    // Recover in place without navigating back to the Charts page or selecting its 3D tab again.
    const previousFrame = state.frames;
    const previousIndexed = state.indexed;
    click(replacement, replacement.clientHeight - 60);
    await waitFor("3D surface on a fresh WebGPU device", () => ready() && state.device !== originalDevice
        && state.latest.frame > previousFrame && state.latest.indexed > previousIndexed
        && state.latest.charts && state.latest.surface && state.latest.colored > 100);

    // Check the first software frame before any subsequent interaction can repair missing damage.
    const recovered = state.canvas;
    await drainDevice();
    click(recovered, recovered.clientHeight - 60);
    await waitFor("manual CPU handoff", () => cpuReady(recovered));
    const context = replacement.getContext("2d");
    if (!cpuSelected(176, recovered) || !probe.hasSoftwareSurface(context)) {
        throw new Error("The first CPU frame lost the active 3D chart.");
    }
    const pixels = context.getImageData(0, 0, replacement.width, replacement.height).data;
    for (let i = 3; i < pixels.length; i += 4) {
        if (!pixels[i]) throw new Error("Incomplete first CPU frame at pixel " + (i - 3) / 4);
    }
    click(replacement, 132);
    await waitFor("CPU navigation after manual switch", () => cpuSelected(132, recovered));
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
}
