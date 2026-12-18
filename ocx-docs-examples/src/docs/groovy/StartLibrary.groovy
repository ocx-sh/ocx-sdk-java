// doc: start-library-groovy
// doc-begin
import sh.ocx.sdk.Ocx

def ocx = Ocx.discover()
println "ocx ${ocx.about().version}"
// doc-end
