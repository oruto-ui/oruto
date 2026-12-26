// Injected before the gallery launcher so startup errors reach the smoke runner.
(() => {
    let reported = false;
    const diagnostics = [];
    for (const method of ["log", "warn", "error"]) {
        const original = console[method];
        console[method] = (...args) => {
            if (diagnostics.length < 40) diagnostics.push(args.map(String).join(" "));
            original(...args);
        };
    }
    function report(message) {
        if (reported) return;
        reported = true;
        const body = message === "PASS" ? message : [message, probe.status?.(), ...diagnostics].join("\n");
        fetch("/result", { method: "POST", body });
    }
    window.addEventListener("error", event => report(event.error?.stack ?? event.message));
    window.addEventListener("unhandledrejection", event => report(event.reason?.stack ?? String(event.reason)));
    setTimeout(() => report("Gallery probe timed out."), 55000);
    probe.install?.();

    const frame = () => new Promise(resolve => requestAnimationFrame(resolve));
    window.addEventListener("load", async () => {
        const canvas = document.querySelector("canvas#oruto");
        let context;
        // Acquiring a 2D context before the renderer is bound would permanently disable WebGPU.
        if (new URLSearchParams(location.search).get("renderer") === "cpu") {
            const deadline = performance.now() + 20000;
            while (canvas.dataset.renderer !== "cpu") {
                const alert = document.querySelector('[role="alert"]');
                if (alert) throw new Error(alert.textContent);
                if (canvas.dataset.renderer === "webgpu" || performance.now() > deadline) {
                    throw new Error("Expected CPU renderer, got " + (canvas.dataset.renderer ?? "none"));
                }
                await frame();
            }
            context = canvas.getContext("2d");
        }
        await probe(canvas, context, frame);
        report("PASS");
    });
})();
