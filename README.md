[<img src="https://img.shields.io/github/release/jazzm0/ssh-daemon.svg?logo=github"
     alt="Version"
     height="40">](https://f-droid.org/packages/com.daemon.ssh/)

# SshDaemon
A simple  SSH/SFTP server for your Android phone.

## Privacy policy

**WE DO NOT STORE ANY DATA OR MESSAGES YOU PROCESS WITH THE APPLICATION.  PERIOD.**

## Compilation

For the shared portable workspace, run `Build.cmd`; see the shared workspace section below. The upstream Gradle wrapper remains available for independent builds.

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

## Shared workspace layout (2026-11-05)

Double-click `Build.cmd`, or run it in a terminal. It locates the backed-up shared PowerShell, JDK, Android SDK and Gradle automatically. Android Studio and globally installed tools are not required. The execution-policy override applies only to that PowerShell process and changes no system policy.

`Build.cmd` / `Build-Portable.ps1` defaults to `assembleDebug`, offline and without a persistent Gradle daemon. Pinned fixed dependencies are restored from `_开发环境`. Outputs, Gradle/Android preferences, temporary debug signing and incremental state stay under `_开发缓存/projects/sshdaemon/<instance>`.

The resulting APK is a build candidate in `build/app/outputs/apk/debug` beneath that cache instance, not an accepted release. This build does not connect a phone or use existing personal signing keys. Application source, version and behavior are unchanged.

`portable-build.lock.json` pins the shared toolchain, process helper and offline-dependency manifest. Missing or mismatched fixed packages produce an error; there is no global fallback or automatic network download. `-InstanceId` selects an independent cache. Maintainers can explicitly use `-PrepareOffline` to prepare dependencies online, then freeze the successful set. Normal builds remain offline.

The entry permits the existing Chinese workspace path using AGP's documented `android.overridePathCheck` parameter. It does not rename directories, map drives or change Windows settings. Owned subprocesses run in the shared helper's Windows Job and settle completely before releasing the instance lease.

Move the source and backed-up `_开发环境` together to another supported Windows machine; the build cache can be regenerated. Clean-Windows, physical-offline and different-drive external verification remains deferred under the user's existing decision. The upstream wrapper remains for others choosing their own build route.
