# Publishing TurboDownloader

TurboDownloader is published in two ways:

| Channel | Coordinate | Status |
| --- | --- | --- |
| JitPack | `com.github.RareStarDev:TurboDownloader:<version>` | Active. Built by JitPack from each git tag. |
| Maven Central | `io.github.rarestardev:turbodownloader:<version>` | Prepared, not published yet. |

Since 1.9.0 the repository has two published modules, `:turbodownloader` (core) and
`:turbodownloader-torrent` (torrents, `turbodownloader-torrent/build.gradle.kts`). Both use the same
version and the same JitPack group switch. With more than one module JitPack serves each one as
`com.github.RareStarDev.TurboDownloader:<artifactId>:<version>`; the old
`com.github.RareStarDev:TurboDownloader:<version>` resolves to all modules. Check both coordinates on
<https://jitpack.io/#Rarestardev/TurboDownloader> after the first 1.9.x tag (a release-candidate tag
such as `1.9.0-rc1` is a safe way to try it). The torrent POM has no native dependency: apps add
`org.libtorrent4j:libtorrent4j-android-<abi>` themselves.

The build is set up with the [vanniktech maven-publish plugin](https://vanniktech.github.io/gradle-maven-publish-plugin/central/)
in `TurboDownloader/build.gradle.kts`. It creates the release AAR, a sources jar, a javadoc jar made by
Dokka, and a complete POM (name, description, URL, Apache-2.0 license, developer, SCM, issue tracker).

Credentials and signing keys are read **only** from Gradle properties or environment variables.
Never write them into a file that is committed.

## 1. Try it locally (no account needed)

```bash
./gradlew :turbodownloader:publishToMavenLocal :turbodownloader-torrent:publishToMavenLocal
```

The artifacts appear in `~/.m2/repository/io/github/rarestardev/turbodownloader/<version>/`.
Signing is skipped when no signing key is configured, so this works on any machine.

## 2. One-time setup for Maven Central

1. **Create a Central Portal account** at <https://central.sonatype.com/> (sign in with GitHub is easiest).
2. **Verify the namespace.** In the portal open *Namespaces*. Signing in with GitHub usually adds
   `io.github.rarestardev` automatically. If not, add it; the portal asks you to create a temporary
   public repository with a given name under `github.com/Rarestardev` to prove ownership.
   Wait until the namespace shows *Verified*. If you prefer another group (for example a domain you own),
   change `publishGroupId` in `TurboDownloader/build.gradle.kts` before the first release; the group
   cannot be changed for a version once it is on Maven Central.
3. **Create a user token.** In the portal open *Account → Generate User Token*. You get a username and a
   password. These are the publishing credentials, not your login.
4. **Create a GPG key** for signing (Maven Central requires signed artifacts):

   ```bash
   gpg --full-generate-key                 # RSA 4096, with a passphrase
   gpg --list-secret-keys --keyid-format SHORT
   # the 8-character id after "rsa4096/" is the key id, for example ABCD1234
   gpg --keyserver keyserver.ubuntu.com --send-keys <FULL_KEY_FINGERPRINT>
   gpg --export-secret-keys --armor <KEY_ID> > private-key.asc   # keep this file private, do not commit it
   ```

5. **Store the credentials** in `~/.gradle/gradle.properties` (your user home, not the project):

   ```properties
   mavenCentralUsername=<token username>
   mavenCentralPassword=<token password>
   signingInMemoryKeyId=<KEY_ID>
   signingInMemoryKeyPassword=<gpg passphrase>
   # the whole ASCII-armored key on one line, newlines replaced by \n
   signingInMemoryKey=-----BEGIN PGP PRIVATE KEY BLOCK-----\n...\n-----END PGP PRIVATE KEY BLOCK-----
   ```

   Or use environment variables with the `ORG_GRADLE_PROJECT_` prefix, for example
   `ORG_GRADLE_PROJECT_mavenCentralUsername` and `ORG_GRADLE_PROJECT_signingInMemoryKey`.
   Signing is turned on only when `signingInMemoryKey` is present.

## 3. Release a version

1. Update the version in `TurboDownloader/build.gradle.kts` and `turbodownloader-torrent/build.gradle.kts`
   (`coordinates(..., version = "x.y.z")`, the same value in both), rename `## Unreleased` in CHANGELOG.md to `## x.y.z`,
   and update the version in README and `llms.txt`. Commit and merge to `master`.
2. Upload to Maven Central:

   ```bash
   ./gradlew :turbodownloader:publishToMavenCentral :turbodownloader-torrent:publishToMavenCentral
   ```

   `automaticRelease` is `false`, so the upload stops as a *deployment* in the portal.
3. Open <https://central.sonatype.com/publishing/deployments>, check the files and POM, and press
   **Publish**. (Press **Drop** to discard it.) It can take 10-30 minutes until the version is
   searchable and resolvable.
4. Push the git tag `x.y.z`. The Release workflow attaches the AAR to the GitHub Release and JitPack
   builds the same tag.
5. After the first successful Central release, add the Maven Central coordinate to README
   (`implementation("io.github.rarestardev:turbodownloader:x.y.z")`, repository `mavenCentral()`).

### Publishing from GitHub Actions (optional)

`.github/workflows/publish.yml` runs only when started by hand (*Actions → Publish to Maven Central → Run workflow*).
With *dry run* checked (the default) it only runs `publishToMavenLocal`. Unchecked, it uploads to the
Central Portal; you still press **Publish** in the portal. Add these repository secrets first
(*Settings → Secrets and variables → Actions*):

| Secret | Value |
| --- | --- |
| `MAVEN_CENTRAL_USERNAME` | token username |
| `MAVEN_CENTRAL_PASSWORD` | token password |
| `SIGNING_KEY` | ASCII-armored private key (multi-line is fine) |
| `SIGNING_KEY_ID` | 8-character key id |
| `SIGNING_KEY_PASSWORD` | key passphrase |

## JitPack

Nothing changes for JitPack users. JitPack sets the environment variable `JITPACK=true`; the build then
uses the group `com.github.RareStarDev`, skips the Dokka javadoc jar, and does not sign. JitPack builds
from a git tag as before, with `jitpack.yml` selecting JDK 17.

## API docs on GitHub Pages (optional)

`.github/workflows/docs.yml` builds the Dokka HTML and deploys it to GitHub Pages. It runs only by hand.
Before the first run, enable Pages in *Settings → Pages → Build and deployment → Source: GitHub Actions*.
The site is then served at <https://rarestardev.github.io/TurboDownloader/>.
