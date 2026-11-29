# Expense Splitter (Android)

A small Jetpack Compose app that adds expenses to a Google Sheet that splits travel expenses.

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
4. Each user's Google account must have **edit access** to the spreadsheet.

The app asks for the `https://www.googleapis.com/auth/spreadsheets` scope the first time it starts. Google then shows an account picker and a consent screen.

## 2. Configure at build time

Edit `gradle.properties` or pass `-P` flags:

| Property | Default | Meaning |
|---|---|---|
| `expense.sheetUrl` | the "Yenes" sheet | Full sheet URL or bare spreadsheet ID |
| `expense.setupTab` | `Setup` | Tab with the participants and the currency |
| `expense.participantsRange` | `A2:A` | Participant names, in the setup tab |
| `expense.currencyCell` | `E2` | Currency code cell, in the setup tab |
| `expense.trackerTab` | `Travel Expense/Settlement Tracker` | Tab that receives the rows |
| `expense.currencyCode` | *(blank = read from the sheet)* | Forces a currency, e.g. `EUR` |
| `expense.excludedNamePattern` | `(?i)^person\s+[a-z0-9]{1,2}$` | Participant names to ignore |
| `expense.applicationId` | `com.example.expensesplitter` | Must match the OAuth client |

The header labels that are used to find columns are in `AppConfig.kt`.

## 3. Build

Open the folder in Android Studio (Ladybug or newer) and run it. Or from the command line:

```bash
gradle wrapper --gradle-version 8.11.1   # once, if you don't use Android Studio
./gradlew assembleDebug -Pexpense.sheetUrl="https://docs.google.com/spreadsheets/d/<ID>/edit"
```

Requirements: JDK 17, Android SDK 35, a device with Google Play services (minSdk 26).

## Notes

- The app only talks to `sheets.googleapis.com` and has no backend.
- If two phones save at exactly the same moment, they could pick the same free row. The app re-reads the sheet right before it writes, so this window is very small.
