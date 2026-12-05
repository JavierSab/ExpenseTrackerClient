# Expense Splitter (Android)

A small Jetpack Compose app that adds expenses to a Google Sheet that splits travel expenses.

**Spreadsheet template:** the app is built around the
[Group Expense/Settlement Tracker v2](https://docs.google.com/spreadsheets/d/15dIsmI73BLXvk0NrWxhtQsPFLRadefFj8HI38C4v6Rg/edit)
template by **rmalaysianpf**, which does all the splitting and settlement maths. The
Google Sheet is the app's only backend. Make your own copy of the template
(*File → Make a copy*), fill in the *Setup* tab, and connect that copy in the app. All
credit for the spreadsheet goes to its author.

**Connect a Google Sheet**: paste the link to any Google Sheet. The app checks whether
your Google account currently has edit access to it and shows the status (checking /
edit access granted / view only / not shared / error) for every sheet you've ever
pasted, so you can see what's pending and retry once the owner shares it with you. Pick
any sheet with confirmed edit access to start adding expenses to it; the app remembers
your last pick and opens straight back to it next time, with a "Switch sheet" action in
the top bar to pick a different one.

1. **Amount**: the amount in the sheet's currency (read from `Setup!E2`), who paid, and an optional description and category.
2. **Split with**: a checkbox for each participant from `Setup!A2:A`. Placeholder names such as "Person E" are hidden.
3. **Confirm**: a summary screen. When you confirm, the app writes the row and shows which row number it used.

**Languages:** English, Spanish and Catalan. The app follows the phone's language. On
Android 13+ each person can also pick the app's language on its own (*Settings → Apps →
Expense Splitter → Language*). All texts are in `app/src/main/res/values*/strings.xml`.
When adding a message, add it to all three files with the same key.

## How rows are written

The tracker tab already contains formulas and unticked checkboxes down to row 102, so the app does not append below the data. Instead it:

- finds the header row by looking for the column called **Paid By**, and maps Category, Payment, Date, Amount (…) and one column per participant by their header text;
- re-reads the tab just before saving and picks the **first row whose Category, Payment, Date, Amount and Paid By cells are all empty**;
- writes only those cells plus the participants' checkboxes (TRUE/FALSE). Formula columns such as *Amount Per Person* are never touched.

The date is written as an ISO date (`2026-11-29`), so the column's own date format controls how it is displayed.

### Settlements

Tabs at the top of the screen switch between three flows: **Expense** (the default),
**Settle up** and **Recent**.

