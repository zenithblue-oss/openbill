# Changelog

All notable changes to OpenBill. Versions follow the git tags; release notes live in
[docs/releases](docs/releases).

## Unreleased

New features:

- Items: SKU, MRP and wholesale price in the item form. MRP and wholesale price are stored, but not
  yet used on bills.
- Units: add your own units. A short name that is an official GST unit code is used in GSTR-1. Others
  are reported as OTH.
- Recycle bin: removed parties and items are listed too, with a preview. An item is not restored while
  another item uses its barcode or SKU.
- Logo and signature: crop the picture after choosing it, or use the whole image. Photos taken with a
  turned phone are upright.
- Direct thermal printing can print the full receipt as a picture, with Hindi, logo, UPI QR, notes and
  terms. The switch is in the printer dialog and is off by default. Not every printer can do it.
- Desktop: printing without a dialog can use a chosen printer.
- A notification after exports and backups, with a way to show the file in its folder (desktop, and
  Android 8 to 12).
- An invoice or POS bill you have not saved yet is no longer lost when Android closes OpenBill in the
  background. It is there again when you return to the app, and only for the same user and business.
- The sales card on the invoice list shows today, this week, this month or a range you choose.
  Cashiers see this month only.
- The invoice list can show only GST invoices or only credit notes.
- The sales register can be filtered by party, status and type, and its CSV, JSON and PDF exports
  contain the same filtered rows.
- Business details show the real number your next invoice will get, also while you change the prefix.

Improvements:

- The diagnostics export lists the last 50 errors from all main parts of the app: only time, place,
  error code and error type.
- Activity log: changes to accounts, godowns, units, categories and recurring schedules, and bank
  clearing, are now logged with the user. Entries show the name of the record.

Fixes:

- A return of freight alone no longer prints "Items 0 / Total qty" or a doubled line in text receipts.

## 1.1.1 - 2026-12-25

Please check after the update:

- Foreign-currency invoices made with an earlier version. An item entered before the currency was
  chosen kept its number, so ₹1,000 became USD 1,000. The update does not change these invoices.
- GST returns with sales at 0 % made with an earlier version. These sales were counted with the
  taxable sales. They are now in GSTR-1 table 8 and GSTR-3B 3.1(c).
- Stock value and profit. They can change, also for past periods, because the average cost is no
  longer rounded and is right after negative stock. A blank opening cost now means the purchase
  price, not zero.
- Synced devices: update all of them together, and the server too. Version 1.1.0 does not know the
  new sync rules.

Staff users:

- Cashiers can take back only what is on the invoice, at its prices and for the same customer. A
  custom line, another charge or a return without an invoice needs a manager or the owner.
- Only the owner and managers can record payments out and expenses. Cashiers still take payments in.
- Cashiers no longer see purchase documents or cost prices in the app, and cannot change free
  quantity, GST rate or opening balances. Read-only users cannot add or remove attachments.

Server and sync (optional):

- Only one synced device creates recurring invoices. Choose it in More > Sync server.
- A large import, a new financial year or the same name on two devices no longer stops sync. The
  server still refuses a single import over 10 MB by default.

Improvements:

- Returns: no more than what is left on the invoice or bill, in quantity and amount. The discount
  follows the quantity, and part returns add up to the invoice total, in rare cases to about one
  rupee less. Freight left after all goods came back can be returned alone.
- Returns can no longer be duplicated or made for a cancelled invoice. Cancel a posted return before
  its invoice.
- Foreign currency on export invoices: prices already entered are converted at the exchange rate. A
  notice appears when rounding changes a line by more than 1%.
- The balance due takes off returns, also in the UPI QR, reminders and payments. A payment for an
  invoice that was cancelled later can be used for another invoice.
- A purchase can correct a batch's expiry date. An item with stock entries keeps its unit, and batch
  or serial tracking cannot be turned on while some of its stock has no batch or serial number.
- Parties export to CSV with opening balance and credit days. Importing them again skips saved ones.
- More forms ask "Discard changes?", and the activity log names each document.

Fixes:

- Amounts in PDF tables are no longer cut off. Sharing as an image includes every page. Credit and
  debit notes print the original invoice number.
- GSTR-1: correct SEZ codes, one number range per prefix, an HSN code for charges without one, and
  no empty rows for lines discounted to zero. Removed parties and items stay in reports.
