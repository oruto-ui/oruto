// Capture the actual canvas before the browser discards its drawing buffer.
probe.install = () => {
    const state = probe.gl = {indexed: 0, frames: 0, requests: 0};
    const automatic = new URLSearchParams(location.search).get("renderer") === "auto";
    Object.defineProperty(navigator, "gpu", {value: {requestAdapter: async () => {
        state.requests++;
        return null;
    }}});
    state.expectedRequests = automatic ? 1 : 0;
    probe.status = () => JSON.stringify({...state, renderer: document.getElementById("oruto")?.dataset.renderer});
    const api = WebGL2RenderingContext.prototype;
    const indexed = api.drawElements;
    api.drawElements = function (...args) {
        state.indexed++;
        return indexed.apply(this, args);
    };
    const draw = api.drawArrays;
    api.drawArrays = function (...args) {
        draw.apply(this, args);
        if (this.getParameter(this.DRAW_FRAMEBUFFER_BINDING) || this.isContextLost()) return;
        const width = this.drawingBufferWidth, height = this.drawingBufferHeight;
        const data = new Uint8Array(width * height * 4);
        this.readPixels(0, 0, width, height, this.RGBA, this.UNSIGNED_BYTE, data);
        const error = this.getError();
        if (error) state.error = "WebGL2 error " + error;
        const scale = devicePixelRatio;
        const offset = (x, y) => ((height - 1 - Math.floor(y * scale)) * width + Math.floor(x * scale)) * 4;
        const selected = (y, x = 13) => {
            const i = offset(x, y);
            return data[i + 2] > data[i] + 60;
        };
        let ink = 0, colored = 0;
        for (let y = 180; y < 199; y++) for (let x = 285; x < 405; x++) {
            if (data[offset(x, y)] < 120) ink++;
        }
        for (let y = 370; y < 600; y += 5) for (let x = 440; x < 840; x += 5) {
            const i = offset(x, y);
            if (Math.abs(data[i + 2] - data[i]) > 30) colored++;
        }
        state.frames++;
        const artwork = probe.artwork((x, y) => data.subarray(offset(x, y), offset(x, y) + 3));
        state.latest = {heading: probe.headingPixels(data, offset), artwork, width, height, ink, colored, tone: data[offset(90, 540)], surface: selected(157, 1000),
            ...Object.fromEntries(Object.entries(probe.rooms).map(([name, y]) => [name, selected(y)]))};
    };
};

async function probe(original, _context, frame) {
    const state = probe.gl;
    const canvas = () => document.getElementById("oruto");
    original.style.width = "1100px";
    original.style.height = "760px";
    async function waitFor(stage, condition) {
        state.stage = stage;
        const deadline = performance.now() + 12000;
        while (!condition()) {
            if (state.error) throw new Error(state.error);
            if (performance.now() > deadline) throw new Error("Timed out waiting for " + stage);
            await frame();
        }
        if (state.error) throw new Error(state.error);
    }
    function click(y, x = 90) {
        const target = canvas(), rect = target.getBoundingClientRect();
        for (const type of ["pointerdown", "pointerup"]) {
            target.dispatchEvent(new PointerEvent(type, {pointerType:"mouse", pointerId:1, isPrimary:true,
                bubbles:true, cancelable:true, button:0, buttons:type === "pointerdown" ? 1 : 0,
                clientX:rect.left + x, clientY:rect.top + y}));
        }
    }
    function ready() {
        const view = canvas();
        return view.dataset.renderer === "webgl2" && state.latest?.width === Math.round(view.clientWidth * devicePixelRatio)
            && state.latest.height === Math.round(view.clientHeight * devicePixelRatio);
    }
    await waitFor("WebGL2 Overview", () => ready() && state.latest.overview);
    if (state.requests !== state.expectedRequests) throw new Error("Incorrect WebGPU negotiation count");
    for (const [name, y] of Object.entries(probe.rooms)) {
        if (name === "overview") continue;
        click(y);
        await waitFor(name, () => ready() && state.latest[name]);
        if (name === "design" && state.latest.ink < 30) throw new Error("Missing WebGL2 text");
        if (name === "typography") await probe.checkHinting(state, click, waitFor);
        if (name === "graphics") {
            await probe.selectTab(3, waitFor);
            await waitFor("WebGL2 image", () => state.latest.artwork);
        }
        if (name === "platform") await waitFor("iframe", () => document.querySelector("iframe")?.getClientRects().length);
    }
    const before = state.indexed;
    await probe.clickSemantic("Data & Editing", waitFor);
    await probe.selectTab(4, waitFor);
    await probe.clickSemantic("3D Scientific", waitFor);
    await waitFor("depth-tested 3D chart", () => state.indexed > before && state.latest.surface && state.latest.colored > 100);
    click(probe.rooms.design);
    await waitFor("Controls", () => state.latest.design);
    click(22, canvas().clientWidth - 58);
    await waitFor("dark theme", () => state.latest.tone < 100);
    canvas().style.width = "1000px";
    await waitFor("resize", () => ready() && state.latest.design && state.latest.tone < 100);
    click(22, canvas().clientWidth - 58);
    await waitFor("light theme", () => state.latest.tone > 200);
    click(190, 320);
    await waitFor("editor", () => document.activeElement instanceof HTMLInputElement);
    const editor = document.activeElement;
    const gl = canvas().getContext("webgl2");
    const loss = gl.getExtension("WEBGL_lose_context");
    loss.loseContext();
    await waitFor("software recovery", () => canvas().dataset.renderer === "cpu" && canvas().width > 1);
    if (document.activeElement !== editor) throw new Error("Lost editor on WebGL2 context loss");
    const frames = state.frames;
    if (state.expectedRequests) {
        click(canvas().clientHeight - 57);
        await frame();
        await frame();
        click(canvas().clientHeight - 130);
    } else {
        loss.restoreContext();
    }
    await waitFor("WebGL2 retry", () => ready() && state.frames > frames && state.latest.design);
    if (canvas().getContext("webgl2") === gl) throw new Error("Reused a lost GL generation");
    if (!state.expectedRequests && document.activeElement !== editor) throw new Error("Lost editor on restoration");
    if (state.expectedRequests) {
        // A delayed restoration must not replace the user's new device.
        const replacement = canvas();
        loss.restoreContext();
        await waitFor("late restoration", () => !gl.isContextLost());
        await frame();
        await frame();
        if (canvas() !== replacement) throw new Error("Stale restoration replaced the active canvas");
    }
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
}
