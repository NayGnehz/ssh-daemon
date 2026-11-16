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
| `_releases/sshdaemon/` | Accepted complete releases, when present |
| `_data/sshdaemon/` | Real user data and private signing material, when needed |

Release and data roots are reserved; building does not create them or promote a candidate. Android application data remains on the device. Keep real keys out of the source and cache. The tracked SSH key fixtures in `app/src/test/resources` are synthetic upstream test resources.

Double-click `Build.cmd`, or run it in a terminal. It locates the backed-up shared PowerShell, JDK, Android SDK and Gradle automatically. Android Studio and globally installed tools are not required. The execution-policy override applies only to that PowerShell process and changes no system policy.

`Build.cmd` / `Build-Portable.ps1` defaults to `assembleDebug`, offline and without a persistent Gradle daemon. Pinned fixed dependencies are restored from `_env`. Outputs, Gradle/Android preferences, temporary debug signing and incremental state stay under `_cache/projects/sshdaemon/<instance>`.

The resulting APK is a build candidate in `build/app/outputs/apk/debug` beneath that cache instance, not an accepted release. This build does not connect a phone or use existing personal signing keys. Application source, version and behavior are unchanged.

`portable-build.lock.json` pins the shared toolchain, process helper and offline-dependency manifest. Missing or mismatched fixed packages produce an error; there is no global fallback or automatic network download. `-InstanceId` selects an independent cache. `-PrepareOffline` explicitly prepares dependencies online in this project cache only. Publishing or changing the shared offline closure belongs to shared maintenance. Normal builds remain offline; ordinary successful builds and cache reuse need no maintenance report.

The entry locates `_env` through its ancestors and directs both root and module outputs to the selected cache instance via `PORTABLE_BUILD_ROOT`. Gradle's workspace fallback is `_cache/projects/sshdaemon/main/build`. Managed directory names use ASCII English. Owned subprocesses run in the shared helper's Windows Job and settle completely before releasing the instance lease.

Move the source and backed-up `_env` together to another supported Windows machine; the build cache can be regenerated. Also back up accepted releases and real data separately. Clean-Windows, physical-offline and different-drive external verification remains deferred under the user's existing decision. Independent upstream-wrapper builds are outside the managed offline entry; their upstream network/tool requirements do not provide a fallback for `Build.cmd`.
