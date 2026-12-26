// A grant would be available, but this distribution must never check it.
async function probe(canvas, context, frame) {
    const {click, label, heading, open, choose} = await fontPicker(canvas, context, frame);
    await checkBundledFonts(frame, true);
    // Hold the emoji face until the rich paragraph has painted its missing glyphs.
    const request = window.fetch;
    const gate = Promise.withResolvers();
    window.fetch = (url, options) => String(url).endsWith("/GalleryEmoji-Regular.ttf")
        ? gate.promise.then(() => request(url, options)) : request(url, options);
    click(90, probe.rooms.typography);
    await until("typography", () => context.getImageData(13, probe.rooms.typography, 1, 1).data[0] < 100, frame);
    for (let i = 0; i < 4; i++) await frame();
    const row = () => context.getImageData(280, 548, 730, 40).data.join();
    const missing = row();
    gate.resolve();
    await until("emoji in the mounted paragraph", () => probe.bundledReads.includes("GalleryEmoji")
        && row() !== missing, frame);
    window.fetch = request;
    click(90, probe.rooms.overview);
    await until("overview", () => context.getImageData(13, probe.rooms.overview, 1, 1).data[0] < 100, frame);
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
    if (probe.bundledReads.length !== 4) throw new Error("Unexpected bundled font reads after import");
}
