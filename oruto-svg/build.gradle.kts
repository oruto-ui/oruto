plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-scene"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-print"))
}
