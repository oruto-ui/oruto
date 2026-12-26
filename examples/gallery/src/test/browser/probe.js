// Exercises the compiled gallery at 1x scale, in CSS pixels.
async function probe(canvas, context, frame) {
    function pixel(x, y) {
        return context.getImageData(x, y, 1, 1).data;
    }

    function selected(y) {
        const [r, , b, a] = pixel(13, y);
        return a === 255 && b > r + 60;
    }

    async function waitFor(label, ready) {
        const deadline = performance.now() + 20000;
        while (!ready()) {
            if (performance.now() > deadline) {
                const rail = [88, 132, 176, 220, 264, 350].map(y => pixel(13, y).join(","));
                throw new Error(`Expected ${label} at ${canvas.width}x${canvas.height}, rail: ${rail.join(" | ")}`);
            }
            await frame();
        }
    }

    function pointer(type, x, y) {
        const rect = canvas.getBoundingClientRect();
        canvas.dispatchEvent(new PointerEvent(type, {
            pointerType: "mouse", pointerId: 1, isPrimary: true, bubbles: true, cancelable: true,
            button: type === "pointermove" ? -1 : 0, buttons: type === "pointerup" ? 0 : 1,
            clientX: rect.left + x, clientY: rect.top + y
        }));
    }

    function click(y, x = 90) {
        pointer("pointerdown", x, y);
        pointer("pointerup", x, y);
    }

    // Intercept the download request so the smoke test never saves a file on the host.
    async function exportChart() {
        let download;
        const capture = event => {
            const link = event.target;
            if (!(link instanceof HTMLAnchorElement) || !link.download) return;
            event.preventDefault();
            download = {name: link.download, blob: fetch(link.href).then(response => response.blob())};
        };
        document.addEventListener("click", capture, true);
        try {
            click(188, 1033);
            await waitFor("chart download", () => download !== undefined);
            const blob = await download.blob;
            if (download.name !== "oruto-chart-export.pdf" || blob.type !== "application/pdf") {
                throw new Error("Incorrect chart download metadata.");
            }
            const bytes = new Uint8Array(await blob.arrayBuffer());
            // Decode one byte per code unit to validate the cross-reference offset.
            const pdf = new TextDecoder("latin1").decode(bytes);
            const trailer = /startxref\s+(\d+)\s+%%EOF\s*$/.exec(pdf);
            if (!pdf.startsWith("%PDF-") || !trailer || !pdf.startsWith("xref", Number(trailer[1]))
                || !pdf.includes("/FontFile2") || !pdf.includes("/ToUnicode")) {
                throw new Error(`Invalid chart PDF (${bytes.length} bytes).`);
            }
        } finally {
            document.removeEventListener("click", capture, true);
        }
    }

    async function graphics() {
        const green = (x, y) => {
            const [r, g, b] = pixel(x, y);
            return g > b + 20 && g > r + 60;
        };
        if (!green(292, 250)) throw new Error("Missing curve handle.");
        pointer("pointerdown", 292, 250);
        pointer("pointermove", 320, 174);
        pointer("pointerup", 320, 174);
        await waitFor("dragged curve", () => green(320, 174) && !green(292, 250));
        click(313, 590);
        await waitFor("reset curve", () => green(292, 250));
        const lensArea = () => context.getImageData(600, 520, 90, 70).data;
        const before = lensArea();
        pointer("pointerdown", 660, 559);
        pointer("pointermove", 858, 540);
        pointer("pointerup", 858, 540);
        await waitFor("dragged glass lens", () => lensArea().some((value, i) => value !== before[i]));
        click(303, 799);
        await waitFor("smooth motion preset", () => green(799, 142));
    }

    // Ignore the rail when comparing pages, so navigation alone cannot satisfy the test.
    function workspace() {
        const pixels = context.getImageData(240, 20, 700, 480).data;
        let ink = 0, hash = 0;
        for (let i = 0; i < pixels.length; i += 4) {
            if (pixels[i + 3] && pixels[i] < 180) ink++;
            hash = Math.imul(hash, 31) + pixels[i] | 0;
        }
        if (ink < 100) throw new Error("Gallery workspace is empty.");
        return hash;
    }

    canvas.style.width = "1100px";
    canvas.style.height = "760px";
    await waitFor("Controls", () => canvas.width === 1100 && canvas.height === 760 && selected(88));

    // Turn off live configuration sync, then check its state after leaving the form.
    const syncEnabled = () => {
        const [r, , b] = pixel(680, 282);
        return b > r + 60;
    };
    if (!syncEnabled()) throw new Error("Expected live configuration sync to start enabled.");
    click(282, 689);
    await waitFor("sync disabled", () => !syncEnabled());
    const pages = new Set([workspace()]);
    const rooms = [["Collections", 132], ["Charts", 176], ["Graphics", 220], ["Overview", 264]];
    for (const [page, y] of rooms) {
        click(y);
        await waitFor(page, () => selected(y));
        pages.add(workspace());
        if (page === "Charts") {
            await exportChart();
            click(98, 1010);
            await waitFor("software 3D surface", () => probe.hasSoftwareSurface(context));
        }
        if (page === "Graphics") await graphics();
    }
    if (pages.size !== rooms.length + 1) throw new Error("Expected distinct gallery rooms.");
    click(308);
    await waitFor("dark theme", () => pixel(90, 350)[0] < 100);
    click(308);
    await waitFor("light theme", () => pixel(90, 350)[0] > 200);
    click(88);
    await waitFor("return to Controls", () => selected(88));
    if (syncEnabled()) throw new Error("Lost the form state while navigating.");
    click(282, 689);
    await waitFor("sync enabled", syncEnabled);

    // Sample the project name away from the caret and validation border.
    function nameInk() {
        const data = context.getImageData(285, 136, 120, 19).data;
        let ink = 0;
        for (let i = 0; i < data.length; i += 4) if (data[i] < 120) ink++;
        return ink;
    }

    function press(code, key, keyCode, options = {}, repeats = 0) {
        const event = {code, key, keyCode, cancelable: true, ...options};
        document.activeElement.dispatchEvent(new KeyboardEvent("keydown", event));
        for (let i = 0; i < repeats; i++) {
            document.activeElement.dispatchEvent(new KeyboardEvent("keydown", {...event, repeat: true}));
        }
        document.activeElement.dispatchEvent(new KeyboardEvent("keyup", event));
    }

    click(145, 320);
    press("KeyA", "a", 65, {ctrlKey: true});
    press("Backspace", "Backspace", 8);
    await waitFor("empty project name", () => nameInk() < 10);
    press("KeyW", "W", 87, {isComposing: true}, 7);
    await frame();
    await frame();
    if (nameInk() >= 10) throw new Error("Composition produced duplicate input.");
    press("KeyW", "W", 87, {shiftKey: true}, 7);
    await waitFor("typed project name", () => nameInk() > 65);
    press("KeyA", "a", 65, {ctrlKey: true});
    press("Backspace", "Backspace", 8);
    await waitFor("removed project name", () => nameInk() < 10);

    // Dispatch native editing events to the proxy that receives the platform IME.
    const editor = document.activeElement;
    if (!(editor instanceof HTMLInputElement)) throw new Error("Missing browser editor.");
    function composition(type, data = "") {
        editor.dispatchEvent(new CompositionEvent("composition" + type, {data, bubbles: true}));
    }

    function input(inputType, data) {
        editor.value = data;
        editor.dispatchEvent(new InputEvent("input", {inputType, data, bubbles: true}));
    }

    async function selection(type) {
        press("KeyA", "a", 65, {ctrlKey: true});
        await frame();
        await frame();
        const clipboardData = new DataTransfer();
        editor.dispatchEvent(new ClipboardEvent(type, {clipboardData, bubbles: true, cancelable: true}));
        return clipboardData.getData("text/plain");
    }

    composition("start");
    composition("update", "Preedit");
    await waitFor("visible preedit", () => nameInk() > 15);
    composition("end");
    await waitFor("cancelled composition", () => nameInk() < 10);

    const committed = "Oruto \u00e9\u182e";
    composition("start");
    composition("update", "Oruto");
    composition("end", committed);
    input("insertCompositionText", committed);
    await waitFor("committed text", () => nameInk() > 15);
    const copied = await selection("copy");
    if (copied !== committed) throw new Error("Unexpected composition result: " + copied);
    if (await selection("cut") !== committed) throw new Error("Cut lost the selection.");
    await waitFor("cut project name", () => nameInk() < 10);
    input("insertFromPaste", "Pasted");
    await waitFor("pasted project name", () => nameInk() > 15);
    if (await selection("cut") !== "Pasted") throw new Error("Paste lost the original text.");
    await waitFor("empty field before blur", () => nameInk() < 10);

    composition("start");
    composition("update", "Cancelled");
    await waitFor("preedit before blur", () => nameInk() > 15);
    editor.blur();
    composition("end", "Late commit");
    await waitFor("cancel on blur", () => nameInk() < 10);
    click(145, 320);
    await frame();
    if (nameInk() >= 10) throw new Error("Blur committed preedit text.");
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
    if (document.querySelector("input, textarea")) throw new Error("Canvas leaked a browser editor.");
}
