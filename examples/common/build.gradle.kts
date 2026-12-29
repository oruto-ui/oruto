plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-i18n"))
    api(project(":oruto-app"))
    testRuntimeOnly(project(":oruto-render-cpu"))
}
