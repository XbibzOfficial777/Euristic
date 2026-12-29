# Contributing to Euristic

Thanks for helping improve Euristic. Issues and pull requests are welcome.

## Ground rules

- Euristic is original code written from scratch. Do not copy code, assets,
  strings, models or fonts from other music apps; feature/UX references are
  fine, copied implementation is not.
- Keep changes small and focused; one concern per pull request.
- Never commit secrets, keystores, signing passwords, session cookies or
  personal data.
- Exactly three UI languages: Bahasa Indonesia, English, Simplified Chinese.
  New user-facing strings must land in all three resource files.
- No placeholders or dead buttons: every visible control must do something
  real, or the limitation must be stated honestly in the UI.

## Verification

Builds, tests, lint and debugging run in GitHub Actions. CI enforces:

- zero warnings (Kotlin `allWarningsAsErrors`, lint, warning gate),
- unit tests,
- a dependency-use audit (every library must be used by a real feature),
- KVM emulator checks (API 35 + API 29) with screenshot/logcat gates.

Test builds are fast debug builds (R8/minify/shrink off). Release builds
turn R8 full mode, minify, resource shrinking, PNG crunch and native
library compression all on, split per ABI plus universal, signed
v2+v3+v4. A release is published only after CI and the blocking KVM
gates pass on the same commit.

## Pull requests

Describe what changed, why, and how it was verified (CI/KVM run links,
screenshots for UI changes). UI changes should match the reference
design language: liquid glass, spring motion, no stiff transitions.
