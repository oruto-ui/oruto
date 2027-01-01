plugins {
    java
}

java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
    // Transitive JPMS export completeness is enforced by ArchitectureGuardrailsTest.checksTransitiveExports(),
    // allowing compile-only JetBrains annotations without @SuppressWarnings("exports").
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-serial,-processing,-exports", "-Xpkginfo:always"))
}

val catalog = versionCatalogs.named("libs")

dependencies {
    val annotations = catalog.findLibrary("jetbrains-annotations").get()
    compileOnly(annotations)
    testCompileOnly(annotations)
    testImplementation(platform(catalog.findLibrary("junit-bom").get()))
    testImplementation(catalog.findLibrary("junit-jupiter").get())
    testRuntimeOnly(catalog.findLibrary("junit-platform-launcher").get())
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs("--illegal-native-access=deny")
}
