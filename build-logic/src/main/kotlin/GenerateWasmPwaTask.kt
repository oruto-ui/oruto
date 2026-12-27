import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** Generates a deterministic Web App Manifest and offline Service Worker for a Wasm distribution. */
@CacheableTask
abstract class GenerateWasmPwaTask : DefaultTask() {
    /** Icon descriptor serialized into the generated `manifest.webmanifest`. */
    data class IconEntry(
        val src: String,
        val sizes: String,
        val type: String,
        val purpose: String = "any"
    )

    companion object {
        /** Serializes icon entries into a JSON array string suitable for [iconEntriesJson]. */
        fun iconsJson(vararg entries: IconEntry): String {
            return entries.joinToString(separator = ",\n", prefix = "[\n", postfix = "\n  ]") { entry ->
                """    {"src": "${jsonEscape(entry.src)}", "sizes": "${jsonEscape(entry.sizes)}", "type": "${jsonEscape(entry.type)}", "purpose": "${jsonEscape(entry.purpose)}"}"""
            }
        }

        /** Escapes a string for embedding inside double quotes in JSON. */
        fun jsonEscape(value: String): String {
            val out = StringBuilder(value.length + 8)
            for (ch in value) {
                when (ch) {
                    '\\' -> out.append("\\\\")
                    '"' -> out.append("\\\"")
                    '\b' -> out.append("\\b")
                    '\u000c' -> out.append("\\f")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    else -> {
                        if (ch.code < 0x20) {
                            out.append("\\u")
                            out.append(ch.code.toString(16).padStart(4, '0'))
                        } else {
                            out.append(ch)
                        }
                    }
                }
            }
            return out.toString()
        }
    }

    /** Full application name shown during installation. */
    @get:Input
    abstract val appName: Property<String>

    /** Compact label used on home screens and launchers. */
    @get:Input
    abstract val shortName: Property<String>

    /** Short description included in the manifest. */
    @get:Input
    abstract val appDescription: Property<String>

    /** Default theme color matching the shell background. */
    @get:Input
    abstract val themeColor: Property<String>

    /** Splash screen background color. */
    @get:Input
    abstract val backgroundColor: Property<String>

    /** Preferred Web App display mode. */
    @get:Input
    abstract val displayMode: Property<String>

    /** Launch URL relative to the distribution directory. */
    @get:Input
    abstract val startUrl: Property<String>

    /** Navigation scope relative to the distribution directory. */
    @get:Input
    abstract val scopeUrl: Property<String>

    /** Raw JSON array describing manifest icons. */
    @get:Input
    abstract val iconEntriesJson: Property<String>

    /** Staged distribution directory scanned for precache entries and content hashing. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val assetDir: DirectoryProperty

    /** Output directory receiving `manifest.webmanifest` and `sw.js`. */
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    init {
        displayMode.convention("standalone")
        startUrl.convention("./")
        scopeUrl.convention("./")
        iconEntriesJson.convention("[]")
    }

    /** Writes `manifest.webmanifest` and a revisioned `sw.js` with LF line endings. */
    @TaskAction
    fun generate() {
        val sourceRoot = assetDir.get().asFile
        val targetRoot = outputDir.get().asFile
        targetRoot.mkdirs()

        val name = appName.get()
        val short = shortName.get()
        val description = appDescription.get()
        val theme = themeColor.get()
        val background = backgroundColor.get()
        val display = displayMode.get()
        val start = startUrl.get()
        val scope = scopeUrl.get()
        val iconsRaw = iconEntriesJson.get().trim()
        require(iconsRaw.startsWith('[') && iconsRaw.endsWith(']')) {
            "iconEntriesJson must be a JSON array."
        }

        val assets = collectAssets(sourceRoot)
        val digest = MessageDigest.getInstance("SHA-256")
        for (field in listOf(name, short, description, theme, background, display, start, scope, iconsRaw)) {
            digest.update(field.toByteArray(StandardCharsets.UTF_8))
            digest.update(0)
        }
        for ((relativePath, file) in assets) {
            val bytes = file.readBytes()
            digest.update(relativePath.toByteArray(StandardCharsets.UTF_8))
            digest.update(0)
            digest.update(bytes.size.toString().toByteArray(StandardCharsets.UTF_8))
            digest.update(0)
            digest.update(bytes)
            digest.update(0)
        }
        val revision = digest.digest().joinToString(separator = "") { "%02x".format(it) }.substring(0, 12)

        val manifest = buildManifest(name, short, description, start, scope, display, theme, background, iconsRaw)
        targetRoot.resolve("manifest.webmanifest").writeText(manifest, StandardCharsets.UTF_8)

        val precache = linkedSetOf("./", "./index.html", "./manifest.webmanifest")
        for ((relativePath, _) in assets) {
            precache.add("./$relativePath")
        }
        targetRoot.resolve("sw.js").writeText(buildServiceWorker(revision, precache), StandardCharsets.UTF_8)
    }

