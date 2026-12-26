// Exercise fractional device scaling, input and teardown on the gallery's real canvas.
async function probe(canvas, context, frame) {
    const scale = devicePixelRatio;
    if (scale === 1) throw new Error("Run the lifecycle check with a non-default device scale.");

    function pixel(x, y) {
        return context.getImageData(Math.round(x * scale), Math.round(y * scale), 1, 1).data;
    }

    function selected(y) {
        const [r, , b, a] = pixel(13, y);
        return a === 255 && b > r + 60;
    }

    function ready() {
        return canvas.width === Math.round(canvas.clientWidth * scale)
            && canvas.height === Math.round(canvas.clientHeight * scale)
            && pixel(90, canvas.clientHeight - 90)[3] === 255;
    }

    async function waitFor(label, condition) {
        const deadline = performance.now() + 20000;
        while (!condition()) {
            if (performance.now() > deadline) {
                throw new Error(`Expected ${label} at ${canvas.width}x${canvas.height} (${scale}x)`);
            }
            await frame();
        }
    }

    function press(code, key, keyCode) {
        for (const type of ["keydown", "keyup"]) {
            canvas.dispatchEvent(new KeyboardEvent(type, {code, key, keyCode, cancelable: true}));
        }
    }

    function pointer(type, y, x = 90) {
        const rect = canvas.getBoundingClientRect();
        canvas.dispatchEvent(new PointerEvent(type, {
            pointerType: "mouse", pointerId: 1, isPrimary: true, bubbles: true, cancelable: true,
            button: type === "pointermove" ? -1 : 0, buttons: type === "pointerup" ? 0 : 1,
            clientX: rect.left + x, clientY: rect.top + y
        }));
    }

    function click(y) {
        pointer("pointerdown", y);
        pointer("pointerup", y);
    }

    canvas.style.width = "1000px";
    canvas.style.height = "620px";
    await waitFor("initial frame", () => ready() && selected(88));
    const label = context.getImageData(275 * scale, 136 * scale, 125 * scale, 19 * scale).data;
    let ink = 0;
    for (let i = 0; i < label.length; i += 4) if (label[i] < 120 && label[i + 3] === 255) ink++;
    if (ink < 30) throw new Error("Project name did not render.");

    canvas.focus();
    press("Tab", "Tab", 9);
    press("Tab", "Tab", 9);
    press("Space", " ", 32);
    await waitFor("keyboard navigation before pointer input", () => selected(132));
    canvas.blur();
    pointer("pointerdown", 88);
    pointer("pointermove", 88, -10);
    pointer("pointerup", 88, -10);
    await frame();
    await frame();
    if (!selected(132)) throw new Error("Releasing outside activated a page.");

    click(88);
    await waitFor("pointer navigation", () => selected(88));
    if (document.activeElement !== canvas) throw new Error("Pointer did not focus the canvas.");
    const { width, height } = canvas;
    canvas.style.width = "1062px";
    canvas.style.height = "700px";
    await waitFor("resized frame", () => canvas.width !== width && canvas.height !== height
        && ready() && selected(88));
    click(308);
    await waitFor("repaint across transfer bands", () => pixel(90, 610)[0] < 100);
    press("Space", " ", 32);
    await waitFor("Space activation after resize", () => pixel(90, 610)[0] > 200);

    window.dispatchEvent(new PageTransitionEvent("pagehide", { persisted: true }));
    click(132);
    await waitFor("input after page cache suspension", () => selected(132));
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
    click(88);
    await frame();
    await frame();
    if (!selected(132)) throw new Error("Closed canvas still accepts input.");

    for (const [path, diagnostic] of [
        ["missing-font", "NotoSansMongolian-Regular.ttf (HTTP 404)"],
        ["invalid-font", "Invalid font data"]
    ]) {
        const app = document.createElement("iframe");
        app.hidden = true;
        app.src = `/${path}/index.html?renderer=cpu`;
        document.body.append(app);
        await waitFor(diagnostic, () => {
            const alert = app.contentDocument?.querySelector('[role="alert"]');
            return alert?.textContent.includes(diagnostic);
        });
        app.remove();
    }
}
