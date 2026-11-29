# Expense Splitter (Android)

A small Jetpack Compose app that adds expenses to a Google Sheet that splits travel expenses.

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

## How rows are written

The tracker tab already contains formulas and unticked checkboxes down to row 102, so the app does not append below the data. Instead it:

- finds the header row by looking for the column called **Paid By**, and maps Category, Payment, Date, Amount (…) and one column per participant by their header text;
- re-reads the tab just before saving and picks the **first row whose Category, Payment, Date, Amount and Paid By cells are all empty**;
- writes only those cells plus the participants' checkboxes (TRUE/FALSE). Formula columns such as *Amount Per Person* are never touched.

The date is written as an ISO date (`2026-11-29`), so the column's own date format controls how it is displayed.

## 1. Google Cloud setup (one time)

1. Create a project at https://console.cloud.google.com and **enable the Google Sheets API**.
2. Configure the **OAuth consent screen**. External + "Testing" mode is fine. Add the Google accounts that will use the app as **test users**.
3. Create an **OAuth client ID** of type **Android**:
   - Package name: the value of `expense.applicationId` (default `com.example.expensesplitter`).
   - SHA-1: the fingerprint of the key that signs the app. For debug builds, run
     `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android`
     or `./gradlew signingReport`.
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

## Notes

- The app only talks to `sheets.googleapis.com` and has no backend of its own; connected sheets and the last-selected one are stored on-device only.
- If two phones save at exactly the same moment, they could pick the same free row. The app re-reads the sheet right before it writes, then reads the row back afterwards. If another expense took the row, it retries on the next free one (up to 3 attempts). This catches the usual collision but can't rule out every timing.
