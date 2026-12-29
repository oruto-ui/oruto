plugins {
    id("oruto.java-library")
}

description = "Piece-table document, syntax highlighter, multiline TextEditor, and TextArea widgets"

dependencies {
    api(project(":oruto-widgets"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-render-cpu"))
}
