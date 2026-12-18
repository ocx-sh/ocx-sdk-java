<!-- doc_type: troubleshooting -->

# The lock is stale or the network is off

Use this page when a plugin task fails because `ocx.lock` is not current, or
because the build is offline and `ocx` needs the network. The last entry
covers the failures of a library call after `ocx` has started.

The plugin adds a hint to a failure of `ocx`. It chooses the hint by the
detail slug and the exit code of `ocx`, never by its message. A failure reads
like this:

```text
Could not run ocx tool '<tool>' for task '<task>': <slug> (ocx exit <code>,
<category>).
<hint>
ocx: <message of ocx>
```

The plugin throws `OcxCommandException`. `getDetail()` returns the slug and
`getExitCode()` the code. The blocks below quote the hint.

## Error: the lock does not match ocx.toml {#lock}

This issue occurs when `ocx.lock` is missing or differs from `ocx.toml`. The
task `ocxVerify` fails the same way in `check`.

<!-- error: plugin:lock_stale -->

The slug is `lock_stale`. The hint reads:

```text
ocx.toml changed since ocx.lock was written. Run ./gradlew ocxLock and commit
ocx.lock.
```

Run `./gradlew ocxLock` and commit `ocx.lock`. Without a slug, exit code 88
gives this hint: `ocx.lock is stale. Run ./gradlew ocxLock and commit it.`

<!-- error: plugin:lock_missing -->

The slug is `lock_missing`. The hint reads:

```text
No ocx.lock. Run ./gradlew ocxLock and commit it.
```

Run `./gradlew ocxLock` and commit the file.

## Error: the build is offline or the registry is out of reach {#offline}

This issue occurs when `ocx` needs a package that is not in the local store
and cannot fetch it. The build can be offline, the registry can be down, or
another `ocx` can hold the project lock.

<!-- error: plugin:offline_mode -->

The slug is `offline_mode`. The hint reads:

```text
Not in the local ocx store. Run ./gradlew ocxPull once without --offline.
```

Run `./gradlew ocxPull` once without `--offline`. Later offline builds use
the store.

<!-- error: plugin:offline_manifest_missing -->

The slug is `offline_manifest_missing`. The hint is the same: `Not in the
local ocx store. Run ./gradlew ocxPull once without --offline.`

<!-- error: plugin:package_not_found -->

The slug is `package_not_found`. With `--offline` the hint is the same as
above. Without `--offline`, the slug has no hint of its own. The hint then
comes from the category `not_found`: `A package, tag or file ocx needs does
not exist. Check the names.`

<!-- error: plugin:registry_unreachable -->

The slug is `registry_unreachable`. The categories `auth_error` and
`unavailable` give the same hint. It reads:

```text
Registry unreachable or credentials missing; check OCX_MIRRORS and OCX_AUTH_*
in the environment.
```

Check the network. Check `OCX_MIRRORS` and the `OCX_AUTH_*` variables in the
environment of the Gradle daemon.

<!-- error: plugin:project_locked -->

The slug is `project_locked`. The hint reads:

```text
Another ocx holds the project lock. Re-run the build.
```

Run the build again once the other process ends.

## Error: the tool or its binding is not found {#binding}

This issue occurs when a task names an executable or a binding that the
launcher does not hold.

<!-- error: plugin:command_not_found -->

The slug is `command_not_found`. The hint reads:

```text
'<cmd>' is not on the tool's PATH. Check executable and the binding's
binaries.
```

Check the spelling of `executable` and the binaries that the package names.

<!-- error: plugin:binding_not_selected -->

The slug is `binding_not_selected`. The hint reads:

```text
'<binding>' is not in groups <groups>. Check ocx.groups or the launcher's
groups.
```

Add the group to `ocx.groups`, or to the groups of the launcher.

## Error: a call of the library failed {#failed}

This issue occurs when `ocx` has started and the call still fails. The
library throws a subclass of `OcxException`. Branch on the class, the exit
code and the detail, never on the message.

<!-- error: sdk:OcxException -->

`OcxException` is the abstract base of the classes below. It is unchecked.
`getCommand()` returns the command that failed, or null when none ran.
`isRetryable()` is false unless a subclass says otherwise.

<!-- error: sdk:OcxFailedException -->

`OcxFailedException` means `ocx` ended with an error document.
`getDocument()` returns it, and `getExitCode()`, `getCategory()` and
`getDetail()` return its parts. `isRetryable()` tells whether `ocx` marked the
error as retryable. The detail slugs above, such as `lock_stale`, arrive as
`getDetail()`. The message reads:

```text
ocx failed: <message of ocx>
```

<!-- error: sdk:OcxExitedException -->

`OcxExitedException` means `ocx` ended with a non-zero status and no error
document. `getStatus()` and `getStderr()` return the parts. `isRetryable()`
is true when the exit code is of the category `temp_fail`. The message reads:

```text
ocx <command> exited with status <status> and printed no error document;
stderr: <stderr>
```

When the status does not fit in an `int`, the text reads `exited with a
status outside the range of an int`. When stderr is empty, the message ends
after the status like this:

```text
and printed no error document or stderr; run it by hand to see why
```

A long stderr is cut. The text then ends with `(cut, <n> bytes in all)`. Run
the command by hand and read its stderr.

<!-- error: sdk:OcxCancelledException -->

`OcxCancelledException` means the cancel signal of the client fired, or the
thread was interrupted during a call. The library ends the process. The
message reads:

```text
the call was cancelled and the ocx process was ended
```

No fix is needed when you asked for the cancel.

<!-- error: sdk:OcxTimedOutException -->

`OcxTimedOutException` means a command ran longer than the timeout of the
client. `getTimeout()` returns the limit. The message reads:

```text
ocx <command> did not finish within <timeout> and was ended; raise
Limits.withTimeout or find out why it is slow
```

Raise `Limits.withTimeout`, or find out why the command is slow.

<!-- error: sdk:OcxOutputTooLargeException -->

`OcxOutputTooLargeException` means a command printed more than the limit.
`getStream()` and `getLimit()` return the stream and the limit. The message
reads:

```text
ocx stdout passed the limit of <n> bytes and the process was killed; raise
Limits.withMaxStdout or narrow the command
```

For stderr, the message names `stderr` and `Limits.withMaxStderr`. Raise the
limit, or narrow the command.
