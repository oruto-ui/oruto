plugins {
    java
}

java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))

dependencies {
    implementation(project(":oruto-render-cpu"))
    implementation(project(":oruto-image"))
    implementation(libs.jmh.core)
    annotationProcessor(libs.jmh.annprocess)
    compileOnly(libs.jetbrains.annotations)
}

tasks.register<JavaExec>("runBenchmarks") {
    group = "benchmark"
    description = "Runs CPU renderer benchmarks with optional -PjmhArgs."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("org.openjdk.jmh.Main")
    jvmArgs("--illegal-native-access=deny")
    args(providers.gradleProperty("jmhArgs").getOrElse("-wi 1 -i 1 -f 1").trim().split(Regex("\\s+")))
}
