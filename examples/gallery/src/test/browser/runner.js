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
        const body = message === "PASS" ? message : [message, ...diagnostics].join("\n");
        fetch("/result", { method: "POST", body });
    }
    window.addEventListener("error", event => report(event.error?.stack ?? event.message));
    window.addEventListener("unhandledrejection", event => report(String(event.reason)));

    const frame = () => new Promise(resolve => requestAnimationFrame(resolve));
    window.addEventListener("load", async () => {
        const canvas = document.querySelector("canvas#oruto");
        const context = canvas.getContext("2d");
        await probe(canvas, context, frame);
        report("PASS");
    });
})();
