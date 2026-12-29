// Both real browser APIs must be available for this test.
probe.install = () => {
    const state = probe.switches = {gpu: 0, gl: 0, rejectShader: false};
    const configure = GPUCanvasContext.prototype.configure;
    GPUCanvasContext.prototype.configure = function (config) {
        state.device = config.device;
        state.gpu++;
        return configure.call(this, config);
    };
    const api = WebGL2RenderingContext.prototype;
    const draw = api.drawArrays;
    api.drawArrays = function (...args) {
        draw.apply(this, args);
        if (this.getParameter(this.DRAW_FRAMEBUFFER_BINDING) === null) state.gl++;
    };
    const source = api.shaderSource;
    api.shaderSource = function (shader, code) {
        if (state.rejectShader) {
            state.rejected = true;
            code = "invalid shader";
        }
        source.call(this, shader, code);
    };
    probe.status = () => JSON.stringify({...state, renderer: document.getElementById("oruto")?.dataset.renderer});
};

async function probe(_canvas, _context, frame) {
    const state = probe.switches;
    const canvas = () => document.getElementById("oruto");
    const active = id => canvas().dataset.renderer === id && canvas().width > 1;
    async function waitFor(stage, condition) {
        state.stage = stage;
        const deadline = performance.now() + 15000;
        while (!condition()) {
            if (performance.now() > deadline) throw new Error("Timed out waiting for " + stage);
            await frame();
        }
    }
    function click(y, x = 90) {
        const target = canvas(), rect = target.getBoundingClientRect();
        for (const type of ["pointerdown", "pointerup"]) {
            target.dispatchEvent(new PointerEvent(type, {pointerType:"mouse", pointerId:1, isPrimary:true,
                bubbles:true, cancelable:true, button:0, buttons:type === "pointerdown" ? 1 : 0,
                clientX:rect.left + x, clientY:rect.top + y}));
        }
    }
    async function select(row) {
        click(canvas().clientHeight - 57);
        await frame();
        await frame();
        click(canvas().clientHeight - 162 + row * 32);
    }
    await waitFor("automatic WebGPU", () => active("webgpu") && state.gpu === 1);
    if (performance.getEntriesByType("resource").some(r => r.name.includes("webgl2"))) {
        throw new Error("WebGPU startup fetched WebGL2 assets");
    }
    const semantics = document.querySelector('[data-oruto-semantics="oruto"]');
    if (!semantics?.firstElementChild) throw new Error("Missing WebGPU semantics");
    await probe.clickSemantic("Hybrid & Platform", waitFor);
    await waitFor("preview", () => document.querySelector("iframe")?.getClientRects().length);
    const preview = document.querySelector("iframe");
    state.device.destroy();
    await waitFor("automatic WebGL2 fallback", () => active("webgl2") && state.gl > 0);
    await select(0);
    await waitFor("direct WebGL2 to WebGPU", () => active("webgpu") && state.gpu === 2);
    const count = state.gl;
    await select(1);
    await waitFor("direct WebGPU to WebGL2", () => active("webgl2") && state.gl > count);
    await select(2);
    await waitFor("manual software", () => active("cpu"));
    state.rejectShader = true;
    await select(1);
    await waitFor("shader failure recovery", () => state.rejected && active("cpu"));
    if (!preview.isConnected || preview !== document.querySelector("iframe")) {
        throw new Error("Renderer changes remounted the preview");
    }
    if (!semantics.isConnected || document.querySelectorAll("[data-oruto-semantics]").length !== 1
            || canvas().getAttribute("aria-owns") !== semantics.firstElementChild?.id) {
        throw new Error("Renderer changes lost or duplicated the semantic tree");
    }
    await probe.clickSemantic("Controls & Forms", waitFor);
    await waitFor("software navigation", () => !preview.isConnected);
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
}
