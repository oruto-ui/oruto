plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    implementation(project(":oruto-image"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-gpu-vulkan"))
}

val access = listOf("internal", "internal.wayland", "internal.dbus", "internal.portal", "internal.a11y").map {
    "--add-exports=cloud.oruto.platform.xdg/cloud.oruto.platform.xdg.$it=cloud.oruto.platform.xdg.tests"
}
tasks.compileTestJava { options.compilerArgs.addAll(access) }
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    systemProperty("java.io.tmpdir", layout.buildDirectory.get().asFile.absolutePath)
    jvmArgs(access)
    jvmArgs("--enable-native-access=cloud.oruto.platform.xdg.tests,cloud.oruto.platform.xdg,cloud.oruto.gpu.vulkan")
    systemProperty("oruto.vulkan.pipelineCache", "false")
}
