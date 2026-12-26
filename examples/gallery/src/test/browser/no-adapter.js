// Exercise automatic renderer selection without requiring a physical GPU.
probe.install = () => {
    probe.requests = 0;
    const gpu = navigator.gpu ?? {};
    if (!navigator.gpu) Object.defineProperty(navigator, "gpu", {value: gpu});
    Object.defineProperty(gpu, "requestAdapter", {value: async () => {
        probe.requests++;
        return null;
    }});
    probe.status = () => JSON.stringify({
        adapterRequests: probe.requests, renderer: document.getElementById("oruto")?.dataset.renderer,
        alert: document.querySelector('[role="alert"]')?.textContent
    });
};

async function probe(_canvas, _context, frame) {
    if (new URLSearchParams(location.search).has("renderer")) throw new Error("Expected the default renderer.");
    const scale = devicePixelRatio;
    async function waitForPage(y) {
        const deadline = performance.now() + 15000;
        while (performance.now() < deadline) {
            const canvas = document.getElementById("oruto");
            if (canvas?.dataset.renderer === "cpu" && canvas.width > 1) {
                if (!probe.requests) throw new Error("Automatic selection skipped requestAdapter.");
                const context = canvas.getContext("2d");
                const [r, , b, a] = context.getImageData(13 * scale, y * scale, 1, 1).data;
                if (a === 255 && b > r + 60) return canvas;
            }
            await frame();
        }
        throw new Error("Missing CPU page at navigation position " + y);
    }

    const canvas = await waitForPage(88);
    const rect = canvas.getBoundingClientRect();
    for (const type of ["pointerdown", "pointerup"]) {
        canvas.dispatchEvent(new PointerEvent(type, {
            pointerType: "mouse", pointerId: 1, isPrimary: true, bubbles: true, cancelable: true,
            button: 0, buttons: type === "pointerdown" ? 1 : 0, clientX: rect.left + 90, clientY: rect.top + 132
        }));
    }
    await waitForPage(132);
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
}
