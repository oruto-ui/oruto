plugins {
    id("oruto.example-app")
}

dependencies {
    implementation(project(":oruto-widgets"))
    implementation(project(":oruto-widgets-collection"))
    implementation(project(":oruto-widgets-filechooser"))
    implementation(project(":oruto-3d"))
    implementation(project(":oruto-charts"))
    implementation(project(":oruto-terminal"))
    implementation(project(":oruto-theme-spectrum2"))
    implementation(project(":oruto-theme-material3"))
    implementation(project(":oruto-theme-fluent2"))
    implementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
}

exampleApp {
    mainModule.set("org.glavo.oruto.example.launcher")
    mainClass.set("org.glavo.oruto.example.launcher.LauncherAppMain")
    i18nClass.set("LauncherMessages")
}
