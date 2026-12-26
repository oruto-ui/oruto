import { spawn } from "node:child_process";
import { once } from "node:events";
import { existsSync, mkdtempSync, readFileSync, rmSync } from "node:fs";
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
const query = basename(probePath) === "no-adapter.js" ? ""
    : basename(probePath) === "gpu-probe.js" ? "?renderer=webgpu" : "?renderer=cpu";
const imageName = "oruto-gallery";
const executable = findBrowser();
const runner = readFileSync(new URL("./runner.js", import.meta.url), "utf8");
const probe = readFileSync(new URL(probePath, import.meta.url), "utf8");
const html = readFileSync(join(root, "index.html"), "utf8");
const page = html.replace(/<script\b/i, tag => `<script data-probe="${basename(probePath)}">${probe}\n${runner}</script>${tag}`);
const font = "NotoSansMongolian-Regular.ttf";
const fonts = [font, "fonts/GallerySansCJK-Regular.ttf", "fonts/GallerySansArabic-Regular.ttf",
    "fonts/GalleryEmoji-Regular.ttf"];
const fontRequests = new Set();
const files = new Map([
    ...fonts.map(path => ["/" + path, ["font/ttf", readFileSync(join(root, path))]]),
    ["/index.html", ["text/html; charset=utf-8", page]],
    ["/webgpu.js", ["text/javascript", readFileSync(join(root, "webgpu.js"))]],
    ["/oruto-shaders.json", ["application/json", readFileSync(join(root, "oruto-shaders.json"))]],
    [`/${imageName}.js`, ["text/javascript", readFileSync(join(root, `${imageName}.js`))]],
    [`/${imageName}.js.wasm`, ["application/wasm", readFileSync(join(root, `${imageName}.js.wasm`))]],
]);

// Local FontData fixtures, independent of the four bootstrap requests.
files.set("/local.ttf", files.get("/" + font));
files.set("/local-cjk.ttf", files.get("/fonts/GallerySansCJK-Regular.ttf"));

// Serve the uninstrumented app with a missing font or an HTML fallback page.
for (const prefix of ["/missing-font", "/invalid-font"]) {
    files.set(prefix + "/index.html", ["text/html; charset=utf-8", html]);
    for (const path of [`/${imageName}.js`, `/${imageName}.js.wasm`, "/webgpu.js", "/oruto-shaders.json"]) {
        files.set(prefix + path, files.get(path));
    }
}
files.set("/invalid-font/" + font, ["text/html; charset=utf-8", html]);

const result = Promise.withResolvers();
const server = createServer((request, response) => {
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
    const file = files.get(path);
    if (request.method !== "GET" || !file) return response.writeHead(404).end();
    if (fonts.includes(path.slice(1))) {
        if (fontRequests.has(path)) result.reject(new Error("Duplicate font request: " + path));
        fontRequests.add(path);
    }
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
        "--disable-extensions", `--force-device-scale-factor=${scale}`, "--window-size=1100,900",
        `--user-data-dir=${profile}`, `http://127.0.0.1:${server.address().port}/index.html${query}`
    ], { windowsHide: true, stdio: ["ignore", "ignore", "pipe"] });
    browser.stderr.setEncoding("utf8").on("data", text => stderr = (stderr + text).slice(-2000));
    browser.once("error", result.reject);
    const fail = message => result.reject(new Error(`${probePath}: ${message}\n${stderr}`));
    browser.once("exit", code => fail(`Browser exited before reporting a result (${code}).`));
    timeout = setTimeout(() => fail("Timed out waiting for the browser."), 60000);
    await result.promise;
    if (fontRequests.size !== fonts.length) throw new Error("Missing gallery font request.");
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
