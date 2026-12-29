plugins { id("oruto.java-library") }

dependencies {
    api(project(":oruto-core"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-tui-widgets"))
}
