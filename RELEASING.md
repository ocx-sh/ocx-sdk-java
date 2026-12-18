<!-- doc_type: runbook -->

# Releasing ocx-sdk-java

Use this runbook when you, the owner, cut a release.
It publishes the library `sh.ocx:ocx-sdk` to Maven Central and the plugin
`sh.ocx` to the Gradle Plugin Portal.
Work through the sections in order.
The first release needs all of them. Later releases need only [Release
steps](#release-steps) and [After the release](#after-the-release).

The workflow is `.github/workflows/release.yml`. You start it by hand from
`main`.
It never runs on a push or a tag.

## Namespace verification {#namespace}

Maven Central accepts `sh.ocx` only after you prove you own `ocx.sh`.

1. Sign in at <https://central.sonatype.com> and open the namespaces page.
2. Add the namespace `sh.ocx`. The Portal shows a verification key.
3. Add a DNS TXT record on `ocx.sh` that holds the key.
4. Choose Verify in the Portal. The namespace shows as verified.

## Portal account and user token {#portal-token}

1. In the Central Portal, open your account and generate a user token.
2. Copy the token username and the token password. The Portal shows them once.
3. In the repository settings, create the environment `maven-central`.
4. Add the secret `CENTRAL_PORTAL_USERNAME` with the token username to that
   environment.
5. Add the secret `CENTRAL_PORTAL_PASSWORD` with the token password to that
   environment.

Only the step `release:publish-central` reads these two secrets.

## Signing key {#signing-key}

Maven Central refuses files without a detached signature. Generate a key that is
only for this project.

```sh
gpg --quick-generate-key "OCX SDK Release <release@ocx.sh>" rsa3072 sign 2y
gpg --list-secret-keys --keyid-format short
gpg --armor --export-secret-keys <KEYID>
gpg --keyserver keyserver.ubuntu.com --send-keys <KEYID>
```

1. Run the first command and choose a passphrase.
2. Read the short key id from the second command. It is the 8 hex digits after
   the slash, for example `0123ABCD`.
3. Export the secret key with the third command.
4. Publish the public half to a keyserver with the fourth command. Central
   checks signatures against the keyservers.
5. Add the secret `SIGNING_KEY` to the environment `maven-central`. Its value is
   the armored export.
6. Add the secret `SIGNING_KEY_ID`. Its value is the 8 hex digits, with no
   prefix.
7. Add the secret `SIGNING_KEY_PASSWORD`. Its value is the passphrase.

Only the step `release:bundle` reads these three secrets.
The workflow passes them to Gradle as the in-memory signing properties.

Gradle accepts only 8 hex digits, or 10 characters with the prefix `0x`. It
rejects the 16-digit long id, and the first signing step fails.
Gradle uses the id only to pick a signing subkey. The key of this runbook has no
subkey, so Gradle would sign with the primary key without an id.
The workflow maps the secret without a condition, and Gradle rejects an empty
id, so always set `SIGNING_KEY_ID`.

## Plugin Portal account and key {#plugin-portal-key}

1. Create an account at <https://plugins.gradle.org> and generate an API key and
   secret.
2. In the repository settings, create the environment `gradle-plugin-portal`.
3. Add the secret `GRADLE_PUBLISH_KEY` with the API key to that environment.
4. Add the secret `GRADLE_PUBLISH_SECRET` with the API secret to that
   environment.

Only the step `release:publish-plugin` reads these two secrets.

## Environments and the main branch rule {#environments}

1. Open the environment `maven-central` and add yourself as a required reviewer.
2. Open the environment `gradle-plugin-portal` and add yourself as a required
   reviewer.
3. In both environments, limit deployment branches to `main`.
4. Add a branch rule for `main`: require a pull request, require review from
   Code Owners, and require the status check `basic-gate`. That check is the
   gate job of `verify-basic.yml`.

A sole code owner cannot approve their own pull request, because GitHub does not
count the approval of the author. The release pull request of step 3 below is
yours, so the rule blocks it. Choose one way out before the first release:

- Add yourself, or the repository admin role, as a bypass actor of the ruleset
  for `main`.
- Add a second code owner to `.github/CODEOWNERS`.

Each publish job waits for the reviewers of its environment before it starts.
That wait is the last point where you can stop a release.

## Publisher tier check {#publisher-tier}

1. Open your account on <https://central.sonatype.com>.
2. Read the publisher tier and its limits for upload size and for the number of
   components.
3. Confirm that the tier allows one bundle with the library, the plugin and the
   plugin marker.

If the tier does not allow it, stop. Ask Central support to lift the limit
before the first release.

## Plugin id check {#plugin-id}

This check is the reading check of GRADLE-PLUG-19. Do it once, before the first
release.

1. Search <https://plugins.gradle.org> for the plugin id `sh.ocx`. The id must
   be free.
2. Read the Plugin Portal page on publishing. The first publish of a new plugin
   id enters manual review.

Expect a delay between the first publish and the first visible version.

## Release steps {#release-steps}

Step 1 needs two things first. Run `gh auth login` once. Then dispatch
`verify-deep` on `main` and wait until it is green.
Without them the task stops with one line that says which is missing.

`task --force release:prepare` skips the `verify-deep` check. Use it only when you
accept that risk.

1. Run `ocx exec -- task release:prepare VERSION=X.Y.Z`. It bumps
   `gradle.properties` and every version pin listed in
   `scripts/version_gate.py`, and writes the changelog.
2. Review the diff. `CHANGELOG.md` is written by the release tooling, so do not
   edit it by hand.
3. Open a pull request, wait for CI, and merge it into `main`. The branch rule
   needs a code owner review. The [environments section](#environments) says how
   a sole owner meets it.
4. Tag the merge commit as `vX.Y.Z` and push the tag. The tag must point at the
   commit you dispatch.
5. Dispatch the workflow `release` from `main` with `version` set to `X.Y.Z` and
   `dry_run` true.
   The run checks the version and the tag, then runs `release:verify`. It
   uploads nothing.
6. Read the summary. It must say that the release was validated locally and that
   nothing was uploaded.
7. Dispatch the workflow again with `dry_run` false.
   Approve the deployment of `maven-central` when GitHub asks.
   With `AUTOMATIC`, also approve the deployment of `gradle-plugin-portal` when
   the plugin job asks.

The input `publishing_type` has two values.
`USER_MANAGED` is the default, and Central validates the bundle and waits for you.
`AUTOMATIC` publishes to Central when validation passes, and then runs the
plugin job.
`USER_MANAGED` never starts the plugin job.
Then publish the plugin yourself with step 4 of [First release](#first-release),
after Central shows `PUBLISHED`.

## First release {#first-release}

Use `USER_MANAGED` for the first release.

1. Dispatch with `dry_run` false and `publishing_type` set to `USER_MANAGED`.
2. Open the deployment in the Central Portal and inspect the files and the
   signatures. The run also keeps the bundle as the artifact `central-bundle`
   for 7 days.
3. Choose Publish in the Portal. Wait until the deployment shows `PUBLISHED`.
4. Publish the plugin from your machine. Run `git switch --detach vX.Y.Z` and
   check that `git status` shows a clean tree. The plugin must come from the
   tagged commit, as the library did. Export `GRADLE_PUBLISH_KEY` and
   `GRADLE_PUBLISH_SECRET`, then run `ocx exec -- task release:publish-plugin`.

The plugin job of the workflow does not run in this path, because it starts only
with `AUTOMATIC`.
Later releases can use `AUTOMATIC` once the first one has passed the manual
review of the Plugin Portal.

## Recovery {#recovery}

Central is immutable. A version that reached `PUBLISHED` can never be replaced.

If `publish-plugin-portal` fails after Central is `PUBLISHED`, re-run the failed
job. Never re-dispatch the workflow.
A new dispatch builds and uploads the library again, and Central refuses the
second upload of the same version.

If `publish-central` fails, open the deployment in the Portal first.
If it shows `PUBLISHED`, treat the release as done and never dispatch again.
The upload step stops polling after 30 minutes and fails with the last state it
saw. Central may still publish after that, so check the Portal before you act.

If the deployment is not `PUBLISHED`, drop it in the Portal.
Fix the cause and dispatch again.

## After the release {#after-the-release}

1. Set `ocx-sdk.api-baseline` in `gradle.properties` to the released version.
2. Set `ocx-gradle-plugin.api-baseline` to the same version.
3. Run `ocx exec -- task gradle:lock`. Review the diff of
   `gradle/verification-metadata.xml` by hand.
4. Commit both keys and the metadata in one pull request.

The gate resolves the released jars. Dependency verification covers them, so the
metadata needs their entries.

From then on `apiCompat` compares the next build with this release.

After the first release, these statements are false. Change each one in the same
pull request:

- `README.md`, section Install: the sentence that the artifact is not yet
  published, and the placeholder `<version>`.
- `docs/start/library.mdx`: the sentence that the artifact is not on Maven
  Central. Also the route that builds the jar in a checkout, and the jar name in
  the run steps.
- `docs/start/plugin.mdx`: the sentence that no release exists. Also the route
  through the test repository and its `pluginManagement` block.
- `docs/reference/library.md`: the sentence that no release exists, so the page
  states no version of the coordinates. Also the sentence that no external URL
  for the API exists.

When a pinned text goes or changes, edit the matching row of `PIN_SITES` in
`scripts/version_gate.py` in the same pull request. The rows are the
`ocx-sdk-<version>.jar` row of `docs/start/library.mdx` and the "is the version
of this build" row of `docs/start/plugin.mdx`.

## Controls over code that holds secrets {#controls}

Code that runs in a publish job can read the secrets of its environment. Two
controls guard it.

- CODEOWNERS names you as owner of every file that runs in a step with a
  secret: `release.yml`, the release scripts, `taskfiles/`, `build-logic/`, every
  `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`,
  `gradle/libs.versions.toml`, `taskfile.yml`,
  `scripts/gradle_run.py`, `ocx.toml`, `ocx.lock` and `.github/CODEOWNERS`
  itself.
  CODEOWNERS alone enforces nothing. A change to these files needs your review
  only because the branch rule of the [environments section](#environments)
  requires review from Code Owners.
- The environment reviewers gate each deployment. A publish job does not start
  without your approval.

## What the dry run proves {#dry-run-scope}

`ocx exec -- task release:dry-run` and the `dry_run` dispatch run the whole
build with a throwaway key.
They prove these points:

- Both modules publish to a local staging repository with the right files,
  checksums and POM fields.
- The Central bundle packs and passes the local validation.
- Every file is signed and the signatures verify.
- The plugin metadata is complete and a second build produces the same bytes.
- The signed Gradle call writes no configuration cache entry.
- `apiCompat` of both modules runs before every sign and publish task.
- The version, the tag and the API baselines agree.

## What the dry run cannot prove {#dry-run-gap}

The dry run talks to no real service. It cannot prove these points:

- The real Central Portal accepts the bundle. The tests use a fake Portal that
  follows its published API.
- The keyservers carry your public key and Central can fetch it.
- The namespace `sh.ocx` is verified and your publisher tier allows the upload.
- The Plugin Portal accepts the plugin id and the first publish passes its
  review.

There is one residual gap in the workflow itself.
No step exercises a publish job before the first real run.
The text test, actionlint and zizmor check the secret mapping, the artifact
upload and the job order.
Only your first real run proves them.
