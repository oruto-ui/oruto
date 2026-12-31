plugins {
    id("oruto.java-library")
}

val videoScriptAsset = configurations.create("videoScriptAsset") {
    isCanBeConsumed = false
}

dependencies {
    api(project(":oruto-spi"))
    implementation(project(":oruto-gpu-web"))
    compileOnly(libs.webimage.preview)
    testImplementation(project(":oruto-render-cpu"))
    videoScriptAsset(project(path = ":oruto-platform-web", configuration = "videoScriptAsset"))
}

val internalAccess = "--add-exports=org.glavo.oruto.platform.wasm/org.glavo.oruto.platform.wasm.internal=org.glavo.oruto.platform.wasm.tests"
tasks.compileTestJava { options.compilerArgs.add(internalAccess) }
tasks.test { jvmArgs(internalAccess) }

// Embed the same DOM controller in Web Image without a runtime import or dynamic evaluation.
val generateVideoScript = tasks.register<GenerateVideoScriptTask>("generateVideoScript") {
    scriptFile.fileProvider(videoScriptAsset.elements.map { it.single().asFile })
    outputDir.set(layout.buildDirectory.dir("generated/sources/video"))
}
sourceSets.main { java.srcDir(generateVideoScript) }
