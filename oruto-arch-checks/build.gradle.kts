plugins {
    java
}

group = "cloud.oruto"
version = "0.1.0-SNAPSHOT"

java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))

val coreClasses = configurations.create("coreClasses") {
    isCanBeConsumed = false
    isTransitive = false
}

val platformClasses = configurations.create("platformClasses") {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    platformClasses(project(path = ":oruto-platform-win32", configuration = "architectureClasses"))
    for (module in listOf("base", "spi", "font", "text", "image", "scene", "render-cpu", "render-gpu", "core", "test")) {
        coreClasses(project(path = ":oruto-$module", configuration = "architectureClasses"))
    }
    testCompileOnly(libs.jetbrains.annotations)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

abstract class CoreClassPaths : CommandLineArgumentProvider {
    @get:Classpath
    abstract val directories: ConfigurableFileCollection

    @get:Classpath
    abstract val win32: ConfigurableFileCollection

    override fun asArguments() = listOf("-Doruto.classes=${directories.asPath}", "-Doruto.win32=${win32.singleFile}")
}

val classPaths = objects.newInstance<CoreClassPaths>()
classPaths.directories.from(coreClasses)
classPaths.win32.from(platformClasses)

tasks.test {
    useJUnitPlatform()
    jvmArgs("--illegal-native-access=deny")
    jvmArgumentProviders.add(classPaths)
}
