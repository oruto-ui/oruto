// Injected before the launcher so startup errors reach the smoke runner.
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

        // Sample away from the button label in physical pixels.
        function color(row = canvas.height / 2) {
            const [r, g, b, a] = context.getImageData(canvas.width / 4, row, 1, 1).data;
            if (a === 255 && b > g && b > r + 60) return "blue";
            if (a === 255 && r > g && g > b && r > b + 60) return "orange";
            return `rgba(${r}, ${g}, ${b}, ${a})`;
        }

        async function waitFor(label, ready) {
            const deadline = performance.now() + 10000;
            while (!ready()) {
                if (performance.now() > deadline) {
                    throw new Error(`Expected ${label}, got ${color()} at ${canvas.width}x${canvas.height}`);
                }
                await frame();
            }
        }

        function pointer(type, outside = false) {
            const rect = canvas.getBoundingClientRect();
            canvas.dispatchEvent(new PointerEvent(type, {
                pointerType: "mouse", pointerId: 1, isPrimary: true, bubbles: true, cancelable: true,
                button: type === "pointermove" ? -1 : 0, buttons: type === "pointerup" ? 0 : 1,
                clientX: outside ? rect.left - 10 : rect.left + rect.width / 2,
                clientY: rect.top + rect.height / 2
            }));
        }

        function space() {
            for (const type of ["keydown", "keyup"]) {
                canvas.dispatchEvent(new KeyboardEvent(type, { code: "Space", key: " ", keyCode: 32, cancelable: true }));
            }
        }

        await waitFor("initial blue frame", () => color() === "blue");
        const expectedWidth = Math.round(canvas.clientWidth * devicePixelRatio);
        const expectedHeight = Math.round(canvas.clientHeight * devicePixelRatio);
        if (canvas.width !== expectedWidth || canvas.height !== expectedHeight) {
            throw new Error("Canvas resolution does not match the device scale.");
        }
        // The bottom of the button falls in the final, partially filled transfer band.
        if (color(canvas.height * 0.8) !== "blue") throw new Error("Missing lower button pixels.");
        const label = context.getImageData(canvas.width / 4, canvas.height / 4,
            canvas.width / 2, canvas.height / 2).data;
        let ink = 0;
        for (let i = 0; i < label.length; i += 4) {
            if (label[i] > 220 && label[i + 1] > 220 && label[i + 2] > 220 && label[i + 3] > 220) ink++;
        }
        if (ink < 10) throw new Error("No visible label on the button.");

        canvas.focus();
        space();
        await waitFor("keyboard activation before any pointer input", () => color() === "orange");
        space();
        await waitFor("blue after second Space", () => color() === "blue");
        canvas.blur();
        pointer("pointerdown");
        pointer("pointermove", true);
        pointer("pointerup", true);
        await frame();
        await frame();
        if (color() !== "blue") throw new Error("Releasing outside activated the button.");

        pointer("pointerdown");
        pointer("pointerup");
        await waitFor("orange after click", () => color() === "orange");
        if (color(canvas.height * 0.8) !== "orange") throw new Error("Stale pixels after click.");
        const { width, height } = canvas;
        const rect = canvas.getBoundingClientRect();
        canvas.style.width = `${rect.width * 0.8}px`;
        canvas.style.height = `${rect.height * 0.8}px`;
        await waitFor("resized orange frame", () =>
            canvas.width !== width && canvas.height !== height && color() === "orange");
        pointer("pointerdown");
        pointer("pointerup");
        await waitFor("blue after second click", () => color() === "blue");
        if (document.activeElement !== canvas) throw new Error("Pointer did not focus the canvas.");
        space();
        await waitFor("orange after Space", () => color() === "orange");
        window.dispatchEvent(new PageTransitionEvent("pagehide", { persisted: true }));
        pointer("pointerdown");
        pointer("pointerup");
        await waitFor("active canvas after page cache suspension", () => color() === "blue");
        window.dispatchEvent(new PageTransitionEvent("pagehide"));
        pointer("pointerdown");
        pointer("pointerup");
        await frame();
        await frame();
        if (color() !== "blue") throw new Error("Closed canvas still accepts input.");
        report("PASS");
    });
})();
