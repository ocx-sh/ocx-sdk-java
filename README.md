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

## Contribute

Set up the toolchain, then run every check:

```sh
ocx exec -- task setup
ocx exec -- task verify
```

## License

Apache-2.0. See `LICENSE`.
