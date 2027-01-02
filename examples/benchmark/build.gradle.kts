plugins {
    id("oruto.example-app")
}

dependencies {
    api(project(":examples:common"))
    implementation(project(":oruto-core"))
    implementation(project(":oruto-widgets"))
    implementation(project(":oruto-widgets-collection"))
    implementation(project(":oruto-widgets-svg"))
    implementation(project(":oruto-charts"))
    implementation(project(":oruto-3d"))
    implementation(project(":oruto-svg"))
    implementation(project(":oruto-theme-fluent2"))
    implementation(project(":oruto-render-cpu"))
    implementation(project(":oruto-platform-web"))
    runtimeOnly(project(":oruto-platform-kms"))
    testImplementation(project(":oruto-test"))
}

exampleApp {
    mainModule.set("org.glavo.oruto.example.benchmark")
    mainClass.set("org.glavo.oruto.example.benchmark.OrutoBenchmarkMain")
    extraNativeAccessModules.add("org.glavo.oruto.platform.kms")
}

// Keep manual alias without running the headless benchmark twice during `check`.
tasks.register<JavaExec>("benchmarkHeadlessSmoke") {
    group = "verification"
    description = "Run a fast headless verification of representative benchmark scenes."
    classpath = files(tasks.jar, configurations.runtimeClasspath)
    mainModule.set("org.glavo.oruto.example.benchmark")
    mainClass.set("org.glavo.oruto.example.benchmark.OrutoBenchmarkMain")
    jvmArgs("--illegal-native-access=deny")
    args("--headless", "--warmup-frames=1", "--measure-frames=3", "--scenes=sdf_cards_opaque,sweep_chart_telemetry")
}
