package fixture;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import org.gradle.workers.WorkAction;

public abstract class FormatAction implements WorkAction<FormatParams> {
    @Override
    public void execute() {
        FormatParams p = getParameters();
        try (OutputStream out = Files.newOutputStream(p.getTarget().get().getAsFile().toPath())) {
            p.getOcxService()
                    .get()
                    .exec(
                            p.getTool().get(),
                            spec -> {
                                spec.args("-S", ".", p.getSource().get().getAsFile().getPath());
                                spec.setStandardOutput(out);
                            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
