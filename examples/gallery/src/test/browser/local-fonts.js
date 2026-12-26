// Exercise Local Font Access without enumerating host fonts or opening a permission dialog.
probe.install = () => {
    probe.requests = 0;
    probe.permission = "prompt";
    probe.reads = [];
    probe.inAction = false;
    probe.latePrompt = false;
    const query = navigator.permissions.query.bind(navigator.permissions);
    navigator.permissions.query = info => info.name === "local-fonts" ? Promise.resolve({state: probe.permission}) : query(info);
    const face = (family, style = "Regular") => ({
        family, style, postscriptName: family + "-" + style,
        async blob() {
            probe.reads.push(this.postscriptName);
            if (family === "Bad") return new Blob(["invalid"]);
            if (family === "Blocked") throw new DOMException("Unreadable", "NotAllowedError");
            const blob = await (await fetch("/local-cjk.ttf")).blob();
            if (family === "Delayed") await probe.delayed.promise;
            return blob;
        }
    });
    window.queryLocalFonts = async () => {
        if (!probe.inAction) probe.latePrompt = true;
        if (++probe.requests === 1) throw new DOMException("Denied", "NotAllowedError");
        probe.permission = "granted";
        return [face("Sample", "Bold"), face("Sample"), face("Unused"), face("Bad"), face("Blocked"),
            face("Delayed"), face("Revoked")];
    };
};

async function probe(canvas, context, frame) {
    const wait = async () => {
        for (let i = 0; i < 5; i++) await frame();
    };
    async function until(label, ready) {
        probe.status = () => JSON.stringify({label, reads: probe.reads, requests: probe.requests});
        const deadline = performance.now() + 7000;
        while (!ready()) {
            if (performance.now() > deadline) throw new Error("Expected " + label);
            await frame();
        }
    }
    function click(x, y) {
        const rect = canvas.getBoundingClientRect();
        probe.inAction = true;
        for (const type of ["pointerdown", "pointerup"]) {
            canvas.dispatchEvent(new PointerEvent(type, {
                pointerType: "mouse", pointerId: 1, isPrimary: true, bubbles: true, cancelable: true,
                button: 0, buttons: type === "pointerup" ? 0 : 1, clientX: rect.left + x, clientY: rect.top + y
            }));
        }
        probe.inAction = false;
    }
    const label = () => context.getImageData(885, 216, 140, 20).data.join();
    async function open() {
        click(1030, 226);
        await until("font picker", () => document.activeElement instanceof HTMLInputElement);
    }
    async function choose(family) {
        click(465, 203);
        await until("search field", () => document.activeElement instanceof HTMLInputElement);
        const input = document.activeElement;
        input.value = family;
        input.dispatchEvent(new InputEvent("input", {inputType: "insertText", data: family, bubbles: true}));
        await wait();
        if (probe.reads.includes("Unused-Regular")) throw new Error("Preview loaded a font.");
        input.dispatchEvent(new KeyboardEvent("keydown", {code: "Enter", key: "Enter", keyCode: 13, cancelable: true}));
        await until("picker dismissal", () => document.activeElement === canvas);
        await wait();
    }

    canvas.style.width = "1100px";
    canvas.style.height = "760px";
    await until("overview", () => canvas.width === 1100 && canvas.height === 760);
    await wait();
    // The fixture has different Latin glyphs. Check the actual heading as well as the picker label.
    const heading = () => context.getImageData(273, 95, 175, 32).data.join();
    const bundled = heading();
    const initial = label();
    await open();
    await wait();
    const beforeRequest = label();
    if (probe.requests) throw new Error("Prompted without an explicit request.");
    click(520, 278);
    await until("permission request", () => probe.requests === 1);
    await wait();
    if (label() !== beforeRequest || probe.reads.length) throw new Error("Denial changed the bundled default.");
    click(520, 278);
    await until("permission retry", () => probe.requests === 2);
    await wait();
    if (probe.latePrompt || probe.reads.length) throw new Error("Lost user activation or read an unused font.");

    await choose("Sample");
    await until("selected family and new glyphs", () => label() !== initial && heading() !== bundled);
    const selected = label();
    await open();
    await choose("Sample");
    for (const name of ["Bad", "Blocked"]) {
        await open();
        await choose(name);
        if (label() !== selected) throw new Error("An unreadable face replaced the current font.");
    }
    probe.delayed = Promise.withResolvers();
    await open();
    await choose("Delayed");
    await open();
    click(660, 563);
    await until("reset to default", () => label() === initial && heading() === bundled);
    probe.delayed.resolve();
    await wait();
    probe.permission = "denied";
    await open();
    await choose("Revoked");
    if (label() !== initial || heading() !== bundled || probe.requests !== 2 ||
        probe.reads.join() !== "Sample-Regular,Bad-Regular,Blocked-Regular,Delayed-Regular") {
        throw new Error("Unexpected font selection or duplicate read: " + probe.reads);
    }
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
}
