pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "oruto"

fun includeIn(dir: String, vararg names: String) {
    for (name in names) {
        include(":$name")
        project(":$name").projectDir = file("$dir/$name")
    }
}

includeIn(
    "modules",
    "oruto-i18n", "oruto-base", "oruto-spi", "oruto-font", "oruto-text", "oruto-image", "oruto-image-png", "oruto-image-qoi", "oruto-image-jpeg", "oruto-image-bmp", "oruto-image-gif", "oruto-image-ico", "oruto-image-hdr", "oruto-image-system",
    "oruto-scene", "oruto-svg", "oruto-shader", "oruto-print", "oruto-render-cpu", "oruto-render-cpu-simd",
    "oruto-render-gpu", "oruto-core", "oruto-theme", "oruto-widgets", "oruto-widgets-svg", "oruto-widgets-collection", "oruto-widgets-editor", "oruto-widgets-osk", "oruto-widgets-docking", "oruto-widgets-document", "oruto-widgets-filechooser",
    "oruto-theme-spectrum2", "oruto-theme-material3", "oruto-theme-fluent2",
    "oruto-charts", "oruto-charts-3d", "oruto-3d", "oruto-canvas", "oruto-particles", "oruto-devtools", "oruto-audio", "oruto-audio-system", "oruto-audio-wasm", "oruto-media", "oruto-media-ffmpeg", "oruto-media-mpv", "oruto-media-system", "oruto-webview", "oruto-webview-system",
    "oruto-test", "oruto-app", "oruto-app-swing", "oruto-app-wasm", "oruto-bom", "oruto-win32-abi", "oruto-native-abi", "oruto-native-input", "oruto-macos-objc",
    "oruto-platform-macos", "oruto-platform-xdg", "oruto-platform-sdl3", "oruto-platform-kms",
    "oruto-platform-win32", "oruto-platform-android", "oruto-android-entry", "oruto-platform-swing", "oruto-platform-web", "oruto-platform-wasm", "oruto-gpu-web",
    "oruto-gpu-d3d11", "oruto-gpu-vulkan", "oruto-gpu-metal", "oruto-gpu-gl",
    "oruto-terminal", "oruto-terminal-pty",
    "oruto-tui", "oruto-tui-widgets", "oruto-tui-native", "oruto-output-spout"
)
includeIn("internal", "oruto-arch-checks", "oruto-benchmarks", "oruto-wasm-smoke", "oruto-font-conformance")
include(":examples:common", ":examples:gallery", ":examples:chat", ":examples:launcher", ":examples:android-demo", ":examples:tui-demo", ":examples:benchmark")
