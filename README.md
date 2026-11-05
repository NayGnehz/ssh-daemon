[<img src="https://img.shields.io/github/release/jazzm0/ssh-daemon.svg?logo=github"
     alt="Version"
     height="40">](https://f-droid.org/packages/com.daemon.ssh/)

# SshDaemon 
A simple  SSH/SFTP server for your Android phone. 

## Privacy policy

**WE DO NOT STORE ANY DATA OR MESSAGES YOU PROCESS WITH THE APPLICATION.  PERIOD.**

## Compilation

Simply clone the repository and import it to Android Studio.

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

Build-Portable.ps1 scopes output to _开发缓存/projects/sshdaemon/main, uses the existing shared
prepare/lease protocol and process environment, and invokes Gradle offline without a daemon.
The JDK 17 / SDK 37 / Gradle 9.7.0 / AGP 9.3.1 and Maven dependency closure is not present in the shared environment;
the entry therefore requires explicit -Jdk, -AndroidSdk and -GradlePath and does not silently use system tools.
No build or test was executed as part of this layout change. Removed app/build, build and .gradle contained
untracked generated outputs only; no accepted release was established from those debug/unsigned APKs.
The upstream wrapper and source remain for users who choose their own compilation route.