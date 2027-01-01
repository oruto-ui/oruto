plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-native-input"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-image"))
    implementation(project(":oruto-image-png"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-gpu-vulkan"))
}

exportInternalsToTests(
    "org.glavo.oruto.platform.xdg/org.glavo.oruto.platform.xdg.internal=org.glavo.oruto.platform.xdg.tests",
    "org.glavo.oruto.platform.xdg/org.glavo.oruto.platform.xdg.internal.wayland=org.glavo.oruto.platform.xdg.tests",
    "org.glavo.oruto.platform.xdg/org.glavo.oruto.platform.xdg.internal.xcb=org.glavo.oruto.platform.xdg.tests",
    "org.glavo.oruto.platform.xdg/org.glavo.oruto.platform.xdg.internal.dbus=org.glavo.oruto.platform.xdg.tests",
    "org.glavo.oruto.platform.xdg/org.glavo.oruto.platform.xdg.internal.portal=org.glavo.oruto.platform.xdg.tests",
    "org.glavo.oruto.platform.xdg/org.glavo.oruto.platform.xdg.internal.a11y=org.glavo.oruto.platform.xdg.tests"
)
useModularMainJarInTests()

tasks.test {
    systemProperty("java.io.tmpdir", layout.buildDirectory.get().asFile.absolutePath)
    jvmArgs("--enable-native-access=org.glavo.oruto.platform.xdg.tests,org.glavo.oruto.platform.xdg,org.glavo.oruto.gpu.vulkan")
    systemProperty("oruto.vulkan.pipelineCache", "false")
}
