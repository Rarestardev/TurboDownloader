## Summary

Describe the change and the problem it solves.

## Type of change

- [ ] Bug fix
- [ ] New feature
- [ ] Refactoring
- [ ] Documentation
- [ ] Build or CI improvement

## Implementation notes

Explain important implementation decisions, public API changes, and compatibility considerations.

## Verification

- [ ] `:turbodownloader:testDebugUnitTest`
- [ ] `:app:testDebugUnitTest`
- [ ] `:turbodownloader:lintDebug :app:lintDebug`
- [ ] `:turbodownloader:assembleRelease`
- [ ] `:app:assembleDebug`
- [ ] `:turbodownloader:dokkaGenerate` (when public API or KDoc changed)
- [ ] `:turbodownloader:connectedDebugAndroidTest` (when download, storage, or database behavior changed)

Add any additional manual test steps or results below.

## Checklist

- [ ] I reviewed my changes.
- [ ] I added or updated tests where appropriate.
- [ ] I updated documentation where needed (README, KDoc).
- [ ] I added an entry under `## Unreleased` in CHANGELOG.md for user-visible changes.
- [ ] Public API stays binary compatible, or the break is explained above.
- [ ] The PR title follows Conventional Commits (for example `fix: ...`).
- [ ] I did not include secrets, local configuration, or generated build files.
