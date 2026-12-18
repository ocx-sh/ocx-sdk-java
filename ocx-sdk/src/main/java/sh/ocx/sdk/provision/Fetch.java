package sh.ocx.sdk.provision;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import javax.net.ssl.SSLHandshakeException;
import org.jspecify.annotations.Nullable;

/** The streaming fetch of design 9.3 and the transport retry of design 9.4. */
final class Fetch {
    private static final int ATTEMPTS = 3;
    private static final int MAX_HOPS = 5;
    private static final Duration SLICE = Duration.ofSeconds(1);

    /** The digest and the length of a downloaded file. */
    record Result(String sha256, long size) {}

    /** The waits between the attempts of the transport retry, replaceable so no test sleeps. */
    interface Waits {
        /**
         * Waits for the given time.
         *
         * @param delay how long
         * @throws InterruptedException when interrupted
         */
        void sleep(Duration delay) throws InterruptedException;
    }

    /** The deadlines of one transfer. */
    record Deadlines(Duration header, Duration stall, Duration total) {
        /** The deadlines of design 9.3: 30 s for the headers, 30 s without a byte, 15 minutes in all. */
        static Deadlines defaults() {
            return new Deadlines(
                    Duration.ofSeconds(30), Duration.ofSeconds(30), Duration.ofMinutes(15));
        }
    }

    /** A failure the retry rule of design 9.4 may repeat; it carries the error to throw when the attempts are spent. */
    private static final class Transient extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Transient(OcxProvisionException failure) {
            super(null, failure, false, false);
        }

