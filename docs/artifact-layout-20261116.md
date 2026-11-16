# Latest complete Android package and actual cleanup — 2026-11-16

The current Android-app product line now has exactly one complete package: `_releases/sshdaemon/android-current/app-debug.apk`, 12,326,295 bytes, SHA-256 `8855b31376943520c2ed462d2cd43e5f7abaf6e7de1f162183740867b1d1bdb6`. Version is 2.1.42-fork.1, status development; the existing build result recorded built/exit 0 and offline completion at 2026-11-16T00:18:53+08:00. This task moved the existing APK byte-for-byte, checked expected Android package entries and added license/provenance; it did not rebuild or install it. Original source-build commit was not recorded, and no new device acceptance is claimed.

Latest successful complete packages, including development/test builds, belong in backed-up `_releases`. The default successful debug build now performs local finish with the existing `local-publication` Prepare/lease, atomically replaces the current APK and writes its status/hash. A failed or incomplete build does not remove the current package. No shared-maintenance approval is required for this project-local finish; `_env` remains read-only.

Actual deleted old content (all paths relative to the workspace):

| Deleted path | Files | Bytes |
| --- | ---: | ---: |
| `_cache/projects/sshdaemon/portable-prepare-20261105/android-home` | 2 | 2,618 |
| `…/portable-prepare-20261105/build` | 642 | 53,303,930 |
| `…/portable-prepare-20261105/gradle-home` | 9,001 | 547,839,819 |
| `…/portable-prepare-20261105/gradle-project-cache` | 14 | 1,288,529 |
| `…/portable-prepare-20261105/temp` | 6 | 6,680 |
| `…/portable-prepare-20261105/user-home` | 1 | 127 |
| `_cache/projects/sshdaemon/process-helper-20261105/temp` | 14 | 528,988 |
| `_cache/projects/sshdaemon/layout-20261105/temp/sshdaemon-registration.patch` (already applied) | 1 | 222 |
| **Previously existing content total** | **9,681** | **602,970,913** |

The online preparation tree was superseded by the later successful offline instance; the process-helper directory contained retired synthetic test material. Exact absolute paths, plain ancestors and entire target trees were checked for reparse points, and each deletion ran inside that instance's existing Prepare/lease. Active lease/lock files and all source/Git history remain. An additional 4,242-byte one-off maintenance script was removed after use; successful synthetic-test fixtures remove themselves.

Retained current cache: `portable-offline-20261105` holds matching Gradle modules/transforms, project incremental output and disposable local Android/debug state. Current Build-Portable accepts that InstanceId and reuses it; fixed JDK/SDK/Gradle plus `sshdaemon/offline-v1/modules-2.zip` restore dependencies if cache is missing. Frozen Gradle resolution metadata remains part of that necessary offline closure. No copy of the former full online preparation tree is needed. Empty historical instances keep their lease files rather than deleting live-protection infrastructure.

`_data/sshdaemon` is absent. Data was checked only by existence/metadata; no data or signing-key contents were read or hashed. Upstream wrapper bootstrap, GPL source/license, synthetic source test keys and Git history remain source resources.

Validation after the entry changes: 4 synthetic publication cases using the actual AST-extracted finish and real lease passed (move, replace, incomplete output rejection, failed-build protection); 6 environment scenarios × 46 variables passed. Tests used only synthetic files inside own temp and did not write real releases. Entry syntax and retained APK/result identity passed. No compiler, Gradle, ADB/server/emulator, signer, business process or device command was run; full clean-system/offline/device verification is not claimed.