**Settle up** records a payment between two people (payor → payee, amount in the sheet's currency). It is written
into the *Settlement Tracker* block of the same tab:

- the block starts at `expense.settlementStartCell` (default `R3`, its first data row);
- its columns are found by the headers in the row just above (**Date**, **Payor**, **Payee**,
  **Amount (…)**), searching from the start column rightwards. In the template that is
  Date = R, Payor = S, Payee = T, Amount = U, and today's date goes in Date.
  Without those headers, Payor/Payee/Amount are the start column and the next two;
- the first row whose settlement cells are all empty is used, with the same
  read-back check as expenses.

### Recent

**Recent** is view-only. It re-reads the tab and lists the last 10 expenses and the last
10 settlements (the lowest filled rows, newest first) exactly as the sheet displays them,
so people can check that what they saved landed correctly. Rows saved from the phone
in the current session are marked *Just added*. After a save, **Check in sheet** opens it.

## 1. Google Cloud setup (one time)

1. Create a project at https://console.cloud.google.com and **enable the Google Sheets API**.
2. Configure the **OAuth consent screen** (Google Auth Platform → Audience) as External. Either:
   - keep it in **Testing** and add every user as a **test user** (their sign-in expires every 7 days), or
   - **Publish** it without verification: anyone can sign in after accepting a one-time "Google hasn't verified this app" warning (up to 100 users). This is what we use for sharing with travel companions.
3. Create an **OAuth client ID** of type **Android**:
   - Package name: the value of `expense.applicationId` (default `com.example.expensesplitter`).
   - SHA-1: the fingerprint of the key that signs the app. Run `./gradlew signingReport` and
     use the `debug` and `release` SHA-1s. Create **one Android client per key** (one for
     debug, one for release), both with the same package name.
   - No client ID needs to go into the code. Google matches the app by its package name and signature.
4. Each user's Google account must have **edit access** to whichever spreadsheet they connect in the app (see below) — the owner shares the sheet with them the normal way, from Google Sheets' own Share dialog.

The app asks for a single scope the first time it starts, showing an account picker and a consent screen:
- `https://www.googleapis.com/auth/spreadsheets` — read and write the sheets the account can access. Access status for each connected sheet is also checked through this scope: reading the title shows view access, and a no-op edit (setting the title to its current value) shows edit access.

## 2. Connect a sheet (at runtime, per user)

Spreadsheets are no longer baked into the app at build time. On first launch (and from
"Switch sheet" at any time after), the app shows a screen to paste a Google Sheets link.
It then checks, and keeps re-checking, whether the signed-in account has edit access —
sheets you don't yet have access to show "Not shared with this account yet" until the
owner shares the file with you and you tap "Recheck access". Once a sheet shows
"Edit access granted" you can select it to start adding expenses; the choice is
remembered on-device for next time.

## 3. Configure at build time

The sheet's internal layout (which tabs and columns to read/write) is still configured
at build time, since it's the same for everyone using this build of the app. Edit
`gradle.properties` or pass `-P` flags:

| Property | Default | Meaning |
|---|---|---|
| `expense.setupTab` | `Setup` | Tab with the participants and the currency |
| `expense.participantsRange` | `A2:A` | Participant names, in the setup tab |
| `expense.currencyCell` | `E2` | Currency code cell, in the setup tab |
| `expense.trackerTab` | `Travel Expense/Settlement Tracker` | Tab that receives the rows |
| `expense.settlementStartCell` | `R3` | First data cell of the Settlement Tracker block |
| `expense.currencyCode` | *(blank = read from the sheet)* | Forces a currency, e.g. `EUR` |
| `expense.excludedNamePattern` | `(?i)^person\s+[a-z0-9]{1,2}$` | Participant names to ignore |
| `expense.applicationId` | `com.example.expensesplitter` | Must match the OAuth client |

The header labels that are used to find columns are in `AppConfig.kt`.

## 4. Build

Open the folder in Android Studio (Ladybug or newer) and run it. Or from the command line:

```bash
gradle wrapper --gradle-version 8.11.1   # once, if you don't use Android Studio
./gradlew assembleDebug
```

Requirements: JDK 17, Android SDK 35, a device with Google Play services (minSdk 26).

### Release build (for sharing)

Release APKs are signed with a private key that **is not in this repo**. Gradle reads
it from `~/.gradle/gradle.properties`:

```properties
expense.release.storeFile=/home/<you>/.android-keys/expense-splitter-release.jks
expense.release.storePassword=...
expense.release.keyAlias=expense-splitter
expense.release.keyPassword=...
```

To create a key on a new machine (only if you've never had one; otherwise restore the backup):

```bash
keytool -genkeypair -keystore ~/.android-keys/expense-splitter-release.jks -storetype PKCS12 \
  -alias expense-splitter -keyalg RSA -keysize 4096 -validity 10000
```

Then build:

```bash
./gradlew assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

Without those properties `assembleRelease` produces an unsigned APK, which can't be installed.

> **Back up the keystore and its passwords** (e.g. in a password manager). Android
> only installs an update that is signed with the same key as the installed app, and the
> Google sign-in is tied to the key's SHA-1. If the key is lost, everyone has to uninstall
> and reinstall, and you have to register a new OAuth client.

## 5. Share with your travel companions

The app is shared as an APK file. There is no Play Store listing.

1. Build `app-release.apk` (above) and send it over WhatsApp/Telegram, or upload it to Google Drive and share the link.
2. On their phone, they open the file and allow **Install unknown apps** for the app they opened it from (once). If Play Protect warns that the app is unrecognised, tap **More details → Install anyway**.
3. Share your copy of the spreadsheet with each person's Google account as **Editor**, and send them its link to paste in the app.
4. For updates, send the new APK; installing it over the old one keeps their connected sheets. This only works if it's signed with the same release key.

## Notes

- The app only talks to `sheets.googleapis.com` and has no backend of its own; connected sheets and the last-selected one are stored on-device only.
- If two phones save at exactly the same moment, they could pick the same free row. The app re-reads the sheet right before it writes, then reads the row back afterwards. If another expense took the row, it retries on the next free one (up to 3 attempts). This catches the usual collision but can't rule out every timing.
