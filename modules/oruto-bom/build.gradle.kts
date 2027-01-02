plugins {
    `java-platform`
    id("oruto.maven-publish")
}

dependencies {
    constraints {
        for (module in listOf(
            "i18n", "base", "spi", "font", "text", "image", "image-png", "image-qoi", "image-jpeg", "image-bmp", "image-gif", "image-ico", "image-hdr", "image-system", "scene", "svg", "shader", "print",
            "render-cpu", "render-cpu-simd", "render-gpu", "core", "theme", "widgets", "widgets-svg", "widgets-collection", "widgets-editor", "widgets-osk", "widgets-docking", "widgets-document", "widgets-filechooser",
            "theme-spectrum2", "theme-material3", "theme-fluent2", "charts", "charts-3d", "3d", "canvas", "particles", "devtools",
            "media", "media-ffmpeg", "media-mpv", "media-system", "audio", "audio-system", "audio-wasm", "webview", "webview-system", "test", "app", "app-swing", "app-wasm",
            "platform-macos", "platform-xdg", "platform-sdl3", "platform-kms", "platform-win32", "platform-android", "android-entry", "platform-swing", "platform-web", "platform-wasm", "gpu-web",
            "gpu-d3d11", "gpu-vulkan", "gpu-metal", "gpu-gl",
            "terminal", "terminal-pty", "tui", "tui-widgets", "tui-native", "win32-abi", "native-abi", "native-input", "macos-objc", "output-spout"
        )) {
            api(project(":oruto-$module"))
        }
    }
}
