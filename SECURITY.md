# Security Policy

## Supported versions

Only the latest published release of Euristic receives security fixes.
Please update to the newest release before reporting an issue.

## Reporting a vulnerability

Please do **not** open a public issue for security vulnerabilities.

Report privately through GitHub Security Advisories:
<https://github.com/XbibzOfficial777/Euristic/security/advisories/new>

Include:

- a description of the vulnerability and its impact,
- steps to reproduce (app version, Android version, device),
- any proof-of-concept, logs or screenshots (redact personal data,
  cookies and tokens).

You will get an acknowledgement as soon as possible. Please allow time
for a fix and a new release before disclosing publicly.

## Scope notes

- Euristic never embeds account credentials; provider logins happen in
  the provider's own web flow and session data stays on device.
- The in-app updater verifies APK size, SHA-256, package name,
  versionCode and signing certificate before installing.
- Release APKs are signed v2+v3+v4 and published with `SHA256SUMS`.
