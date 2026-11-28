# Translating Stock Widget

All user-visible text lives in `app/src/main/res/values/strings.xml`. Widget preview samples and
the source URL are marked `translatable="false"`; provider names such as `Yahoo Finance` must stay
in English even inside an otherwise translated sentence.

## Add a language

1. Copy `app/src/main/res/values/strings.xml` to `app/src/main/res/values-<code>/strings.xml`.
   Use a BCP 47 code: `de`, `fr`, `pt-BR`, `zh-TW`, `es-rUS`.
2. Translate the values, not the `name` attributes, placeholders or XML tags.
3. Delete entries you have not translated; Android falls back to English per string.
4. Keep placeholders exactly: `%1$s`, `%2$s`, `%1$d`, `%%`. Reorder them if the grammar needs it.
5. Keep `plurals` items (`one`, `other`, …) and follow your language's plural rules.
6. Escape apostrophes as `\'` inside double-quoted strings, as the English file does.

## Please do not translate

- `translatable="false"` entries: the source URL, sample widget previews (`widget_sample_*`).
- Ticker symbols, `Yahoo Finance` (keep it untranslated in every sentence), `ETF` and product names.
- The JSON keys in `core/` — those are data, not UI.

## Quality rules

- No machine translation: have a native or fluent speaker review before a release.
- Keep labels short; store lists, headers and widget cells cannot grow much.
- Check the app at font scale 1.3 and on a small phone (see `docs/ACCESSIBILITY.md`).
- Numbers, dates and currencies follow the device locale automatically via `core/Fmt.kt`; do not
  hard-code separators in translated text.

## Store listing text (optional)

`fastlane/metadata/android/en-US/` holds the store listing. To translate it, add
`fastlane/metadata/android/<code>/` with `title.txt`, `short_description.txt` and
`full_description.txt`. F-Droid and IzzyOnDroid pick these folders up as-is.

## Testing

Run the JVM tests (`./gradlew testDebugUnitTest`); `LicensesTest` also checks that every string
referenced by the licenses/about screens exists in `values/strings.xml`. Build once with the new
folder to let Android lint catch unknown or malformed resources.
