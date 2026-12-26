// Exercise Local Font Access without enumerating host fonts or opening a permission dialog.
probe.install = () => {
    probe.permission = "prompt";
    probe.reads = [];
    probe.firstRead = Promise.withResolvers();
    const face = (family, style = "Regular") => ({
        family, style, postscriptName: family + "-" + style,
        async blob() {
            probe.reads.push(this.postscriptName);
            if (probe.queries === 3 || family === "Bad") return new Blob(["invalid"]);
            if (family === "Blocked") throw new DOMException("Unreadable", "NotAllowedError");
            // The first preferred face is valid but lacks the letters needed for UI labels.
            if (family === "Segoe UI Variable") return probe.fontBlob("emoji");
            if (family === "Segoe UI") {
                await probe.firstRead.promise;
                return probe.fontBlob("ui");
            }
            const blob = await probe.fontBlob("cjk");
            if (family === "Delayed") await probe.delayed.promise;
            return blob;
        }
    });
    probe.catalog = () => {
        if (probe.queries === 1) {
            probe.permission = "denied";
            throw new DOMException("Denied", "NotAllowedError");
        }
        probe.permission = "granted";
        if (probe.queries === 2) return [];
        if (probe.queries === 3) return [face("Segoe UI")];
        return [face("Sample", "Bold"), face("Sample"), face("Unused"), face("Segoe UI"),
            face("Bad"), face("Blocked"), face("Delayed"), face("Revoked"), face("Segoe UI Variable")];
    };
};

// Keep the first usable font pending until the startup gate has been checked.
probe.beforeStartup = async frame => {
    const button = document.getElementById("font-access");
    const canvas = document.getElementById("oruto");
    const ready = () => button.getClientRects().length && !button.disabled;
    function assertBlocked() {
        if (canvas.dataset.renderer || canvas.width > 1 || !document.getElementById("startup")) {
            throw new Error("Started without a readable system font.");
        }
    }
    function request() {
        const next = probe.queries + 1;
        button.click();
        if (probe.queries !== next || !button.disabled) throw new Error("Expected a synchronous request.");
        button.click();
        if (probe.queries !== next) throw new Error("Duplicate request while loading.");
    }
    await until("font access prompt", ready, frame);
    const mark = document.querySelector("#startup picture img");
    const dark = matchMedia("(prefers-color-scheme: dark)").matches;
    await mark.decode();
    if (!mark.currentSrc.endsWith(dark ? "oruto-logomark-dark.svg" : "oruto-logomark.svg")) {
        throw new Error("Unexpected startup logomark: " + mark.currentSrc);
    }
    assertBlocked();
    if (probe.queries || probe.reads.length) throw new Error("Prompted without an explicit request.");
    for (const failure of ["denied permission", "empty catalog", "invalid font"]) {
        request();
        await until(failure, () => {
            const alert = document.querySelector('#startup [role="alert"]');
            return ready() && alert?.getClientRects().length && alert.textContent.trim();
        }, frame);
        assertBlocked();
    }
    if (probe.reads.join() !== "Segoe UI-Regular") throw new Error("Expected one invalid startup face.");
    probe.reads.length = 0;
    request();
    await until("first usable font request", () => probe.reads.includes("Segoe UI-Regular"), frame);
    assertBlocked();
    if (!button.disabled || probe.reads.join() !== "Segoe UI Variable-Regular,Segoe UI-Regular") {
        throw new Error("Unexpected startup read: " + probe.reads);
    }
    probe.firstRead.resolve();
    await until("startup completion", () => !document.getElementById("startup"), frame);
};

async function probe(canvas, context, frame) {
    const {click, label, open, choose, wait, heading} = await fontPicker(canvas, context, frame);
    // The fixture has different Latin glyphs. Check the actual heading as well as the picker label.
    const original = heading();
    const initial = label();
    await open();
    await wait();
    if (probe.reads.includes("Unused-Regular")) throw new Error("Preview loaded a font.");
    await choose("Sample");
    await until("selected family and new glyphs", () => label() !== initial && heading() !== original, frame);
    const selected = label();
    await open();
    await choose("Segoe UI");
    await until("reuse of startup font", () => heading() === original, frame);
    await open();
    await choose("Sample");
    await until("reuse of selected family", () => label() === selected, frame);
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
    await until("reset to default", () => label() === initial && heading() === original, frame);
    probe.delayed.resolve();
    await wait();
    probe.permission = "denied";
    await open();
    await choose("Revoked");
    if (label() !== initial || heading() !== original || probe.queries !== 4 ||
        probe.reads.join() !== "Segoe UI Variable-Regular,Segoe UI-Regular,Sample-Regular,Bad-Regular,Blocked-Regular,Delayed-Regular") {
        throw new Error("Unexpected font selection or duplicate read: " + probe.reads);
    }
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
}
