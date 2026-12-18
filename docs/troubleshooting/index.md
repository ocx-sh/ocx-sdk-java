<!-- doc_type: troubleshooting -->

# Find an error message

This page lists the error messages of the library and the plugin and links the
page that fixes each one. Find the first words of your message in the list,
then open the page.

Each block on those pages starts with the message as the source prints it.
Branch on the exception class, the exit code and the detail slug in your code,
never on the message.

[The ocx binary is not found](find-ocx.md):

- `no ocx binary found in`
- `no acceptable ocx binary was found`
- `is rejected`
- `the ocx binary is not a file`
- `argument ... refused before ocx ran`
- `Could not run ocx tool ... no ocx binary was found`

[The ocx binary is too old](ocx-version.md):

- `` `ocx version` reports ocx ``
- `is at contract version`
- `is incompatible`
- `ocx printed output the contract does not describe`
- `the ocx is too old`
- `the ocx contract does not match`

[The lock is stale or the network is off](lock-and-offline.md):

- `ocx.toml changed since ocx.lock was written`
- `No ocx.lock`
- `Not in the local ocx store`
- `Registry unreachable or credentials missing`
- `Another ocx holds the project lock`
- `ocx failed`
- `exited with status`
- `the call was cancelled`
- `did not finish within`
- `passed the limit`

[A download failed](download.md):

- one block for each kind of `OcxProvisionException`
- `the ocx download failed`

[The plugin does not apply](plugin-setup.md):

- the Java and Gradle floors
- `sh.ocx is loaded by more than one classloader`
- `OcxExec needs the sh.ocx plugin`
- `is not pinned by digest`
- the refused session and environment names
- `Tool ... finished with non-zero exit value`

The command `python3 scripts/doc_errors.py check` reads the marker of each
block. A marker names a kind, an exception class, a hint slug, or a source
class and a phrase of one message. The command fails when the source no longer
holds the message or the block does not quote each fixed part of it. It
compares a message with branches, such as the status message of
`OcxExitedException` or a hint with variants, part by part and in any order.
It does not check the value that a word in angle brackets stands for, nor the
prose around a message.
