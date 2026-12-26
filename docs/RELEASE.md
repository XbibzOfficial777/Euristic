# Release guide

Releases are built **only in GitHub Actions**. A release is published only
after the CI and KVM workflows are green on the same commit
(`.github/workflows/release.yml` runs them as reusable workflows first).

## Identity

| Item | Value |
|---|---|
| Package | `com.app.euristic` |
| App label | Euristic |
| Version | 1.0.0 (base versionCode 100) |
| minSdk / targetSdk / compileSdk | 26 / 37 / 37.2 |
| Build tools | 37.0.0 |
| Gradle / AGP / Kotlin | wrapper 9.9.4 / 9.5.3 / 2.5 |
| JDK | 21 (Temurin) |

## ABI splits and versionCode

Per-ABI APKs plus universal, R8 minify + shrink resources. The stored
versionCode is `base * 10 + ABI offset`:

| APK | ABI offset | versionCode (1.0.0) | Intended device |
|---|---|---|---|
| `Euristic-1.0.0-universal.apk` | 0 | 1000 | Any device (larger) |
| `Euristic-1.0.0-armeabi-v7a.apk` | 1 | 1001 | Older 32-bit ARM |
| `Euristic-1.0.0-arm64-v8a.apk` | 2 | 1002 | Most modern phones, incl. **Redmi Note 13** |
| `Euristic-1.0.0-x86.apk` | 3 | 1003 | Old x86 emulators/devices |
| `Euristic-1.0.0-x86_64.apk` | 4 | 1004 | Emulators, x86_64 tablets |

Update rules that follow from this scheme:

- Split → newer split of the same ABI: normal update.
- Universal → split of the same version: split versionCode is higher, so
  Android accepts it as an update.
- Split → universal of the same version: universal versionCode is lower,
  so Android refuses it as a downgrade; the user must wait for the next
  version or uninstall first. The release notes steer users to their ABI
  APK to avoid this.
- Every future release must raise the base versionCode; never reuse an
  offset scheme change mid-stream.

Native libraries (libyuv, ONNX Runtime) ship only in their ABI split;
universal contains all ABIs and its size is reported in CI. All `.so`
entries must pass 16 KB page alignment (`zipalign -P 16` in
`scripts/ci/verify-apks.py`).

## Signing

Release signing uses a single upload keystore kept outside the repo.
GitHub Actions secrets (repo settings → Secrets and variables → Actions):

| Secret | Content |
|---|---|
| `EURISTIC_KEYSTORE_BASE64` | Base64 of the keystore file |
| `EURISTIC_KEYSTORE_PASSWORD` | Keystore password |
| `EURISTIC_KEY_ALIAS` | Key alias |
| `EURISTIC_KEY_PASSWORD` | Key password |

`scripts/ci/decode-keystore.sh` decodes the keystore into the runner temp
directory and exports `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD`, which `app/build.gradle.kts` reads. Signing schemes:
v2 + v3 + v4 enabled, v1 disabled. Secret values are never printed and
the keystore is never committed (`.gitignore` blocks `*.keystore`/`*.jks`).

Fail-fast behavior:

- Release workflow: any missing/empty secret fails before Gradle runs.
- CI on this repo: secrets present → signed APKs, verified as signed.
- Fork PRs: no secrets → unsigned APKs, still fully verified as unsigned.
- Partial secrets anywhere: immediate failure (misconfiguration).

Losing the keystore or its passwords means future releases cannot update
installed copies; back it up privately outside GitHub. Rotating the key
requires a new package or a Play-style key upgrade path that direct APK
distribution does not have — do not rotate casually.

## Release flow

1. Bump `versionName`/base `versionCode` and update `CHANGELOG.md`.
2. Push tag `v<version>` (or run the Release workflow manually with the
   version). The tag version must match `versionName`; APK verification
   enforces it.
3. `release.yml` runs CI (signed, strict toolchain: Poko/atomicfu/KSP/
   Room3/Dagger/protobuf/CMP shared must exist) and KVM (API 35 full +
   API 29 fallback) as gates. Either red → no release.
4. Signed splits are built, verified (5 APKs: package, label, version,
   ABI native libs, v2+v3+v4 signature, zipalign/16 KB, size), renamed to
   `Euristic-<version>-<abi>.apk` + universal, and `SHA256SUMS` is
   generated.
5. A **draft** GitHub Release is created with trilingual notes
   (EN/ID/ZH + ABI guide), assets are validated against the exact expected
   set, and only then is the release published. Only the publish job has
   `contents: write`.
6. Record the CI/KVM/release run IDs in [QA.md](QA.md) and
   `CHANGELOG.md`; until then the release is not claimed tested.

## Verifying a download

```sh
sha256sum -c SHA256SUMS
```
