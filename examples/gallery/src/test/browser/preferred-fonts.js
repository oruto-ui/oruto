// Reload the same distribution with different browser capabilities and saved permissions.
probe.install = () => {
    const scenarios = ["prompt", "granted", "unreadable", "unsupported"];
    const scenario = probe.scenario = new URLSearchParams(location.search).get("scenario") ?? scenarios[0];
    probe.nextScenario = scenarios[scenarios.indexOf(scenario) + 1];
    if (scenario === "unsupported") {
        Object.defineProperty(window, "queryLocalFonts", {value: undefined});
        return;
    }
    if (scenario === "prompt") probe.permission = "prompt";
    probe.catalog = () => {
        if (scenario === "prompt" && probe.queries === 1) {
            probe.permission = "denied";
            throw new DOMException("Denied", "NotAllowedError");
        }
        probe.permission = "granted";
        return [{
            family: "Segoe UI", style: "Regular", postscriptName: "SegoeUI-Regular",
            async blob() {
                probe.localReads.push(this.family);
                if (scenario === "unreadable") throw new DOMException("Unreadable", "NotAllowedError");
                // Use visibly different Latin glyphs when upgrading the UI after a grant.
                return probe.fontBlob(scenario === "prompt" ? "cjk" : "ui");
            }
        }];
    };
};

async function probe(canvas, context, frame) {
    const {click, heading, label, open, choose, wait} = await fontPicker(canvas, context, frame);
    await checkBundledFonts(frame, probe.scenario !== "granted");
    if (probe.scenario === "granted" || probe.scenario === "unreadable") {
        if (probe.queries !== 1 || probe.localReads.join() !== "Segoe UI") {
            throw new Error("Expected one pre-authorized system face read.");
        }
        return;
    }
    if (probe.queries || probe.localReads.length) throw new Error("Unexpected startup permission request.");
    const original = heading();
    if (probe.scenario === "unsupported") {
        const previous = label();
        await open();
        await choose("Gallery Sans CJK");
        await until("bundled family on a browser without Local Font Access",
            () => label() !== previous && heading() !== original, frame);
        if (probe.permissionChecks || probe.queries) throw new Error("Checked unavailable system access.");
        return;
    }

    await open();
    await wait();
    if (probe.queries) throw new Error("Opening the picker prompted without a user request.");
    for (const attempt of [1, 2]) {
        click(520, 278);
        if (probe.queries !== attempt) throw new Error("Expected a synchronous permission request.");
        await wait();
        if (attempt === 1 && probe.localReads.length) throw new Error("Read a system font after denial.");
    }
    await until("newly authorized UI face", () => probe.localReads.length > 0, frame);
    document.activeElement.dispatchEvent(new KeyboardEvent("keydown", {
        code: "Escape", key: "Escape", keyCode: 27, cancelable: true
    }));
    await until("closed picker", () => document.activeElement === canvas, frame);
    await wait();
    await until("system glyphs after grant", () => heading() !== original, frame);
    if (probe.queries !== 2 || probe.localReads.join() !== "Segoe UI") throw new Error("Repeated font access.");
}
