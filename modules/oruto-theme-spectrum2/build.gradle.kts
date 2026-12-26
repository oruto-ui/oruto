plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-widgets"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
}
