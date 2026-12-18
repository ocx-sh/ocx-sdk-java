<!-- doc_type: explanation -->

# How the SDK, the plugin and ocx fit together

This page explains what the SDK does itself and what it leaves to the `ocx`
command line.

## The idea

The SDK drives the `ocx` binary. It holds no OCX logic of its own. Every
question about a package, a path or a digest goes to `ocx`, and the SDK reads
the answer.

The code has three levels. Each level calls only the one below it.

## The generated layer

The generator `ocx-sdkgen` writes the wire and process layer from the `ocx`
contract. It covers:

- the types of every report and error,
- one argument class per command, such as `ExecArgs` and `EnvArgs`,
- the exit-code table and the error classes, such as
  `OcxContractMismatchException`,
- the spawn of the child process and the version handshake,
- the names of the public environment variables, in `PublicEnv`.

The generated tree is committed and never edited by hand. The task
`sdkgen:check` regenerates it into an empty directory and fails on any
difference. A defect in this layer is fixed in the generator.

## The hand-written layer

Three packages hold the code that the generator does not write. Each one adds a
single cross-cutting behaviour and calls the generated API.

| Package | Behaviour |
| --- | --- |
| `sh.ocx.sdk.session` | Environment pairs for the children of a client. |
| `sh.ocx.sdk.retry` | Retry of an error that the wire marks retryable. |
| `sh.ocx.sdk.provision` | Finding or downloading an `ocx` binary. |

Session names come only from the generated `PublicEnv` constants. Values pass
through unparsed. Provision is a separate API from the session, and it reads
only its own variables.

## The plugin

The Gradle plugin `sh.ocx` sits on top of the SDK. It turns the SDK calls into
Gradle tasks, inputs and build services. The plugin works around no defect of
the SDK. A defect in the SDK or its generated tree is fixed there.

## What stays with ocx

The SDK and the plugin never:

- parse a package reference,
- compute a store path, a slug or a digest,
- merge the state of `ocx`.

When a task needs one of these results, it asks `ocx` and reads the report. The
one value the plugin computes itself is a task input key, which is a Gradle
concern. See [How the plugin works with the Gradle cache](plugin-cache.mdx).

## Why unknown values are kept

An `ocx` release can add an enum value, a union variant or a field before the
SDK learns of it. The decoder keeps an unknown enum or union value and ignores
an unknown property. An optional field that the report leaves out stays unset.
The caller branches on the exit code and the detail slug, never on the message,
and tolerates a code or slug it does not know.

So an additive change in `ocx` does not break a working caller.

## Why a version mismatch is refused

A schema or contract version is different. The two sides then disagree about the
shape of the data, and a guess would produce wrong values without an error. The
SDK refuses before it spawns the command when the contract version differs or
the `ocx version` answer carries no contract. It compares no version number. It
throws `OcxContractMismatchException` or `OcxUnsupportedException`.

The message names both versions. The fix is to update `ocx` or the SDK so that
the two agree.
