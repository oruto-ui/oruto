plugins { id("oruto.java-library") }

dependencies {
    api(project(":oruto-core"))
    api(project(":oruto-image"))
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
}
