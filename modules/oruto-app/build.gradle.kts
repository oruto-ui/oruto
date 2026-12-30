plugins {
    id("oruto.java-library")
}

dependencies {
    testImplementation(project(":oruto-widgets"))
    testImplementation(project(":oruto-svg"))
    testImplementation(project(":oruto-font-svg"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-gpu-web"))
    testImplementation(project(":oruto-gpu-d3d11"))
    testImplementation(project(":oruto-platform-win32"))
    testImplementation(project(":oruto-platform-web"))
    testRuntimeOnly(project(":oruto-image-png"))
    for (module in listOf(
        "base", "spi", "font", "text", "image", "scene", "core", "theme"
    )) {
        api(project(":oruto-$module"))
    }
}

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.gpu.d3d11,org.glavo.oruto.platform.win32")
}
