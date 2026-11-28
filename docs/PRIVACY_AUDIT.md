# Privacy audit

Paths below are relative to `app/src/main/java/io/github/sebytzr16/stockwidget/`.

| Call site | Data sent |
| --- | --- |
| `core/YahooClient.kt:42–45` | Chart GET with URL-encoded symbol, range, interval and extended-hours flag. Includes quote requests and FX currency-pair symbols. |
| `core/YahooClient.kt:47–48` | Search GET with the user's URL-encoded search text and fixed quote/news/list counts. |
| `core/YahooClient.kt:50–51` | News GET with the URL-encoded viewed symbol and fixed quote/news/list counts. |
| `core/YahooClient.kt:54–55` | Screener GET with a predefined screener ID, count and region. |
| `core/YahooClient.kt:58` | Trending GET with region. |
| `core/YahooClient.kt:85–86,118–129,136` | The app's HTTP transport targets Yahoo Finance query1/query2. GETs carry a static User-Agent and Accept header. Yahoo sees the source IP. |
| `ui/detail/DetailScreen.kt:516` | Android ACTION_VIEW hands the selected article URL to a browser. |
| `ui/settings/SettingsScreen.kt:371` | Android ACTION_VIEW hands the selected source, license or privacy-policy URL to a browser. |

- `data/Repository.kt:392–396,453,469–474` and `core/provider/YahooProvider.kt:17,26,38` show data flow to quote/history calls. Portfolio and alert symbols and FX pairs can reveal interests. Quantities, cost basis, balances, ledger rows, notes and alert thresholds stay out of requests.
- The app source and dependencies contain no analytics or crash-reporting integration. The app source contains no logging call sites for financial values or passphrases.
- The manifest enables Android backup. Both XML rules allowlist only `data/user.json` and `data/ledger.json` for the applicable Android backup paths. Market caches, safety copies, corrupt files, migration backups and restore staging fall outside the allowlists.
- Android 12 and later (API 31+) permit cloud backup of those files only when the backup transport supports client-side encryption. The device-to-device transfer allowlist applies separately. Android 11 and earlier still include both files to preserve system backup and transfer on those devices. The legacy app rule leaves cloud encryption to Android and its backup transport. [Android Auto Backup](https://developer.android.com/identity/data/autobackup)
- Manual backup uses the Android document picker and the selected provider. Files contain holdings and transactions and can optionally be protected by a passphrase. Manual encryption protects only the exported file. Android backup uses the separate rules above.
- Android 9 to 11 legacy rules mark both includes with `requireFlags="clientSideEncryption"`, so cloud backup of those files needs a transport with client-side encryption. Residual risk: Android 8 (API 26) does not honour `requireFlags` and treats the includes as unconditional, so its system backup may store both files without that guarantee. The app's minimum supported version keeps that case possible; the user can turn off Android backup for the app.
- Device-to-device transfer (`data_extraction_rules.xml`, Android 12+) copies the two files unencrypted over the direct cable or wireless link between the user's own devices. This is acceptable because the transfer happens during setup of a device the user controls, the data never goes to a cloud service, and Android applies its own transport protection. Only the two allowlisted files are copied.
- Restore memory and size: a restore holds several parsed trees of the backup, so the accepted size is capped at 8 MiB per file and the restore screen maps an out-of-memory error to the size error.
- Restore and widgets: a replace restore keeps the local configuration of widget ids that are currently live in AppWidgetManager; the backup's configs stay detached. The preview shows how many live widgets keep their local config.
- Passphrase handling: the backup passphrase length check scans the characters without trimming into a new String and the submitted passphrase is copied to a `CharArray` that is cleared after use. The Compose `TextFieldState` behind the secure text field is String-backed, so the text typed in the dialog can remain in memory until garbage collection; the field is cleared when the dialog closes.
- Restore housekeeping: recovery removes orphan staging and rollback files and keeps only the three newest pre-restore safety copies, so old copies of financial data do not accumulate.
