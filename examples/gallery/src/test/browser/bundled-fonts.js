// A grant would be available, but this distribution must never check it.
async function probe(canvas, context, frame) {
    const {click, label, heading, open, choose} = await fontPicker(canvas, context, frame);
    await checkBundledFonts(frame, true);
    const original = heading();
    const initial = label();
    await open();
    await choose("Gallery Sans CJK");
    await until("bundled CJK selection", () => heading() !== original && label() !== initial, frame);
    const selected = label();
    await open();
    // Supply a file through the regular chooser without opening a native dialog.
    const file = new File([await probe.fontBlob("ui")], "Imported.ttf", {type: "font/ttf"});
    const originalClick = HTMLInputElement.prototype.click;
    let picked = false;
    HTMLInputElement.prototype.click = function () {
        if (this.type !== "file") return originalClick.call(this);
        const data = new DataTransfer();
        data.items.add(file);
        this.files = data.files;
        picked = true;
        queueMicrotask(() => this.dispatchEvent(new Event("change")));
    };
    try {
        click(465, 563);
        await until("manual font import", () => picked && document.activeElement === canvas &&
            label() !== selected && heading() === original, frame);
    } finally {
        HTMLInputElement.prototype.click = originalClick;
    }
    if (probe.permissionChecks || probe.queries || probe.localReads.length) {
        throw new Error("Bundled-only gallery accessed the system font API.");
    }
    await checkBundledFonts(frame, true);
}
