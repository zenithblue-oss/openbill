# Work left for full feature parity

Date: 2026-12-24. This work is planned for later. The current focus is testing and fixing the
features that exist.

[01-feature-inventory.md](01-feature-inventory.md) is the source for the status of every
feature. When a status changes, change it there first, then here. The
[parity tracker](../ROADMAP.md#parity-tracker) in the roadmap shows the same work by feature
group and phase; this file lists it row by row.

Counted from docs/01 on that date, without the 11 rows that are not planned:

| Priority | Done | Partial | Not started | Total |
| --- | --- | --- | --- | --- |
| P0 | 98 | 35 | 3 | 136 |
| P1 | 68 | 6 | 6 | 80 |
| P2 | 2 | 1 | 58 | 61 |
| All | 168 | 42 | 67 | 277 |

**Outside service** marks work that needs a service from someone else. The user brings their own
account or credentials, it is off by default, and the app must work without it. "Schema change"
means a new database version with a migration. Plan for updating all synced devices together.

## Suggested build order

1. The 3 P0 features that are not started:
   - Discount before or after tax, together with the entry of an invoice-level discount.
   - Bank statement import, then matching in bank reconciliation.
   - Secure storage. It must exist before the app keeps any e-invoice credentials.
2. The partial P0 features. Start with those that change tax or totals: exempt and non-GST
   lines, MRP and wholesale prices, numbering, due dates. Plan the schema changes together, to
   keep the number of migrations low.
3. P1: translation and the smaller partial rows first, because they need no outside service.
   Then the credentials screen, e-invoice, e-way bill, and the rows that depend on them.
4. P2 by the workstreams in [Phase 9 of the roadmap](../ROADMAP.md#phase-9---full-parity-and-integrations).

## P0

### Not started (3)

| Feature (docs/01 section) | Today | Missing | Depends on |
| --- | --- | --- | --- |
| Discount before or after tax (5) | Line discounts only, always taken off before tax. | A setting per business: take the invoice discount off before tax (spread over the lines) or after tax. | Invoice-level discount (below). A new setting, so a schema change. The effect on GST needs a check by a CA. |
| Bank statement import (6) | Nothing. | Read a bank's CSV file, choose the columns, keep the statement lines, and suggest matches by rules. | New tables, so a schema change. Bank reconciliation (below) uses the result. |
| Secure storage (12) | The sync token is plain text in the private file `sync.json`. | Keep tokens and credentials in Android Keystore, Windows DPAPI and Linux libsecret, and move the existing token there. | Operating system key stores only. The e-invoice and e-way credentials (P1) need this first. |

### Partial (35)

| Feature (docs/01 section) | Today | Missing | Depends on |
| --- | --- | --- | --- |
| Business creation (1) | Name, address, city, GSTIN with a checksum check, state, financial year. | A business type field. Address and city are required but should be optional. | Business type is a new column, so a schema change. |
| Business logo and signature (1) | An image picker, and images that print on PDFs. | Crop. | None. |
| Sales summary (2) | The dashboard card shows this month. | Today, this week and a custom range on the dashboard. | None. Reports already take any range. |
| Invoice type filters (2) | Chips filter by status. | Filters for GST, non-GST and credit note. | The non-GST filter needs non-GST lines (see Sales invoice). |
| Business switcher (2) | Switching works. | Keep the open screen and its state for each business. | None. |
| Command palette (2) | Ctrl or Cmd+K on desktop. | A way to open it on Android. | None. |
| Delete and restore (3) | A removed party can be restored only with Undo right after removal. | Removed parties in the recycle bin. | Same work as Recycle bin. |
| Item master (4) | Goods and services with category, unit, HSN/SAC and tax rate. | A SKU field in the item form. Today only CSV import and the CLI set it. | None. The column exists. |
| Multiple prices (4) | Sale and purchase price; special rates per party. | Entry of MRP and wholesale price, and their use on bills. There are no price categories either. | None for MRP and wholesale: the columns exist. Price categories are not in the schema. |
| Units (4) | Built-in units, and an alternate unit with conversion. | Custom units. | None. Units are already stored per business; only the entry is missing. GST returns need an official unit code for each. |
| Low-stock alerts (4) | A threshold per item, a dashboard card and the in-app inbox. | A global threshold and an operating system notification. | The global threshold is a new setting, so a schema change. |
| Barcode generation (4) | Code 128 per item. | QR labels, and codes per item variant. | Item variants do not exist; they would need a schema change. |
| Wholesale price (4) | A data field only. | Entry in the item form, and a switch between sale and wholesale price. | Same work as Multiple prices. |
| Sales invoice (5) | GST invoices are complete. | Marking a line exempt, nil-rated or non-GST. Using the business's tax on/off setting, which is stored but has no effect. | Reports already read a tax treatment per line. GSTR-1 and GSTR-3B must be checked with it. |
| Invoice numbering (5) | A series per document type with a yearly reset; the sales invoice prefix can be changed. | A suffix, and a prefix for the other document types. | New settings, so a schema change. The GST limit of 16 characters and the device series of sync apply. |
| Due date and payment terms (5) | The due date comes from the customer's credit days on sales invoices. | Due date and terms fields in the editor, also on purchase bills. Ageing by due date. | The due date column exists; a terms field does not. |
| Invoice-level discount (5) | The tax engine can spread it over the lines. | Entry in the editor, POS and CLI; storage; printing. | Not stored today, so a schema change. Build it together with Discount before or after tax. |
| Item description on line (5) | The name on the line can be edited and prints. | A separate description under the item name. | A new column, so a schema change. |
| Receivables aging (6) | Fixed buckets. | Buckets the user can set. | A new setting. |
| Bank reconciliation (6) | Ledger entries are ticked as cleared by hand. | Matching statement lines to vouchers. | Bank statement import. |
| Multiple bank accounts with deactivation (6) | Several accounts work. | Deactivating an account and keeping its history. | A new column, so a schema change. |
| Sales register (7) | A date filter. | Filters by party, status and type. | None. |
| Stock summary (7) | Per item. | A breakdown by godown and by category. | None. Quantity by godown is already on the item's stock screen. |
| Thermal 58 mm (8) | Direct (ESC/POS) printing over Android Bluetooth and desktop USB or CUPS. The PDF receipt through a printer driver is complete. | In direct printing: Hindi and other non-English text (it prints as "????"), the UPI QR, logo, notes and terms. | Printer code pages differ, so text may have to be sent as an image. Needs real printers to test. |
| Thermal 80 mm (8) | Same as 58 mm. | Same as 58 mm. | Same as 58 mm. |
| Terms and conditions (8) | One plain text per business. | Terms per document type. | New storage, so a schema change. |
| Export notification (8) | Desktop: after bulk PDF export and bulk print. | After backups and other exports, on Android too, with a show-in-folder action. | None. |
| Silent print to default printer (8) | Desktop, always to the default printer. | A chosen printer for normal printing. | None. Direct thermal printing already has the choice. |
| Show bank details, phone, timestamp, alternate unit, discount-on-MRP on document (8) | A bank details switch per business, for all templates, and the code that prints them. Nothing prints, because the bank data cannot be entered; only the sample invoice has it. | Bank name, account number, IFSC and branch fields in the business details. Switches for phone, time, alternate unit and discount on MRP, per template. | Bank fields: none, the columns exist. Discount on MRP needs MRP entry (Multiple prices). New settings. |
| Payment reminder templates (11) | The text can be edited; the default is English. | Default texts in other languages. | Language selection (P1). |
| Invoice numbering settings (12) | The prefix with a fixed sample (`INV-0001`). | A preview of the real next number. | None. |
| Tax rate management (12) | Rates with effective dates are built into the app. | A screen to manage them. | Storage for the user's rates, so a schema change. |
| Backup schedule (12) | A daily copy in the app's own storage; the newest 7 are kept. | Choice of folder and schedule. | On Android, lasting access to a folder the user picks. |
| Data deletion (12) | Export first, then delete one business. | "Delete all data". | None. It must respect the sync guard. |
| Recycle bin (12) | Deleted drafts can be restored. | A preview, and removed parties and items. | None. Parties and items are already soft-deleted. |

## P1

### Not started (6)

| Feature (docs/01 section) | Today | Missing | Depends on |
| --- | --- | --- | --- |
| Phone or email sign-in (1) | Nothing. Local use needs no account. | Sign-in with a one-time code or a social account. | **Outside service** (SMS, email or identity provider). It must stay optional. |
| GSTIN autofill (1) | Offline checks only. | Legal name and address from the GSTIN when a business is created. | **Outside service** (licensed GSTIN lookup, user's own credentials). |
| E-invoice (5) | Nothing. | Make the IRN and signed QR, print them, and cancel. | **Outside service** (government portal or GSP, user's own credentials). Secure storage. New fields, so a schema change. |
| E-way bill (5) | The number and transport details can be typed and print. | Generating and sharing the bill. | **Outside service** (as E-invoice). Secure storage. |
| Sales return e-invoice (5) | Nothing. | E-invoices for credit notes. | **Outside service**. E-invoice. |
| E-invoice and e-way settings (12) | Nothing. | A screen for the user's credentials and a test of the connection. | **Outside service** for the test. Secure storage. |

### Partial (6)

| Feature (docs/01 section) | Today | Missing | Depends on |
| --- | --- | --- | --- |
| Language selection (1) | A device language setting; about 20 main screens use string resources. The settings row is hidden because no translation ships. | The remaining screens, then Hindi and the regional languages. | Translated text and a check by native speakers. |
| GSTIN autofill (3) | State and PAN are read from the GSTIN offline. | Legal name and address. | **Outside service** (same lookup as above). |
| Delivery challan with e-way bill (5) | Transport details and a typed e-way bill number print. | Generating the e-way bill from the challan. | **Outside service**. E-way bill. |
| User activity log (10) | Sign-ins and party, item, voucher and settings changes are logged with the user. | Changes to accounts, godowns, units, categories, recurring schedules and bank clearing. | None. |
| App lock (12) | Biometric on Android; PIN on desktop. | Use of the operating system's keyring on desktop. | Secure storage. |
| Diagnostics export (12) | Versions, device, schema and settings; recent errors from backup and restore. | Recent errors from the other parts of the app, still without business data. | None. |

## P2

### Not started (58)

Some rows in docs/01 describe the same work twice, for example loyalty points, greetings and
WhatsApp campaigns. They are listed as they are counted.

Onboarding and firm setup (section 1):

- **Industry type selection.** Firm picks an industry (retail, pharmacy, restaurant, jewellery, etc.) to tailor defaults. Optional preset bundles of units, tax rates, and fields; never required.
- **Shared product library.** Pick items from a common catalogue. Community-maintained, offline item packs (name, HSN, unit, tax rate) imported from a file or a self-hosted server; no vendor-hosted dataset or upload of user data.

Dashboard and navigation (section 2):

- **Home-screen widgets.** Sales and quick actions. Android only.
- **In-app calculator.** Calculator that can attach to a party or invoice, with optional floating widget. Simple calculator; sound and haptics optional.
- **Business-wide tools.** GST calculator, late-fee calculator. Offline, public-formula calculators.

Parties (section 3):

- **Birthday and appointment reminders.** CRM-lite features. Local notifications only.
- **Shared ledger.** Party sees their own ledger entries through a link; party can hide or re-enable sharing. Needs the server (S); read-only link with expiry.
- **Service reminders.** Per-item service period; reminder to owner and party shortly before due date. Local notifications; party message via share intent.
- **Smart greetings.** Templated festival or birthday messages sent to parties. Share-intent only; no bulk sending service.
- **Loyalty and reward points.** Points earned per paid bill, redeemable on later invoices; redemption cannot exceed balance. Phase 7; per-firm rules.
- **CRM lite.** Follow-up notes and simple customer history beyond the ledger. Notes, tags, next-contact date.

Items and inventory (section 4):

- **Renamable serial label.** Serial field relabelled by the user (model number, part number). Label setting per item.
- **Weighing-scale input.** Read weight from a connected scale for loose goods. Desktop serial or USB; optional.

Billing and vouchers (section 5):

- **TDS and TCS.** Threshold-based. After 1.0.
- **Bulk e-invoice and e-way generation.** Select many invoices and generate in one run. Rate-limited queue with per-document results. **Outside service**; needs E-invoice (P1).
- **E-way expiry alerts.** Notify before an e-way bill expires. Local notification. Needs E-way bill (P1) or a typed expiry date.
- **TDS and TCS on payments.** Pre-defined and custom rates applied when linking payments to invoices. After 1.0; enable per firm.
- **Staff loan and salary advance.** Payments to staff tracked as loan or advance and offset later. Part of payroll.
- **Cash drawer.** Open drawer on sale via printer kick. Desktop and thermal printers.
- **Restaurant table orders.** Table-wise open orders and kitchen slip. Optional module.
- **OCR purchase-bill capture.** Photograph a supplier bill and prefill a purchase draft. Opt-in; local on-device OCR first, optional bring-your-own API key for a cloud model; user must review before posting. **Outside service** only for the optional cloud model.
- **Gallery scan for invoices.** Find bill images in the photo library. Opt-in; the user picks a folder or photos through the system picker (no blanket media permission); on-device recognition; results are suggestions to review.

Payments and accounting (section 6):

- **Cheque tracking.** Post-dated cheques. After 1.0.
- **Bad debt write-off.** Adjustment entry. Audit trail.
- **Other ledger accounts.** User-defined ledgers such as loans given or taken, capital, and other income or expense. Needs the full accounting model; see balance sheet in section 7.
- **Staff payroll postings.** Salary, bonus, advance as expense or loan postings. Phase 7 payroll.
- **AI payment-reminder calls.** Automated voice reminders. Opt-in; bring-your-own telephony or voice provider through a server plugin, user-approved script and schedule, consent and do-not-call list honoured; no vendor-hosted calling. **Outside service** (voice provider).
- **AI-assisted bank reconciliation.** Suggested matches from statement lines. Rule-based suggestions first; manual confirm remains. Needs Bank statement import (P0).

Reports and GST (section 7):

- **Daily balance-sheet snapshot.** Computed on demand, not cached remotely. Needs Balance sheet.
- **Balance sheet.** Requires complete accounting model. Needs Other ledger accounts.
- **Custom report builder.** Not in 1.0.
- **Scheduled report email.** User-provided SMTP or manual export. **Outside service** (user's own SMTP).

Printing, themes, and output (section 8):

- **Barcode on invoice.** Item barcode. Optional.
- **Custom theme editor.** Colors, fonts, layout. Start with built-in themes.
- **A3 paper size.** Large-format output. Template page-size option.
- **Theme gallery.** Downloadable invoice themes. Free community theme packs as files (import from file or a repository); no paid store and no vendor assets.
- **Custom theme creator.** User-defined header, columns, footer. Same as theme editor.
- **PDF password.** Protect shared PDF. Optional.

Data, import, and export (section 9):

- **Competitor file import.** Only if a public format spec exists.
- **Auto online backup.** Replaced by optional encrypted user-owned storage. **Outside service** (user's own storage).
- **Cloud backup.** Optional, encrypted, user-owned storage. **Outside service** (user's own storage).

Collaboration and access (section 10):

- **Approval workflow.** Draft and approve vouchers. After 1.0.
- **Shared ledger portal.** Online view for accountants. Not in 1.0. Needs the OpenBill Server.
- **Staff attendance.** Daily attendance, weekly off, shift hours, leaves, self check-in. Separate module; local or server.
- **Payroll.** Salary calculated from attendance, overtime, advances; payslip sharing. Separate module; optional.
- **Geo-tagged attendance and live location.** Location with check-in. Opt-in per firm and per staff member with explicit consent; location stored only on the firm's own devices or server; check-in only, no continuous tracking.
- **Staff companion app.** Separate app for staff check-in. A staff mode of the Android app, plus the thin web client on the self-hosted server; no separate vendor app.
- **Suspicious-activity alerts.** Notify owner of unusual edits or deletions. Rule-based on audit log.

Growth, marketing, and commerce (section 11):

- **Online catalogue.** Static export first.
- **Hosted storefront.** Self-hosted server module (Phase 9); not core app. Needs the OpenBill Server.
- **UPI and COD on store.** UPI intent or static QR and COD need no gateway; card gateways only through the user's own provider account. **Outside service** only for card payments; needs Hosted storefront.
- **WhatsApp campaigns.** Bring-your-own provider. **Outside service** (messaging provider).
- **Loyalty points.** Phase 7.
- **WhatsApp marketing campaigns with templates.** Bring-your-own provider; no hosted sending. **Outside service** (messaging provider).
- **Catalogue share.** Static export or PDF; no item-count cap.
- **Online store with custom domain.** Self-hosted server module; the user brings the domain and TLS. **Outside service** (domain and hosting); needs Hosted storefront.
- **Smart greeting templates.** See section 3.

Settings, security, and support (section 12):

- **TDS/TCS enable switch.** Per firm.

### Partial (1)

- **Sync between devices** (section 9). Today: posted documents, masters, settings and pictures
  sync through the self-hosted server. Missing: drafts, voucher attachments, and merging of
  changes field by field. Depends on: the OpenBill Server ([10-server.md](10-server.md)).

## Known gaps in existing features

These are faults and limits in features that count as built. They are not part of the parity
counts. Each was found by reading the code or docs or in the tablet tests on 2026-12-24;
a note marks what is not confirmed. The tablet tests of that day are finished. Add new findings as one bullet
under the right heading, and remove a bullet when it is fixed.

### Stock value and accounts

- **Purchase cost per piece is rounded to the paisa.** 3 pieces bought for 100.00 enter stock as 99.99 (`StockMovementDerivation.kt`, `inwardCost`). A fix changes how costs are stored.
- **Item-wise profit and the profit and loss report can differ after negative stock.** When a purchase covers pieces that were already sold, item-wise profit gives them no cost, but the profit and loss report counts the whole purchase.
- **`HALF_EVEN` rounding can be off by one unit on an exact tie.** `Rounding.multiplyDivide` tests only part of the result for odd or even. No screen or command offers this mode; the default `HALF_UP` is not affected.

### Documents, stock and returns

- **Batch, expiry and serial numbers are not printed** on PDFs and receipts.
- **A credit or debit note made from an invoice leaves out freight and other charges.** They must be added by hand under "Additional charges", up to what the invoice still has. The app says so only when all goods are back and an amount is still not credited.
- **Freight billed with "GST as items" on goods with different GST rates cannot be returned alone with the prefilled values.** The form starts with the highest rate, and the return is refused. Workaround: enter one charge per GST rate, for example ₹50 at 5 % and ₹50 at 18 % instead of ₹100.
- **The last of several returns can credit too little.** On an invoice with many lines, the paisa differences of the returns can add up to 0.50 or more. The last return can then end up to about one rupee below the invoice total, never above it.
- **An order closes when all billed quantity is invoiced, even if free units are still open.** Free units that the user took off the last invoice are no longer offered, and there is no hint.
- **Serial numbers keep their old status** when a document is cancelled after serial tracking was turned off for the item.
- **Tally export adds an id to repeated party names.** Of parties with the same name, the oldest keeps it; the others become "Name (xxxxxx)". The names stay the same in every export, but they are hard to read.
- **The home card says "0 drafts open"** although a sales return draft exists.
- **The payment reminder counts the opening balance in the total but does not list it.**
- **System printing on Android starts with the paper size Letter,** not A4.
- **A party statement as CSV does not name the party,** neither in the file name nor inside.
- **The labels "Previous balance" and "Current balance" stay English** on Hindi invoices.
- **Very large amounts in the tax table of a 58 mm receipt** are complete, but the smallest digits are only about 1.1 mm high. They are clear in the PDF; not tried on a real printer.
- **Foreign prices have two decimals.** 2 x 100.00 at a rate of 85.50 becomes 200.07. For very cheap items (below about ₹1) the value can change clearly, and a price below about half a cent becomes 0.00. When setting, changing or clearing the currency moves a line's rupee value by more than 1%, the app names the line with both values before saving. Still open: a very cheap item added after the currency was set can start at 0.00, and small charges that round to 0 are not named.
- **Correcting only the exchange rate keeps the foreign prices.** If the first rate was mistyped, the prices converted with it stay wrong and must be corrected in each line.
- **A daily or weekly recurring schedule is named "... monthly invoice"** by default.
- **Reprints of posted invoices show the party's current details.** A document stores only the party's id, not a copy of the name, address, GSTIN and phone. After a party is edited, a reprint of an earlier invoice shows the new details. Seen on the OnePlus tablet on 2026-12-25; version 1.1.0 does the same.

### GST reports

- **A return with a total of 0.00 but a small taxable value is exported to GSTR-1.** *Not confirmed: whether the portal accepts it.* Returns of free units only are left out and listed as skipped.
- **Exempt sales are reported as nil rated.** Both are stored as 0 %, so GSTR-1 table 8 shows them in the nil-rated column. GSTR-3B 3.1(c) is the same for both.
- **GSTR-3B has no table 5** (exempt, nil-rated and non-GST purchases). It must be filled in by hand.
- **Blocked input tax credit is shown only in GSTR-3B 4(D)(2).** The review expected it in 4(A) and reversed in 4(B)(1); net credit is the same. *Not checked against the current form: ask a CA.*
- **Sales under reverse charge are shown in GSTR-3B 3.1(c).** The [FAQ on the GST portal](https://tutorial.gst.gov.in/userguide/returns/GSTR3B.htm) lists GSTR-1 table 4B under 3.1(a). *No official answer was found on whether only the taxable value counts there or also the tax: decide with an accountant.* The likely change is the taxable value in 3.1(a) without tax.
- **GSTR-1 table 8 can become negative** in a month that has only a credit note for an earlier 0 % sale. *Not confirmed: whether the portal or the offline tool accepts it.*
- **Freight returned alone can have no HSN code in GSTR-1 table 12** if its invoice is from an earlier period; the portal rejects a blank code. In the same period it takes the code of the invoice's main item.
- **The field names of the `nil` section (table 8) come from an unofficial source.** Try a file in the official offline tool before the first upload.
- **Sales at 0 % through an e-commerce operator are in table 8,** which has no field for the operator. Tables 14 and 15 are still missing.
- **GSTR-1 uses the party's current GSTIN, also for earlier months.** After a GSTIN is changed, added or removed, a new export of an earlier month shows the new one, and invoices can move between the B2B and B2C tables (`Gstr1.kt`).
- **Pieces are reported with the unit code NOS** (`Gstr1.uqcOf`). NOS is a valid code. *Not confirmed: the GST unit list may also have its own code PCS.*

### Payments and balances

- **The credit from a return after full payment cannot be allocated to another invoice.** Example: invoice A of ₹1,000 is paid, ₹400 is returned, and a new invoice B is for ₹400. The party balance is right at ₹0, but B still shows ₹400 due and its UPI link asks for ₹400. A real fix needs allocation of credit notes.
- **An unpaid invoice with a return shows too little due if the customer is also refunded in cash.** The invoice takes off the return but does not know about the refund. The party total is right.
- **The payment detail screen does not refresh its open invoices when a return arrives by sync.** Allocating too much is refused when saving.

### Data safety

- **Copies made before a restore pile up.** Each `restore-safety-...` folder is kept and the app has no way to delete it. On Android the user cannot reach the folder.
- **Automatic backups dated in the future keep their places** among the newest 7, so fewer real daily backups are kept. This happens after the device clock was wrong.
- **Close this gap first: an open invoice or POS bill is lost when Android ends the app's process.** The editor keeps its state in memory only. Seen on the tablet on 2026-12-24. It happens, for example, about a minute after leaving the scanner when the camera was allowed "Only this time", or in the background when memory is low.
  - Proposed design, not built: one private snapshot file in the app's no-backup folder. The open editor writes it in `MainActivity.onStop`. The POS and the invoice editor share `InvoiceEditorModel`, so one solution covers both.
  - On start, the snapshot is loaded over the normal load. It is deleted after restoring, when the app returns to the foreground, and when the business, user or screen differs.
  - The snapshot does not touch the database or sync, takes no invoice number and posts nothing.
  - Rejected: automatic drafts or held bills (they fill the activity log, sync, reserve order quantities and leave leftovers), Android's saved instance state (size limit, protection of the data), and a new table (needs a migration).
  - Size estimate: about 170 lines plus tests.

### Numbering and sync

- **A changed invoice prefix reaches the other synced devices only in the next financial year.** The number counters are kept per device. Numbers do not repeat, because each device has its own series.
- **A number can repeat across years.** If the prefix is changed and then the first invoice of an already ended year is posted, that year starts at 1 with the new prefix. The running year can already have that number.
- **Update all synced devices together.** Version 1.1.0 does not know the newer sync rules ([10-server.md](10-server.md), section 6.5).
- **Only one synced device creates recurring invoices, but the CLI can break this rule.** `openbill recurring run` on another device is not limited.
- **An import over 10 MB is refused by sync.** An import is one transaction and is sent whole; the server's default limit for a request is 10 MB (`limits.max_request_mb`). *Found in code; not run.*
- **Two offline devices can together return more than was invoiced.** Each device checks only the returns it knows. Both returns stand after the sync, and the user must cancel one.
- **A change refused by the server is hard to identify.** It is shown only as, for example, "payment allocations SMYZZXDY: allocation.add", without the receipt or the invoice.
- **Two devices with the same name cannot be told apart in the text about recurring invoices,** because it does not show their series.
- **"Last seen" of a device can lag** a few minutes.
- **Android gives no hint when the device blocks network access for the app.** It shows only "Server unreachable: socket failed: ECONNREFUSED (Connection refused)".
- **Not tested yet:** sync on Android, two real devices, https with a certificate, pictures, automatic creation of a due recurring invoice on a synced device, and connecting again after removal.

### Permissions, app lock and activity log

- **Purchases are hidden from cashiers in the app, not in the CLI.** No CLI command checks the permission to view purchases.
- **A cashier can remove a file from a posted sales invoice,** because attaching and removing use the same right.
- **A cashier can still record a transfer between cash and bank accounts,** of any amount. Payments out and expenses are for owners and managers only.
- **The audit log as CSV has only internal ids and UTC times.** The list in the app shows the document and the local time.
- **On the Lenovo TB336FU, screenshots stayed black after the app lock was turned off** until the app was left and opened again. Not seen on the OnePlus Pad 2.
- **The diagnostics text contains full internal file paths** of a failed restore. It contains no names or amounts.

### Project

- **The automatic tests on GitHub leave out part of the tests.** `ci.yml` runs `./gradlew test`. In the multiplatform modules this runs the Android unit tests, which include `commonTest` but not `desktopTest`. `core-database`, `core-data` and `core-sync` have only `desktopTest`, and `core-ui` has a part of its tests there. Suggested change: `./gradlew --console=plain test desktopTest`. Confirmed in the CI log of commit 6583c26: it has no `desktopTest` task, and `core-database`, `core-data` and `core-sync` report `NO-SOURCE` (205 tests). *The suggested command is not yet tested on GitHub.*

## Not tested on a device yet

For the later work. These parts are built, but the tablet tests did not cover them:

- Sync on Android (more under "Numbering and sync" above).
- Bluetooth printing and real receipt printers.
- Label sheets, and reading a real barcode with the camera.
- Sharing an invoice by WhatsApp and SMS.
- The automatic backup schedule.
- The separate audit log report, and very large exports.
- HSN search, item images and item categories.
- Custom field values on a document, and long names.
- Quick actions.
- Whether a switched-off notification category stays silent.
