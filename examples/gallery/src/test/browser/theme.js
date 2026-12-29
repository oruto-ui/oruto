// Verify text and its background on both sides of a live appearance change.
async function probe(canvas, context, frame) {
    canvas.style.width = "1180px";
    canvas.style.height = "810px";
    async function waitFor(label, ready) {
        const deadline = performance.now() + 5000;
        while (!ready()) {
            if (performance.now() > deadline) throw new Error("Missing " + label);
            await frame();
        }
    }
    function click(x, y) {
        for (const type of ["pointerdown", "pointerup"]) {
            canvas.dispatchEvent(new PointerEvent(type, {pointerType:"mouse", pointerId:1, isPrimary:true,
                bubbles:true, cancelable:true, button:0, buttons:type === "pointerdown" ? 1 : 0,
                clientX:x, clientY:y}));
        }
    }
    const dark = () => context.getImageData(90, 550, 1, 1).data[0] < 100;
    const toggle = () => click(canvas.clientWidth - 58, 22);
    async function open(y) {
        click(90, y);
        await waitFor("navigation to " + y, () => {
            const [r, , b] = context.getImageData(13, y, 1, 1).data;
            return b > r + 60;
        });
    }
    // Sample only the label interior, excluding edges, separators and focus rings.
    function readable(x, y, width, height, onDark) {
        const data = context.getImageData(x, y, width, height).data;
        let bright = 0, dim = 0;
        for (let i = 0; i < data.length; i += 4) {
            if (data[i] > 180) bright++;
            if (data[i] < 85) dim++;
        }
        return onDark ? bright > 40 && dim > width * height / 2 : dim > 40 && bright > width * height / 2;
    }
    async function check(label, ...areas) {
        for (const next of [true, false]) {
            toggle();
            await waitFor((next ? "dark " : "light ") + label, () =>
                dark() === next && areas.every(rect => readable(...rect, next)));
        }
    }
    await waitFor("viewport", () => canvas.width === 1180 && canvas.height === 810);
    if (dark()) {
        toggle();
        await waitFor("light appearance", () => !dark());
    }
    await check("font picker", [965, 215, 140, 22]);
    await probe.clickSemantic("Typography & i18n", waitFor);
    await check("rich text", [282, 557, 285, 27]);
    await probe.clickSemantic("Data & Editing", waitFor);
    await waitFor("explorer", () => probe.semanticNamed("Search modules…") !== null);
    await check("table body and pinned cells", [449, 263, 175, 24], [872, 263, 76, 24]);
    toggle();
    await waitFor("dark appearance", dark);
    const rows = () => context.getImageData(449, 270, 175, 90).data;
    const first = rows();
    canvas.dispatchEvent(new WheelEvent("wheel", {clientX:550, clientY:380, deltaY:2200,
        bubbles:true, cancelable:true}));
    await waitFor("newly realized dark rows", () =>
        rows().some((value, i) => value !== first[i]) && readable(449, 270, 175, 90, true));
}
