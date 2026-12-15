# AGENTS.md - Rackwarden

This repository is the single working copy for Rackwarden development.

## Repository Flow

- Work from this repository root only.
- `origin` is the primary GitHub remote.
- `gitea` is an optional mirror remote only.
- Do not use the old Gitea working copy for new work.
- Keep `main` tracking `origin/main`.

## Branch Strategy

- Use `main` for normal owner-directed changes, release preparation, and release follow-up commits.
- Create a short-lived branch for larger/riskier work, external PR review, or changes that should not block release work.
- Prefer branch names like `feat/service-name`, `fix/issue-name`, `docs/topic`, or `ci/topic`.
- Use a separate git worktree only when another uncommitted task is already in progress and switching branches would risk mixing changes.
- Do not merge or close external PRs without reviewing the diff and running the relevant checks.

## Development Rules

- Make focused commits with clear messages:
  - `feat: ...`
  - `fix: ...`
  - `docs: ...`
  - `ci: ...`
  - `chore: ...`
- Platforms can release separately (v2.0.0 shipped on iOS first). Update the version of each platform being released:
  - Android: `android/app/build.gradle.kts`
  - iOS: `ios/Rackwarden/Info.plist`
- When both platforms ship in one release, keep Android `versionCode`/`versionName` aligned with iOS `CFBundleVersion`/`CFBundleShortVersionString`.
- Never commit a development team; set it in the gitignored `ios/Config/Signing.xcconfig`.
- Do not commit generated release binaries (`.ipa`, `.apk`, `.aab`) unless explicitly requested.

## Verification Policy

- Run local checks based on the files touched; do not run every build for every change by default.
- Docs-only changes (`README.md`, `AGENTS.md`, license, markdown, screenshots) do not require local Android or iOS builds.
- Android-only code/resources require the Android compile check; run Android unit tests when logic, networking, parsing, storage, or ViewModels change.
- iOS-only code/resources require the iOS compile check; run iOS unit tests when logic, networking, parsing, storage, or model behavior changes.
- Cross-platform service changes, shared release metadata, or version bumps require both Android and iOS compile checks.
- Release publishing with a user-provided `Rackwarden-x.y.z.apk` or an approved `Rackwarden-x.y.z.ipa` does not require rebuilding locally unless source code changed in the same task.
- After pushing to `main`, always inspect the GitHub Actions `CI` run. The task is not complete if CI fails.

## Build Checks

Android compile check:

```bash
cd android
GRADLE_USER_HOME="$PWD/.gradle-home" \
JAVA_HOME=$(/usr/libexec/java_home -v 21) \
./gradlew :app:compileDebugKotlin --console=plain
```

iOS compile check without launching simulators:

```bash
cd ios
xcodebuild build \
  -project Rackwarden.xcodeproj \
  -scheme Rackwarden \
  -configuration Debug \
  -sdk iphoneos \
  -destination 'generic/platform=iOS' \
  -derivedDataPath /private/tmp/rackwarden-ios-dd \
  CODE_SIGNING_ALLOWED=NO
```

## Test Checks

Android unit tests:

```bash
cd android
GRADLE_USER_HOME="$PWD/.gradle-home" \
JAVA_HOME=$(/usr/libexec/java_home -v 21) \
./gradlew :app:testDebugUnitTest --console=plain
```

Test in the iOS Simulator first, then on a real device before a release.

iOS unit tests in the simulator need no Apple account or signing. Pick an iPhone from
`xcrun simctl list devices available`:

```bash
cd ios
xcodebuild test \
  -project Rackwarden.xcodeproj \
  -scheme Rackwarden \
  -configuration Debug \
  -destination 'platform=iOS Simulator,id=<simulator UDID>' \
  -derivedDataPath /private/tmp/rackwarden-ios-sim \
  CODE_SIGN_IDENTITY=- \
  DEVELOPMENT_TEAM=
```

Before a release, also run them on a connected iPhone. Signing comes from
`ios/Config/Signing.xcconfig`, and Xcode needs an Apple account under Settings > Accounts.
Pass the team as well, because the test target does not read it from that file:

```bash
cd ios
xcrun devicectl list devices
xcodebuild test \
  -project Rackwarden.xcodeproj \
  -scheme Rackwarden \
  -configuration Debug \
  -destination 'platform=iOS,id=<device UDID>' \
  -derivedDataPath /private/tmp/rackwarden-ios-test \
  -allowProvisioningUpdates \
  PRODUCT_BUNDLE_IDENTIFIER=<your bundle ID>.dev \
  DEVELOPMENT_TEAM=<your team ID>
```

The `.dev` bundle ID keeps the test app apart from the installed Rackwarden and its data.
Remove it afterwards with `xcrun devicectl device uninstall app --device <device UDID> <your bundle ID>.dev`.

If no iPhone is connected, say that the tests ran only in the simulator.

Look at app changes in the simulator first. Before a release, try them on a real iPhone or Android
phone, including Tailscale, installing through AltStore Classic / SideStore, gestures and haptics.
Android unit tests run on the JVM and need no device.

## Release Flow

- Release builds are manual unless signing automation is explicitly added later.
- iOS: build an unsigned Release `Rackwarden-x.y.z.ipa` from a clean copy of `main` with an empty development team; AltStore Classic / SideStore sign it on install. Check that it contains no signature, provisioning profile, or team ID.
- Android: the user provides the final signed `Rackwarden-x.y.z.apk`.
- Create a GitHub release with tag `vX.Y.Z` and upload the assets for each platform being released.
- The `Update AltStore Source` workflow updates `apps.json` and `app-version.json`.
- After the workflow succeeds, pull `origin/main`.
- Push `main` to `gitea` only as a mirror if desired.

## Manifest Rules

- Do not manually edit `apps.json` or `app-version.json` for normal releases.
- The release workflow extracts iOS build metadata from the uploaded IPA.
- Always verify after a release:
  - `app-version.json`: `ios_latest` (iOS) and `latest` (Android)
  - `apps.json` latest version entry
  - IPA/APK URLs point to the new release
  - GitHub Actions run status is `success`

## Platform Notes

- SideStore and AltStore Classic/World are supported through the IPA source.
- Keep README wording specific: use "AltStore Classic / SideStore" when discussing sideloading.
