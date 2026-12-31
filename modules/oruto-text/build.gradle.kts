plugins {
    id("oruto.java-library")
}

val mongolianFont = configurations.create("mongolianFont") {
    isCanBeConsumed = false
}

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-font"))
    mongolianFont(project(path = ":examples:common", configuration = "mongolianFontAsset"))
    testImplementation(project(":oruto-scene"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-image"))
    testRuntimeOnly(project(":oruto-image-png"))
}

// Run :oruto-text:compileUcd or :oruto-text:checkUcd with --args="../../build/ucd".
// Both tasks are offline and expect an extracted UCD.zip outside the source tree.
tasks.register<JavaExec>("compileUcd") {
    description = "Regenerate Unicode property blocks from an extracted UCD release."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("org.glavo.oruto.text.tests.UcdRangeCompiler")
    jvmArgs("--illegal-native-access=deny")
}

tasks.register<JavaExec>("checkUcd") {
    description = "Verify bidi, grapheme and tailored line break vectors from an extracted UCD release."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("org.glavo.oruto.text.tests.UnicodeConformance")
    jvmArgs("--illegal-native-access=deny")
}

configurations.consumable("testFontBuilderSource") {
    outgoing.artifact(layout.projectDirectory.file("src/test/java/org/glavo/oruto/text/tests/TestFontBuilder.java"))
}

tasks.test {
    jvmArgumentProviders.add(objects.newInstance<MongolianFontArgumentProvider>().apply {
        font.fileProvider(mongolianFont.elements.map { it.single().asFile })
    })
}
