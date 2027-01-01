plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-image"))
    implementation(project(":oruto-image-png"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-gpu-vulkan"))
}

val access = listOf("internal", "internal.wayland", "internal.xcb", "internal.dbus", "internal.portal", "internal.a11y").map {
    "--add-exports=org.glavo.oruto.platform.xdg/org.glavo.oruto.platform.xdg.$it=org.glavo.oruto.platform.xdg.tests"
}
tasks.compileTestJava { options.compilerArgs.addAll(access) }
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    systemProperty("java.io.tmpdir", layout.buildDirectory.get().asFile.absolutePath)
    jvmArgs(access)
    jvmArgs("--enable-native-access=org.glavo.oruto.platform.xdg.tests,org.glavo.oruto.platform.xdg,org.glavo.oruto.gpu.vulkan")
    systemProperty("oruto.vulkan.pipelineCache", "false")
}
