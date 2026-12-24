# OpenBill

Open-source, offline-first GST billing and invoicing for Indian MSMEs. Android, Windows,
and Linux from one Kotlin codebase.

[![Latest release](https://img.shields.io/github/v/release/zenithblue-oss/openbill?include_prereleases&label=release)](https://github.com/zenithblue-oss/openbill/releases/latest)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
![Platforms](https://img.shields.io/badge/platforms-Android%20%7C%20Windows%20%7C%20Linux-informational)
![Status](https://img.shields.io/badge/status-stable-green)

> Invoicing, inventory, payments, reports, GST exports, backup, CSV import and the
> CLI work today; the remaining 1.0 gaps are listed in [What's left](#whats-left).

## Download

Latest: [v1.1.0](https://github.com/zenithblue-oss/openbill/releases/latest) (all
files are listed with `SHA256SUMS`).

| Platform | File | Notes |
| --- | --- | --- |
| Android 8.0+ | signed `.apk` | Allow installs from this source, then open the APK |
| Windows | `.exe` installer, `.msi`, portable `.zip` | Unzip the portable build and run `OpenBill.exe` |
| Linux | `.deb`, portable `.tar.gz` | `sudo apt install ./openbill_*.deb`, or extract and run `./OpenBill/bin/OpenBill` |

Builds are unsigned for Windows/Linux and OpenBill is local-first: back up anything you care about.

**Users of the pre-1.0 alpha:** the Android app is now a new package (`com.zenithblue.openbill`), so reinstall it; the old app keeps its own data. Migrate with Backup in the old app, then restore in the new one.

## Coming to F-Droid

An F-Droid listing is being prepared (metadata in `fastlane/` and `docs/fdroid/`).
Once accepted, a badge will appear here: `https://f-droid.org/packages/com.zenithblue.openbill/`.

## Screenshots

<table>
  <tr>
    <td><img src="docs/screenshots/android/invoice-list-light.webp" width="190" alt="Invoice list (light)"></td>
    <td><img src="docs/screenshots/android/invoice-editor-dark.webp" width="190" alt="Invoice editor with totals (dark)"></td>
    <td><img src="docs/screenshots/android/invoice-detail-dark.webp" width="190" alt="Invoice detail with IGST (dark)"></td>
    <td><img src="docs/screenshots/android/pdf-viewer-modern-dark.webp" width="190" alt="PDF viewer, Modern template"></td>
  </tr>
  <tr>
    <td align="center">Invoice list</td><td align="center">Editor and totals</td><td align="center">Invoice detail</td><td align="center">PDF viewer</td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/android/template-gallery-dark.webp" width="190" alt="Template gallery"></td>
    <td><img src="docs/screenshots/android/more-appearance-dark.webp" width="190" alt="Appearance settings (dark)"></td>
    <td><img src="docs/screenshots/android/more-appearance-light.webp" width="190" alt="Appearance settings (light)"></td>
    <td><img src="docs/screenshots/pdf/gst-detailed.png" width="190" alt="GST Detailed invoice PDF"></td>
  </tr>
  <tr>
    <td align="center">Template gallery</td><td align="center">Appearance (dark)</td><td align="center">Appearance (light)</td><td align="center">GST Detailed PDF</td>
  </tr>
</table>

More rendered PDFs: [Simple](docs/screenshots/pdf/simple.png), [Modern](docs/screenshots/pdf/modern.png).

<!-- TODO: desktop screenshots (Windows/Linux) pending; add to docs/screenshots/desktop/ and a table row here. -->

## Features available now

- GST sales invoices with CGST/SGST (intra-state) or IGST (inter-state) picked from place of supply.
- Line discounts (amount or %), GST-inclusive or exclusive rates, automatic round-off.
- Drafts, post (assigns a number), and cancel with an audit trail.
- Parties (customers and suppliers, GSTIN validation, state from GSTIN) and items (goods and services, HSN/SAC, GST rate).
- 12 PDF templates in A4, A5, and 58/80 mm thermal sizes; business logo and signature; UPI QR; copy labels (original/duplicate/triplicate).
- PDF viewer with share, print, and save.
- Material 3 with dynamic color and dark mode; keyboard shortcuts on desktop.
- Offline by design: no account, no ads, no trackers.
- Additional charges (freight, packing, and similar) on invoices, taxed by the GST engine.
- First-run onboarding, which can be reopened later from the app.

## Progress

Method: every row in [docs/01-feature-inventory.md](docs/01-feature-inventory.md) was checked
against the code on 2026-12-23. A feature counts as done only when the whole row works end to
end; partial rows are counted separately. These are the maintainers' estimates, not a test metric.

**1.0 scope: 72% done (98 of 136 P0 features; 35 more partial, 3 not started)** `██████████████░░░░░░`
**Full parity: 61% done (168 of 277 P0+P1+P2 features; 42 more partial, 67 not started)** `████████████░░░░░░░░`

An earlier version of this page said 100% of the 1.0 scope; a code review on 2026-12-23 corrected
it. The open P1 rows need online services (sign-in, GSTIN lookup, e-invoice and e-way bill), or
are app UI translation (invoices already print in Hindi) and gaps in the activity log, desktop app
lock and diagnostics.

| Area | Status | Done |
| --- | --- | --- |
| Billing and vouchers | Invoices, quotations, proforma, challans, sales/purchase orders with partial conversion, recurring invoices, credit/debit notes, purchases, duplicate, recycle bin, restore cancelled, attachments. Open: invoice-level discount, exempt/nil/non-GST lines, number suffix, due date field, line description, discount after tax | 73% (16 / 22 P0) |
| Parties and items | Masters, ledgers, statements, shipping addresses with ship-to GSTIN, party notes and attachments, alternate units, CSV import (one transaction) with opening stock, offline HSN/SAC search, business switcher; P1: item photos, bulk edit, custom fields, credit limit and terms, party groups, special party rates, contact picker and vCard import. Open: MRP and wholesale price entry, SKU field, custom units, restore of removed parties and items | 77% (24 / 31 P0, with inventory) |
| Inventory | Godowns, batches (FEFO picker), serials (batch or serial per item), adjustments, transfers, valuation, labels, low-stock card and report. Open: global threshold and OS notification, QR labels | Counted above |
| Payments and accounting | Payments, allocation, split tender, expenses, accounts, ageing, manual clearing, reminder templates. Open: bank statement import and matching, account deactivation, configurable ageing buckets | 71% (10 / 14 P0) |
| Reports and GST | Registers, books, day summary, statements, stock, low stock, batch expiry, profit, GST/HSN, GSTR-1 JSON, GSTR-2/3B working, Tally XML, multi-report share/email/ZIP, CA pack. Open: sales register filters, stock summary per godown and category | 89% (17 / 19 P0) |
| Printing and output | Templates, party balance, A4/A5/thermal PDF, print, silent print, bulk export/print with OS notification, ESC/POS thermal printing (Bluetooth, print service, serial), share with summary, share as image; P1: Hindi invoice labels, label-printer rolls, SMS/email with UPI payment link. Open: Hindi, QR and logo on direct thermal printing, terms per document type, more print toggles, chosen printer, more OS notifications | 60% (9 / 15 P0) |
| Data and backup | Backup/restore with attachments, password-encrypted backups, app lock (PIN with backoff, biometric on Android, desktop idle lock), daily automatic backups, portable desktop mode, local staff users with roles (owner, manager, cashier, accountant) and a per-user activity log, business erasure, CSV, Tally, GSTR-1; P1: attachment ZIP export, import from other software, notifications inbox, deep links, get-started checklist, modules screen, offline help, diagnostics | 100% (10 / 10 P0) |
| Setup, dashboard, sharing, settings | Business profile, dashboard cards, quick actions, WhatsApp sharing, numbering, year close, audit log. Open: secure storage, backup folder and schedule choice, tax-rate screen, command palette on Android, sales summary ranges, invoice type filters | 48% (12 / 25 P0) |
| POS | Counter billing: scan or search items, Cash sale default, held bills, split tender with change, keyboard shortcuts, tablet layout, thermal receipt | 100% (5 / 5 P1) |
| Desktop apps | Windows and Linux builds run the shared UI | Stable |
| CLI | Direct mode: masters, invoices and PDF, orders, recurring, payments, stock, import/export, attachments, reports, GST, Tally, audit, staff sign-in with roles | C0 complete; C1-C3 work, some commands missing ([docs/11](docs/11-cli.md)) |
| Server | S0 done; S1a done: `openbill-server` (Ktor, SQLite op log per workspace, local accounts and hashed tokens, HTTP sync, built-in or self-signed TLS), JAR, runtime tarball, Docker/Compose with Caddy, systemd and install script ([docs/server-setup.md](docs/server-setup.md)); S1b done: pair devices by QR, link or code, live background sync, device list and revoke, disconnect (Settings > Sync server); S1c done: reconnect to the same workspace keeps numbering and sends kept changes, pictures sync, restore and delete are guarded while synced, copied sign-ins are detected; S1d done: scheduled verified server backups (optionally encrypted), offline restore, and a Download server backup button that gives a normal app backup you can restore as a standalone business | S0-S1 done; S2-S3 planned |

## What's left

Phases are defined in [ROADMAP.md](ROADMAP.md); details in [docs/04-implementation-plan.md](docs/04-implementation-plan.md).

Still open for the 1.0 release: the P0 rows marked Partial or Not started in
[docs/01](docs/01-feature-inventory.md), and (outside the P0 feature count):

- Output: USB thermal printing on Android (Bluetooth works; desktop USB goes through the
  print service or /dev/usb/lp*).
- Release: code signing for Windows and Linux artifacts (only `SHA256SUMS` today).
- CLI: signing its packages. Release tags build an unsigned tar.gz, zip and DEB.
- Optional server after 1.0.

OpenBill is a clean-room project. It is not affiliated with, endorsed by, or derived from
the source code of any commercial billing product. See
[NOTICE](NOTICE) and [docs/06-clean-room-policy.md](docs/06-clean-room-policy.md).

## Why this project exists

Indian small businesses are increasingly dependent on closed billing platforms. When a
vendor changes pricing, removes a feature, loses data, or stops supporting a device,
businesses have little recourse. OpenBill aims to provide a transparent, local-first
alternative:

- Your data stays in an open SQLite database that you can back up and move.
- Core billing and inventory work without a network connection. The only network use is the optional sync server you run yourself.
- No advertising SDKs, contact harvesting, or hidden telemetry.
- Import and export are first-class features, not paid add-ons.
- The tax engine is testable and auditable.
- The same data model works on a phone, a Windows laptop, and a Linux desktop.

This is not a get-rich-quick clone. Correctness, data durability, and print quality matter
more than shipping every competitor feature in the first release.

## Platforms

| Platform | Form factor | Status | Packaging |
| --- | --- | --- | --- |
| Android | Phone and tablet | Stable | APK, AAB |
| Windows | Desktop and laptop | Stable | EXE installer, MSI, portable ZIP (unsigned) |
| Linux | Desktop and laptop | Stable | DEB, portable tar.gz (unsigned) |
| iOS | Phone and tablet | Not planned for 1.0 | - |
| Web | Browser | Not planned; optional later | - |
| [Server](docs/10-server.md) | Self-hosted, optional | S0-S1 done: sync, pairing and server backups work ([setup](docs/server-setup.md)) | JAR, runtime tar.gz (x64, arm64), OCI image, install script from the next release |
| [CLI](docs/11-cli.md) | Terminal, scripting and reports | Direct mode works; some planned commands are missing | tar.gz, zip, DEB from the next release (needs Java 17+; unsigned) |

Windows and Linux are first-class targets, not afterthoughts. The domain, database, tax,
search, reporting, and import/export layers are shared through Kotlin Multiplatform. The
UI is shared with Compose Multiplatform. Platform-specific code is limited to printing,
file pickers, share sheets, secure storage, notifications, and packaging.

The repository is `zenithblue-oss/openbill` (https://github.com/zenithblue-oss/openbill). The project name is **OpenBill**.

## MVP scope

This is the target for 1.0. Not every line is built yet; [docs/01](docs/01-feature-inventory.md)
has the status of each feature.

### Business and master data

- Business profile with GSTIN, state, address, logo, signature, and bank details.
- Multiple firms per installation, with a clear active-firm switch.
- Parties: customers and suppliers, billing and shipping addresses, opening balances,
  GSTIN, and contact details.
- Items: goods and services, SKU, category, unit, HSN/SAC, tax rate, MRP, sale price,
  purchase price, and wholesale price.
- Units, categories, godowns, and payment modes.

### Billing

- GST and non-GST sales invoices.
- Quotations, proforma invoices, credit notes, debit notes, and purchase bills.
- Inclusive and exclusive tax, CGST/SGST/IGST, cess, discounts, additional charges,
  and round-off.
- Configurable invoice numbering and financial year handling.
- A4, A5, and thermal (58 mm / 80 mm) PDF output.
- Share PDF or image through the Android share sheet or the desktop save dialog.
- Duplicate, cancel, and restore invoices with an audit trail.

### Inventory

- Stock ledger derived from vouchers, not silently overwritten quantities.
- Multiple godowns and stock transfer.
- Batch and expiry tracking.
- Serial number / IMEI tracking.
- Stock adjustment with a reason.
- Low-stock alerts.
- Barcode generation and label printing.

### Money

- Payment-in and payment-out vouchers.
- Partial payments and allocation against invoices.
- Expense vouchers with categories.
- Party ledger, outstanding receivables, and payables.
- Cash and multiple bank accounts.
- UPI QR on invoices (static, generated locally).
- Manual bank reconciliation and CSV statement import.

### Reports and compliance

- Sales, purchase, day book, party statement, stock summary, item-wise profit, and
  expense reports.
- GST summary, HSN summary, and GSTR-1 CSV export.
- Financial-year close with opening balances.
- Tally-compatible XML export.
- Full backup and restore in an open, documented archive format.

### Command line

- `openbill` CLI in direct mode on a local database or a backup file: `db`, `backup`,
  masters, invoices, orders, recurring schedules, stock, payments, search, CSV and
  attachment export, reports, GSTR-1, HSN, Tally export, users and audit commands, with
  stable `--json` output and exit codes (milestones C0-C3; missing commands are listed in docs/11). Staff users sign in with their
  PIN, and the app's roles apply.
- Remote mode and server administration follow the optional server, after 1.0.

See [docs/11-cli.md](docs/11-cli.md).

### Search

Search is a first-class workflow, not a filter bolted onto one screen.

- Command palette (Ctrl/Cmd+K) and list search (Ctrl/Cmd+F) on desktop, search icon on Android; search across invoices, parties,
  items, payments, and expenses.
- Invoice search by invoice number, party name, and amount.
- Item search by name, SKU, HSN, and barcode, with stock-state filters.
- Party search by name and phone number.
- Offline HSN/SAC lookup.
- Local full-text index with ranked results and highlighted matches.
- 300 ms debounce, cancellation of stale queries, and paging for large result sets.

The evidence behind these decisions is in
[docs/02-search-analysis.md](docs/02-search-analysis.md).

### Scope of record

MVP means required for 1.0. The authoritative phase-by-phase scope is in
[ROADMAP.md](ROADMAP.md); [docs/01](docs/01-feature-inventory.md) uses P0/P1/P2 priorities
that map to it. Features outside Phases 1-6 of the roadmap are after 1.0.

## Explicit non-goals for the MVP

- Reimplementing a proprietary backend or scraping a competitor service.
- Copying any other product's assets, themes, illustrations, strings, or database schema.
- Payment processing or lending. OpenBill records payments; it does not move money.
- Automated GST portal filing. The MVP exports data in portal-compatible formats.
- e-invoice and e-way bill registration without the user's own credentials and a
  compliant integration.
- AI OCR, WhatsApp Business API messaging, and an online storefront. These are later
  integrations with bring-your-own provider credentials.
- A hosted multi-tenant SaaS in the MVP. The first release is local-first.

## Planned technology stack

| Concern | Choice |
| --- | --- |
| Language | Kotlin |
| UI | Compose Multiplatform (Android and desktop) |
| Architecture | Feature modules, MVVM with unidirectional state |
| Dependency injection | Koin (KMP-friendly); Hilt is Android-only |
| Local database | Room KMP with bundled SQLite, including FTS5 |
| Paging | Paging 3 on Android; shared paging abstraction for desktop |
| Async | Coroutines and Flow |
| Networking | Ktor client; optional sync backend is not part of MVP |
| Server (post-1.0) | Ktor server, SQLite default, PostgreSQL optional |
| CLI | Clikt on the JVM; native image after a spike |
| Serialization | kotlinx.serialization |
| Preferences | DataStore KMP |
| Background work | WorkManager on Android; coroutine scheduler on desktop |
| PDF | Platform renderer behind a shared interface |
| Printing | Android PrintManager; desktop Java printing / CUPS |
| Barcode | ZXing |
| Testing | JUnit, Kotlin test, Turbine, Room in-memory tests, Compose UI tests |
| Build | Gradle with version catalogs, KSP where required |
| CI | GitHub Actions matrix for Android, Linux desktop, Windows desktop |

Versions are pinned in `gradle/libs.versions.toml` (AGP 8.13.2, Kotlin 2.3.10,
Compose Multiplatform 1.11.1). Android 8.0 (API 26) is the minimum; the app compiles
against and targets API 36.

## Repository layout

Gradle project names are flat (`:androidApp`, `:desktopApp`, `:core-model`, ...; see
`settings.gradle.kts`). Modules marked (planned) do not exist yet; feature screens currently
live in `core-ui`.

```text
openbill/
  androidApp/               Android application shell
  desktopApp/               Windows and Linux desktop shell
  core-model/               Domain entities and value objects
  core-tax/                 GST tax and rounding engine
  core-domain/              Use cases and repository ports
  core-database/            Room KMP database, DAOs, migrations, FTS
  core-data/                Room-backed repositories
  core-backup/              Backup archive format, encryption, automatic backups
  core-printing/            PDF layout and thermal (ESC/POS) printing
  core-ui/                  Design system and shared screens
  cli/                      openbill command-line tool (direct mode)
  core-search/              Query parsing, ranking, highlights (planned)
  core-reporting/           Report models and exports (planned)
  core-api-contract/        DTOs and OpenAPI source for API, CLI, sync (planned)
  core-sync/                Operation log, sync client, rules, server core, HTTP transport (S0, S1a)
  platform/                 expect/actual boundaries (planned)
  platform-android/  platform-desktop/  platform-jvm/   (planned)
  server/                   OpenBill Server: Ktor process, accounts, TLS, deploy/ files (S1a)
  feature-*/                onboarding, dashboard, parties, items, inventory,
                            billing, payments, expenses, reports, gst, settings, search, backup (planned)
  docs/
  gradle/
```

A single Gradle build owns all targets. Android and desktop applications share the same
feature screens unless a platform-specific interaction genuinely requires a different UI.

## Documentation

- [Roadmap](ROADMAP.md)
- [Feature inventory](docs/01-feature-inventory.md)
- [Search analysis](docs/02-search-analysis.md)
- [Architecture](docs/03-architecture.md)
- [Implementation plan](docs/04-implementation-plan.md)
- [Test plan](docs/05-test-plan.md)
- [Clean-room policy](docs/06-clean-room-policy.md)
- [Windows and Linux desktop strategy](docs/07-desktop.md)
- [Glossary](docs/08-glossary.md)
- [Tax assumptions](docs/09-tax-assumptions.md)
- [Sync server](docs/10-server.md)
- [CLI](docs/11-cli.md)
- [Design system](docs/12-design-system.md)
- [Brand identity](docs/13-brand.md)
- [Work left for full parity](docs/15-parity-remaining.md)

## Contributing

Contributions are welcome now, including code and specifications. See
[CONTRIBUTING.md](CONTRIBUTING.md) for build and test commands, clean-room rules, and
other ways to help.

Read [docs/06-clean-room-policy.md](docs/06-clean-room-policy.md) before contributing.
Do not submit code, assets, strings, or database schemas copied from a proprietary
application. Do not submit APKs or decompiled output.

## License

Apache License 2.0. See [LICENSE](LICENSE).

OpenBill is an independent project.
