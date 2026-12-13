# GTO-TFQ

**FTB Quest Translator for the [GregTech Odyssey](https://github.com/GregTech-Odyssey/GregTech-Odyssey) modpack** (Minecraft 1.20.1, Forge).

The pack has two quest books: GTO's own one, which is part of the GTOCore mod, and the older FTB Quests one. The regular [FTB Quest Translator](https://github.com/anoubios/ftb-quest-translator) only knows the second. GTO-TFQ translates both, in the game, into any language the translation services support.

This is an unofficial add-on. It is not made or supported by the GregTech Odyssey team, so please don't report its problems to them.

## Features

**In GTO's own quest book**

- **Open a quest and read it**: a quest without a translation is translated in its window, usually within two seconds. The translate button in the title switches between the translation and the original. If you prefer to translate by hand, turn off **Translate what I open**.
- **Read aloud**: the button next to it reads the quest in the language that is shown.
- **Translate the whole book or a chapter** with the globe in the bar on the right edge. It works in the background while you play and takes a few minutes for the whole book. Finished quests are saved right away; stopping loses nothing.
- The glossary and the settings are in the same bar.
- Quests without a title of their own show the name of an item. It is translated in the quest window only: in recipes and inventories the item keeps its name, so you can still search for it.
- The translation also appears wherever else the game shows these texts, such as the list of pinned quests and notifications.
- Colours, links and item names stay in their places.
- The pack's own translations are used first. Only lines that have none go to a translation service.

**In the FTB Quests book**: everything the regular mod does. In addition:

- Lines with links and several colours, which this pack builds from language keys, are translated as whole sentences.
- A rewritten quest is noticed although its language key stays the same, so it never shows an outdated translation.

**In both**: a glossary for terms that must be translated your way, and a choice of Google, MyMemory or DeepL (with your own key).

## Installation

1. Download the jar from [Releases](https://github.com/anoubios/gto-tfq/releases).
2. Put it into the `mods` folder of the GregTech Odyssey instance.
3. If you used the regular FTB Quest Translator there, remove it. Its settings, glossary and translations are copied on the first start.

The mod works on the client only; servers don't need it. Pack versions are tested one by one, see the [changelog](CHANGELOG.md).

## Files

| File or folder in the game folder | Content |
| --- | --- |
| `config/gtotfq-client.toml` | Settings |
| `config/gto-tfq/gto-book/<language>.json` | Translations of GTO's book, one line per text. You can correct them by hand while the game is closed; keep `{...}` and `[item]` in their order |
| `config/gto-tfq/packs`, `cache.json`, `state` | Translations of the FTB Quests book |
| `config/gto-tfq/glossary.json` | Glossary |
| `local/gto-tfq-secrets.json` | DeepL key |

## What is sent where

Only quest texts leave your computer:

- to the translation service you choose, when you ask for a translation and, while **Translate what I open** is on, when you open the book or a quest that has none yet;
- to Google's speech service, when you press the read aloud button.

If Google cannot be reached directly, the mod looks up its address with a public DNS service (Cloudflare or Google) and, as a last resort, sends short texts through the public proxy api.codetabs.com.
## After a pack update

GTO's book changes often. The mod does not depend on its internal code: it recognises the book by the labels and quest texts on the screen, and shows translations through the game's own language system. If the buttons are missing or a quest is not recognised after an update, turn on **Diagnostics for bug reports** in the mod's settings, open the book and a quest, and attach the files from `config/gto-tfq/diagnostics` to an [issue](https://github.com/anoubios/gto-tfq/issues).

## Building

JDK 17 is required.

```
gradlew build
```

The jar without `-slim` in `build/libs` is the one to install. Unit tests run with every build; they use invented quest texts.

`gradlew build -PtestBuild=1` makes a test build with diagnostics turned on. Give every test build a new number: GTO caches the resources of all mods by the name of their jar, so a changed jar with the same name keeps showing its old interface texts.

`gradlew runClient` starts a development client with FTB Quests. GTOCore cannot run there, so GTO's own book has to be tested in the real pack.

## License

GTO-TFQ is licensed under the [MIT License](LICENSE).

This repository contains no code, textures or quest texts of GregTech Odyssey. They belong to their authors and are read from the pack installed on your computer.

The jar bundles [JLayer](https://central.sonatype.com/artifact/javazoom/jlayer/1.0.1) 1.0.1, the MP3 decoder used by Read aloud, under the LGPL.
