# Look Up

A macOS-style dictionary popup for Android. Select a word in any app, tap **Define** or **Look up** in
the selection menu, and a definition card slides up over the app you're in, instead of opening a full
search page.

## What it does

- **Works from the selection menu.** "Look up" is added to the text-selection menu of apps that support
  it, which covers most apps including Chrome (sometimes it's under ⋮). It can also take over the
  smart-selection **Define** button: the first time you tap Define, Android asks which app to use. Pick
  Look Up → Always.
- **Offline first.** About 160,000 words and phrases from [Open English WordNet](https://github.com/globalwordnet/english-wordnet)
  are built in, so lookups are instant and need no connection.
- **Online fallback.** Words that aren't in WordNet (pronouns, slang, new words, other languages) are
  looked up on [Wiktionary](https://en.wiktionary.org). This can be turned off in the app.
- **Understands word forms.** "ran" finds *run*, "leaves" finds *leaf* and *leave*, "RECEIVE" finds
  *receive*, and a misspelling gets "Did you mean" suggestions.
- **The card** shows the word, pronunciation (IPA) and a speaker button, definitions grouped by part of
  speech with examples, and similar and opposite words. Tap one of those to look it up in the same
  card, and go back with the back gesture. Copy, Search the web and Wiktionary buttons are at the
  bottom. Drag the card up to expand it, and tap outside it or swipe it down to close it.

Opening the app itself gives a search box, a short how-to, the setting for the online fallback, and
which app "Define" currently opens.

It doesn't need root or an accessibility service. The only permission it uses is internet access, for
the Wiktionary fallback.

## Requirements

- Android 10 (API 29) or newer
- Tested on a Motorola razr fold (Android 16)

## Install

1. Install the APK.
2. Select a word in any app and tap **Look up** (it may be under ⋮).
3. Optional: to make the **Define** button open Look Up, tap Define, then choose Look Up → Always.
   To undo that, go to Settings → Apps → Look Up → Open by default and clear the defaults.

Android puts apps' items at the end of the selection menu and doesn't let an app move its own item
higher, so "Look up" often lands in the overflow. Taking over Define gives you a one-tap button in the
apps that show it.

## Building

Standard Gradle Android project (AGP 9, Kotlin 2.5, Compose, Material 3). The dictionary database
isn't in the repo. Build it first:

```sh
python3 -I tools/build_dict.py   # -> app/src/main/assets/oewn.db (about 24 MB)
./gradlew assembleRelease
```

`tools/build_dict.py` uses only the Python standard library. It downloads the Open English WordNet
2025+ release from GitHub, checks it against a pinned SHA-256, caches it in `tools/cache/`, and writes
an SQLite database. It takes about 10 seconds, and running it again gives the same file.

`gradle.properties` sets `android.aapt2FromMavenOverride=/usr/bin/aapt2`, because the app is developed
on an arm64 phone (in a Debian chroot), and Google ships aapt2 only for x86_64. On a regular x86_64
machine, delete that line and the `android.enableResourceOptimizations=false` line below it.

Signing: if a `keystore.properties` file exists in the project root (`storeFile`, `storePassword`,
`keyAlias`, `keyPassword`), debug and release builds use that key. Otherwise debug builds use the standard
debug key and release builds are unsigned.

Debug builds include a broadcast receiver for testing lookups from adb:

```sh
adb shell am broadcast -n com.trydent.lookup/.DebugLookupReceiver --es q serendipity [--ez online true]
adb logcat -s LookUpDebug
```

## Credits

- Definitions: [Open English WordNet](https://github.com/globalwordnet/english-wordnet) 2025+,
  licensed [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The app bundles a converted copy.
- Online definitions: [Wiktionary](https://en.wiktionary.org), licensed
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), fetched through the Wikimedia REST
  API. Each result card names its source.

## License

The app's code is [MIT](LICENSE). The dictionary data keeps the licenses above.
