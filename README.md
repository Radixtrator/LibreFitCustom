<div align="center">

# LibreFit Custom

A personal fork of [LibreFit](https://github.com/LibreFitOrg/LibreFit), the free and private workout tracker,
with extra features for strength training.

[![GitHub Release](https://img.shields.io/github/v/release/Radixtrator/LibreFitCustom?style=for-the-badge&labelColor=20232A&color=82D3E3)](https://github.com/Radixtrator/LibreFitCustom/releases)
[![License](https://img.shields.io/github/license/Radixtrator/LibreFitCustom?style=for-the-badge&labelColor=20232A&color=82D3E3)](COPYING)

</div>

> [!NOTE]
> This is an unofficial modified version of LibreFit. It is not made or supported by the LibreFit project,
> so please report its bugs here, not upstream.

## 📥 Install with Obtainium

Releases are signed APKs published on [GitHub Releases](https://github.com/Radixtrator/LibreFitCustom/releases).
[Obtainium](https://obtainium.imranr.dev) installs them and keeps the app up to date.

1. Install [Obtainium](https://github.com/ImranR98/Obtainium/releases).
2. Tap the badge below on your phone, or open Obtainium, tap **Add App** and paste
   `https://github.com/Radixtrator/LibreFitCustom`.
3. Tap **Install**. Obtainium checks for new releases in the background and notifies you of updates.

[<img src="assets/badge-obtainium.png" alt="Get it on Obtainium" height="80">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22org.librefit.app%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FRadixtrator%2FLibreFitCustom%22%2C%22author%22%3A%22Radixtrator%22%2C%22name%22%3A%22LibreFit%20Custom%22%2C%22preferredApkIndex%22%3A0%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Afalse%2C%5C%22fallbackToOlderReleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22filterReleaseNotesByRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22verifyLatestTag%5C%22%3Atrue%2C%5C%22sortMethodChoice%5C%22%3A%5C%22date%5C%22%2C%5C%22useLatestAssetDateAsReleaseDate%5C%22%3Afalse%2C%5C%22releaseTitleAsVersion%5C%22%3Afalse%2C%5C%22trackOnly%5C%22%3Afalse%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22matchGroupToUse%5C%22%3A%5C%22%5C%22%2C%5C%22versionDetection%5C%22%3Atrue%2C%5C%22releaseDateAsVersion%5C%22%3Afalse%2C%5C%22useVersionCodeAsOSVersion%5C%22%3Afalse%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22-unsigned%5C%22%2C%5C%22invertAPKFilter%5C%22%3Atrue%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%2C%5C%22appName%5C%22%3A%5C%22%5C%22%2C%5C%22appAuthor%5C%22%3A%5C%22%5C%22%2C%5C%22shizukuPretendToBeGooglePlay%5C%22%3Afalse%2C%5C%22allowInsecure%5C%22%3Afalse%2C%5C%22exemptFromBackgroundUpdates%5C%22%3Afalse%2C%5C%22skipUpdateNotifications%5C%22%3Afalse%2C%5C%22about%5C%22%3A%5C%22%5C%22%2C%5C%22refreshBeforeDownload%5C%22%3Afalse%2C%5C%22includeZips%5C%22%3Afalse%2C%5C%22zippedApkFilterRegEx%5C%22%3A%5C%22%5C%22%7D%22%2C%22overrideSource%22%3A%22GitHub%22%7D)
[<img src="assets/badge-github.png" alt="Get it on GitHub" height="80">](https://github.com/Radixtrator/LibreFitCustom/releases/latest/download/LibreFit.apk)

> [!IMPORTANT]
> This fork uses the same package name as upstream LibreFit (`org.librefit.app`) but is signed with a different key,
> so Android cannot update one with the other. To switch, uninstall upstream LibreFit first, which deletes its data.

## ✨ What's different from LibreFit

### Training

- **Supersets**: group exercises into supersets, shown in blue, with one rest per round and a pointer to the next exercise in the round.
- **Progressive overload**: workouts can start from progressed loads, stepping set weights by each exercise's weight increase.
- **Rep ranges**: set a range and step per exercise (e.g. 8 to 12 by 2). Reps climb after every clean session, then drop back to the bottom with more weight once the top is done.
- **Deload**: miss reps in 3 sessions in a row at the same weight and the exercise card offers a 10% deload, back to the bottom of the rep range if it has one.
- **AMRAP sets**: mark a set as "as many reps as possible". It stays AMRAP in the next session with the same target and is planned for that target.
- **Assisted bodyweight sets**, and set types that only show in the routine editor.
- **Failed sets**: failing a set rests 30 seconds longer, and next session shows that set's previous performance in red.
- **Previous weights per routine**: a workout started from a routine takes its previous weights from the last session of that routine only.
- **Edit the routine during a workout**, and optionally update the routine with the completed sets when the workout ends.
- **Pounds**: half pounds, a 2.5 lb weight increase step, and correct rounding.

### Workout screen

- **Live Updates** on Android 16+: the workout and its rest timer show in a status bar chip, and in the Now Bar on Samsung One UI 8/9.
- Rest-over sound that plays over music and with the phone locked.
- Collapsible exercise cards, a header that scrolls away, and no add exercise button.

### Pebble companion

- **Pebble watchapp**: the exercise being trained, its weight and reps, the set number and the rest
  timer on your wrist, with buttons to complete the set, undo the last one and adjust or end the
  rest. Source in [`pebble/librefit-companion`](pebble/librefit-companion), turned on in Settings →
  General → *Pebble watchapp*.

### Home screen and routines

- The last workout is shown at the top of the home screen.
- Routines can be reordered, and imported or exported as JSON. Example routines are in [`routines/`](routines).
- An option to hide the exercise library.

### Data

- **Backup and restore**: export workouts, routines, measurements and custom exercises to a file, import them back without duplicates,
  or turn on automatic daily backups to a folder (the newest 7 are kept).
- **Health Connect sync** (off by default): completed workouts are written as strength training sessions, and kept in sync when edited or deleted.

### Unlocked and removed

- Custom exercises and Material You colors, upstream's supporter features, are unlocked.
- Donation and community prompts are removed.

See [CHANGELOG.md](CHANGELOG.md) for every release.

## 🚀 Releasing

1. Raise `versionName` and `versionCode` in `app/build.gradle.kts`, and move the `Unreleased` entries of
   [CHANGELOG.md](CHANGELOG.md) into a section for the new version.
2. Push to `main`, then run **Actions → Release → Run workflow** with the tag, e.g. `v0.5.0-custom.4`.
   The tag must be `v` followed by `versionName`.

The workflow builds, signs and publishes `LibreFit.apk`, with the changelog section as release notes.
Signing secrets are described at the top of [`.github/workflows/release.yml`](.github/workflows/release.yml).

## ⚡ Building from source

```bash
git clone https://github.com/Radixtrator/LibreFitCustom.git
cd LibreFitCustom
./gradlew assembleDebug
```

The debug build installs as a separate app (`org.librefit.app.debug`) with its own data.

## 📜 License and credits

LibreFit Custom is based on [LibreFit](https://github.com/LibreFitOrg/LibreFit), created by [IamDg](https://github.com/IamDg)
and the [LibreFit contributors](https://github.com/LibreFitOrg/LibreFit/graphs/contributors). If you like it, consider
[supporting LibreFit](https://librefit.org/donate).

It is licensed under the [GNU General Public License v3.0 or later](COPYING), subject to these [additional terms](ADDITIONAL_TERMS.md).
The "LibreFit" name and logos are trademarks of the LibreFit project, governed by its [Trademark Policy](TRADEMARK_POLICY.md).

The exercise images in `app/src/main/assets` are AI generated, not subject to copyright, and provided "as is" without warranty.
They may contain inaccuracies or artifacts.
