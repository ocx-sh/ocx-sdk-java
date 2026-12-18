//@snippet apply
//@snippet session
//@snippet host-independent
//@snippet capture
//@snippet environment

println("captured=$version")

tasks.register<sh.ocx.gradle.OcxExec>("hostIndependent") {
    launcher = jq
    args("--version")
    standardOutputFile = layout.buildDirectory.file("host-independent.txt")
}
