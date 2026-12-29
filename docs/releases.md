# Release OpenEdit Lab

[Roadmap](../ROADMAP.md) · [Changelog](../CHANGELOG.md) · [Testing](../CONTRIBUTING.md#testing) · [Launch copy](launch.md)

## 1. Plan the version

Start each cycle with **Issues → New issue → Plan a version** or copy [the template](../.github/ISSUE_TEMPLATE/version_plan.md) locally. Create a milestone named for the target tag and link its issues. Define what users should be able to do, how to test it, what's deferred and which phones to cover. Pick a date only after sizing the work.

- Use a minor version for a feature milestone, a patch for fixes and a major version for a breaking change. Label test builds with suffixes such as `0.1.0-alpha.1`.
- Increase Android versionCode for every distributed build, including the stable version after a preview. Never reuse a published number. The first candidate can use code 1 if it has never been distributed under this ID.
- Update [app/build.gradle.kts](../app/build.gradle.kts) and README for the chosen version. The current development version is not a published tag.
- Add completed changes to **Unreleased** as they land. Keep proposed features in the milestone. A patch can ship with fixes alone.

## 2. Verify a candidate

Follow [build setup](build.md). From a clean checkout on the candidate commit, run the following or the Windows wrapper equivalent.

```sh
sh gradlew :core:model:test testDebugUnitTest :app:assembleDebug :app:assembleRelease
git diff --check
git status --short
```

Record results and execute the [device checklist](../CONTRIBUTING.md#device-checklist). Include an older phone when possible. For the first release verify a clean install. After that, also install over the previous signed release and open an existing project. Check migrations, permissions, captions and exported video. Treat data loss, startup crashes, broken exports or incorrect signing as release blockers.

## 3. Sign and check

Use a private release keystore outside the checkout. Back it up securely and record the public certificate fingerprint separately. Keep the same signing identity for updates. Never paste secrets into issues, command history or source files. The default Gradle release artifact is unsigned.

On Windows with Android SDK Build Tools 37.0.0, use an existing keystore and let apksigner prompt for passwords. Supply the keystore path and alias via local environment variables. Set RELEASE_CERT_SHA256 from your trusted certificate record, independently of the APK being checked. Use the exact versionName below.

```powershell
$version = '0.1.0-alpha.1'
$tools = Join-Path $env:ANDROID_HOME 'build-tools/37.0.0'
$apk = "app/build/outputs/apk/release/OpenEditLab-$version.apk"
& "$tools/apksigner.bat" sign --ks $env:RELEASE_KEYSTORE --ks-key-alias $env:RELEASE_ALIAS --out $apk app/build/outputs/apk/release/app-release-unsigned.apk
if ($LASTEXITCODE -ne 0) { throw 'Signing failed' }
.\scripts\Verify-Release.ps1 -Apk $apk -CertificateSha256 $env:RELEASE_CERT_SHA256
```

The [verification script](../scripts/Verify-Release.ps1) checks the package, version, debuggable flag, signature and signer before writing the APK checksum. Test that exact file on a phone. Archive the R8 mapping and build revision privately.

## 4. Prepare release notes

Move completed entries from Unreleased to a dated version heading and leave a new empty Unreleased section. Create `docs/releases/<version>.md` from [the notes template](release-notes-template.md). Write the opening sentence for editors. Explain where to find each new feature, include one short demo and list known limitations, upgrade guidance and devices actually tested. Remove empty sections. Review the final change, commit and rerun checks for the exact release commit.

## 5. Publish with approval

Confirm the correct remote, clean branch and reviewed commit. After approval, push that commit, create an annotated tag matching versionName and create a draft GitHub Release. Run each step only after the previous one succeeds. Example in the same PowerShell session for an alpha, with the signed file and checksum already verified

```powershell
git push origin main
git tag -a "v$version" -m "OpenEdit Lab $version"
git push origin "v$version"
gh release create "v$version" $apk "$apk.sha256" --verify-tag --draft --prerelease --title "OpenEdit Lab $version" --notes-file "docs/releases/$version.md"
```

Omit `--prerelease` for stable versions. Inspect the draft and attachments before publishing. Never attach an unsigned APK, mapping, keystore or private test data. After publishing, download the public file and verify it again. Share [the announcement](launch.md) only when approved.

## 6. Follow up

Review reports after 48 hours and one week. If a serious regression appears, pause promotion, warn users in the release notes, link the last known working version and ship a corrected build with a higher code. Avoid advising a destructive uninstall. Never silently replace artifacts or move a published tag. Carry deferred issues to the next plan.
