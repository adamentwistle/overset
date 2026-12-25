# Contributing

Bug reports are most useful with the app and version Overset was reading, your phone's language and Android version. A wrong note is a bug too: please include the line.

## The parts
| Folder | What is in it |
|---|---|
| `core/` | Reads Android's compiled text tables, picks out sentences, compares versions and works out the notes. Plain Kotlin, no Android |
| `app/` | The app, in Kotlin and Jetpack Compose |
| `fixture/` | A tiny test app in two versions, used to try an update |

## Tests
```
./gradlew :core:test :app:testDebugUnitTest :app:lintRelease
```

Warnings count as errors. The tests need no phone or emulator.

To see every page as pictures, collect some real APK files named `package@version.apk` in a folder and include `android@16.apk` and `android@17.apk`, Android's own `framework-res.apk` from those versions:

```
./gradlew :app:testDebugUnitTest --tests "*TourTest*" -Dtour.apps=FOLDER -Dtour.out=FOLDER
```

Without that folder the tour is skipped.

To try a real update on a phone, install the test app in version 1, let Overset read it, then install version 2 and tap **Look for updates now**:

```
./gradlew :fixture:assembleDebug -PfixtureVersion=1
adb install -r fixture/build/outputs/apk/debug/fixture-debug.apk
```

## Rules for the app's words
- Never say that a line was never shown. Overset can't know that. "May never have shown you" is right.
- A note says only what the sentence itself shows. No guesses about why an app changed something.
- Anything invented is labelled as an example.
- Plain words, short sentences.

## Rules for the data
- Files saved by an older version must stay readable. People's kept lines and past updates depend on it.
- No internet permission.

## Signing
A release build is signed with your debug key unless you name your own in `~/.gradle/gradle.properties`:

```
overset.key.file=/path/to/key.jks
overset.key.storePassword=...
overset.key.alias=...
overset.key.password=...
```

Keep keys out of the repository. Android installs an update only when it carries the same key as the version before it.

## Licence
What you contribute is under the [Apache License 2.0](LICENSE), like the rest of Overset.
