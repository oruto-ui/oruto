import { spawn } from "node:child_process";
import { once } from "node:events";
import { existsSync, mkdtempSync, readdirSync, readFileSync, rmSync } from "node:fs";
import { createServer } from "node:http";
import { tmpdir } from "node:os";
import { basename, delimiter, join } from "node:path";

function findBrowser() {
    if (process.env.CHROME_BIN) return process.env.CHROME_BIN;
    const windows = process.platform === "win32";
    const names = windows ? ["chrome.exe", "msedge.exe", "chromium.exe"]
        : ["google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge"];
    const candidates = process.env.PATH.split(delimiter).flatMap(dir => names.map(name => join(dir, name)));
    if (windows) {
        for (const dir of [process.env.ProgramFiles, process.env["ProgramFiles(x86)"], process.env.LOCALAPPDATA]) {
            if (dir) candidates.push(join(dir, "Google/Chrome/Application/chrome.exe"),
                join(dir, "Microsoft/Edge/Application/msedge.exe"));
        }
    } else if (process.platform === "darwin") {
        for (const name of ["Google Chrome", "Chromium", "Microsoft Edge"]) {
            candidates.push(`/Applications/${name}.app/Contents/MacOS/${name}`);
        }
    }
    const path = candidates.find(existsSync);
    if (!path) throw new Error("Set CHROME_BIN to a Chrome, Chromium or Edge executable.");
    return path;
}

const [root, probePath = "probe.js", scale = "1"] = process.argv.slice(2);
if (!root) throw new Error("Usage: node smoke.mjs <web root> [probe file] [scale]");
const query = ["no-adapter.js", "gpu-switch.js"].includes(basename(probePath)) ? ""
    : basename(probePath) === "gl-probe.js" ? (scale === "1" ? "?renderer=webgl2" : "?renderer=auto")
    : basename(probePath) === "gpu-probe.js" ? "?renderer=webgpu" : "?renderer=cpu";
const imageName = "oruto-gallery";
const executable = findBrowser();
const runner = readFileSync(new URL("./runner.js", import.meta.url), "utf8");
const probe = readFileSync(new URL(probePath, import.meta.url), "utf8");
const html = readFileSync(join(root, "index.html"), "utf8");
if (!html.includes('rel="icon" href="favicon.ico"')) throw new Error("Missing gallery favicon link.");
const picker = probePath.endsWith("-fonts.js") ? readFileSync(new URL("./font-picker.js", import.meta.url), "utf8") : "";
const page = html.replace(/<script\b/i, tag =>
    `<script data-probe="${basename(probePath)}">${probe}\n${picker}\n${runner}</script>${tag}`);
const policy = basename(probePath) === "preferred-fonts.js" ? "SYSTEM_PREFERRED"
    : ["bundled-fonts.js", "startup.js"].includes(basename(probePath)) ? "BUNDLED_ONLY" : "SYSTEM_REQUIRED";
if (!html.includes(`data-font-policy="${policy}"`)) throw new Error("Expected gallery policy " + policy);
const fontFile = /\.(?:ttf|otf|ttc|otc|woff2?)$/i;
// Only the test server exposes fixtures. The unsupported iframe must never reach the host API.
const unsupported = html.replace(/<script\b/i, tag =>
    `<script>Object.defineProperty(window, "queryLocalFonts", {value: undefined});</script>${tag}`);
