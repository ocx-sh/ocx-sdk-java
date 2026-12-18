package sh.ocx.sdk;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Launchers that run {@link FakeOcx} in place of the {@code ocx} binary, through the real {@link ProcessLauncher}. */
final class TestLaunchers {
    private TestLaunchers() {}

    /** One process start a {@link Counting} launcher saw. */
    record Start(
            List<String> argv, List<Map.Entry<String, String>> environment, boolean stdinPipe) {
        boolean isHandshake() {
            return argv.size() == 3
                    && argv.get(1).equals("--format=json")
                    && argv.get(2).equals("version");
        }
    }

    /** A launcher that records every start before it delegates. */
    static final class Counting implements Launcher {
        private final Launcher delegate;
        private final List<Start> starts = new CopyOnWriteArrayList<>();

        Counting(Launcher delegate) {
            this.delegate = delegate;
        }

        @Override
        public Process start(
                List<String> argv, List<Map.Entry<String, String>> environment, boolean stdinPipe)
                throws IOException {
            starts.add(new Start(List.copyOf(argv), List.copyOf(environment), stdinPipe));
            return delegate.start(argv, environment, stdinPipe);
        }

        @Override
        public Process start(
                List<String> argv,
                List<Map.Entry<String, String>> environment,
                boolean stdinPipe,
                Path directory)
                throws IOException {
            starts.add(new Start(List.copyOf(argv), List.copyOf(environment), stdinPipe));
            return delegate.start(argv, environment, stdinPipe, directory);
        }

        List<Start> starts() {
            return List.copyOf(starts);
        }

        List<Start> commandStarts() {
            return starts.stream().filter(start -> !start.isHandshake()).toList();
        }
    }

    /** The handshake gets the current contract; every other start runs {@code mode}. */
    static Launcher fake(String mode) {
        return fakeWith(mode);
    }

    /** Like {@link #fake} with the full mode argument list: the mode, then its arguments. */
    static Launcher fakeWith(String... modeArguments) {
        return full(true, modeArguments);
    }

    /** Every start, the handshake included, runs the mode: for tests of the handshake itself. */
    static Launcher raw(String... modeArguments) {
        return full(false, modeArguments);
    }

    /** The counting wrapper of {@link #fakeWith}. */
    static Counting counting(String... modeArguments) {
        return new Counting(fakeWith(modeArguments));
    }

    private static Launcher full(boolean handshakeIsCurrent, String... modeArguments) {
        return new Launcher() {
            private final ProcessLauncher real = new ProcessLauncher();

            @Override
            public Process start(
                    List<String> argv,
                    List<Map.Entry<String, String>> environment,
                    boolean stdinPipe)
                    throws IOException {
                return real.start(line(argv, environment, stdinPipe), environment, stdinPipe);
            }

            @Override
            public Process start(
                    List<String> argv,
                    List<Map.Entry<String, String>> environment,
                    boolean stdinPipe,
                    Path directory)
                    throws IOException {
                return real.start(
                        line(argv, environment, stdinPipe), environment, stdinPipe, directory);
            }

            private List<String> line(
                    List<String> argv,
                    List<Map.Entry<String, String>> environment,
                    boolean stdinPipe) {
                boolean handshake = new Start(argv, environment, stdinPipe).isHandshake();
                List<String> line =
                        new ArrayList<>(
                                List.of(
                                        FakeOcx.javaBinary(),
                                        "-cp",
                                        System.getProperty("java.class.path"),
                                        FakeOcx.class.getName()));
                if (handshake && handshakeIsCurrent) {
                    line.add("version");
                } else {
                    line.addAll(List.of(modeArguments));
                }
                line.add("--");
                line.addAll(argv.subList(1, argv.size()));
                return line;
            }
        };
    }
}
