plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-gpu-vulkan"))
}

val access = listOf("internal", "internal.wayland").map {
    "--add-exports=cloud.oruto.platform.linux/cloud.oruto.platform.linux.$it=cloud.oruto.platform.linux.tests"
}
tasks.compileTestJava { options.compilerArgs.addAll(access) }
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(access)
    jvmArgs("--enable-native-access=cloud.oruto.platform.linux.tests,cloud.oruto.platform.linux,cloud.oruto.gpu.vulkan")
    systemProperty("oruto.vulkan.pipelineCache", "false")
}
