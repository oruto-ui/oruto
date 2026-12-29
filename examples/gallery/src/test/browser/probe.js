// Restore an existing grant with an additional script, inactive roles and an unused family.
probe.install = () => {
    // Isolate browser clipboard requests from the user's actual clipboard.
    probe.board = {writes: [], reads: 0, denied: false};
    Object.defineProperty(navigator, "clipboard", {value: {
        async writeText(text) {
            probe.board.writes.push(text);
            if (probe.board.denied) throw new Error("Write denied");
        },
        async readText() {
            probe.board.reads++;
            if (probe.board.denied) throw new Error("Read denied");
            return "Browser text";
        }
    }});
    probe.families = ["Unused", "Segoe UI", "Microsoft YaHei UI", "SimSun", "Noto Sans Arabic", "Inter Variable", "JetBrains Mono", "Noto Sans Symbols 2"];
    // Observe the rendered document from inside its opaque sandbox without granting same-origin access.
    const descriptor = Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype, "srcdoc");
    Object.defineProperty(HTMLIFrameElement.prototype, "srcdoc", {
        ...descriptor,
        set(html) {
            descriptor.set.call(this, html.replace("</body>", `<script>
                const main = document.querySelector("main");
                new MutationObserver(() => {
                    const task = main.querySelector("input[type=checkbox]");
                    if (!task || !main.querySelector("h1")) return;
                    parent.postMessage({preview:task.checked}, "*");
                    if (!window.tested) {
                        window.tested = true;
                        const code = main.querySelector("section pre");
                        if (code) {
                            parent.postMessage({code: code.textContent}, "*");
                            main.querySelector("section button").click();
                        }
                        task.click();
                    }
                }).observe(main, {childList:true});
            <\/script></body>`));
        }
    });
    probe.preview = [];
    window.addEventListener("message", e => {
        if (e.origin === "null" && e.source === document.querySelector("iframe")?.contentWindow &&
            typeof e.data?.preview === "boolean") probe.preview.push(e.data.preview);
        if (e.origin === "null" && e.source === document.querySelector("iframe")?.contentWindow && e.data?.code)
            probe.code = e.data.code;
    });
};

