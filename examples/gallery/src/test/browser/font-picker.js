// Shared geometry and search gestures for the gallery's 1x font probes.
async function until(label, ready, frame) {
    probe.status = () => JSON.stringify({label, scenario: probe.scenario, reads: probe.reads ?? probe.localReads,
        requests: probe.queries, bundled: probe.bundledReads});
    const deadline = performance.now() + 15000;
    while (!ready()) {
        if (performance.now() > deadline) throw new Error("Expected " + label);
        await frame();
    }
}

async function fontPicker(canvas, context, frame) {
    const wait = async () => {
        for (let i = 0; i < 5; i++) await frame();
    };
    function click(x, y) {
        const rect = canvas.getBoundingClientRect();
        for (const type of ["pointerdown", "pointerup"]) {
            canvas.dispatchEvent(new PointerEvent(type, {
                pointerType: "mouse", pointerId: 1, isPrimary: true, bubbles: true, cancelable: true,
                button: 0, buttons: type === "pointerup" ? 0 : 1, clientX: rect.left + x, clientY: rect.top + y
            }));
        }
    }
    const label = () => context.getImageData(885, 216, 140, 20).data.join();
    async function open() {
        click(1030, 226);
        await until("font picker", () => document.activeElement instanceof HTMLInputElement, frame);
    }
    async function choose(family) {
        click(465, 203);
        await until("search field", () => document.activeElement instanceof HTMLInputElement, frame);
        const input = document.activeElement;
        input.value = family;
        input.dispatchEvent(new InputEvent("input", {inputType: "insertText", data: family, bubbles: true}));
        await wait();
        input.dispatchEvent(new KeyboardEvent("keydown", {code: "Enter", key: "Enter", keyCode: 13, cancelable: true}));
        await until("picker dismissal", () => document.activeElement === canvas, frame);
        await wait();
    }

    canvas.style.width = "1100px";
    canvas.style.height = "760px";
    await until("overview", () => canvas.width === 1100 && canvas.height === 760, frame);
    await wait();
    const heading = () => context.getImageData(273, 95, 175, 32).data.join();
    return {click, label, open, choose, wait, heading};
}

// Overview needs the language menu's CJK and Arabic glyphs. Emoji should stay unloaded.
async function checkBundledFonts(frame, bundledUi) {
    await until("script fallbacks", () => probe.bundledReads.includes("GallerySansCJK") &&
        probe.bundledReads.includes("GallerySansArabic"), frame);
    const expected = bundledUi ? 3 : 2;
    if (probe.bundledReads.length !== expected || (bundledUi && probe.bundledReads[0] !== "NotoSansMongolian")) {
        throw new Error("Unexpected bundled font requests: " + probe.bundledReads);
    }
}
