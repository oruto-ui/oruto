plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-image"))
}
