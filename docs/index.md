<!-- doc_type: landing -->
<!-- doc_tier: first-steps -->

# Call ocx from Java, or run pinned tools from Gradle

The library `ocx-sdk` calls the ocx command line from a JVM program, and the
Gradle plugin runs the tools your build pins as cacheable tasks.

```console
ocx version
```

You need a JDK 17 or later and ocx 0.7.0, the version this SDK is tested with.
Another ocx works while its contract version is the same: see [the contract entry](troubleshooting/ocx-version.md#contract).

- [Print the version of ocx from a JVM program](start/library.mdx):
  the library quickstart.
- [Run a pinned tool from a Gradle build](start/plugin.mdx):
  the plugin quickstart.
- [Library guides](library/provide-ocx.mdx):
  provide ocx, change a session, handle errors, stream and cancel.
- [Plugin guides](plugin/tools.mdx):
  declare tools, run an exec task, use a tool in your own task,
  read output at configuration time.
- [Integration](ci/reproducible-builds.md):
  reproducible CI builds and offline use.
- [Concepts](concepts/layers.md):
  how the library, the plugin and ocx fit together.
- [Reference](reference/library.md):
  the library, the plugin and the supported versions.
- [Troubleshooting](troubleshooting/index.md): find an error message.
