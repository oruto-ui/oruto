plugins {
    id("oruto.example-app")
}

dependencies {
    implementation(project(":oruto-widgets"))
    implementation(project(":oruto-widgets-editor"))
    implementation(project(":oruto-render-cpu"))
    runtimeOnly(project(":oruto-image-png"))
    testImplementation(project(":oruto-test"))
}

exampleApp {
    mainModule.set("org.glavo.oruto.example.chat")
    mainClass.set("org.glavo.oruto.example.chat.ChatAppMain")
    i18nClass.set("ChatMessages")
}

// Opt-in GraalVM 25 native-image build (never wired into check/build).
tasks.register<BuildNativeImageTask>("buildNativeImage") {
    group = "distribution"
    description = "Compile oruto-chat into a standalone native binary using GraalVM 25 (opt-in)."
    val shadowJar = tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar")
    dependsOn(shadowJar)
    jarFile.set(shadowJar.flatMap { it.archiveFile })
    outputDir.set(layout.buildDirectory.dir("native"))
    imageName.set("oruto-chat")
    quickBuild.set(providers.gradleProperty("oruto.native.quick").map { it.toBoolean() }.orElse(false))
    gcMode.set(providers.gradleProperty("oruto.native.gc").orElse("serial"))
    threadCount.set(providers.gradleProperty("oruto.native.threads"))
    explicitBinary.set(providers.gradleProperty("oruto.native.binary"))
    graalHome.set(providers.environmentVariable("GRAALVM_HOME"))
    javaHome.set(providers.environmentVariable("JAVA_HOME"))
    pathEnv.set(providers.environmentVariable("PATH"))
}

