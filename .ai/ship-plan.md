---
schema: sdlc/v1
type: ship-plan
slug: lynket-browser
plan-version: 1
created-at: "2026-12-23T19:40:12Z"
updated-at: "2026-12-23T19:40:12Z"
project-name: "Lynket"
template-hint: none

# Block A — what ship means
ship-meaning: merge-only
ship-environments:
  - { name: main, auto-promote: true, auto-rollback: "off" }
ship-cadence: on-demand

# Block B — versioning contract
version-scheme: none
version-source-of-truth: []
version-bump-rule: fixed
version-bump-cmd: "git rev-parse --short HEAD"
prerelease-suffix: none
post-release-version: none
post-release-version-cmd: ""

# Block C — CI/CD contract
ci-pipeline:
  pre-merge-checks: [compose-only, lint, unit-tests, disk-cache-tests, screenshots, release-build]
  release-trigger: merge-to-main
  release-workflow-file: ""
  release-jobs: []
  publish-dry-run-cmd: "cd android-app && ./gradlew :lynket:assembleRelease"
  publish-cmd: ""
  required-secrets: []
  secrets-staleness-threshold-days: 90
  ci-ergonomics:
    dep-cache: true
    matrix: { os: ["windows-latest"], versions: ["21"] }
    release-concurrency: true
    path-filters: false

# Block D — post-publish verification contract
post-publish-checks: []
propagation-window-min-minutes: 5
propagation-window-max-minutes: 30
poll-interval-seconds: 60

# Block E — rollout + rollback contract
rollout-strategy: immediate
rollout-stages: []
rollback-mechanism: git-revert
rollback-time-estimate-min: 30
rollback-cmd: ""
rollback-verify-cmd: "cd android-app && ./gradlew :lynket:testDebugUnitTest :lynket:assembleRelease"
prior-artifact-retention: "none: no artifact is published; any commit on main can be built again"
irreversible-steps:
  - "Room database migrations only go forward: after a revert, a device that already migrated needs a new migration, not the old code"
db-migrations-reversible: false

# Block F — recovery playbooks
recovery-playbooks:
  - id: rebase-refused
    triggers: ["can't be rebased", "cannot be rebased"]
    irreversible: true
    steps:
      - "Fetch, then confirm that main is an ancestor of the branch: git fetch origin && git merge-base --is-ancestor origin/main <branch>"
      - "If it is not, rebase the branch onto origin/main, push it and wait for the checks again"
      - "With the person's explicit go, fast-forward main without force: git push origin <branch>:main"
      - "Confirm that GitHub shows the PR as merged"
  - id: dependency-verification-failed
    triggers: ["Dependency verification failed", "is not part of the dependency lock state"]
    irreversible: false
    steps:
      - "Follow \"Dependency changes\" in android-app/CLAUDE.md to regenerate the lockfiles and gradle/verification-metadata.xml"
      - "Review the diff: every new or changed artifact must belong to the intended change"
      - "If only a Linux or macOS build fails on aapt2, the checksums for that system are missing; the CI runner is Windows for this reason"

# Block G — stakeholder + announcement contract
announcement:
  channels: []
  template-path: ".ai/release-announcement-template.md"

# Block H — code-quality gates
code-quality:
  format-check: { tool: none, cmd: "" }
  lint:         { tool: android-lint, cmd: "cd android-app && ./gradlew :lynket:lintDebug" }
  type-check:   { tool: n/a, cmd: "" }
  test-coverage: { min-percent: null, cmd: "" }
  commit-convention:   { spec: conventional, config-path: "", enforce: [] }
  pr-title-convention: { spec: none, enforce: [] }

# Block I — local developer experience
local-dx:
  git-hooks:
    framework: none
    hooks:
      pre-commit: []
      commit-msg: []
      pre-push: []
  editorconfig: true
  runtime-version-files: ["android-app/gradle/gradle-daemon-jvm.properties"]
  task-runner: { kind: none, targets: {} }
  bootstrap-cmd: "cd android-app && ./gradlew :lynket:assembleDebug"
  contributing-doc: false

# Block J — repo governance
governance:
  branch-protection:
    base-branch: main
    mechanism: ruleset
    required-checks: [compose-only, lint, unit-tests, disk-cache-tests, screenshots, release-build]
    required-approvals: 0
    dismiss-stale-reviews: false
    require-up-to-date: false
    enforce-admins: false
    require-code-owner-reviews: false
    require-conversation-resolution: false
    require-linear-history: true
    allow-force-pushes: false
    allow-deletions: false
    apply-via: manual
  codeowners: []
  pr-template: false
  issue-templates: false
  dependency-automation: { tool: none, ecosystems: [], schedule: "" }
  merge: { method: rebase, auto-merge: false, merge-queue: false }

