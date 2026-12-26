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

include(":oruto-i18n", ":oruto-base", ":oruto-spi", ":oruto-font", ":oruto-text", ":oruto-image", ":oruto-scene", ":oruto-svg", ":oruto-shader", ":oruto-print", ":oruto-render-cpu",
    ":oruto-render-gpu", ":oruto-core", ":oruto-widgets", ":oruto-charts", ":oruto-3d", ":oruto-devtools", ":oruto-webview", ":oruto-webview-system", ":oruto-test", ":oruto-app", ":oruto-bom", ":oruto-arch-checks")
include(":oruto-benchmarks")
include(":oruto-win32-abi")
include(":oruto-platform-macos", ":oruto-platform-xdg", ":oruto-platform-kms", ":oruto-platform-win32", ":oruto-gpu-d3d11", ":oruto-gpu-vulkan", ":oruto-gpu-metal", ":oruto-gpu-gl")
include(":oruto-platform-web", ":oruto-theme-spectrum2", ":oruto-demo")
include(":oruto-tui", ":oruto-tui-native")
include(":oruto-output-spout")
include(":examples:example-common", ":examples:example-chat")
