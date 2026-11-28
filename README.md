[<img src="https://img.shields.io/github/release/jazzm0/ssh-daemon.svg?logo=github"
     alt="Version"
     height="40">](https://f-droid.org/packages/com.daemon.ssh/)

# SshDaemon
A simple  SSH/SFTP server for your Android phone.

## Privacy policy

**WE DO NOT STORE ANY DATA OR MESSAGES YOU PROCESS WITH THE APPLICATION.  PERIOD.**

## Compilation

For the shared portable workspace, run `Build.cmd`; see the shared workspace section below. The upstream wrapper scripts and source-distributed bootstrap JAR are retained as project resources; the shared portable entry uses the pinned shared Gradle directly and does not execute that bootstrap.

This project is based on the [mina-sshd](https://github.com/apache/mina-sshd) project.

## Icons

I used the material icons [from](https://fonts.google.com/icons)

## License

This project is licensed under GNU GENERAL PUBLIC LICENSE Version 2 or any later version.

[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png"
     alt="Get it on F-Droid"
     height="80">](https://f-droid.org/packages/com.daemon.ssh/)
[<img src="https://play.google.com/intl/en_us/badges/images/generic/en-play-badge.png"
     alt="Get it on Google Play"
     height="80">](https://play.google.com/store/apps/details?id=com.daemon.ssh)

## Shared workspace layout

The source directory is `SshDaemon`, registered as ProjectId `sshdaemon`. The workspace follows its root `AGENTS.md`:

| Location relative to the workspace | Contents |
| --- | --- |
| `SshDaemon/` | Source, resources, tests, documentation, build scripts and locks |
| `_env/` | Pinned tools, SDKs, offline dependencies, manifests and licenses |
| `_cache/projects/sshdaemon/<instance>/` | Regenerable builds, candidates, caches and temporary debug signing |
| `_releases/sshdaemon/android-current/` | Latest successful complete Android package, with development/test/daily/accepted status |
| `_data/sshdaemon/` | Real user data and private signing material, when needed |

A successful complete debug APK is moved to the latest local product under `_releases/sshdaemon/android-current`; the project owner performs this local finish without a maintenance approval. Failed or incomplete staging does not replace the current package. Android application data remains on the device. Keep real keys out of the source and cache. The tracked SSH key fixtures in `app/src/test/resources` are synthetic upstream test resources.

Double-click `Build.cmd`, or run it in a terminal. It locates the backed-up shared PowerShell, JDK, Android SDK and Gradle automatically. Android Studio and globally installed tools are not required. The execution-policy override applies only to that PowerShell process and changes no system policy.

`Build.cmd` / `Build-Portable.ps1` defaults to `assembleDebug`, offline and without a persistent Gradle daemon. Pinned fixed dependencies are restored from `_env`. Outputs, Gradle/Android preferences, temporary debug signing and incremental state stay under `_cache/projects/sshdaemon/<instance>`.

The portable build disables debugging and uses R8 code and resource shrinking. It retains the existing debug signing certificate for local updates. Native libraries, when present, are limited to `arm64-v8a`. SSH and app logs are available in Android Logcat under the `SshDaemon` tag.

The offline build first stages its APK under the cache. On success, the existing Prepare/lease coordinator serializes local publication through `local-publication` and moves the exact APK to `_releases/sshdaemon/android-current/SshDaemon-<version>.apk`, using the version from Gradle output metadata. The local `package.json` records the exact filename. Development/test/daily/accepted labels describe status; every complete package is backed up in `_releases`, with only the latest Android package retained. This build does not connect a phone or use existing personal signing keys.

`portable-build.lock.json` pins the shared toolchain, process helper and offline-dependency manifest. Missing or mismatched fixed packages produce an error; there is no global fallback or automatic network download. `-InstanceId` selects an independent cache. `-PrepareOffline` explicitly prepares dependencies online in this project cache only. Publishing or changing the shared offline closure belongs to shared maintenance. Normal builds remain offline; ordinary successful builds and cache reuse need no maintenance report.

Version 2.1.49 uses Gradle 9.9.2 and AGP 9.5.2 with the shared `sshdaemon-offline-v2` seed. The seed covers `assembleDebug`, `testDebugUnitTest` and `minifyReleaseWithR8`. Explicit online preparation stages outputs in the instance cache.

The entry locates `_env` through its ancestors and directs both root and module outputs to the selected cache instance via `PORTABLE_BUILD_ROOT`. Gradle's workspace fallback is `_cache/projects/sshdaemon/main/build`. Managed directory names use ASCII English. Owned subprocesses run in the shared helper's Windows Job and settle completely before releasing the instance lease.

Move the source and backed-up `_env` together to another supported Windows machine; the build cache can be regenerated. Also back up the latest complete package regardless of development/test status, and real data separately. Clean-Windows, physical-offline and different-drive external verification remains deferred under the user's existing decision. Independent upstream-wrapper builds are outside the managed offline entry; their upstream network/tool requirements do not provide a fallback for `Build.cmd`.

## Actual artifact cleanup, 2026-11-16

The existing successful offline APK (2.1.42-fork.1, 12,326,295 bytes) was moved byte-for-byte into android-current with development status; this maintenance did not rebuild or install it. The superseded online preparation instance and retired process-helper fixtures were cleared, while the latest offline Gradle incremental/dependency cache remains reusable. See docs/artifact-layout-20261116.md for paths, sizes and verification limits. Upstream source history and bootstrap resources remain source, not disposable cache.
