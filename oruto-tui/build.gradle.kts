plugins {
    id("oruto.java-library")
}

dependencies {
    for (module in listOf("base", "spi", "font", "text", "scene", "core", "widgets")) {
        api(project(":oruto-$module"))
    }
    testImplementation(project(":oruto-charts"))
}

tasks.register<JavaExec>("runTuiDemo") {
    group = "application"
    description = "Run the interactive Oruto terminal UI showcase."
    classpath(sourceSets.main.map { it.runtimeClasspath }, project(":oruto-tui-native").configurations.named("runtimeElements"))
    mainModule.set("cloud.oruto.tui")
    mainClass.set("cloud.oruto.tui.demo.TuiShowcaseMain")
    jvmArgs("--illegal-native-access=deny", "--enable-native-access=cloud.oruto.tui.nativeio")
    standardInput = System.`in`
}
