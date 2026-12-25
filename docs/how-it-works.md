# How it works

## Reading
Android apps keep most of their text in one compiled table, `resources.arsc`, inside the APK. Android lets installed apps read each other's APK files. Overset opens each one, reads the table in your phone's language and falls back to the app's default text where there is no translation.

Most entries aren't sentences. Links, code and texts of fewer than three words are left out. A gap that the app fills in, such as a name or a number, is shown as a blank.

The first reading is only a starting point. After that, Overset reads an app again only when a new build is installed or your phone's language has changed.

## Comparing
Every text in the table has a name inside the app. After an update:

- **Reworded** means the name stayed and the new sentence still shares words with the old one.
- **Taken out** means the sentence is gone from the app.
- **New** means the app didn't have it before.

A sentence that only moved to another name is not a change. Neither is one where only the spacing, capitals or punctuation changed. Reworded sentences are then compared word by word.

Some apps ship with those names removed. For them a reworded sentence shows up as one taken out and one new.

A change of phone language is not an update, so it starts a new reading without reporting anything.

## Notes
The notes come from fixed rules and no AI model. The rules look for phrases such as "free trial", "your location" or "can't be undone", for a question mark, and for a number that changed. For a reworded line they compare both versions: "It no longer mentions money."

If none of the rules fit, the note says so: "The words changed. Overset can't tell if the meaning did."

The phrases are English. The lists are in [`Drawer.kt`](../core/src/main/kotlin/overset/core/Drawer.kt) and are easy to extend.

## The tray
With all apps in view, the tray shows each app's strongest lines. Sentences that three or more apps share come from common libraries, so they sink. Choose one app to see everything it carries.

## What stays on the phone
Overset keeps its copy of the sentences, the past updates and your kept lines in its own private storage. They are left out of Android's backups. Uninstalling Overset deletes them.

## Google Play
Seeing all installed apps needs the `QUERY_ALL_PACKAGES` permission. Google Play allows it only after a declaration and a review.
