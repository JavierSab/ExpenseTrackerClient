# Expense Tracker Client

An Android app for logging shared travel expenses straight into a Google Sheet. The
spreadsheet does all the splitting and settlement maths; the app just makes adding an
expense from your phone quick: enter the amount, pick who paid and who it's split with,
confirm.

<!-- Screenshots: add images of the Amount → Split with → Confirm screens here. -->

## How it works

- Each group makes its own copy of the
  [Group Expense/Settlement Tracker v2](https://docs.google.com/spreadsheets/d/15dIsmI73BLXvk0NrWxhtQsPFLRadefFj8HI38C4v6Rg/edit)
  template and shares it with everyone as **Editor**.
- Each person signs in with their Google account and pastes the sheet's link into the app.
  The app asks only for Google Sheets access.
- Expenses are written into the first free row of the tracker tab, leaving the sheet's
  formulas untouched.
- There is no server. The app talks only to the Google Sheets API, and the list of
  connected sheets is stored on the phone.
- Available in English, Spanish and Catalan.

## Repository layout

| Folder | Contents |
|---|---|
| [`ExpenseSplitter/`](ExpenseSplitter/) | The Android app (Kotlin, Jetpack Compose). See its [README](ExpenseSplitter/README.md) for setup, build and distribution. |

## Quick start

1. Make a copy of the spreadsheet template (*File → Make a copy*) and fill in the *Setup* tab.
2. Set up a Google Cloud project with the Sheets API and an Android OAuth client
   ([details](ExpenseSplitter/README.md#1-google-cloud-setup-one-time)).
3. Build the app ([details](ExpenseSplitter/README.md#4-build)) and install the APK on each phone.
4. Share the sheet with each person's Google account and send them the link to paste in the app.

## Status

A personal project, shared as an APK rather than through the Play Store. The Google OAuth
app is unverified, so users see a one-time "Google hasn't verified this app" warning, and
Google limits it to 100 users.

## Credits

The spreadsheet template is by **rmalaysianpf**. All credit for the splitting and
settlement logic goes to its author.

## License

[Apache License 2.0](LICENSE).
