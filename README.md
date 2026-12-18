<!-- doc_type: readme -->
<!-- doc_tier: first-steps -->

# ocx-sdk-java

A Java SDK that wraps the `ocx` binary. It is tested against `ocx` 0.7.0.
Most of the API is generated, and the generated layer is committed in this repository.

## Install

The coordinates are `sh.ocx:ocx-sdk`.
The artifact is not yet published to Maven Central.

```text
dependencies {
    implementation("sh.ocx:ocx-sdk:<version>")
}
```

## Use

The hand-written layer sits on top of the generated one, in three packages.
`Provision` in `sh.ocx.sdk.provision` finds an `ocx` binary and downloads one
only when you ask.
`Session` in `sh.ocx.sdk.session` holds the settings of one run, such as
environment values.
`RetryPolicy` in `sh.ocx.sdk.retry` retries a read command whose error the wire
marks as retryable.

## Documentation

The guides start with two quickstarts:
[call `ocx` from a JVM program](docs/start/library.mdx) and
[run a pinned tool from a Gradle build](docs/start/plugin.mdx).
The site is mounted at `/integrations/java/` once the owner deploys it.

![A terminal runs the Gradle task pretty three times. The first run executes it, the second is UP-TO-DATE and the third restores the output FROM-CACHE.](docs/assets/plugin-incremental.gif)

## Contribute

Set up the toolchain, then run every check:

```sh
ocx exec -- task setup
ocx exec -- task verify
```

The owner cuts a release by the steps in [`RELEASING.md`](RELEASING.md).

## License

Apache-2.0. See `LICENSE`.
