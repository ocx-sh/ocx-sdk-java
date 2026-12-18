// doc: stream-bound-java
// doc-begin
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.Limits;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxCancelledException;
import sh.ocx.sdk.OcxOutputTooLargeException;

public class StreamBound {
    public static void main(String[] args) {
        Ocx ocx = Ocx.discover();
        try {
            ocx.withLimits(Limits.defaults().withMaxStdout(4)).version();
        } catch (OcxOutputTooLargeException tooLarge) {
            String stream = tooLarge.getStream();
            long limit = tooLarge.getLimit();
            System.out.println("stopped: " + stream + " passed " + limit + " bytes");
        }
        CancelToken token = new CancelToken();
        token.cancel();
        try {
            ocx.withCancel(token).version();
        } catch (OcxCancelledException cancelled) {
            System.out.println("stopped: cancelled before the call");
        }
    }
}
// doc-end