        OcxProvisionException failure() {
            return (OcxProvisionException) Objects.requireNonNull(getCause());
        }
    }

    private static final class CapExceeded extends Exception {
        private static final long serialVersionUID = 1L;
        private final long cap;

        CapExceeded(long cap) {
            super(null, null, false, false);
            this.cap = cap;
        }
    }

    private static final class SinkFailure extends Exception {
        private static final long serialVersionUID = 1L;

        SinkFailure(IOException cause) {
            super(null, cause, false, false);
        }
    }

    private Fetch() {}

    /**
     * Fetches a small body into memory.
     *
     * @param transport the client
     * @param uri the https URL
     * @param cap the largest body in bytes
     * @return the body
     * @throws OcxProvisionException kinds {@code TOO_LARGE}, {@code HTTP}, {@code NETWORK}, {@code PROXY_AUTH}
     */
    static byte[] toBytes(Transport transport, URI uri, long cap) {
        Sink sink = retry(transport, uri, () -> Sink.memory(cap), null);
        return sink.bytes();
    }

    /**
     * Streams a body to a file while it computes the sha256.
     *
     * @param transport the client
     * @param uri the https URL
     * @param target the file to create; a failed fetch deletes it
     * @param cap the largest body in bytes
     * @return the digest and the length
     * @throws OcxProvisionException kinds {@code TOO_LARGE}, {@code HTTP}, {@code NETWORK}, {@code PROXY_AUTH}
     */
    static Result toFile(Transport transport, URI uri, Path target, long cap) {
        Sink sink = retry(transport, uri, () -> Sink.file(target, cap), target);
        return new Result(sink.sha256(), sink.size());
    }

    private static Sink retry(
            Transport transport, URI uri, Supplier<Sink> sinks, @Nullable Path target) {
        OcxProvisionException last = null;
        boolean succeeded = false;
        try {
            for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
                if (attempt > 0) {
                    pause(transport, uri, Duration.ofSeconds(1L << (attempt - 1)));
                }
                Sink sink = sinks.get();
                try {
                    transfer(transport, uri, sink);
                    sink.finish();
                    succeeded = true;
                    return sink;
                } catch (Transient e) {
                    last = e.failure();
                } finally {
                    sink.abort();
                }
            }
            throw Objects.requireNonNull(last);
        } finally {
            if (!succeeded) {
                deleteQuietly(target);
            }
        }
    }

    private static void pause(Transport transport, URI uri, Duration delay) {
        try {
            transport.waits().sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw OcxProvisionException.network(uri.toString(), "the transfer was interrupted", e);
        }
    }

    private static void deleteQuietly(@Nullable Path target) {
        if (target != null) {
            try {
                Files.deleteIfExists(target);
            } catch (IOException ignored) {
                // A partial file that cannot be removed is left; the caller never reads it after a
                // failure.
            }
        }
    }

    private static void transfer(Transport transport, URI start, Sink sink) {
        Deadlines deadlines = transport.deadlines();
        long end = System.nanoTime() + deadlines.total().toNanos();
        URI current = start;
        int hops = 0;
        while (true) {
            HttpResponse<@Nullable Void> response = send(transport, current, sink, deadlines, end);
            int status = response.statusCode();
            if (status / 100 == 2) {
                return;
            }
            Optional<String> location = response.headers().firstValue("Location");
            if (isRedirect(status) && location.isPresent()) {
                if (hops == MAX_HOPS) {
                    throw OcxProvisionException.network(
                            current.toString(), "more than " + MAX_HOPS + " redirects", null);
                }
                hops++;
                current = next(current, location.get());
                continue;
            }
            if (status == 407) {
                throw OcxProvisionException.proxyAuth(current.toString());
            }
            OcxProvisionException http = OcxProvisionException.http(current.toString(), status);
            if (status == 408 || status == 429 || status / 100 == 5) {
                throw new Transient(http);
            }
            throw http;
        }
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    // A parse failure carries no cause: the message of the parser quotes the Location with its
    // secrets.
    private static URI next(URI current, String location) {
        URI resolved = resolve(current, location);
        if (resolved == null) {
            throw OcxProvisionException.notHttps(location);
        }
        Transport.requireHttps(resolved.toString());
        return resolved;
    }

    private static @Nullable URI resolve(URI current, String location) {
        try {
            return current.resolve(location);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    // A URI the client cannot use, such as one without a host, gives null: the message of the
    // exception quotes the URL with its secrets.
    private static @Nullable HttpRequest request(URI uri, Deadlines deadlines) {
        try {
            return HttpRequest.newBuilder(uri).timeout(deadlines.header()).GET().build();
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static HttpResponse<@Nullable Void> send(
            Transport transport, URI uri, Sink sink, Deadlines deadlines, long end) {
        HttpRequest request = request(uri, deadlines);
        if (request == null) {
            throw OcxProvisionException.notHttps(uri.toString());
        }
        var future =
                transport
                        .client()
                        .sendAsync(
                                request,
                                info ->
                                        info.statusCode() / 100 == 2
                                                ? sink
                                                : HttpResponse.BodySubscribers.discarding());
        try {
            while (true) {
                HttpResponse<@Nullable Void> response = slice(future);
                if (response != null) {
                    return response;
                }
                if (System.nanoTime() - end > 0) {
                    throw OcxProvisionException.network(
                            uri.toString(), "the transfer exceeded its total deadline", null);
                }
                if (sink.idle().compareTo(deadlines.stall()) > 0) {
                    throw new Transient(
                            OcxProvisionException.network(
                                    uri.toString(),
                                    "no data arrived for the stall deadline",
                                    null));
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw OcxProvisionException.network(uri.toString(), "the transfer was interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = unwrap(e);
            OcxProvisionException failure = classify(uri, cause);
            if (isTransient(cause)) {
                throw new Transient(failure);
            }
            throw failure;
        } finally {
            if (!future.isDone()) {
                future.cancel(true);
            }
        }
    }

    private static @Nullable HttpResponse<@Nullable Void> slice(
            CompletableFuture<? extends HttpResponse<@Nullable Void>> future)
            throws InterruptedException, ExecutionException {
        try {
            return future.get(SLICE.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ignored) {
            return null;
        }
    }

    // Decided by type, never by message. Only a cause that holds no input URL rides along (design
    // 9.5).
    private static Throwable unwrap(Throwable raw) {
        Throwable t = raw;
        while ((t instanceof ExecutionException || t instanceof CompletionException)
                && t.getCause() != null) {
            t = t.getCause();
        }
        // JDK 26 wraps a sink failure that is no IOException into an IOException.
        Throwable inner = t.getCause();
        if (t instanceof IOException
                && (inner instanceof CapExceeded || inner instanceof SinkFailure)) {
            return inner;
        }
        return t;
    }

    private static boolean isTransient(Throwable t) {
        return t instanceof IOException && !isCertificateRefusal(t);
    }

    private static OcxProvisionException classify(URI uri, Throwable t) {
        String url = uri.toString();
        if (t instanceof CapExceeded exceeded) {
            return OcxProvisionException.tooLarge("the response body", exceeded.cap, url);
        }
        if (t instanceof SinkFailure failure) {
            return OcxProvisionException.io("cannot write the download", null, failure.getCause());
        }
        if (isCertificateRefusal(t)) {
            return OcxProvisionException.network(url, "the server certificate was refused", t);
        }
        if (t instanceof IOException) {
            return OcxProvisionException.network(
                    url, "the transfer failed (" + t.getClass().getSimpleName() + ")", t);
        }
        return OcxProvisionException.network(
                url, "the client failed (" + t.getClass().getSimpleName() + ")", null);
    }

    private static boolean isCertificateRefusal(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof SSLHandshakeException) {
                for (Throwable d = c.getCause(); d != null; d = d.getCause()) {
                    if (d instanceof CertificateException) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The subscriber of design 9.3: one buffer requested at a time, written, hashed and counted against the cap. */
    private static final class Sink implements HttpResponse.BodySubscriber<@Nullable Void> {
        private final WritableByteChannel channel;
        private final @Nullable ByteArrayOutputStream memory;
        private final MessageDigest digest;
        private final long cap;
        private final Object lock = new Object();
        private final CompletableFuture<@Nullable Void> body = new CompletableFuture<>();
        private Flow.@Nullable Subscription subscription;
        private long count;
        private boolean closed;
        private volatile boolean subscribed;
        private volatile long lastProgress;
        private @Nullable String sha256;

        private Sink(
                WritableByteChannel channel, @Nullable ByteArrayOutputStream memory, long cap) {
            this.channel = channel;
            this.memory = memory;
            this.cap = cap;
            try {
                this.digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("every JDK has SHA-256", e);
            }
        }

        static Sink memory(long cap) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            return new Sink(Channels.newChannel(out), out, cap);
        }

        static Sink file(Path target, long cap) {
            try {
                return new Sink(
                        FileChannel.open(
                                target,
                                StandardOpenOption.CREATE,
                                StandardOpenOption.TRUNCATE_EXISTING,
                                StandardOpenOption.WRITE),
                        null,
                        cap);
            } catch (IOException e) {
                throw OcxProvisionException.io("cannot create the download", target, e);
            }
        }

        byte[] bytes() {
            return Objects.requireNonNull(memory).toByteArray();
        }

        String sha256() {
            synchronized (lock) {
                return Objects.requireNonNull(sha256);
            }
        }

        long size() {
            synchronized (lock) {
                return count;
            }
        }

        /** The time since the last delivered buffer, zero before the body starts. */
        Duration idle() {
            return subscribed ? Duration.ofNanos(System.nanoTime() - lastProgress) : Duration.ZERO;
        }

        void finish() {
            synchronized (lock) {
                closed = true;
                try {
                    channel.close();
                } catch (IOException e) {
                    throw OcxProvisionException.io("cannot write the download", null, e);
                }
                sha256 = HexFormat.of().formatHex(digest.digest());
            }
        }

        void abort() {
            synchronized (lock) {
                if (!closed) {
                    closed = true;
                    if (subscription != null) {
                        subscription.cancel();
                    }
                    try {
                        channel.close();
                    } catch (IOException ignored) {
                        // Already failing; the original error is the one reported.
                    }
                }
            }
        }

        @Override
        public void onSubscribe(Flow.Subscription s) {
            synchronized (lock) {
                if (closed) {
                    s.cancel();
                    return;
                }
                subscription = s;
                lastProgress = System.nanoTime();
                subscribed = true;
                s.request(1);
            }
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            synchronized (lock) {
                if (closed) {
                    return;
                }
                try {
                    for (ByteBuffer buffer : buffers) {
                        int n = buffer.remaining();
                        if (count + n > cap) {
                            fail(new CapExceeded(cap));
                            return;
                        }
                        count += n;
                        digest.update(buffer.duplicate());
                        while (buffer.hasRemaining()) {
                            channel.write(buffer);
                        }
                    }
                } catch (IOException e) {
                    fail(new SinkFailure(e));
                    return;
                }
                lastProgress = System.nanoTime();
                Objects.requireNonNull(subscription).request(1);
            }
        }

        private void fail(Exception cause) {
            closed = true;
            Objects.requireNonNull(subscription).cancel();
            try {
                channel.close();
            } catch (IOException ignored) {
                // The cause below is the one reported.
            }
            body.completeExceptionally(cause);
        }

        @Override
        public void onError(Throwable throwable) {
            body.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            body.complete(null);
        }

        @Override
        public CompletableFuture<@Nullable Void> getBody() {
            return body;
        }
    }
}
