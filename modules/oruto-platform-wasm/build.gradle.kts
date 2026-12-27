plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    implementation(project(":oruto-gpu-web"))
    compileOnly(libs.webimage.preview)
    testImplementation(project(":oruto-render-cpu"))
}

val internalAccess = "--add-exports=org.glavo.oruto.platform.wasm/org.glavo.oruto.platform.wasm.internal=org.glavo.oruto.platform.wasm.tests"
tasks.compileTestJava { options.compilerArgs.add(internalAccess) }
tasks.test { jvmArgs(internalAccess) }
