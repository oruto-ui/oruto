// Injected before the gallery launcher so startup errors reach the smoke runner.
(() => {
    let reported = false;
    const name = document.currentScript?.dataset.probe ?? "gallery";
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
        const body = message === "PASS" ? message : [name, message, probe.status?.(), ...diagnostics].join("\n");
        fetch("/result", { method: "POST", body });
    }
    window.addEventListener("error", event => report(event.error?.stack ?? event.message));
    window.addEventListener("unhandledrejection", event => report(event.reason?.stack ?? String(event.reason)));
    setTimeout(() => report("Gallery probe timed out."), 55000);
    // Logical centers in the standard-density shared gallery shell.
    probe.rooms = {overview: 102, controls: 166, typography: 202, collections: 266, editor: 302,
        graphics: 366, webview: 402, desktop: 438, charts: 474};
    probe.scrollGraphics = canvas => {
        const rect = canvas.getBoundingClientRect();
        canvas.dispatchEvent(new WheelEvent("wheel", {clientX: rect.left + 254, clientY: rect.top + 400,
            deltaY: 3400, bubbles: true, cancelable: true}));
    };
    // Require the selected 3D tab as well as a filled plot, since the previous tab also has colored lines.
    probe.hasSoftwareSurface = context => {
        const scale = devicePixelRatio;
        const [r, , b] = context.getImageData(1000 * scale, 157 * scale, 1, 1).data;
        if (b <= r + 60) return false;
        const pixels = context.getImageData(440 * scale, 370 * scale, 400 * scale, 230 * scale).data;
        let colored = 0;
        for (let i = 0; i < pixels.length; i += 4) if (Math.abs(pixels[i + 2] - pixels[i]) > 30) colored++;
        return colored > 10000 * scale * scale;
    };
    // Geometry probes use one language independently of the machine running Chromium.
    Object.defineProperty(navigator, "language", {configurable: true, value: "en-US"});
    // Never enumerate or read fonts on the test machine.
    probe.permission = "granted";
    probe.queries = 0;
    probe.localReads = [];
    probe.families = ["Segoe UI"];
    Object.defineProperty(window, "queryLocalFonts", {value: async () => {
        probe.queries++;
        return probe.catalog();
    }});
    const permissionsQuery = navigator.permissions.query.bind(navigator.permissions);
    navigator.permissions.query = info => info.name === "local-fonts"
        ? Promise.resolve({state: probe.permission}) : permissionsQuery(info);
    probe.fontBlob = async fixture => {
        const response = await fetch("/fixture/" + fixture);
        if (!response.ok) throw new Error("Missing font fixture: " + fixture);
        return response.blob();
    };
    probe.catalog = () => probe.families.map(family => ({
        family, style: "Regular", postscriptName: family,
        async blob() {
            probe.localReads.push(family);
            return probe.fontBlob(family === "Microsoft YaHei UI" ? "cjk" :
                family === "Noto Sans Arabic" ? "arabic" : "ui");
        }
    }));
    probe.install?.();

    const frame = () => new Promise(resolve => requestAnimationFrame(resolve));
    window.addEventListener("load", async () => {
        await probe.beforeStartup?.(frame);
        const canvas = document.querySelector("canvas#oruto");
        let context;
        // Acquiring a 2D context before the renderer is bound would permanently disable WebGPU.
        if (new URLSearchParams(location.search).get("renderer") === "cpu") {
            const deadline = performance.now() + 20000;
            while (canvas.dataset.renderer !== "cpu") {
                const alert = document.querySelector('#startup [role="alert"]');
                if (alert?.getClientRects().length && alert.textContent.trim()) throw new Error(alert.textContent);
                if (canvas.dataset.renderer === "webgpu" || performance.now() > deadline) {
                    throw new Error("Expected CPU renderer, got " + (canvas.dataset.renderer ?? "none"));
                }
                await frame();
            }
            context = canvas.getContext("2d");
        }
        await probe(canvas, context, frame);
        if (document.getElementById("startup")) throw new Error("Startup UI remained after mounting.");
        if (!probe.beforeStartup && (probe.queries !== 1 || probe.localReads[0] !== "Segoe UI")) {
            throw new Error("Expected startup with the pre-authorized UI font.");
        }
        report("PASS");
    });
})();
