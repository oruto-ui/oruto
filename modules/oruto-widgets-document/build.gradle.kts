plugins {
    id("oruto.java-library")
}

description = "Structured rich-text document model, interactive rich editor, semantic paginator, ruler, and vector PDF exporter"

dependencies {
    api(project(":oruto-widgets"))
    api(project(":oruto-print"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-render-cpu"))
}
