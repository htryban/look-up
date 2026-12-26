<img src="docs/icon.png" width="128" alt="Look Up icon">

# Look Up

A macOS-style dictionary popup for Android. Select a word in any app, tap **Look up** in the selection
menu, and a definition card slides up over the app you're in, instead of opening a full search page.

## What it does

- **Works from the selection menu.** "Look up" is added to the text-selection menu of apps that support
  it, which covers most apps including Chrome and Firefox. Android puts it under ⋮; on Motorola phones
  with LSPosed it can sit in the selection bar itself (see below).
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

Opening the app itself gives a search box, a short how-to, and settings: the online fallback, and
whether "Look up" is also listed under ⋮.

It doesn't need root or an accessibility service. The only permission it uses is internet access, for
the Wiktionary fallback. The selection-bar button is optional and needs root (LSPosed).

## Requirements

- Android 10 (API 29) or newer
- Tested on a Motorola razr fold (Android 16)

## Install

1. Install the APK.
2. Select a word in any app and tap **Look up** (it may be under ⋮).

Android puts apps' items at the end of the selection menu and doesn't let an app move its own item
higher, so on most phones "Look up" lands in the ⋮ overflow.

## "Look up" in the selection bar (Motorola, LSPosed)

Motorola phones add Moto Notes' **Add to note** to every app's selection bar, right after the first
three items. Only system apps can use that slot. Look Up is also an LSPosed module (modern API 102,
scope: System Framework) that lets it use the slot:

- **Look up** takes the slot, so it's one tap in Messages, Chrome, Firefox and any other app with the
  standard selection bar.
- **Add to note** moves to the ⋮ menu and still works: the text goes to Moto Notes through the module
  in system_server, the way Motorola's framework would send it.

To turn it on, enable **Look Up** in LSPosed Manager (its scope is preset to System Framework) and
restart the phone. The app's main screen then says "“Look up” is in the selection bar", and you can
turn off the extra ⋮ entry there. The module hooks `com.android.server.clipboard.ClipboardService`
(`isSystemApp`, `queryExtendedCopyActions`); its log tag is `LookUpHook`. Turning the module off and
restarting brings back Motorola's original bar.

Optional: Android System Intelligence also offers a **Define** button for single words, which opens a
full Google page. To remove it, disable its handler in the Google app:

```sh
adb shell pm disable --user 0 com.google.android.googlequicksearchbox/.ImplicitDefineSearchEntrypointInternal
# undo: adb shell pm enable --user 0 com.google.android.googlequicksearchbox/.ImplicitDefineSearchEntrypointInternal
```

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

The LSPosed API is compile-only: `app/libs/libxposed-api-102.jar` (Apache 2.0, see
`app/libs/libxposed-api-LICENSE`), rebuilt from source with `tools/build_libxposed_api.sh`.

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

Copyright (C) 2026 Henry Tryban

Look Up is free software: you can redistribute it and/or modify it under the terms of the
[GNU General Public License, version 3](LICENSE). Anyone who shares this app or a version of it
must share its full source under the same license. Versions before this license change
(commit `acc4422` and earlier) were released under the MIT License.

The dictionary data keeps its own licenses: see Credits above. The LSPosed API jar
(`app/libs/libxposed-api-102.jar`) is from [libxposed](https://github.com/libxposed/api), under
Apache 2.0.

### Name and icon

The license covers the code, not the Look Up name or its icon. Use them only to refer to
this app or in unmodified builds of it. If you publish a modified version, give it a different
name, icon and application ID so it isn't mistaken for this app.
