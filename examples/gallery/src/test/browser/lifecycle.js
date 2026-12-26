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
        probe.status = () => label;
        const deadline = performance.now() + 20000;
        while (!condition()) {
            if (performance.now() > deadline) {
                throw new Error(`Expected ${label} at ${canvas.width}x${canvas.height} (${scale}x)`);
            }
            await frame();
        }
    }

    function press(code, key, keyCode, options = {}) {
        for (const type of ["keydown", "keyup"]) {
            document.activeElement.dispatchEvent(new KeyboardEvent(type, {code, key, keyCode, cancelable: true, ...options}));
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

    function click(y, x = 90) {
        pointer("pointerdown", y, x);
        pointer("pointerup", y, x);
    }

    canvas.style.width = "1000px";
    canvas.style.height = "620px";
    const {overview, controls, collections} = probe.rooms;
    await waitFor("initial frame", () => ready() && selected(overview));
    canvas.focus();
    press("KeyK", "k", 75, {ctrlKey: true});
    await waitFor("command palette", () => document.activeElement instanceof HTMLInputElement);
    press("ArrowDown", "ArrowDown", 40);
    press("Enter", "Enter", 13);
    await waitFor("keyboard navigation before pointer input", () => selected(controls));
    const label = context.getImageData(275 * scale, 180 * scale, 125 * scale, 19 * scale).data;
    let ink = 0;
    for (let i = 0; i < label.length; i += 4) if (label[i] < 120 && label[i + 3] === 255) ink++;
    if (ink < 30) throw new Error("Project name did not render.");

    canvas.blur();
    pointer("pointerdown", collections);
    pointer("pointermove", collections, -10);
    pointer("pointerup", collections, -10);
    await frame();
    await frame();
    if (!selected(controls)) throw new Error("Releasing outside activated a page.");

    click(collections);
    await waitFor("pointer navigation", () => selected(collections));
    if (document.activeElement !== canvas) throw new Error("Pointer did not focus the canvas.");
    const { width, height } = canvas;
    canvas.style.width = "1062px";
    canvas.style.height = "700px";
    await waitFor("resized frame", () => canvas.width !== width && canvas.height !== height
        && ready() && selected(collections));
    click(22, canvas.clientWidth - 58);
    await waitFor("repaint across transfer bands", () => pixel(90, 610)[0] < 100);
    press("Space", " ", 32);
    await waitFor("Space activation after resize", () => pixel(90, 610)[0] > 200);

    window.dispatchEvent(new PageTransitionEvent("pagehide", { persisted: true }));
    click(probe.rooms.webview);
    const preview = () => document.querySelector("iframe");
    await waitFor("scaled WebView after page cache suspension", () => selected(probe.rooms.webview)
        && preview()?.getBoundingClientRect().width > 300);
    const bounds = preview().getBoundingClientRect();
    if (bounds.left < 500 || bounds.right > canvas.clientWidth || bounds.bottom > canvas.clientHeight) {
        throw new Error("Embedded preview outside the logical viewport.");
    }
    canvas.style.width = "1000px";
    await waitFor("WebView follows canvas resize", () => preview().getBoundingClientRect().right < bounds.right - 40);
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
    if (preview()) throw new Error("Embedded preview survived canvas teardown.");
    click(collections);
    await frame();
    await frame();
    if (!selected(probe.rooms.webview)) throw new Error("Closed canvas still accepts input.");

    const app = document.createElement("iframe");
    app.src = "/unsupported.html?renderer=cpu";
    document.body.append(app);
    await waitFor("missing Local Font Access API", () => {
        const alert = app.contentDocument?.querySelector('#startup [role="alert"]');
        return alert?.getClientRects().length && alert.textContent.trim();
    });
    const button = app.contentDocument.getElementById("font-access");
    const blocked = app.contentDocument.getElementById("oruto");
    if (button.getClientRects().length || blocked.dataset.renderer || blocked.width > 1) {
        throw new Error("Unsupported browser offered a prompt or started rendering.");
    }
    app.remove();
}
