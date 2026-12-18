// doc: start-library-java
// doc-begin
import sh.ocx.sdk.Ocx;

public class StartLibrary {
    public static void main(String[] args) {
        Ocx ocx = Ocx.discover();
        System.out.println("ocx " + ocx.about().getVersion());
    }
}
// doc-end
