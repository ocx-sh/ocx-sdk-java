import groovy.transform.CompileStatic
import sh.ocx.sdk.Contract

/** A statically compiled Groovy caller. */
@CompileStatic
class GroovyCaller {
    static boolean passthrough(String command) {
        return Contract.isPassthrough(command)
    }
}
