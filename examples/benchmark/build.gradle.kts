plugins {
    id("oruto.example-app")
}

dependencies {
    implementation(project(":oruto-core"))
    implementation(project(":oruto-widgets"))
    implementation(project(":oruto-widgets-collection"))
    implementation(project(":oruto-widgets-svg"))
    implementation(project(":oruto-charts"))
    implementation(project(":oruto-3d"))
    implementation(project(":oruto-svg"))
    implementation(project(":oruto-image"))
    implementation(project(":oruto-image-png"))
    implementation(project(":oruto-theme-fluent2"))
    implementation(project(":oruto-theme-material3"))
    implementation(project(":oruto-devtools"))
    implementation(project(":oruto-render-cpu"))
    runtimeOnly(project(":oruto-platform-kms"))
    testImplementation(project(":oruto-test"))
}

exampleApp {
    mainModule.set("org.glavo.oruto.example.benchmark")
    mainClass.set("org.glavo.oruto.example.benchmark.OrutoBenchmarkMain")
}

val benchmarkHeadlessSmoke = tasks.register<JavaExec>("benchmarkHeadlessSmoke") {
    group = "verification"
    description = "Run a fast headless verification of representative benchmark scenes."
    classpath = files(tasks.jar, configurations.runtimeClasspath)
    mainModule.set("org.glavo.oruto.example.benchmark")
    mainClass.set("org.glavo.oruto.example.benchmark.OrutoBenchmarkMain")
    jvmArgs("--illegal-native-access=deny")
    args("--headless", "--warmup-frames=1", "--measure-frames=3", "--scenes=sdf_cards_opaque,sweep_chart_telemetry")
}

tasks.check {
    dependsOn(benchmarkHeadlessSmoke)
}
