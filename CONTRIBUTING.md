# Contributing to TurboDownloader

Thank you for considering a contribution. Bug reports, focused improvements, documentation updates, and pull requests are welcome.

## Before opening an issue

- Search existing issues to avoid duplicates.
- Use the Bug Report or Feature Request template when applicable.
- Include the Android version, device or emulator details, and the TurboDownloader version.
- Never include access tokens, private URLs, personal data, or other secrets in logs.

## Development setup

1. Fork the repository and clone your fork.
2. Open the project in Android Studio.
3. Use JDK 17 and the Gradle wrapper included in this repository.
4. Allow Android Studio or the Android SDK Manager to install the Android SDK platform required by the project.
5. Create a focused branch for your change (see [Branches and commits](#branches-and-commits)).

The repository contains two Gradle modules:

- `:turbodownloader`: the Android download manager library.
- `:app`: a sample application used to exercise the library.

## Verification

Run the relevant checks before submitting a pull request:

```bash
./gradlew :turbodownloader:testDebugUnitTest
./gradlew :app:testDebugUnitTest
./gradlew :turbodownloader:lintDebug :app:lintDebug
./gradlew :turbodownloader:assembleRelease
./gradlew :app:assembleDebug
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

Optional checks:

```bash
# Instrumented tests (needs a connected device or a running emulator).
# PublicApiDownloadTest downloads real files from dl.google.com and is skipped offline.
./gradlew :turbodownloader:connectedDebugAndroidTest

# API reference; open TurboDownloader/build/dokka/html/index.html afterwards.
./gradlew :turbodownloader:dokkaGenerate

# List public declarations without KDoc.
./gradlew :turbodownloader:dokkaGenerate -PdokkaReportUndocumented

# Install the library into ~/.m2 to try it from another project.
./gradlew :turbodownloader:publishToMavenLocal
```

Please test storage changes on Android 9 (API 28) or lower as well as a current Android version: below Android 10 the library writes through `File` and needs `WRITE_EXTERNAL_STORAGE`, from Android 10 it uses MediaStore.

## Branches and commits

- Branch from `master` and name the branch after the kind of change: `feat/<topic>`, `fix/<topic>`, `docs/<topic>`, `test/<topic>`, `refactor/<topic>`, `build/<topic>`, `ci/<topic>`, or `chore/<topic>`.
- Write commit messages in English using [Conventional Commits](https://www.conventionalcommits.org/): `<type>(<optional scope>): <summary>`, for example `fix(engine): keep the ETag stable for ranged requests`.
- Common types: `feat`, `fix`, `docs`, `test`, `refactor`, `perf`, `build`, `ci`, `chore`. Mark breaking changes with `!` (`feat!: ...`) and a `BREAKING CHANGE:` footer.
- Keep commits focused; do not mix formatting-only changes with behavior changes.
- Never force-push to `master`.

If a change affects database entities, migrations, download recovery, scheduling, or concurrency, add or update tests for the affected behavior. Do not remove or weaken an existing test merely to make a build pass.

## Pull request checklist

Before asking for review, check that:

- [ ] Unit tests and lint pass (`testDebugUnitTest`, `lintDebug`) for both modules.
- [ ] `:turbodownloader:assembleRelease` and `:app:assembleDebug` succeed.
- [ ] New behavior and bug fixes have tests.
- [ ] Every new or changed public declaration has KDoc, and README examples still compile.
- [ ] Public API stays binary compatible with the latest release, or the PR explains the break.
- [ ] Database changes come with a Room migration and a migration test.
- [ ] CHANGELOG.md has an entry under `## Unreleased`.
- [ ] No secrets, signing files, `local.properties`, or build output are committed.

## Pull request guidelines

- Keep each pull request focused on one concern.
- Explain the problem and the reasoning behind the implementation.
- Describe externally visible behavior changes and any migration or compatibility impact.
- Add tests for bug fixes and new behavior where practical.
- Update the README or other documentation when public APIs or setup steps change.
- Add a user-visible change to [CHANGELOG.md](CHANGELOG.md) under `## Unreleased`; the maintainer renames that heading to the version when releasing.
- Include relevant test results in the pull request description.
- Do not commit generated build output, local IDE state, signing files, credentials, or machine-specific configuration.

## Public API and compatibility

TurboDownloader is distributed as an Android library. Treat public APIs as compatibility contracts:

- Prefer additive API changes.
- Clearly document behavior changes and deprecations.
- Keep dependency coordinates, release tags, and published version information consistent. The library version lives in `TurboDownloader/build.gradle.kts` (`coordinates(..., version = "x.y.z")`); the release workflow checks that the git tag matches it. Contributors should not change it in feature PRs.
- Maven Central publishing is described in [docs/PUBLISHING.md](docs/PUBLISHING.md).
- Never change database schema or migration behavior without covering the change with migration tests.

## Security

Do not report security vulnerabilities in public issues or pull requests. Follow [SECURITY.md](SECURITY.md) instead.

## Code of conduct

This project follows the [Contributor Covenant Code of Conduct](CODE_OF_CONDUCT.md). Be respectful, constructive, and welcoming in issues and code reviews, and focus feedback on the code and the problem being solved.
