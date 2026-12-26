plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    implementation(project(":oruto-gpu-web"))
    implementation(project(":oruto-image"))
    implementation(project(":oruto-shader"))
    testImplementation(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-webview"))
    testImplementation(project(":oruto-widgets"))
    testImplementation(project(":oruto-render-cpu"))
}

val codecAccess = "--add-exports=org.glavo.oruto.platform.web/org.glavo.oruto.platform.web.internal.protocol=org.glavo.oruto.platform.web.tests"
tasks.compileTestJava { options.compilerArgs.add(codecAccess) }
tasks.test {
    // Gradle runs modular tests against exploded classes and a separate resource directory.
    jvmArgs(codecAccess, "--patch-module=org.glavo.oruto.platform.web=${layout.buildDirectory.dir("resources/main").get()}")
    // Keep Unix socket names short and inside the writable project directory.
    systemProperty("java.io.tmpdir", layout.buildDirectory.get().asFile.absolutePath)
}
