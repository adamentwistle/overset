![Overset. See what an update changed in your apps.](docs/images/banner.png)

**Apps change their wording when they update, and the release notes don’t always say so. Overset shows you what changed, line by line.**

Say a parcel app updates overnight. In Overset you would see:

> **Reworded:** Free returns for ~~30~~ **14** days.<br>
> <sub>The number went from 30 to 14.</sub>
>
> **Taken out:** ~~You can turn this off at any time.~~<br>
> <sub>It’s about turning something off or opting out.</sub>
>
> **New:** We may share your location with delivery partners.<br>
> <sub>It mentions your data or privacy.</sub>

That app is invented. This change is real, from Android 16 to Android 17:

> access your contacts **and see the list of your accounts that can save contacts on this device**

| Before your first update | An update | Lines you may never have seen |
|:---:|:---:|:---:|
| ![The first page, with a labelled example](docs/images/example.png) | ![What changed between Android 16 and 17](docs/images/update.png) | ![A line from the tray, printed large](docs/images/tray-dark.png) |

## What it does
- **Shows what changed.** After an app updates, you see which sentences were reworded, taken out or added, marked word by word.
- **Explains it.** Every line in an update gets a short note in plain words. Changes about money, your data and opting out come first.
- **Tells you, if you want.** Turn on notifications and Overset looks once a day.
- **Lets you look around.** The tray holds lines your apps carry and may never have shown you, such as error messages, warnings and notes left by developers. Roll through them with your thumb, search them, keep the good ones or share them as a picture.

## Private by design
Overset has no internet permission, so it can't send anything anywhere. There is no account, no tracking and no AI model. It reads the app files that Android already lets apps read, and keeps its copy on your phone.

It asks Android for the list of installed apps, because that is what it reads. It asks to send notifications only if you turn them on.

## Install
You need Android 10 or newer.

1. Download the APK from [Releases](../../releases/latest) and open it on your phone.
2. Open Overset and let it read your apps once, so it has something to compare with.
3. That's all. Come back after an app updates.

## What it can't know
- It sees what an app carries, not what the app has shown you. Some lines are old, and some belong to features you can't get.
- It never knows *why* an app changed something. The notes come from the words alone and will sometimes miss the point.
- Text that an app downloads, or writes directly in its code, is invisible to it. That includes most Flutter apps, games and web apps.
- The notes and drawers read English. In other languages you still see every change, but few notes.

[How it works](docs/how-it-works.md) has the details.

## Build it
You need JDK 21 and the Android SDK with platform 36.

```
export ANDROID_HOME=/path/to/android/sdk
./gradlew :app:assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
```

[CONTRIBUTING.md](CONTRIBUTING.md) covers tests, signing and the rules for the app's wording.

## The name
*Overset* is a printing word. It means type that was set but never printed. The app borrows its [look](docs/design.md) from the same trade: metal type, ink, paper and one blue pencil.

## Licence
Overset is under the [Apache License 2.0](LICENSE). Copyright 2026 the Overset authors.

The typefaces are League Gothic, Besley and Schibsted Grotesk, under the SIL Open Font License. Their licences are in [licenses](licenses).
