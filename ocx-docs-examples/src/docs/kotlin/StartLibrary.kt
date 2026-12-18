// doc: start-library-kotlin
// doc-begin
import sh.ocx.sdk.Ocx

fun main() {
    val ocx = Ocx.discover()
    println("ocx " + ocx.about().version)
}
// doc-end