// Exercises the compiled gallery at 1x scale, in CSS pixels.
async function probe(canvas, context, frame) {
    const icon = document.querySelector('link[rel="icon"][href="favicon.ico"]');
    const response = await fetch(icon.href);
    const data = new DataView(await response.arrayBuffer());
    if (response.headers.get("content-type") !== "image/x-icon" || data.getUint32(0, true) !== 65536
            || data.getUint16(4, true) !== 6) throw new Error("Invalid gallery ICO directory.");
    for (const [i, size] of [16, 32, 48, 64, 128, 256].entries()) {
        const entry = 6 + i * 16;
        const offset = data.getUint32(entry + 12, true), length = data.getUint32(entry + 8, true);
        const bitmap = await createImageBitmap(new Blob([data.buffer.slice(offset, offset + length)], {type:"image/png"}));
        if ((data.getUint8(entry) || 256) !== size || (data.getUint8(entry + 1) || 256) !== size
                || bitmap.width !== size || bitmap.height !== size) throw new Error("Bad favicon size " + size);
        bitmap.close();
    }
    function pixel(x, y) {
        return context.getImageData(x, y, 1, 1).data;
    }

    function selected(y) {
        const [r, , b, a] = pixel(13, y);
        return a === 255 && b > r + 60;
    }

    async function waitFor(label, ready) {
        probe.status = () => label;
        const deadline = performance.now() + 20000;
        while (!ready()) {
            if (performance.now() > deadline) {
                const rail = Object.values(probe.rooms).map(y => pixel(13, y).join(","));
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
    async function captureDownload(y, x) {
        let download;
        const capture = event => {
            const link = event.target;
            if (!(link instanceof HTMLAnchorElement) || !link.download) return;
            event.preventDefault();
            download = {name: link.download, blob: fetch(link.href).then(response => response.blob())};
        };
        document.addEventListener("click", capture, true);
        try {
            click(y, x);
            await waitFor("download", () => download !== undefined);
            return {name: download.name, blob: await download.blob};
        } finally {
            document.removeEventListener("click", capture, true);
        }
    }

    async function exportChart() {
        const download = await captureDownload(243, 1029);
        const blob = download.blob;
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
    }

    // Exercise the actual File to Wasm transfer without native dialogs.
    async function pickFile(file, y, x) {
        const original = HTMLInputElement.prototype.click;
        let picked = false;
        HTMLInputElement.prototype.click = function () {
            if (this.type !== "file") return original.call(this);
            const data = new DataTransfer();
            data.items.add(file);
            this.files = data.files;
            picked = true;
            queueMicrotask(() => this.dispatchEvent(new Event("change")));
        };
        try {
            click(y, x);
            await waitFor("file picker", () => picked);
        } finally {
            HTMLInputElement.prototype.click = original;
        }
    }

    function transfer(file, paste = false) {
        const data = new DataTransfer();
        data.items.add(file);
        if (paste) {
            canvas.dispatchEvent(new ClipboardEvent("paste", {clipboardData: data, bubbles: true, cancelable: true}));
        } else {
            for (const type of ["dragover", "drop"]) {
                const event = new DragEvent(type, {dataTransfer: data, bubbles: true, cancelable: true});
                if (canvas.dispatchEvent(event)) throw new Error("File navigation not suppressed on " + type);
            }
        }
    }

    async function editorFiles() {
        const text = JSON.stringify({title: "Oruto \u4e2d\u6587 \u00e9"});
        await pickFile(new File([text], "example.json", {type: "application/json"}), 117, 274);
        await waitFor("short document", () => {
            const pixels = context.getImageData(310, 175, 380, 170).data;
            for (let i = 0; i < pixels.length; i += 4) if (pixels[i] < 180) return false;
            return true;
        });
        const {name, blob} = await captureDownload(117, 339);
        if (name !== "oruto-studio.json" || await blob.text() !== text) {
            throw new Error("The browser editor did not preserve UTF-8 content.");
        }
        const dropped = ("Dropped UTF-8: \u4e2d\u6587 \u00e9\n").repeat(8);
        transfer(new File([dropped], "dropped.txt", {type: "text/plain"}));
        await waitFor("dropped text", () => {
            const pixels = context.getImageData(310, 175, 330, 110).data;
            return pixels.some((value, i) => i % 4 === 0 && value < 150);
        });
        const saved = await captureDownload(117, 339);
        if (await saved.blob.text() !== dropped) throw new Error("Failed to round-trip a dropped file");
    }

    // Verify that the rasterizer repaints existing glyphs away from the switches.
    async function typography() {
        function hasSubpixels() {
            const pixels = context.getImageData(282, 186, 430, 36).data;
            for (let i = 0; i < pixels.length; i += 4) {
                if (Math.abs(pixels[i] - pixels[i + 2]) > 50) return true;
            }
            return false;
        }
        if (hasSubpixels()) throw new Error("Unexpected initial LCD rendering.");
        click(432, 518);
        click(432, 673);
        await waitFor("LCD specimen", hasSubpixels);
        click(432, 673);
        click(432, 518);
        await waitFor("grayscale specimen", () => !hasSubpixels());
    }

    // Distinct colors and a non-sample aspect ratio require new image IDs and intrinsic sizes.
    async function localImages() {
        const source = document.createElement("canvas");
        source.width = 24;
        source.height = 12;
        const ctx = source.getContext("2d");
        for (const [type, channel] of [["image/png", 0], ["image/jpeg", 1], ["image/webp", 2]]) {
            ctx.fillStyle = ["#ee1010", "#10ee10", "#1010ee"][channel];
            ctx.fillRect(0, 0, source.width, source.height);
            const blob = await new Promise(resolve => source.toBlob(resolve, type));
            if (blob.type !== type) throw new Error("Missing test codec " + type);
            await pickFile(new File([blob], "sample.bin", {type}), 638, 820);
            await waitFor(type, () => {
                const color = pixel(765, 540);
                return color[channel] > 210 && color[(channel + 1) % 3] < 50 && color[(channel + 2) % 3] < 50;
            });
        }
        const {name, blob} = await captureDownload(638, 910);
        const pdf = await blob.text();
        if (name !== "oruto-image.pdf" || blob.type !== "application/pdf" || !pdf.includes("/Subtype /Image")
                || !pdf.includes("/Width 24") || !pdf.includes("/Height 12") || !pdf.includes("%%EOF")) {
            throw new Error("Missing full-resolution image in PDF");
        }
        for (const paste of [false, true]) {
            ctx.fillStyle = paste ? "#11dddd" : "#dd11dd";
            ctx.fillRect(0, 0, source.width, source.height);
            const png = await new Promise(resolve => source.toBlob(resolve));
            transfer(new File([png], "transfer.png", {type: png.type}), paste);
            await waitFor(paste ? "pasted image" : "dropped image", () => {
                const [r, g, b] = pixel(870, 540);
                return b > 200 && (paste ? r < 40 && g > 200 : g < 40 && r > 200);
            });
        }
        click(638, 709);
        await waitFor("sample after import", () => probe.artwork(pixel));
    }

    async function graphics() {
        const green = (x, y) => {
            const [r, g, b] = pixel(x, y);
            return g > b + 20 && g > r + 60;
        };
        const lensArea = () => context.getImageData(600, 276, 90, 70).data;
        const before = lensArea();
        pointer("pointerdown", 660, 308);
        pointer("pointermove", 858, 295);
        pointer("pointerup", 858, 295);
        await waitFor("dragged glass lens", () => lensArea().some((value, i) => value !== before[i]));
        probe.scrollGraphics(canvas);
        await waitFor("curve handle", () => green(295, 312));
        const active = x => pixel(x, 640)[2] > pixel(x, 640)[0] + 80;
        await waitFor("browser PNG", () => active(695) && probe.artwork(pixel));
        click(640, 758);
        await waitFor("Java QOI", () => active(746) && !active(695) && probe.artwork(pixel));
        click(640, 705);
        await waitFor("restored PNG", () => active(695) && probe.artwork(pixel));
        await localImages();
        pointer("pointerdown", 295, 312);
        pointer("pointermove", 320, 264);
        pointer("pointerup", 320, 264);
        await waitFor("dragged curve", () => green(320, 264) && !green(295, 312));
        click(375, 589);
        await waitFor("reset curve", () => green(295, 312));
        click(583, 369);
        await waitFor("smooth motion preset", () => pixel(380, 503)[2] < 160 && pixel(380, 503)[0] < 10);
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
    const {overview, design} = probe.rooms;
    await waitFor("Overview", () => canvas.width === 1100 && canvas.height === 760 && selected(overview));
    const pages = new Set([workspace()]);
    // The active language chip and the writing-mode action move with the localized shell.
    const accent = (x, y) => pixel(x, y)[2] > pixel(x, y)[0] + 60;
    const initialFonts = ["Segoe UI", "Microsoft YaHei UI", "Noto Sans Arabic"];
    await waitFor("multilingual fallback on Overview", () => initialFonts.every(family => probe.localReads.includes(family)));
    click(224, 347);
    // The shorter Chinese heading moves the language chips up by one line.
    await waitFor("Chinese overview", () => accent(320, 208) && !accent(260, 208));
    click(208, 277);
    await waitFor("English overview", () => accent(260, 226) && !accent(328, 226));
    click(226, 1030);
    await waitFor("font picker", () => document.activeElement instanceof HTMLInputElement);
    if (probe.queries !== 1 || probe.localReads.length !== initialFonts.length) {
        throw new Error("Expected only the visible scripts: " + probe.localReads);
    }
    press("Escape", "Escape", 27);
    await waitFor("dismissed font picker", () => document.activeElement === canvas);
    // The shared hero links to Controls as well as the navigation rail.
    click(124, 858);
    await waitFor("Explore Controls", () => selected(design));
    pages.add(workspace());

    // Turn off live configuration sync, then check its state after leaving the form.
    const syncEnabled = () => {
        const [r, , b] = pixel(680, 328);
        return b > r + 60;
    };
    if (!syncEnabled()) throw new Error("Expected live configuration sync to start enabled.");
    click(328, 689);
    await waitFor("sync disabled", () => !syncEnabled());
    for (const [page, y] of Object.entries(probe.rooms)) {
        if (page === "overview" || page === "controls") continue;
        click(y);
        await waitFor(page, () => selected(y));
        pages.add(workspace());
        if (page === "data") {
            await probe.selectTab(3, waitFor);
            await editorFiles();
            await probe.selectTab(4, waitFor);
            await exportChart();
            await probe.clickSemantic("3D Scientific", waitFor);
            await waitFor("software 3D surface", () => probe.hasSoftwareSurface(context));
        }
        if (page === "typography") await typography();
        if (page === "graphics") await graphics();
        if (page === "platform") {
            await waitFor("round-trip Markdown task update", () => new Set(probe.preview).size === 2);
            await waitFor("WebView clipboard write", () => probe.code && probe.board.writes.includes(probe.code));
            const view = document.querySelector("iframe");
            if (view.contentDocument || !view.style.clipPath || !view.getClientRects().length) {
                throw new Error("Expected a visible clipped, sandboxed WebView.");
            }
            click(118, 423);
            await waitFor("offscreen WebView", () => {
                const [r, g, b] = pixel(815, 210);
                return !view.isConnected && r < 50 && g < 65 && b < 90 && b > r + 10 && pixel(655, 361)[2] > 210;
            });
            probe.preview.length = 0;
            click(118, 295);
            await waitFor("restored Markdown preview", () => probe.preview.length > 0);
        } else if (document.querySelector("iframe")) {
            throw new Error("Embedded preview survived navigation to " + page);
        }
    }
    if (pages.size !== Object.keys(probe.rooms).length) throw new Error("Expected distinct gallery rooms.");
    if (probe.localReads.slice(initialFonts.length).join() !== "Inter Variable,Noto Sans Symbols 2,JetBrains Mono") {
        throw new Error("Expected one local read per active role and symbol fallback: " + probe.localReads);
    }
    function checkLogomark(dark) {
        const [r, g, b] = pixel(32, 12);
        const ring = pixel(24, 24)[0];
        if (r > 70 || g < 150 || b < 220 || (dark ? ring < 225 : ring > 45)) {
            throw new Error(`Unexpected header logomark: macron ${r},${g},${b}, ring ${ring}`);
        }
    }
    click(22, canvas.clientWidth - 58);
    await waitFor("dark theme", () => pixel(90, 550)[0] < 100);
    checkLogomark(true);
    click(22, canvas.clientWidth - 58);
    await waitFor("light theme", () => pixel(90, 550)[0] > 200);
    checkLogomark(false);
    click(design);
    await waitFor("return to Controls", () => selected(design));
    if (syncEnabled()) throw new Error("Lost the form state while navigating.");
    click(328, 689);
    await waitFor("sync enabled", syncEnabled);

    // Sample the project name away from the caret and validation border.
    function nameInk() {
        const data = context.getImageData(285, 180, 120, 19).data;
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

    click(190, 320);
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
    // DOM editor shortcuts are followed by native events. Never process both paths.
    press("KeyV", "v", 86, {ctrlKey: true});
    if (probe.board.reads) throw new Error("Duplicate clipboard request from native editing");
    input("insertFromPaste", "Pasted");
    await waitFor("pasted project name", () => nameInk() > 15);
    if (await selection("cut") !== "Pasted") throw new Error("Paste lost the original text.");
    await waitFor("empty field before blur", () => nameInk() < 10);

    // Canvas commands use the platform capability even when the system read is denied.
    function pasteCommand() {
        for (const type of ["keydown", "keyup"]) {
            canvas.dispatchEvent(new KeyboardEvent(type, {code:"KeyV", key:"v", keyCode:86, ctrlKey:true}));
        }
    }
    pasteCommand();
    await waitFor("platform clipboard read", () => probe.board.reads === 1 && nameInk() > 15);
    if (await selection("cut") !== "Browser text") throw new Error("Unexpected browser clipboard content");
    await waitFor("cut browser text", () => nameInk() < 10);
    probe.board.denied = true;
    pasteCommand();
    await waitFor("denied clipboard fallback", () => probe.board.reads === 2 && nameInk() > 15);
    if (await selection("cut") !== "Browser text") throw new Error("Lost local snapshot after denial");
    await waitFor("cut local text", () => nameInk() < 10);
    // The first CJK face covers gallery labels but lacks these later Han characters.
    input("insertFromPaste", "\u9f98\u9f99\u9f98");
    await waitFor("additional CJK fallback", () => probe.localReads.includes("SimSun"));
    if (probe.localReads.filter(name => name === "SimSun").length !== 1) {
        throw new Error("Duplicate fallback reads for the same family");
    }
    await selection("cut");
    await waitFor("cleared fallback test", () => nameInk() < 10);

    composition("start");
    composition("update", "Cancelled");
    await waitFor("preedit before blur", () => nameInk() > 15);
    editor.blur();
    composition("end", "Late commit");
    await waitFor("cancel on blur", () => nameInk() < 10);
    click(190, 320);
    await frame();
    if (nameInk() >= 10) throw new Error("Blur committed preedit text.");
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
    if (document.querySelector("input, textarea")) throw new Error("Canvas leaked a browser editor.");
}
