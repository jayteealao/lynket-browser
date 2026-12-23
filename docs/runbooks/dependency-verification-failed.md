# Runbook: dependency-verification-failed

## When this fires

A Gradle build fails with a message that matches one of these patterns:

- `Dependency verification failed`
- `is not part of the dependency lock state`

Gradle checks every download against `android-app/gradle/verification-metadata.xml`, and every resolved
version against the `gradle.lockfile` of its module.

## Steps

1. Find the cause. If no dependency was meant to change, stop and find out why the artifact differs. Do
   not accept its checksum.
2. If a dependency did change, run the two commands under "Dependency changes" in `android-app/CLAUDE.md`,
   on Windows. They write the lockfiles and the checksums.
3. Review the diff. Every new or changed artifact must belong to the intended change.
4. Commit the lockfiles and the checksums together with the dependency change.

## Notes

If only a Linux or macOS build fails, and the artifact is `aapt2`, the checksums for that system are
missing. The file covers Windows only, which is why the pull request checks run on Windows.
