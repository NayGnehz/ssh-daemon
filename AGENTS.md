# SshDaemon maintenance

Read the workspace root AGENTS.md first. This project owns only its source, registered cache instances and local `_releases/sshdaemon`; `_env` is read-only.

- Current product line: Android SSH/SFTP application. Retain only the newest successful complete APK at `android-current/app-debug.apk`; development/test/daily/accepted are status, not separate retention classes.
- Build-Portable.ps1 completes local publication through the existing `local-publication` Prepare/lease. Do not request shared-maintenance approval for normal builds or local latest-package replacement. Keep failed/incomplete staging in cache only while useful; failure cannot remove the current complete package.
- Preserve current offline Gradle incremental state and matching dependencies. The superseded online preparation tree is no longer a recovery requirement; `_env` contains the fixed toolchain and offline seed.
- Preserve upstream bootstrap resources, synthetic test keys and Git history. Do not inspect/hash personal keys or data, connect devices or use maintenance as permission to install a build.
- PortableEnvironment.ps1 and LocalProductPublication.ps1 use synthetic cache fixtures; do not claim their success is an APK/device acceptance.

## End-of-build cleanup (2026-11-17)

- Complete all compilation, signing, validation, local selection and native consumers before cleanup. The original instance Prepare/lease stays held through terminal cleanup; never trim from a running tool step. Latest successful fixed product paths replace their predecessor without creating version piles; failed/incomplete builds never replace the current package.
- After native Job=0 and drained/flushed proofs, remove only owned generated native log trees; retain bounded tails for the current failed run. Keep matching tool/dependency caches and compilation classes, signing handoffs and compatibility fixtures. Unknown or unproven native activity is deferred, never killed.
- These build/validation/publication entries do not generate or display a temporary image set. Do not treat an unrelated owner's preview or source/business image as disposable build output, and do not add an image cleanup framework where no image pipeline exists.
- If a session adds owned temporary screenshots/previews, verify an actually usable display while the outer workflow still needs them. After all outer/parent stages (including model viewing) and owned consumers finish, delete those temporary images and retire their empty image-cache identity before reporting completion. Retain after completion only for an explicit human request; current/latest names or "may view during the build" do not grant retention. KeepArtifacts/ParentRun is only an unfinished parent handoff, never indefinite retention. Do not claim that counts or a broken/local path prove successful display.
