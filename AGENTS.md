# SshDaemon maintenance

Read [the Dev policy](../AGENTS.md) first. Directory ownership, shared access, release retention, parent workflow handoff and image lifecycle follow that policy. This file adds the SSH/SFTP project's entry points, resources and native finalization rules.

## Project entry points and safety

- ProjectId is `sshdaemon`; the product is the Android SSH/SFTP application. `Build.cmd` / `Build-Portable.ps1` defaults to offline `assembleDebug` without a persistent Gradle daemon. The complete APK is `_releases/sshdaemon/android-current/SshDaemon-<version>.apk` under the Dev root. The local `package.json` records its exact name.
- Local publication uses the existing `local-publication` Prepare/lease. Fixed tools and the offline Gradle seed come from the shared inventory; the existing instance retains matching Gradle dependencies and incremental compilation state. Current paths and usage are documented in [README](README.md).
- Preserve upstream bootstrap resources, synthetic test keys and Git history. Do not inspect/hash personal keys or data, connect devices or use maintenance as permission to install a build.
- `tests/PortableEnvironment.ps1`, `tests/LocalProductPublication.ps1` and `tests/BuildFinalization.ps1` use synthetic fixtures; their success is not APK, device or physical-offline acceptance.

## Native finalization

- The original instance Prepare/lease remains held through terminal cleanup, after compilation, signing, validation, local selection and native consumers settle. Cleanup requires native `jobActive=0` and stdout/stderr drained plus outputs-flushed proofs. Unknown or unproven activity is deferred, never killed.
- Remove only owned generated native log trees; retain bounded tails for the current failed run. Matching compilation classes, signing handoffs and synthetic compatibility fixtures remain subject to their real consumers.
- The current build/validation/publication entries have no temporary-image producer. Do not add an image cleanup framework to them; any session-owned screenshots follow Dev policy section 6 within the actual outer workflow.
