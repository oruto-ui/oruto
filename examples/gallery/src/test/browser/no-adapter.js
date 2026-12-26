// Exercise automatic renderer selection without requiring a physical GPU.
probe.install = () => {
    probe.requests = 0;
    Object.defineProperty(window, "WebGL2RenderingContext", {value: undefined});
    const gpu = navigator.gpu ?? {};
    if (!navigator.gpu) Object.defineProperty(navigator, "gpu", {value: gpu});
    Object.defineProperty(gpu, "requestAdapter", {value: () => {
        if (++probe.requests === 2) {
            probe.retry = Promise.withResolvers();
            return probe.retry.promise;
        }
        return Promise.resolve(null);
    }});
    probe.status = () => JSON.stringify({
        stage: probe.stage, adapterRequests: probe.requests, renderer: document.getElementById("oruto")?.dataset.renderer,
        alert: document.querySelector('[role="alert"]')?.textContent
    });
};

async function probe(_canvas, _context, frame) {
    if (new URLSearchParams(location.search).has("renderer")) throw new Error("Expected the default renderer.");
    const scale = devicePixelRatio;
    let original;
    async function waitFor(stage, ready) {
        probe.stage = stage;
        const deadline = performance.now() + 15000;
        while (performance.now() < deadline) {
            const canvas = document.getElementById("oruto");
            if (original && (canvas !== original || canvas.dataset.renderer !== "cpu")) {
                throw new Error("An unsuccessful WebGPU retry displaced the CPU canvas.");
            }
            if (probe.requests > 2) throw new Error("Unexpected additional adapter request.");
            if (canvas?.dataset.renderer === "cpu" && canvas.width > 1) {
                if (!probe.requests) throw new Error("Automatic selection skipped requestAdapter.");
                if (ready(canvas)) return canvas;
            }
            await frame();
        }
        throw new Error("Timed out waiting for " + stage);
    }

    function selected(canvas, y) {
        const [r, , b, a] = canvas.getContext("2d").getImageData(13 * scale, y * scale, 1, 1).data;
        return a === 255 && b > r + 60;
    }

    function click(y) {
        const rect = original.getBoundingClientRect();
        for (const type of ["pointerdown", "pointerup"]) {
            original.dispatchEvent(new PointerEvent(type, {
                pointerType: "mouse", pointerId: 1, isPrimary: true, bubbles: true, cancelable: true,
                button: 0, buttons: type === "pointerdown" ? 1 : 0, clientX: rect.left + 90, clientY: rect.top + y
            }));
        }
    }

    const {overview, controls, collections} = probe.rooms;
    original = await waitFor("initial CPU Overview", canvas => selected(canvas, overview));
    if (probe.requests !== 1) throw new Error("Expected one automatic adapter request.");
    click(original.clientHeight - 57);
    await frame();
    await frame();
    click(original.clientHeight - 162);
    await waitFor("manual adapter request", () => probe.retry !== undefined);
    // A second selection must not start another negotiation.
    click(original.clientHeight - 57);
    await frame();
    await frame();
    click(original.clientHeight - 162);
    click(collections);
    await waitFor("CPU navigation during negotiation", canvas => selected(canvas, collections));

    // Release the adapter request only after a new CPU frame has been presented.
    probe.retry.resolve(null);
    await frame();
    await frame();
    if (!selected(original, collections)) throw new Error("Failed retry reset the selected page.");
    click(controls);
    await waitFor("CPU navigation after failed retry", canvas => selected(canvas, controls));
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
}
