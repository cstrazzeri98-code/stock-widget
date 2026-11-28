# Release checklist

Current package `io.github.sebytzr16.stockwidget`, versionCode 4 / versionName 1.1.2,
targetSdk 36, minSdk 26, MIT licensed (LICENSE), no proprietary dependencies.

## Every release

- [ ] Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
- [ ] Update `CHANGELOG.md` and `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.
- [ ] Run `./gradlew testDebugUnitTest` and `./gradlew assembleRelease` (signed).
- [ ] Install the signed APK over the previous release; widgets and user.json survive.
- [ ] Publish the APK and its SHA-256 checksum on GitHub Releases.

## Google Play (owner account)

- [ ] Upload an AAB; Play requires targetSdk 36 for new apps/updates from Aug 2026.
- [ ] Data safety form: the developer collects and shares no data; no analytics, ads or crash
      reporting. The app sends only market symbols to Yahoo over HTTPS. If Play treats the Yahoo
      request as collection, declare "App activity → other actions", ephemeral, not shared.
- [ ] Background work disclosure: periodic WorkManager refresh (15/30/60 min, user setting,
      pauses while markets are closed); no foreground service, no exact alarms.
- [ ] Content rating and finance disclaimer: "for information only, not investment advice".
- [ ] Store listing text from `fastlane/metadata/android/en-US/`; title ≤ 30 chars,
      short description ≤ 80 chars.

## F-Droid

- [ ] Verify no proprietary deps/trackers: only AndroidX, Compose Material 3, WorkManager,
      kotlinx.coroutines (Apache-2.0); org.json and JUnit are test-only; no Google Play services.
- [ ] `dependenciesInfo` is disabled in `app/build.gradle.kts` so F-Droid can read the APK.
- [ ] Expect the **NonFreeNet** anti-feature: prices come from Yahoo's proprietary service.
- [ ] Submit build metadata for `io.github.sebytzr16.stockwidget` to fdroiddata / RFP.

## IzzyOnDroid

- [ ] Publish a regular (non-preview, signed) GitHub release first; Izzy builds from it.
- [ ] Request inclusion at <https://apt.izzysoft.de/fdroid/index/info>.

## Owner-only steps

- [ ] Keep the release keystore and passwords backed up; never commit them. Losing the key means
      users must uninstall to update.
- [ ] GitHub Actions secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
      `KEY_PASSWORD` (see RELEASING.md).
- [ ] Play Console account, F-Droid/Izzy submissions and store screenshots need the owner's
      accounts; they cannot be done from the repository.
- [ ] The licence is already MIT; no licence decision is outstanding for this release.
