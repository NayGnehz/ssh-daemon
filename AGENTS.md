# SshDaemon maintenance

Read the workspace root AGENTS.md first. This project owns only its source, registered cache instances and local `_releases/sshdaemon`; `_env` is read-only.

- Current product line: Android SSH/SFTP application. Retain only the newest successful complete APK at `android-current/app-debug.apk`; development/test/daily/accepted are status, not separate retention classes.
- Build-Portable.ps1 completes local publication through the existing `local-publication` Prepare/lease. Do not request shared-maintenance approval for normal builds or local latest-package replacement. Keep failed/incomplete staging in cache only while useful; failure cannot remove the current complete package.
- Preserve current offline Gradle incremental state and matching dependencies. The superseded online preparation tree is no longer a recovery requirement; `_env` contains the fixed toolchain and offline seed.
- Preserve upstream bootstrap resources, synthetic test keys and Git history. Do not inspect/hash personal keys or data, connect devices or use maintenance as permission to install a build.
- PortableEnvironment.ps1 and LocalProductPublication.ps1 use synthetic cache fixtures; do not claim their success is an APK/device acceptance.