- Tally: parties with the same name get separate ledgers.
- A cancellation is booked on the local date, and that day must not be locked.
- Billing an order in parts keeps the free units that are still open.
- A changed invoice prefix applies at once, not from next year. Ended years keep theirs.
- POS bills held on an earlier day get the date of the sale.
- The alternate unit button on an invoice line converts the quantity only once.
- CSV import: GSTINs are checked fully, inch marks (") no longer join rows, and opening stock 0 is
  accepted.
- A restore that was cut short is repaired at the next start. A failed restore is reported on
  Android, and a damaged backup file is refused with a plain message.
- The app lock keeps open forms, stops the scanner's camera, and blocks or allows screenshots as
  soon as you switch it.
- Saving while another save runs no longer hangs, and zooming a long receipt no longer crashes.

Docs:

- Privacy policy updated (effective 2026-12-23): it now names the unencrypted daily backups in the
  app's own storage, item photos and the desktop update check. Only its text changed.

## 1.1.0 - 2026-11-29

Big feature release: staff users, point of sale, orders, reports, a full command-line client and
the optional OpenBill Server for syncing and backing up your devices. Database schema version 20;
the app migrates your data on first start (an automatic backup is made first).

New features:

- Staff users: local users with PINs and roles (owner, manager, cashier). Roles are enforced
  everywhere, the activity log shows who did what, and reports can be filtered by user.
- Point of sale: a counter billing screen with held bills, split payments (cash, UPI, card),
  keyboard shortcuts, stock on hand and a receipt.
- Sales and purchase orders (with short-close), quotations and challans, and recurring invoices
  with per-schedule copy from the original or the latest invoice.
- Foreign-currency export and SEZ invoices with rupee GST, ledger and returns; exchange gain or
  loss settlement; party default currency; settlement discount on payments.
- Reports: day summary, GSTR-2 working, batch expiry and a CA pack; share or email several
  reports at once or as a ZIP.
- Parties: credit limit and terms (warn or block), party groups, special rates, offline GSTIN
  and PAN checks, vCard and Android contact import.
- Items: photos, categories, bulk edit, custom fields, reorder quantity, near-expiry card, and
  opening stock, godown, batch and expiry columns in CSV import. Imports also map column names
  from other billing software and spreadsheets.
- Invoices: reverse charge, transport, e-way bill, PO, free quantity and extra document details,
  all printed on the PDF. Price-change prompt and filing warnings.
- Send invoices by SMS or email with the PDF, amount due and a UPI payment link.
- Hindi invoice labels with an embedded Devanagari font, and label-printer roll sizes.
- Getting-started checklist, notifications inbox (low stock, near expiry, overdue, backups,
  recurring) and openbill:// deep links.
- Modules screen to hide POS, quotations, orders and recurring invoices per business.
- Offline help centre, contact support link and a diagnostics export you can preview first.
- Export all attachments of a business as one ZIP with an index.

Server and sync (optional):

- OpenBill Server: your own sync and backup hub on a local or hosted address. Run it from a JAR,
  a tarball with its own runtime, Docker and Compose with Caddy, or the install script.
- Settings > Sync server: connect by link, QR code, or URL and code; add another device; device
  list with revoke; status and refused-change review; disconnect.
- Devices work offline and sync in the background. Each device has its own invoice number series.
  Reconnecting resumes where you left off; pictures sync too.
- Restore and delete are guarded while a business is synced, so one device cannot wipe the others.
- Scheduled, verified server backups with offline restore. Download the server's backup in the
  app and restore it as a standalone business, or export it for standalone use.
- Security: one-time pairing codes, rotating device tokens with reuse detection, pinned TLS and
  throttling of wrong codes. Expired rows are swept daily. See docs/server-setup.md.

Command line (openbill):

- Sign in as a user (PIN from stdin, environment or a hidden prompt; never on the command line).
  Users list, add, role and deactivate sit behind the owner PIN.
- New commands: search, orders, recurring, held bills, payments with discount and exchange
  settlement, party and item updates, price lists, categories, restore and recycle bin, database
  and backup inspection, and attachment export.
- Release packages: Linux tar.gz, Windows zip and a .deb (unsigned).

Improvements:

- One app version for Android, desktop and the CLI.
- PINs can be 4 to 8 digits; owners can let managers change business settings.
- Attachment ZIPs are streamed one file at a time, so there is no size limit, and failed writes
  leave no partial file. Folder names are the same in the app and the CLI.
- Invoice numbers are checked against the 16-character GST limit.
- Debug builds of the Android app install beside the release app.
- Optional dates can be cleared with an accessible clear button.

Fixes:

- Devanagari text in PDFs now renders correctly on desktop (for example the reph and i-matra).
- Settlement discount no longer crashes on a fully allocated invoice.
- POS bill and payments are saved together; POS moved under the sales menu.
- Overdue outstanding is measured as of today or the period end, whichever is earlier.
- Party statement closing balance label, and rupee grouping in several error messages.
- Recurring schedules never rewind their counters when a stale copy is saved.
- Removed an unused background service on Android.
- A device whose data was replaced no longer deletes pictures for everyone.

Docs:

- Server setup guide, backup and restore how-to, privacy policy mention of the optional server,
  CLI guide for every new command, and updated feature inventory and roadmap.

## 1.0.1 - 2026-10-27

Update notice and What's new; see [docs/releases/v1.0.1.md](docs/releases/v1.0.1.md).

- Update notice (desktop): once a day OpenBill asks GitHub for the latest release number and shows
  a dismissible banner when a newer version exists. Nothing is downloaded or installed. Turn it
  off under More > About > Check for updates. Android has no network permission, so it never
  checks and hides the setting.
- What's new: after an update, the changes for the running version are shown once. Reopen them
  any time from More > About > What's new. Fresh installs do not show it.

## 1.0.0 - 2026-10-27

First stable release. Scale work on top of 0.3.0-alpha; see
[docs/releases/v1.0.0.md](docs/releases/v1.0.0.md) and [docs/14-performance.md](docs/14-performance.md).

- Scale: tested at 1M sales invoices. Paged lists, scale indexes (schema v10), a covering index
  for the stock costing walk (schema v11).
- Reports: sales/purchase registers and Tally XML are streamed, outstanding/ageing is computed
  in SQL; every report runs under a 512 MB heap. On-screen registers are paged.
- Progress overlay for long reports, exports, backup, import and start-up; reports and exports
  can be cancelled. Counts use Indian grouping.
- Upgrading from schema 10 or earlier makes an automatic backup first, which dominates the
  migration time on very large books.
- Fix: ship-to GSTIN in one-line ship-to rows on PDFs.
- Fix: desktop restore no longer leaves the app running on a closed database.
- CLI: hidden `openbill dev` commands to generate scale fixtures.
- Database schema version 11.

## 0.3.0-alpha - 2026-10-27

New package id `com.zenithblue.openbill`: back up in the old app, install this, restore. See
[docs/releases/v0.3.0-alpha.md](docs/releases/v0.3.0-alpha.md).

All 136 P0 features of the 1.0 scope are in ([ROADMAP.md](ROADMAP.md)).

- Parties: several shipping addresses per party, each with its own ship-to GSTIN (printed in
  the Ship to block); editable party notes; attachments on parties.
- Items: optional alternate unit with conversion (enter bill quantities in it, stock stays in
  the primary unit); an item tracks batches or serial numbers, not both.
- Reports: low-stock report (app and `openbill report low-stock`).
- Security: app lock (PIN, biometric on Android) with persisted exponential backoff on wrong
  PINs; desktop can lock again when idle or minimised (setting). Password-encrypted backups.
- Data: erasing a business deletes its rows, audit log, attachment files, logo and signature.
- Printing: ESC/POS thermal receipts over Bluetooth, print services and serial ports, with an
  optional serial baud rate (Linux, via `stty`); silent print; OS notification after bulk
  export or print.
- GST: place of supply follows the default ship-to state; can still be set by hand.
- Fix: reopened draft lines offer the alternate-unit conversion.
- Database schema version 9 (migrates from every earlier version).

## 0.2.0-alpha - 2026-10-26

Inventory (batches, serials, godowns, transfers, valuation, labels, scanning), all document
types, money vouchers and reconciliation, reports and GST (GSTR-1 JSON, GSTR-3B, HSN, Tally
XML, books lock, audit log), CSV import, verified backups with daily automatic copies, several
businesses, desktop command palette and portable mode, and the `openbill` CLI. See
[docs/releases/v0.2.0-alpha.md](docs/releases/v0.2.0-alpha.md).

## 0.1.3-alpha - 2026-10-23

Branding on the setup screens, sharper PDF zoom, centred navigation rail.

## 0.1.2-alpha - 2026-10-23

Animated onboarding and the Material 3 navigation rail.

## 0.1.1-alpha - 2026-10-22

Invoice PDF templates, business logo and the PDF viewer; desktop packages for x64 and arm64.

## 0.1.0-alpha - 2026-10-22

First alpha: GST tax engine, money and rounding primitives, Room database with migrations,
voucher posting and cancellation, stock derivation, payments and party ledger, audit guards
and recycle bin, and the billing UI on Android and desktop.