    private fun collectAssets(root: File): List<Pair<String, File>> {
        if (!root.isDirectory) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile }
            .map { file -> file.relativeTo(root).invariantSeparatorsPath to file }
            .filter { (rel, _) -> rel != "manifest.webmanifest" && rel != "sw.js" }
            .sortedBy { (rel, _) -> rel }
            .toList()
    }

    private fun buildManifest(
        name: String,
        shortName: String,
        description: String,
        startUrl: String,
        scopeUrl: String,
        displayMode: String,
        themeColor: String,
        backgroundColor: String,
        iconsRaw: String
    ): String {
        return """
            {
              "id": "./",
              "name": "${jsonEscape(name)}",
              "short_name": "${jsonEscape(shortName)}",
              "description": "${jsonEscape(description)}",
              "start_url": "${jsonEscape(startUrl)}",
              "scope": "${jsonEscape(scopeUrl)}",
              "display": "${jsonEscape(displayMode)}",
              "display_override": ["window-controls-overlay", "standalone"],
              "theme_color": "${jsonEscape(themeColor)}",
              "background_color": "${jsonEscape(backgroundColor)}",
              "icons": $iconsRaw
            }
            """.trimIndent() + "\n"
    }

    private fun buildServiceWorker(revision: String, precache: Set<String>): String {
        val precacheLines = precache.joinToString(separator = ",\n") { entry ->
            "  \"${jsonEscape(entry)}\""
        }
        return """
const CACHE_PREFIX = "oruto-pwa-";
const CACHE_NAME = CACHE_PREFIX + "${jsonEscape(revision)}";
const PRECACHE = [
$precacheLines
];
const CACHEABLE_EXT = /\.(?:wasm|js|json|ttf|svg|png|ico|webmanifest)$/i;

self.addEventListener("install", event => {
  event.waitUntil(
    caches.open(CACHE_NAME).then(cache => cache.addAll(PRECACHE))
  );
});

self.addEventListener("activate", event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(
        keys
          .filter(key => key.startsWith(CACHE_PREFIX) && key !== CACHE_NAME)
          .map(key => caches.delete(key))
      ))
      .then(() => self.clients.claim())
  );
});

self.addEventListener("message", event => {
  if (event.data && event.data.type === "SKIP_WAITING") {
    self.skipWaiting();
  }
});

self.addEventListener("fetch", event => {
  if (event.request.method !== "GET") return;
  const scopeUrl = new URL(self.registration.scope);
  const requestUrl = new URL(event.request.url);
  if (requestUrl.origin !== scopeUrl.origin || !requestUrl.pathname.startsWith(scopeUrl.pathname)) {
    return;
  }
  const swUrl = new URL("./sw.js", self.registration.scope);
  if (requestUrl.pathname === swUrl.pathname) return;

  if (event.request.mode === "navigate") {
    const indexHref = new URL("./index.html", self.registration.scope).href;
    event.respondWith(
      fetch(event.request).catch(() =>
        caches.open(CACHE_NAME)
          .then(cache => cache.match(indexHref))
          .then(cached => cached || caches.match("./index.html"))
          .then(cached => cached || Response.error())
      )
    );
    return;
  }

  if (CACHEABLE_EXT.test(requestUrl.pathname)) {
    event.respondWith(
      caches.open(CACHE_NAME)
        .then(cache => cache.match(event.request))
        .then(cached => cached || fetch(event.request))
    );
  }
});
""".trimStart()
    }
}
