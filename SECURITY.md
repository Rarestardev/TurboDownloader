# Security policy

## Supported versions

Security fixes are made in the latest released version of TurboDownloader. Please update to the newest
release (see [Releases](https://github.com/Rarestardev/TurboDownloader/releases) and the
[changelog](CHANGELOG.md)) before reporting an issue.

## Reporting a vulnerability

Please do **not** report security vulnerabilities in a public issue, pull request, or discussion.

Report them privately instead:

1. Open a private report with the repository's
   [security advisory form](https://github.com/Rarestardev/TurboDownloader/security/advisories/new)
   (GitHub's "Report a vulnerability" button on the Security tab), or
2. if that is not available, contact the maintainer [@Rarestardev](https://github.com/Rarestardev)
   through GitHub and ask for a private channel. Do not include the details in a public message.

Please include:

- the TurboDownloader version and the Android version / API level;
- a description of the problem and its impact;
- the smallest set of steps or code that reproduces it;
- any suggested fix, if you have one.

Never include real access tokens, private URLs, or personal data in a report.

## What to expect

The maintainer will review the report, confirm whether it is a vulnerability, and work on a fix in a
new release. Please allow reasonable time for a fix before disclosing the problem publicly.

## Scope

TurboDownloader is a client-side Android library. Examples of in-scope problems: files written outside the
intended download location (for example through crafted file names or destination subfolders), unsafe
handling of download metadata stored in the library database, or exported Android components that can be
abused by other apps. Problems in a host application that uses the library, or in a remote server, are out of
scope.
