# Library mapping (CI dependency-use audit)

`scripts/ci/dependency-audit.py` requires every catalog library to have
evidence of use: an import in sources, or a row in this file for the
entries that legitimately have no runtime import (platform BOM,
compileOnly checker/nullability annotations, annotation processors).
This file lives with the CI scripts so the audit works from a clean
checkout; the full library/feature/license catalogue is maintained
locally by the project owner and is not part of the repository.

| Alias | Why there is no runtime import | Evidence |
|---|---|---|
| `androidx-compose-bom` | Compose version alignment platform; aligns the Compose artifacts, provides no classes itself | `platform(libs.androidx.compose.bom)` in `app/build.gradle.kts` |
| `auto-value` | Annotation processor generating `@AutoValue` implementations at compile time | `annotationProcessor` in `app/build.gradle.kts` |
| `checker-qual` | Checker Framework qualifier annotations, compileOnly | `compileOnly` in `app/build.gradle.kts` |
| `jspecify` | Nullability annotations, compileOnly | `compileOnly` in `app/build.gradle.kts` |
| `androidx-profileinstaller` | Installs baseline-prof.txt via manifest provider at install; no code import by design | `implementation` + `app/src/main/baseline-prof.txt` |
| `rive-android` | Rive runtime for user splash .riv; imported in ui/SplashIntro.kt (audit package map predates it) | `implementation(libs.rive.android)` + res/raw/euristic_splash.riv |
| `jsr305` | FindBugs/JSR-305 annotations, compileOnly | `compileOnly` in `app/build.gradle.kts` |

Adding a row here is a claim that the dependency is really used in the
stated way; the audit still fails for any catalog entry that is neither
referenced from a build file nor imported, and for stale coordinates
without import evidence.
