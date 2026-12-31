plugins { java }

group = "org.glavo.oruto"
version = "0.1.0-SNAPSHOT"

java.toolchain.languageVersion = JavaLanguageVersion.of(25)
tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
    options.compilerArgs.add("-Xlint:all,-serial,-processing,-exports")
    options.encoding = "UTF-8"
}

fun lwjglNativesClassifier(): String? {
    val os = System.getProperty("os.name").lowercase()
    val platform = when {
        os.startsWith("windows") -> "windows"
        os.startsWith("mac") -> "macos"
        os.startsWith("linux") -> "linux"
        else -> return null
    }
    return when (System.getProperty("os.arch").lowercase()) {
        "amd64", "x86_64" -> "natives-$platform"
        "aarch64", "arm64" -> "natives-$platform-arm64"
        else -> null
    }
}

val testFontBuilderSource = configurations.create("testFontBuilderSource") {
    isCanBeConsumed = false
}

val classifier = lwjglNativesClassifier()
dependencies {
    implementation(project(":oruto-font"))
    implementation(project(":oruto-text"))
    implementation(project(":oruto-scene"))
    implementation(project(":oruto-render-cpu"))
    testFontBuilderSource(project(path = ":oruto-text", configuration = "testFontBuilderSource"))
    implementation(platform(libs.lwjgl.bom))
    implementation(libs.lwjgl.asProvider())
    implementation(libs.lwjgl.freetype)
    implementation(libs.lwjgl.harfbuzz)
    if (classifier != null) {
        for (artifact in listOf("lwjgl", "lwjgl-freetype", "lwjgl-harfbuzz")) {
            runtimeOnly("org.lwjgl:$artifact::$classifier")
        }
    }
    compileOnly(libs.jetbrains.annotations)
    testCompileOnly(libs.jetbrains.annotations)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// Compile the same in-memory SFNT builder exported by the text module's test fixture configuration.
tasks.compileJava {
    source(testFontBuilderSource)
}

tasks.processResources {
    into("fonts") {
        from(rootProject.file("modules/oruto-font/src/test/resources/org/glavo/oruto/font/tests"))
        from(rootProject.file("modules/oruto-core/src/test/resources/org/glavo/oruto/core/tests")) {
            exclude("slice.woff2")
        }
        from(rootProject.file("examples/gallery/src/wasm/fonts"))
        from(rootProject.file("examples/common/src/main/resources/org/glavo/oruto/example/common/fonts"))
        include("*.ttf", "*.woff", "*.woff2")
    }
}

abstract class ConformanceArguments : CommandLineArgumentProvider {
    @get:Input abstract val properties: MapProperty<String, String>
    override fun asArguments() = properties.get().map { (key, value) -> "-Doruto.conformance.$key=$value" }
}

val arguments = objects.newInstance<ConformanceArguments>()
arguments.properties.put("nativeHost", (classifier != null).toString())
arguments.properties.put("reportDir", layout.buildDirectory.dir("reports/conformance").get().asFile.absolutePath)
for (key in listOf("fontDir", "harfbuzzDir", "systemFonts", "maxFonts", "fontFilter", "workers", "fuzzIterations", "reportDir", "seed")) {
    providers.gradleProperty("oruto.conformance.$key").orNull?.let {
        arguments.properties.put(key, if (key.endsWith("Dir")) rootProject.file(it).absolutePath else it)
    }
}

val nativeFlags = listOf("--enable-native-access=ALL-UNNAMED", "--sun-misc-unsafe-memory-access=allow")
tasks.test {
    useJUnitPlatform()
    jvmArgs(nativeFlags)
    jvmArgumentProviders.add(arguments)
    if (arguments.properties.get().keys.any { it in setOf("fontDir", "systemFonts", "harfbuzzDir") }) outputs.upToDateWhen { false }
}

// A long-running system sweep must keep the same classpath when another build refreshes module jars.
val reportClasspath = tasks.register<Sync>("prepareConformanceClasspath") {
    from(sourceSets.main.get().runtimeClasspath)
    into(layout.buildDirectory.dir("conformance-runtime"))
}

tasks.register<JavaExec>("runFontConformanceReport") {
    group = "verification"
    dependsOn(reportClasspath)
    val runtime = layout.buildDirectory.dir("conformance-runtime")
    classpath = files(runtime, runtime.map { it.asFileTree.matching { include("*.jar") } })
    mainClass = "org.glavo.oruto.conformance.FontConformanceMain"
    jvmArgs(nativeFlags)
    jvmArgumentProviders.add(arguments)
}

tasks.register<JavaExec>("runFauntlet") {
    group = "verification"
    dependsOn(reportClasspath)
    val runtime = layout.buildDirectory.dir("conformance-runtime")
    classpath = files(runtime, runtime.map { it.asFileTree.matching { include("*.jar") } })
    mainClass = "org.glavo.oruto.conformance.FauntletMain"
    jvmArgs(nativeFlags)
    jvmArgumentProviders.add(arguments)
    workingDir = rootProject.projectDir
}