# Block K — security & supply-chain gates
security:
  sast:             { tool: none, cmd: "", schedule: "" }
  dependency-audit: { tool: none, cmd: "", fail-on: high }
  secret-scanning:  { tool: none, cmd: "", pre-commit: false }
  sbom:             { tool: none, format: spdx, publish-with-release: false }
  license-check:    { tool: none, allow: [], deny: [] }

additional-contracts: []
---

# Ship Plan — Lynket

## What "ship" means here

A change has shipped when it is on `main` of `jayteealao/lynket-browser`. This repo is a public fork of
`arunkumar9t2/lynket-browser`. It publishes no APK, tag or store release: the release build type has no
signing config, and the app ID `arun.com.chromer` belongs to the original app's Google Play listing.

Publishing later changes this contract. It needs at least a signing key, a version rule and a release
workflow, and a Google Play release needs rights to the existing listing or a new app ID.

## Versioning

No version changes on a merge. `versionName` 2.1.3 and `versionCode` 56 in
`android-app/lynket/build.gradle.kts` are the values of the 2019 release, whose tag 2.1.3 exists. A ship
run identifies itself by its short commit hash.

`version-source-of-truth` is empty on purpose. The `fixed` rule yields a commit hash, and a listed file
would have that hash written into it. The drift check can therefore report `build.gradle.kts` as an
unlisted version file; that is expected while shipping means merging.

## CI/CD pipeline

Today `.github/workflows/android.yml` holds only commented-out jobs, so GitHub runs no check. These six
checks must run on each pull request, from `android-app/`:

| Check | Command |
|---|---|
| `compose-only` | `bash scripts/check-compose-only.sh` |
| `lint` | `./gradlew :lynket:lintDebug` |
| `unit-tests` | `./gradlew :lynket:testDebugUnitTest` |
| `disk-cache-tests` | `./gradlew :disk-cache:testDebugUnitTest` |
| `screenshots` | `./gradlew :lynket:verifyRoborazziDebug` |
| `release-build` | `./gradlew :lynket:assembleRelease` |

What the workflow must respect:

- **Windows runner.** `gradle/verification-metadata.xml` lists aapt2 for Windows only, so a Linux or
  macOS runner fails dependency verification.
- **JetBrains Runtime 21.** `gradle/gradle-daemon-jvm.properties` names it, with no download URL, so the
  workflow must install it. The matrix version `21` is this JDK.
- **Memory.** Gradle asks for a 6 GB heap, and the unit test JVM for 3 GB more.
- **Screenshots.** The goldens were not recorded on a GitHub runner. Check on the first run whether they
  render the same there before making this check required.

There is no release workflow and there are no secrets. Before a merge, the ship run builds the minified
release APK as its dry run. That proves that it builds, not that it works on a device.

## Post-publish verification

None. Nothing is published.

## Rollout strategy

Immediate: the merge is the whole release.

`main` requires a linear history. The normal method is rebase. When GitHub can't rebase a pull request,
which is the case for PR #3 with 748 commits, push the branch to `main` as a fast-forward, with the
person's explicit go. PR #2 landed this way. The push uses the admin bypass of the `Protection` ruleset
and is never forced.

## Rollback playbook

1. Revert the bad commits on a branch with `git revert`.
2. If the range changed the Room schema, keep the new schema version and write a forward migration. A
   device that already migrated can't go back.
3. Run the unit tests and the release build.
4. Land the revert like any other change.

## Recovery playbooks

- **rebase-refused**: GitHub can't rebase the pull request. Fast-forward `main` instead.
- **dependency-verification-failed**: Gradle rejects an artifact that is not in the lockfiles or the
  checksum file. Seeded from "Dependency changes" in `android-app/CLAUDE.md`.

## Stakeholder + announcement

No one to notify and no channel.

## Code-quality gates

Android lint fails on any issue outside `lint-baseline.xml`. There is no format check and no coverage
limit. Kotlin compilation covers type checking. Commit messages follow Conventional Commits by habit
(718 of the 748 commits on the current branch); nothing enforces it.

## Local developer experience

No git hooks. `android-app/.editorconfig` holds the formatting rules, and the README explains the build.
A new checkout is ready when `./gradlew :lynket:assembleDebug` passes from `android-app/`.

## Repo governance

The active `Protection` ruleset on `main` blocks deletion, force pushes and non-linear history, and
restricts who can update the branch. This plan keeps it. The six checks become required by hand in the
GitHub settings, after the workflow has passed once. No approvals, code owners, templates or dependency
update tool.

## Security & supply-chain gates

GitHub secret scanning and push protection are on; they run outside CI. Gradle verifies each downloaded
dependency against a checksum. By choice there is no code scanning, no dependency audit and no
Dependabot alerts, so nothing reports a newly found vulnerability in a library.

## Additional contracts

None, by choice. Data migration from 2.1.3 and real-phone sign-off were offered and declined as standing
contracts. Checks that a single change still owes are tracked with that change.