const files = new Map([
    ["/index.html", ["text/html; charset=utf-8", page]],
    ["/unsupported.html", ["text/html; charset=utf-8", unsupported]],
    ["/favicon.ico", ["image/x-icon", readFileSync(join(root, "favicon.ico"))]],
    ["/oruto-logomark.svg", ["image/svg+xml", readFileSync(join(root, "oruto-logomark.svg"))]],
    ["/oruto-logomark-dark.svg", ["image/svg+xml", readFileSync(join(root, "oruto-logomark-dark.svg"))]],
    ["/fixture/ui", ["font/ttf", readFileSync(new URL(
        "../../../../../modules/oruto-font/src/test/resources/org/glavo/oruto/font/tests/fonts/NotoSansMongolian-Regular.ttf", import.meta.url))]],
    ["/fixture/cjk", ["font/ttf", readFileSync(new URL("../../wasm/fonts/GallerySansCJK-Regular.ttf", import.meta.url))]],
    ["/fixture/arabic", ["font/ttf", readFileSync(new URL("../../wasm/fonts/GallerySansArabic-Regular.ttf", import.meta.url))]],
    ["/fixture/emoji", ["font/ttf", readFileSync(new URL("../../wasm/fonts/GalleryEmoji-Regular.ttf", import.meta.url))]],
    ["/webgpu.js", ["text/javascript", readFileSync(join(root, "webgpu.js"))]],
    ["/webgl2.js", ["text/javascript", readFileSync(join(root, "webgl2.js"))]],
    ["/oruto-webgl2-shaders.json", ["application/json", readFileSync(join(root, "oruto-webgl2-shaders.json"))]],
    ["/oruto-shaders.json", ["application/json", readFileSync(join(root, "oruto-shaders.json"))]],
    [`/${imageName}.js`, ["text/javascript", readFileSync(join(root, `${imageName}.js`))]],
    [`/${imageName}.js.wasm`, ["application/wasm", readFileSync(join(root, `${imageName}.js.wasm`))]],
]);
// Check the deployed directory separately from the test-only FontData fixtures.
const assets = new Set();
if (policy !== "SYSTEM_REQUIRED") {
    for (const family of ["NotoSansMongolian", "GallerySansCJK", "GallerySansArabic", "GalleryEmoji"]) {
        assets.add(`fonts/${family}-Regular.ttf`);
    }
    for (const family of ["NotoSansMongolian", "NotoSansSC", "NotoSansArabic", "NotoEmoji"]) {
        assets.add(`fonts/${family}-OFL.txt`);
    }
}
for (const path of readdirSync(root, {recursive: true})) {
    if ((fontFile.test(path) || /OFL\.txt$/i.test(path)) && !assets.has(path.replaceAll("\\", "/"))) {
        throw new Error("Unexpected font asset in web distribution: " + path);
    }
}
for (const path of assets) {
    const data = readFileSync(join(root, path));
    if (!data.length) throw new Error("Empty font asset: " + path);
    if (fontFile.test(path)) files.set("/" + path, ["font/ttf", data]);
}

const result = Promise.withResolvers();
const server = createServer((request, response) => {
    if (request.method === "POST" && request.url === "/startup" && basename(probePath) === "startup.js") {
        let body = "";
        request.setEncoding("utf8").on("data", chunk => body += chunk).on("end", () => {
            console.log("Oruto startup " + body);
            response.writeHead(204).end();
        });
        return;
    }
    if (request.method === "POST" && request.url === "/result") {
        let message = "";
        request.setEncoding("utf8").on("data", chunk => message += chunk).on("end", () => {
            response.writeHead(204).end();
            if (message === "PASS") result.resolve();
            else result.reject(new Error(message));
        });
        return;
    }
    const path = request.url.split("?")[0];
    if ((fontFile.test(path) || request.headers["sec-fetch-dest"] === "font") && !assets.has(path.slice(1))) {
        result.reject(new Error("Unexpected network font request: " + path));
    }
    const file = files.get(path);
    if (request.method !== "GET" || !file) return response.writeHead(404).end();
    response.writeHead(200, { "Content-Type": file[0] }).end(file[1]);
});

const profile = mkdtempSync(join(tmpdir(), "oruto-wasm-"));
let browser, timeout;
let stderr = "";
try {
    server.listen(0, "127.0.0.1");
    await once(server, "listening");
    browser = spawn(executable, [
        "--headless", "--no-first-run", "--no-default-browser-check", "--disable-background-networking",
        ...(basename(probePath) === "startup.js" ? ["--enable-precise-memory-info"] : []),
        "--disable-extensions", `--force-device-scale-factor=${scale}`, "--window-size=1100,900",
        `--user-data-dir=${profile}`, `http://127.0.0.1:${server.address().port}/index.html${query}`
    ], { windowsHide: true, stdio: ["ignore", "ignore", "pipe"] });
    browser.stderr.setEncoding("utf8").on("data", text => stderr = (stderr + text).slice(-2000));
    browser.once("error", result.reject);
    const fail = message => result.reject(new Error(`${probePath}: ${message}\n${stderr}`));
    browser.once("exit", code => fail(`Browser exited before reporting a result (${code}).`));
    timeout = setTimeout(() => fail("Timed out waiting for the browser."), 60000);
    await result.promise;
    console.log(`Oruto gallery ${probePath} passed at ${scale}x`);
} finally {
    clearTimeout(timeout);
    server.close();
    server.closeAllConnections();
    if (browser?.pid && browser.exitCode === null && browser.signalCode === null) {
        const stopped = once(browser, "exit");
        browser.kill("SIGKILL");
        await stopped;
    }
    rmSync(profile, { recursive: true, force: true, maxRetries: 10 });
}
