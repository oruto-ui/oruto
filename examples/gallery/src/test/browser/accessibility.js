// Exercise DOM actions against real controls and verify that their visual state follows.
async function probe(canvas, context, frame) {
    const host = document.querySelector('[data-oruto-semantics="oruto"]');
    if (!host?.firstElementChild || canvas.getAttribute("aria-owns") !== host.firstElementChild.id) {
        throw new Error("The canvas does not own its semantic root.");
    }
    async function waitFor(label, test) {
        const deadline = performance.now() + 5000;
        while (!test()) {
            if (performance.now() >= deadline) throw new Error("Missing " + label);
            await frame();
        }
    }
    canvas.style.width = "1100px";
    canvas.style.height = "760px";
    await waitFor("viewport", () => canvas.width === 1100 && canvas.height === 760);
    const named = label => host.querySelector('[aria-label="' + label + '"]');
    const menu = host.querySelector('[role="menubar"]');
    const explore = named("Explore Controls");
    if (!menu || explore?.role !== "button") throw new Error("Missing navigation semantics.");
    const view = named("View");
    if (!view || !named("Appearance") || !named("Density")) throw new Error("Missing title bar actions.");
    view.click();
    const menuItems = () => Array.from(host.querySelectorAll('[role="menuitem"]'), el => el.getAttribute("aria-label"));
    await waitFor("View menu", () => menuItems().includes("Language"));
    const items = menuItems();
    if (items.length !== 2 || !items.includes("Font")) throw new Error("Unexpected View menu: " + items);
    view.click();
    await waitFor("closed View menu", () => !menuItems().length);
    explore.click();
    await waitFor("form", () => named("Live configuration sync") && !explore.isConnected);
    if (named("All optional modules").getAttribute("aria-checked") !== "mixed") {
        throw new Error("Missing mixed state.");
    }
    const secret = named("Access token");
    if (secret.type !== "password" || secret.value || secret.getAttribute("aria-valuetext")) {
        throw new Error("Access token must be redacted.");
    }
    const toggle = named("Live configuration sync");
    const enabled = () => {
        const [r, , b] = context.getImageData(680, 328, 1, 1).data;
        return b > r + 60;
    };
    await waitFor("enabled switch", () => toggle.getAttribute("aria-checked") === "true" && enabled());
    toggle.focus();
    await waitFor("logical focus", () => canvas.getAttribute("aria-activedescendant") === toggle.id);
    toggle.dispatchEvent(new KeyboardEvent("keydown", {key:" ", bubbles:true, cancelable:true}));
    await waitFor("keyboard toggle", () => toggle.getAttribute("aria-checked") === "false" && !enabled());
    const slider = named("Alert threshold");
    slider.value = "40";
    slider.dispatchEvent(new Event("change", {bubbles:true}));
    await waitFor("slider value", () => Number(slider.getAttribute("aria-valuenow")) === 40);
    const title = named("Project name");
    title.value = "Accessible project";
    title.dispatchEvent(new Event("change", {bubbles:true}));
    named("Overview").click();
    await waitFor("removed controls", () => !toggle.isConnected && named("Explore Controls"));
    named("Explore Controls").click();
    await waitFor("retained text", () => named("Project name")?.value === "Accessible project");
    if (!menu.isConnected) throw new Error("Unrelated actions recreated the menu.");
    window.dispatchEvent(new PageTransitionEvent("pagehide"));
    if (host.isConnected || canvas.hasAttribute("aria-owns") || canvas.hasAttribute("aria-activedescendant")) {
        throw new Error("Leaked accessibility nodes.");
    }
}
