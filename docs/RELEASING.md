<!--
SPDX-FileCopyrightText: Bruno Pacheco

SPDX-License-Identifier: Apache-2.0
-->

# Releasing

Pushing a signed tag `vX.Y.Z` runs [`.github/workflows/release.yml`](../.github/workflows/release.yml),
which:
1. checks the tag is annotated, signed by the maintainer (keys from `github.com/<owner>.gpg`) and
   listed in `CHANGELOG.md`;
2. sets the version from the tag, then builds and runs the tests;
3. signs every artifact with the **release key**;
4. publishes every module but the benchmarks and the test projects that opt out
   (`skipPublishing`; see [CONTRIBUTING.md](../CONTRIBUTING.md#adding-a-module)) to Maven Central,
   waiting until they are live. The workflow keeps no list of modules: the build deploys every module that
   does not opt out, and the workflow finds the published jars from their signatures
   (`.github/scripts/published_modules.py`), so a new module needs no change here. The published modules
   are the parent POM (`praecepta`), `praecepta-engine`, `praecepta-loader`, `praecepta-compiler`,
   `praecepta-integration`, `praecepta-maven-plugin`, `praecepta-gradle-plugin` with its plugin marker,
   `praecepta-spring-boot4-starter`, `praecepta-micronaut4`, `praecepta-micronaut5`, `praecepta-quarkus3`,
   `praecepta-quarkus3-deployment`, `praecepta-quarkus4`, `praecepta-quarkus4-deployment`, `praecepta-kotlin`, `praecepta-camunda7`
   and `praecepta-tck`;
5. records build provenance for the jars (GitHub artifact attestations);
6. creates a GitHub release with the changelog section, jars, signatures, SBOMs, the provenance
   bundle (`praecepta-X.Y.Z.intoto.jsonl`) and `THIRD-PARTY-NOTICES.txt`;
7. in a job of its own, publishes the Gradle plugin to the Gradle Plugin Portal: it fetches
   the plugin's jars and POM from Maven Central and uploads them unchanged with
   `praecepta-gradle-plugin/portal`, a Gradle build that compiles nothing, so the Portal serves the files
   Reproducible Central rebuilds. The Portal writes the plugin marker itself.

## One-time setup (owner)

### 1. Maven Central namespace
1. Sign in at <https://central.sonatype.com> with GitHub. The namespace `io.github.brunopacheco1`
   is verified automatically for that GitHub account (check **Namespaces**).
2. **View Account → Generate User Token**. Keep the username and password it shows; they are the
   publishing credentials, not your login.

### 2. Release signing key
A dedicated key, so your personal key (`E7CEC6DF14F7B2C7`) never leaves your machine:

```bash
gpg --quick-gen-key "Praecepta Releases <4491850+brunopacheco1@users.noreply.github.com>" ed25519 sign 2y
gpg --list-keys "Praecepta Releases"                                  # note the fingerprint
gpg --keyserver hkps://keys.openpgp.org --send-keys <FINGERPRINT>     # Maven Central checks signatures against public keyservers
gpg --keyserver hkps://keyserver.ubuntu.com --send-keys <FINGERPRINT>
gpg --armor --export-secret-keys <FINGERPRINT> > release-key.asc      # for the secret below; delete the file afterwards
```

If `gpg` reports `keyserver send failed: No route to host` (its network helper, `dirmngr`, fails on
some networks even over HTTPS), upload the public key over HTTPS directly; it sends only the
public part:

```bash
gpg --armor --export <FINGERPRINT> | curl --proto '=https' -fsS --data-urlencode keytext@- https://keyserver.ubuntu.com/pks/add
```

For keys.openpgp.org, paste the output of `gpg --armor --export <FINGERPRINT>` into the form at
<https://keys.openpgp.org/upload>.

Check it is served: `curl -fsS "https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x<FINGERPRINT>"`.
keys.openpgp.org only publishes a key's name and email after the address is verified by email (the
GitHub noreply address cannot receive it); Maven Central needs only the key itself.

Optionally certify it with your personal key (`gpg --local-user E7CEC6DF14F7B2C7 --sign-key <FINGERPRINT>`),
then upload again, so the release key is visibly vouched for.

The Gradle plugin marker (`praecepta-gradle-plugin-marker`, a POM) has the coordinates Gradle looks up
for the plugin id, `io.github.brunopacheco1.praecepta:io.github.brunopacheco1.praecepta.gradle.plugin`.
Its groupId is a sub-namespace of `io.github.brunopacheco1`, which Maven Central accepts under the
verified namespace; check that **Namespaces** lists it as covered.

### 3. Gradle Plugin Portal
Sign in at <https://plugins.gradle.org> with the GitHub account, so the Portal accepts plugin ids under
`io.github.brunopacheco1`, then create an API key and secret under **API Keys**. The Portal reviews a
plugin's first version by hand, which takes a few days; later versions are published at once, unless the
plugin id or group changes. The Portal's `website` (in `praecepta-gradle-plugin/portal/build.gradle.kts`) must be
a page documenting the plugin itself, `site/gradle-plugin/`: the Portal rejected a submission whose `website`
was the project's home page. You may publish a cancelled submission again under the same version, from your
machine, with the command below without `--validate-only`. To check a publication without publishing, put the
jars and POM in place (as the release job fetches them) and the key and secret in `GRADLE_PUBLISH_KEY` and
`GRADLE_PUBLISH_SECRET`, then run:

```bash
gradle -p praecepta-gradle-plugin/portal publishPlugins --validate-only -Ppraecepta.version=X.Y.Z
```

### 4. GitHub environment and secrets
**Settings → Environments → New environment** `release`. Restrict it to tags matching `v*`
(**Deployment branches and tags → Selected → Add rule → Tag `v*`**). Add these environment secrets:

| Secret | Value |
|---|---|
| `MAVEN_CENTRAL_USERNAME` | user token username (step 1) |
| `MAVEN_CENTRAL_PASSWORD` | user token password (step 1) |
| `RELEASE_GPG_KEY` | contents of `release-key.asc` (step 2) |
| `RELEASE_GPG_PASSPHRASE` | the release key's passphrase |
| `GRADLE_PUBLISH_KEY` | Plugin Portal API key (step 3) |
| `GRADLE_PUBLISH_SECRET` | Plugin Portal API secret (step 3) |

Then delete `release-key.asc`. Optionally require yourself as a reviewer on the environment, so
every release waits for a click.

## Releasing a version
1. In a pull request, rename `## [Unreleased]` in `CHANGELOG.md` to `## [X.Y.Z] - YYYY-MM-DD`,
   add a fresh empty `## [Unreleased]` above it, update the version links at the bottom, and merge.
   Before merging, check that the [conformance claim](DMN-CONFORMANCE.md#conformance-claim) states the TCK counts
   and kit commit of the release's run, as `praecepta-tck/RESULTS.md` has them. The build fails when they differ
   (`.github/scripts/conformance_claim.py`, run by *Test the workflow scripts*, and again by the release workflow
   before it builds), but it cannot check the claim's line on the DMN TCK site, which counts test cases: update it
   when the release's results are submitted there
   ([Publishing results on the DMN TCK site](../praecepta-tck/README.md#publishing-results-on-the-dmn-tck-site)).
2. Tag the merge commit with your personal key and push the tag:
   ```bash
   git switch main && git pull
   git tag -s vX.Y.Z -m "Praecepta X.Y.Z"
   git push origin vX.Y.Z
   ```
3. Watch **Actions → Release**. With a reviewer on the `release` environment, each of its two jobs
   waits for its own approval: approve **Publish to the Gradle Plugin Portal** too once Maven
   Central's job is done. When the run is green, the artifacts are on Maven Central (search can
   take a few hours to show them), the GitHub release is published and the Gradle plugin is on the
   Plugin Portal. If only the **Publish to the Gradle Plugin Portal** job fails, fix the cause and
   re-run that job alone (**Re-run failed jobs**): it needs nothing from the other job but Maven
   Central's files.
4. Set the development version for the next release (`mvn versions:set -DnewVersion=X.(Y+1).0-SNAPSHOT
   -DgenerateBackupPoms=false -DprocessAllModules`) in a pull request. This also refreshes
   `project.build.outputTimestamp`, which the next release keeps (see *Rebuilding a release*). In the
   same pull request, set `praecepta.api.baseline` in the root `pom.xml` to the version just released,
   so that the API compatibility check compares the next release's API with it, and remove `japicmp.skip`
   from the POM of each module that release published for the first time (`praecepta-kotlin` after 0.15.0, `praecepta-tck` after 0.16.0,
   `praecepta-camunda7` after the first release that has it),
   which skips the check until the baseline has the module. Where `praecepta-benchmarks/real-files/pom.xml` names the
   released version's `-SNAPSHOT`, name the release, and drop what its README and the website's `real-files` and `camunda7`
   pages say of a version not released yet.

## Checking a release
- Signatures: download a jar and its `.asc`, then `gpg --verify praecepta-engine-X.Y.Z.jar.asc`.
- Provenance: `gh attestation verify praecepta-engine-X.Y.Z.jar --repo brunopacheco1/praecepta`, or
  offline against the release's `praecepta-X.Y.Z.intoto.jsonl` bundle (`--bundle`).
- SBOM: `praecepta-engine-X.Y.Z-cyclonedx.json` on the release (and on Maven Central).
- Reproducibility: see the next section.

## Rebuilding a release
Builds are reproducible: the same sources, JDK major version and build timestamp give
bit-for-bit identical artifacts. The release workflow changes only the version: it runs
`versions:set` with `-DupdateBuildOutputTimestampPolicy=never`, so `project.build.outputTimestamp`
stays as committed in the tag. To rebuild release X.Y.Z from its tag, with the JDK major version
it was built with (in the jar manifests' `Build-Jdk-Spec`; 25 for the current workflow):

```bash
git checkout vX.Y.Z
./mvnw versions:set -DnewVersion=X.Y.Z -DgenerateBackupPoms=false -DprocessAllModules -DupdateBuildOutputTimestampPolicy=never
./mvnw -Prelease clean package -pl '!praecepta-benchmarks' -DskipTests -Dinvoker.skip -Dgpg.skip
```

The command names only the modules left out, so a new published module changes nothing here, and the
rebuild covers every published module, the Gradle plugin marker included. To rebuild a release up to
0.4.0, use `-pl praecepta-engine,praecepta-loader,praecepta-maven-plugin -am` instead. Every module is a
directory directly under the root (the Gradle plugin marker too, though its groupId differs), so the
version rewrite below (`pom.xml */pom.xml`) reaches all of them.

The release workflow restores no Maven cache: it resolves every dependency and plugin from Maven Central, as
a rebuild does. The retries in `.mvn/maven.config` apply to it, and change nothing in what it builds.

The release workflow builds with the Maven Wrapper (`./mvnw`), which pins the Maven version, checked by
its SHA-256, in `.mvn/wrapper/maven-wrapper.properties`. A tag holds the wrapper its release was built
with, so the rebuild above uses the same Maven. Releases before 0.4.0 have no wrapper: they used the
runner's Maven (3.9.15 for 0.3.0). The artifacts do not depend on Maven's version: Reproducible Central rebuilds every
release with its buildspec's `tool=mvn-3.9.12`, though they were built with Maven 3.9.15 to 3.10.2, and gets the same
files. So changing the wrapper's Maven version needs no change to the buildspec.

[Reproducible Central](https://github.com/jvm-repo-rebuild/reproducible-central) rebuilds releases
independently and compares them with Maven Central. Its `.buildspec` for a release uses the same
command and replaces the version with
`execBefore="perl -pi -e 's|<version>${version}-SNAPSHOT</version>|<version>${version}</version>|' pom.xml */pom.xml"`,
where `${version}` is the buildspec's own `version=`. Written that way, the buildspec does not name
its release, so Reproducible Central's tooling can add the next release on its own: it notices new
versions on Maven Central and copies the previous buildspec, changing only `version=` (and `jdk=` if
the jars name another JDK). Nothing needs doing per release unless the rebuild command changes; a
pull request adding `praecepta-X.Y.Z.buildspec` there is not wanted. When the command changes, a pull
request there must change the `command=` of the latest release's buildspec, so that the next release copies
it. The command last changed in 0.5.0: the buildspecs up to 0.4.0 rebuild the engine, the loader, the
Maven plugin and the modules they need (14 artifacts), and those from 0.5.0 every published module (44 artifacts in
0.12.0), each identically. 0.2.0 is the exception: its workflow still stamped the time of the release run, so its `.buildspec` names 0.2.0
and also sets `project.build.outputTimestamp` to `2026-11-08T20:08:06Z`.

The command changes again in 0.16.0, which publishes `praecepta-tck` for the first time: it is
`mvn -Prelease clean package -pl '!praecepta-benchmarks' -DskipTests -Dinvoker.skip -Dgpg.skip`, without
`!praecepta-tck`. Leave 0.15.0's buildspec as it is: its command must not rebuild a module that 0.15.0 did not
publish. Once Reproducible Central has added `praecepta-0.16.0.buildspec`, copied with the old command, open a pull
request there that changes its `command=` to the new one, so that it compares `praecepta-tck` too and later
releases copy it.

## If publishing fails
If publishing fails after the tag is pushed, fix the cause, delete the tag (locally and with
`git push origin :refs/tags/vX.Y.Z`), and tag again. Maven Central never accepts the same version
twice, so a version that did reach Central needs a new patch number.
