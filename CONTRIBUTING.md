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
5. Create a focused branch for your change.

The repository contains two Gradle modules:

- `:turbodownloader`: the Android download manager library.
- `:app`: a sample application used to exercise the library.

## Verification

Run the relevant checks before submitting a pull request:

```bash
./gradlew :turbodownloader:testDebugUnitTest
./gradlew :app:testDebugUnitTest
./gradlew :turbodownloader:assembleRelease
./gradlew :app:assembleDebug
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

If a change affects database entities, migrations, download recovery, scheduling, or concurrency, add or update tests for the affected behavior. Do not remove or weaken an existing test merely to make a build pass.

## Pull request guidelines

- Keep each pull request focused on one concern.
- Explain the problem and the reasoning behind the implementation.
- Describe externally visible behavior changes and any migration or compatibility impact.
- Add tests for bug fixes and new behavior where practical.
- Update the README or other documentation when public APIs or setup steps change.
- Add a user-visible change to [CHANGELOG.md](CHANGELOG.md) under the new version heading.
- Include relevant test results in the pull request description.
- Do not commit generated build output, local IDE state, signing files, credentials, or machine-specific configuration.

## Public API and compatibility

TurboDownloader is distributed as an Android library. Treat public APIs as compatibility contracts:

- Prefer additive API changes.
- Clearly document behavior changes and deprecations.
- Keep dependency coordinates, release tags, and published version information consistent.
- Never change database schema or migration behavior without covering the change with migration tests.

## Security

Do not report security vulnerabilities in public issues or pull requests. Follow [SECURITY.md](SECURITY.md) instead.

## Code of conduct

This project follows the [Contributor Covenant Code of Conduct](CODE_OF_CONDUCT.md). Be respectful, constructive, and welcoming in issues and code reviews, and focus feedback on the code and the problem being solved.
