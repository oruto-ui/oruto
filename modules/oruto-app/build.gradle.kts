plugins {
    id("oruto.java-library")
}

dependencies {
    testImplementation(project(":oruto-widgets"))
    testImplementation(project(":oruto-gpu-web"))
    testImplementation(project(":oruto-gpu-d3d11"))
    testImplementation(project(":oruto-platform-win32"))
    testImplementation(project(":oruto-platform-web"))
    for (module in listOf(
        "base", "spi", "font", "text", "image", "scene", "core", "theme", "svg", "render-cpu", "render-gpu"
    )) {
        api(project(":oruto-$module"))
    }
}

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.gpu.d3d11,org.glavo.oruto.platform.win32")
}
