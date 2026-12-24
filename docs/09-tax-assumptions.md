# Tax Assumptions (1.0)

Status: E1.7, implemented 1.0 tax engine. This document records what the code does, the
assumptions behind it, and what it deliberately does not do, for accountants, reviewers,
and maintainers.

This is not tax advice, a legal opinion, or an official determination of liability.
The engine supports more than the app offers. Not reachable yet from the app, the POS or the
CLI: an invoice-level discount, a cess rate, exempt, nil-rated and non-GST lines (only
non-taxable charges), and the choice of charge policy (section 7.1). An invoice discount after
tax does not exist.

Examples use illustrative rates. A valid GSTIN checksum does not prove that a registration
exists or is active.

## 1. Scope

Scope is India, INR (paise), and regular GST dealers only. The engine computes
document-level taxable value, GST components, cess, discount allocation, additional
charges (freight, packing, insurance, and similar), round-off, and grand total for invoice
lines. It does not do accounting, ITC, or returns filing; its output is an input to those
activities, not the activities themselves. It is not tax advice or an official
determination.

## 2. Implemented modules and locations

Sources: `core-model/src/commonMain/kotlin/app/openbill/core/model/` and
`core-tax/src/commonMain/kotlin/app/openbill/core/tax/`. Both are pure Kotlin with no
database, Android, or desktop dependency.

- `core-model`: `Money` (paise), `Rate` (hundredths of a basis point), `Rounding`
  (integer divide/multiply-divide), `LargestRemainder` (whole-paise allocation).
- `core-tax`: `GstCalculator` (line tax), `InvoiceTaxCalculator` (discounts, additional
  charges, round-off, and the HSN/rate summary), `ChargeTaxInput`/`ChargeTaxBasis`/
  `PrincipalRatePolicy` (charges), `Gstin`, `IndianState`,
  `TaxRateSchedule`/`GstRateSchedules` (versioned rates).

## 3. Money and precision

`Money` stores a signed 64-bit count of paise, so INR 19.99 is `1999`; `Money.parse`
accepts at most two fractional digits. `Rate` stores hundredths of a basis point, where
one basis point is 0.01 percentage point. For example, 0.25% is 2,500 units and 18% is
180,000; 100% is 1,000,000. Rates are non-negative. Money and rates are never binary
floating point, calculations use checked integer arithmetic, and allocation uses whole
paise, never a fraction of a paisa.

## 4. Rounding

Rounding is per tax component, not once for combined tax. CGST and SGST are each rounded
to paise, as are IGST and cess. There is no line-level rounding to rupees: taxable value,
tax, and line total remain in paise.

`HALF_UP` is OpenBill's default policy and rounds a tie away from zero. `HALF_EVEN` is
selectable and rounds a tie to the even result. The calculator API takes the mode
explicitly, so every caller must pass its configured policy.

Invoice round-off is separate. When `roundToRupee` is true (the default on
`InvoiceTaxInput`), the pre-round total is rounded to the nearest rupee using the same
mode. `roundOff` is the rounded total minus the unrounded total; it may be zero, positive,
or negative. When false, `roundOff` is zero and the grand total keeps paise precision.

| Case | Before rounding | Mode | Round-off | Grand total |
| --- | --- | --- | --- | --- |
| No tax, INR 100.24 | 100.24 | `HALF_UP` | -0.24 | 100.00 |
| No tax, INR 100.50 | 100.50 | `HALF_UP` | +0.50 | 101.00 |
| No tax, INR 100.50 | 100.50 | `HALF_EVEN` | -0.50 | 100.00 |
| No tax, INR 101.50 | 101.50 | `HALF_EVEN` | +0.50 | 102.00 |

Per-component example: INR 24.50 at 18% intra-state gives CGST and SGST of 2.21 each
(tax 4.42) under `HALF_UP`, or 2.20 each (tax 4.40) under `HALF_EVEN`; both round to 29.00.

## 5. Tax formulas

Exclusive: `taxable = gross - discount`. Intra-state CGST and SGST are each
`round(taxable * gstUnits / 2 / 1,000,000)`; inter-state IGST is
`round(taxable * gstUnits / 1,000,000)`; CESS is `round(taxable * cessUnits / 1,000,000)`.
`totalTax` is the sum and `total = taxable + totalTax`. A zero GST rate produces no GST
component, and a zero cess rate produces no cess component.
Example: INR 1,000.00 at 18% inter-state gives IGST INR 180.00 and total INR 1,180.00.

Inclusive: `taxable = round(net * 1,000,000 / (1,000,000 + gst units + cess units))`
where `net = gross - discount`; `totalTax = net - taxable`; `total = net`. The divisor
uses 1,000,000 because rates are a fraction of 100%. Tax is the remainder, not a fresh
rate calculation on rounded taxable value.

`totalTax` is allocated by largest remainder using rate units as weights: half the GST
rate each for CGST and SGST, the full rate for IGST, and the cess rate for cess.
Components sum exactly to `totalTax`, with ties to the earlier component. INR 1,180.00
inclusive at 18% intra-state gives taxable 1,000.00 and CGST/SGST 90.00 each; at
INR 101.00, taxable is 85.59 and tax 15.41, split 7.71 and 7.70.

## 6. CGST/SGST split and place of supply

`TaxContext` compares `firmStateCode` with `placeOfSupplyStateCode` by exact string
equality. Equal means intra-state and a CGST/SGST split; otherwise GST is charged as IGST.

The split is an equal division. A rate whose units cannot be halved exactly is rejected
intra-state: 18% (180,000 units) splits 90,000 each, 0.25% (2,500) splits 1,250 each; an
odd unit count is accepted for inter-state IGST but rejected intra-state.

Exports and SEZ supplies (schema 12) are always inter-state: `TaxContext.forceInterState`
skips the code comparison. An export sets the place of supply to `96` (other country). There
are no other special place-of-supply rules for services, immovable property, imports, or
bill-to/ship-to; only code equality applies. Both codes
must be two ASCII digits, which does not prove they are known states: validity is enforced
by GSTIN validation, so a raw `TaxContext` with `00` cannot come from a valid GSTIN.

## 7. Discounts

Line discount cannot be negative or exceed gross, which must itself be non-negative. It
reduces the amount before GST in exclusive mode, or the tax-inclusive net before tax is
extracted in inclusive mode: INR 1,180.00 at 18% less INR 118.00 yields taxable 900.00.

Invoice discount is allocated before line tax is calculated:

- Each line's weight is `gross - line discount` (tax-inclusive for inclusive lines).
- Weights include non-taxable and zero-net lines; treatment and mode do not change them.
- Allocation is largest remainder in whole paise; shares sum exactly and ties go to the
  earlier line. Three INR 1.00 lines with INR 0.01 discount get 0.01, 0.00, 0.00.
- Each share is added to the line discount before calculation. A discount equal to the
  after-line-discount subtotal yields zero net and zero tax; a larger one is rejected.
- Because allocation is by net weight, a non-taxable line can absorb part of an invoice
  discount. It is a document-level reduction, not a GST-only adjustment.

`InvoiceTaxResult.allocatedInvoiceDiscounts` exposes the shares for review.

### 7.1 Additional charges

An invoice may carry any number of additional charges (`InvoiceTaxInput.charges`, default
empty). Each `ChargeTaxInput` has an amount in paise, a tax mode (exclusive by default, or
inclusive), an optional HSN/SAC code, and one of three bases (`ChargeTaxBasis`):

| Basis | Treatment applied | Rates applied |
| --- | --- | --- |
| `NON_TAXABLE` | `NON_GST` | none |
| `EXPLICIT_RATE` | `TAXABLE` | GST and cess rates supplied on the charge |
| `PRINCIPAL_SUPPLY` (default) | that of the principal line | that line's GST and cess rates |

**Rule.** A charge billed together with goods or services (freight, packing, insurance,
handling) is part of the supply it is billed with: section 15(2)(c) of the CGST Act puts
incidental expenses, including packing, in the value of supply, and section 2(30) with its
illustration (goods packed, transported and insured) makes such a bundle a composite supply
taxed as the principal supply under section 8(a). `PRINCIPAL_SUPPLY` is therefore the
default basis. `EXPLICIT_RATE` is for a charge the user has determined to be a separate
supply with its own rate. `NON_TAXABLE` is for an amount outside the value of supply, such
as a pure-agent reimbursement; it is the user's determination, not the engine's.

**Mixed-rate invoices: the decision.** When goods at different rates share one invoice there
is no single "principal supply" for the invoice as a whole, and no CBIC circular or notification
located during research prescribes a method (see the research notes below). The default is
therefore `PROPORTIONAL`: each portion of the charge follows the goods it travels with, in
proportion to taxable value. The reasoning is that the invoice is several supplies of goods,
each naturally bundled with its share of freight or packing, and section 8(a) taxes each
bundle at its principal supply's rate. This is the same result as the "pro-rata" treatment
that practitioners describe; practitioner reports (not vendor documentation) say some
accounting software, such as Tally, can apportion additional ledgers by value. Its weakness, which is raised in
practitioner commentary, is that freight cost really depends on weight or volume rather than
value, so a department could contest the value basis; the highest-rate alternative is
the conservative way to avoid that dispute.

**Choosing a policy** (`InvoiceTaxInput.principalRatePolicy`, planned as a firm-level setting; the
setting is not built yet, so the default always applies; only lines
with a positive taxable value after line and invoice discounts are candidates):

- `PROPORTIONAL` (default): candidate lines are grouped by (treatment, GST rate, cess rate).
  The charge amount, which is tax-exclusive or tax-inclusive per its mode, is allocated over
  the groups by taxable value using largest-remainder allocation (ties to the earlier group),
  so the portions sum exactly to the charge. Each portion is then taxed like a line with no
  discount, CGST/SGST or IGST as for lines. Zero-amount portions are dropped. Exempt, nil-rated
  and non-GST goods carry a tax-free portion. With one group the result is identical to the
  other policies.
- `HIGHEST_RATE`: the whole charge takes the rate of one line: taxable lines rank above
  non-taxable ones, then higher GST rate, higher cess rate, larger taxable value, earlier line.
  Never charges less GST than any line, the conservative mixed-supply (section 8(b)) approach.
- `LARGEST_VALUE`: the whole charge takes the treatment and rates of the line with the largest
  taxable value, the "predominant element" reading (ties: taxable first, then higher rates,
  then earlier line).

On an invoice whose only valued lines are exempt, nil-rated, zero-rated, or non-GST, a
`PRINCIPAL_SUPPLY` charge takes that treatment and has no tax. A `PRINCIPAL_SUPPLY` charge on
an invoice with no positive-value line is rejected.

**Research notes (accessed 2026-10-22).** This is a summary, not tax advice; confirm with
your CA.

- CGST Act 2017 section 2(30) (composite supply, with the illustration of goods packed,
  transported and insured), section 2(74) (mixed supply), section 8(a)/(b) (composite taxed as
  the principal supply; mixed taxed at the highest-rate supply), and section 15(2)(c)
  (incidental expenses such as packing in the value of supply). CBIC/GST Council flyer on
  composite and mixed supply: https://gstcouncil.gov.in/sites/default/files/e-version-gst-flyers/Composite%20supply%20&%20Mixed%20Supply-050819.pdf
  and the West Bengal note https://comtax.wb.gov.in/GST/GST_FAQ/A_Note_on_Composite_&_Mixed_Supply.pdf.
- No CBIC circular specific to apportioning freight across multi-rate goods was found. Forum
  and practitioner views: freight billed with goods takes the goods' rate (composite supply);
  on mixed rates either pro-rata by value or the highest rate (to avoid litigation), with a
  caution that value-based bifurcation can be disputed because freight varies by weight or
  volume. Examples: https://www.taxtmi.com/forum/issue?id=119545 (Jan 2025 thread),
  https://ask.taxninja.in/query/gst-on-freight-in-invoice-on-sale-of-cement-bags,
  https://www.knowyourgst.com/question/gst-on-freight/532.
- Advance rulings exist on freight and insurance billed with supply (for example Aditya Birla
  Nuvo Ltd., Gujarat AAR, https://busy.in/caselaw/aditya-birla-nuvo-limited-grasim-industries-limited-authority-for-advance-ruling-gujrat);
  the outcome was not verified here and AARs bind only the applicant.
- Software: Tally can apportion an additional ledger by value across stock items; vendor
  documentation on this was not located, so behavior is stated from practitioner reports.
  Other billing tools vary (highest rate, proportional, or a single user-chosen rate).
- Out of scope: freight separately contracted (for example ex-works terms with a distinct
  transport service, SAC 9965/9967, goods transport agency rules) is a separate supply and
  should use `EXPLICIT_RATE`.

**Calculation order.**

1. Line discounts, then invoice-discount allocation across lines only (section 7). Charges
   never receive a share of the invoice discount, and the invoice discount still may not
   exceed the lines' after-discount subtotal.
2. Line tax (sections 5 and 6).
3. Principal-line selection from the discounted line results, then each charge's tax using
   the same formulas as a line with no discount: exclusive charges add tax to the amount,
   inclusive charges extract it with largest-remainder component split. Intra-state charges
   split CGST/SGST and inter-state charges use IGST, as for lines; an explicit odd-unit rate
   is rejected intra-state.
4. Round-off on the total of all lines and charges (section 4).

**Results.** `InvoiceTaxResult.charges` holds one `ChargeTaxResult` per charge with the
applied treatment, rates, the zero-based principal line index (null for non-principal and
proportional charges), a line-style aggregate result with a trace, and `portions`, the
per-rate parts of a proportional charge (`effectivePortions` always yields at least one). For a
multi-rate charge the top-level treatment and rates are those of the highest-ranked portion and
are only a representative. `totalTaxable` and `totalTax` include charges; `lines` alone sum to the
line-only values, and `grandTotal` is lines plus charges plus `roundOff`. As for non-taxable
lines, a non-taxable charge reports its amount as taxable value with zero tax, so reports
must use the treatment to separate taxable from non-taxable value.

**Summaries.** `InvoiceTaxResult.summary` groups lines and charges by HSN/SAC code,
treatment, GST rate, and cess rate, with taxable value and CGST, SGST, IGST, and cess per
row; rows sum to the invoice totals. Each portion of a charge gets its own row. A charge is summarized under its own SAC when one is
given (for example 9965 or 9967 for transport), otherwise under the `CHARGES` bucket. The
engine does not reclassify a composite-supply charge under the principal line's HSN; a
caller that reports it that way can pass the principal line's code as the charge code.

**Persistence and ledger.** A voucher charge stores its basis, mode, applied treatment,
applied GST and cess rates, tax, total, and optional SAC; schema version 4 adds the basis,
mode, treatment, and SAC columns, and charges saved earlier migrate as explicit-rate,
exclusive, taxable. A charge apportioned over more than one rate also stores one row per
portion in `voucher_charge_portions` (schema version 5; treatment, rates, taxable value, tax,
total; cascade-deleted with the charge). A charge without portion rows is a single portion
described by its own columns, so earlier data needs no backfill. Portions must sum to the
charge tax and total. The charge's taxable value is its total less its tax. On posting, a
charge's taxable value is credited (sales) or debited (purchases) to the same sales or
purchases account as the lines, and its GST to the output or input GST account; there is no
separate charges ledger, since the charge is part of the value of the supply. Credit and
debit notes post the mirror image, with charges as positive amounts on their own document.

## 8. GSTIN validation

A normalized GSTIN has 15 characters:

| Position | Content |
| --- | --- |
| 1-2 | State or union-territory code |
| 3-7 | Five uppercase letters (PAN) |
| 8-11 | Four digits (PAN) |
| 12 | One uppercase letter (PAN) |
| 13 | Entity code: `1`-`9` or `A`-`Z` |
| 14 | `Z` |
| 15 | Base-36 checksum |

Normalization trims, uppercases, and removes ASCII spaces and hyphens only. The checksum
covers the first 14 characters: map each to 0-35 (`0`-`9`, then `A`-`Z`), weight even
positions by 1 and odd positions by 2 (zero-based), sum the quotient and remainder of
division by 36, and take alphabet entry `(36 - sum mod 36) mod 36`.

The state table includes legacy codes 25 (Daman and Diu), 28 (Andhra Pradesh legacy), and
99 (Centre Jurisdiction), alongside current codes. A GSTIN with a state code outside
the table is rejected. Validation is structural and checksum-based only; it does not call
the GST portal and does not establish registration, filing status, or identity.
`Gstin.validate` returns `Valid` or `Invalid` with a typed reason: `LENGTH`, `CHARACTERS`,
`STATE_CODE`, `PAN_FORMAT`, `ENTITY_CODE`, `DEFAULT_Z`, or `CHECKSUM`. `Gstin.parse`
throws `IllegalArgumentException` with the reason and normalized input.

## 9. Tax treatments

A line is `TAXABLE`, `ZERO_RATED`, `EXEMPT`, `NIL_RATED`, or `NON_GST`. Non-taxable
treatments require zero GST and cess, produce no components, and return net as taxable
value and `totalAmount` for reporting, even for an inclusive line.

Zero-rated and exempt are not the same classification: the engine produces no tax for
either but keeps distinct enum values, and a `TAXABLE` zero-rate line is also distinct.
The caller selects the treatment; the engine does not decide which applies.

## 10. Cess

Cess is a single percentage rate per line, supplied by the caller, applied to taxable value
and returned as a `CESS` component. For inclusive pricing, cess units are in the extraction
divisor and cess is an allocation weight. There is no compensation-cess schedule,
HSN-to-cess mapping, or automatic lookup: when a supply attracts cess, the caller must pass
the rate explicitly, and the constructor default of zero is only for cases determined to
have none. Only a percentage rate is supported; per-unit specific cess is outside 1.0.

## 11. Rate schedule

`TaxRateSchedule` stores versions ordered by effective date. `versionOn(date)` returns the
most recent version starting on or before the date, or null before the first;
`ratesOn(date)` returns empty before the first; `nextChangeAfter(date)` returns the first
version strictly after the date. Duplicate dates, empty schedules, empty rate lists, and
duplicate rates are rejected.

| Effective from | Slabs |
| --- | --- |
| 2017-07-01 | 0%, 0.25%, 3%, 5%, 12%, 18%, 28% |
| 2025-09-22 | 0%, 0.25%, 3%, 5%, 18%, 40% |

The schedule is selectable guidance, not an HSN-level legal determination, and the
calculators do not enforce it: a caller may pass any non-negative `Rate`. Posted documents
must store the actual rate values used. There is no automatic HSN rate lookup, so a
historical document does not change when the schedule is updated.

## 12. Exclusions from 1.0

Not supported: composition dealers (regular dealers only); import special rules beyond
selecting a treatment; TDS and TCS; e-invoice and e-way
bill generation or validation; GSTIN autofill or online verification (checksum only); ITC
ledgers; GSTR filing; negative lines or credit-note lines; and foreign currency outside
export and SEZ documents (see 12.1).
Additional charges are supported (section 7.1), including proportional apportionment of one
charge across several rates. Credit notes are modeled as their
own positive-amount document, not as negative lines; their report and return sign
convention is an open question below.

### 12.1 Assumptions for the excluded areas

For these items, the 1.0 assumption is what OpenBill does not do, so that nobody mistakes a
printed invoice for a compliant one. Thresholds, rates, and due dates for each area change and
are not recorded here.

- **E-invoice (IRN).** OpenBill 1.0 does not register invoices with the Invoice Registration
  Portal, request an IRN, or produce a signed QR code. A business that must issue e-invoices
  must do so outside OpenBill. Integration is post-1.0, uses the user's own credentials, and
  is described in [10-server.md](10-server.md).
- **E-way bill.** OpenBill neither generates nor validates e-way bills. Since schema 12 a
  document records transport details and an e-way bill number (12 digits, entered by hand)
  and prints them.
- **Reverse charge (RCM).** Since schema 12 a sale, purchase, credit note or debit note can be
  flagged reverse charge. GST is still computed and printed, but the document total leaves it
  out. A reverse-charge sale books no output GST (the recipient pays it) and needs a
  registered customer. A reverse-charge purchase books the self-assessed liability to output
  GST and the matching input credit, unless the line is marked ITC-ineligible. The cash
  payment of RCM tax is not modelled.
- **Ineligible ITC.** A purchase-side line can be marked not eligible for input credit. Its GST
  is added to the purchase cost and the stock cost, and appears in GSTR-3B 4(D)(2) instead of
  4(A).
- **TCS and TDS.** 1.0 computes neither and creates no withholding ledger entries. Treatment of
  amounts deducted or collected is left to the accountant.
- **Export and SEZ.** Since schema 12 a sale, credit note, quotation or proforma can be marked
  export or SEZ, with IGST paid or under LUT/bond. Lines under LUT/bond are zero-rated at 0%.
  The shipping bill, port code and LUT reference are recorded and printed. Refund claims are
  not modelled. An SEZ supply needs the SEZ unit's GSTIN.
- **Foreign-currency export invoices.** Since schema 15 an export or SEZ document can carry a
  three-letter currency code (not INR) and an exchange rate in rupees per unit, up to four
  decimals. Rates, line discounts and additional charges are entered in that currency. Under
  Rule 34 of the CGST Rules the value of supply is converted to rupees: each line value,
  discount and charge is multiplied by the rate and rounded half-up to the paisa, and GST is
  computed on the rupee values. Every stored amount (taxable value, GST, total) is in rupees,
  so the ledger, GSTR-1 (including EXP), GSTR-3B, CSV and Tally exports are rupee figures; the
  foreign rates are kept beside them to print and to reopen drafts. The invoice prints the
  foreign rates, the rupee taxable value, GST and total, the exchange rate, and the invoice
  value in the foreign currency. Limits: the currency is assumed to have two decimal places;
  foreign-currency documents are not rounded to the rupee; the foreign-currency GST shown in
  the editor is approximate (the rupee figure is the one that counts); the user picks the rate
  (the CBIC notified rate or the bank rate, as applicable). Since schema 17 a party can have a
  default currency, filled in on its new export or SEZ invoices; the rate is still entered.
  Only an owner or manager sets the currency and rate (the rate is a price).
- **Exchange gain or loss.** Payments are recorded in rupees as received or paid. When the
  rupees differ from what a foreign-currency invoice or bill still has outstanding, the payment
  can "settle the difference as exchange gain/loss": the invoice is settled in full and the
  difference posts to a system income account "Exchange gain/loss", created on first use by
  any role (Indirect Incomes in the Tally export, other income in the profit and loss). On a
  receipt, fewer rupees than outstanding is a loss (debit) and more is a gain (credit); on a
  payment out it is the other way round. The account is credited for a net gain and debited for
  a net loss. The rupee value of the invoice, its GST and the GSTR figures do not change: the
  difference is realised forex, not a change in the value of supply. Limits: only one
  foreign-currency invoice per payment, one payment mode, no settlement discount at the same
  time; the difference may be at most 10% of the outstanding (larger gaps are usually a typing
  mistake or a part payment); unrealised (year-end revaluation) differences are not posted.
- **Composition scheme.** Regular dealers only. A composition dealer would need a bill of
  supply with no tax shown and different returns; neither is supported, and a composition
  dealer must not use the 1.0 tax engine as is.
- **Returns and filing.** GSTR-1 export is a data export for the supported document types.
  GSTR-3B and GSTR-2 working reports came after 1.0; ITC reconciliation and portal filing are
  not built.
- **Other registrations.** Unregistered-person rules, job work, input service distributors,
  and non-resident taxpayers are not modeled.

The scope of record for when each area may arrive is [ROADMAP.md](../ROADMAP.md) and the P1
and P2 rows of [01-feature-inventory.md](01-feature-inventory.md).

## 13. Validation and failure behavior

The engine fails fast; it does not clamp, guess, or repair bad input. Invalid GSTIN text
returns `Invalid` with a typed `GstinError` from `validate` and throws
`IllegalArgumentException` from `parse`. `IllegalArgumentException` also signals negative
gross or line discount, line discount above gross, a non-taxable treatment with non-zero
GST or cess, an intra-state GST rate with an odd number of units, a negative invoice
discount or one above the after-line-discount subtotal, a negative charge amount, GST or
cess rates on a charge that is not `EXPLICIT_RATE`, a `PRINCIPAL_SUPPLY` charge on an invoice
with no positive-value line, a negative rate, a state code that
is not exactly two ASCII digits, an empty rate schedule or empty rate version, or a
duplicate effective date or rate. Integer overflow in money, rate, or allocation arithmetic
throws `ArithmeticException`.

These exceptions signal programmer or data errors. Callers should validate user input
before constructing these types and present typed GSTIN results rather than exceptions.

## 14. Test evidence

- 83 golden invoice cases in `TaxGoldenTest` (groups A-H) cover intra-state and
  inter-state supply, exclusive and inclusive pricing, standard rates, cess, treatments,
  discounts, largest-remainder splits, round-off, and large amounts. Each checks line and
  invoice values against hand-calculated expectations.
- 12 golden additional-charge cases in `TaxGoldenChargeTest` (group K) and 6 proportional
  apportionment cases in `ChargeProportionalTest` (K13-K17 plus edge cases) cover explicit,
  non-taxable, and principal-supply charges; all three policies, remainder paise; inclusive charges;
  intra-state and inter-state supply; cess; an exempt principal; a fully discounted line
  skipped as principal; invoice discount plus charge plus round-off; and a credit note with
  charges. `ChargeTaxCalculatorTest` covers validation, tie-breaks, and the summary.
- Seeded property/invariant tests cover 2,000 taxable lines, 500 non-taxable lines, and
  1,000 multi-line invoices. Assertions include component sums equal total tax, line
  taxable sums equal invoice taxable, discount shares sum exactly, grand total equals
  pre-round total plus round-off, and non-negative outputs for non-negative inputs.
- Rounding tests include 1,000 randomized divisions, tie behavior, negative values, and
  extreme 64-bit values.
- GSTIN tests include reference checksum vectors, 50 seeded round trips, checksum-flip
  rejection, normalization cases, every typed error, and 1,000 random 15-character strings
  that must be rejected.
- Rate schedule boundary tests cover the day before and day of a change, dates before the
  first version, future dates, leap day, year boundary, and the 2017 and 2025 slab sets.
- Money and rate tests cover decimal parsing, formatting, overflow, and fixed-point
  behavior. Fixtures use decimal strings or integer paise; no binary floating point is used.

## 15. Reports, GSTR-1 JSON and Tally XML (Phase 6)

Source: `core-domain/.../report/` (`Reports`, `Gstr1`, `TallyXml`, `TaxBreakdown`). Reports
read a snapshot of posted vouchers, the journal and stock movements; they never recompute
tax.

**GST heads.** Each stored line and charge portion is split into heads from its stored tax:
cess is the cess rate on the taxable value (capped at the stored tax), the remainder is GST;
intra-state GST is CGST/SGST with any odd paisa on CGST (the engine's tie-break), inter-state
GST is IGST. Heads always sum to the stored tax. An expense voucher without lines is one
header row.

**Ledger tie-out.** Sales and purchase registers count credit and debit notes negative, so
register taxable value equals the net Sales (Purchases) account movement and register total
equals the net receivable (payable) movement for the period. Cancelled vouchers are excluded
from registers and returns; their journal reversals net to zero. Profit and loss is built
from journal lines dated in the period plus opening and closing stock at moving weighted
average; it is a working statement, not a statutory one.

**GSTR-1 JSON.** Layout follows the GSTN offline tool / portal upload JSON (public schema as
published with the offline utility; field names `gstin`, `fp` (MMYYYY), `b2b[].ctin/inv[]`
with `inum`, `idt` (dd-mm-yyyy), `val`, `pos`, `rchrg`, `inv_typ`, `itms[].num/itm_det`
(`txval`, `rt`, `iamt` or `camt`/`samt`, `csamt`); `b2cl[].pos/inv[]`; `b2cs[]` with
`sply_ty`, `pos`, `typ` "OE", `rt`, `txval`; `cdnr[].ctin/nt[]` with `ntty` "C", `nt_num`,
`nt_dt`; `hsn`; `doc_issue.doc_det[].docs[]`). Assumptions:

- Registered = the party's current GSTIN passes the checksum; the GSTIN is read from the
  party master at export time, not frozen on the invoice.
- B2CL = unregistered, inter-state, invoice value above INR 1,00,000 from 1 Aug 2024
  (Notification 12/2024-CT), INR 2,50,000 before. Everything else unregistered is B2CS,
  aggregated by supply type, place of supply and rate; unregistered credit notes reduce B2CS
  (no CDNUR).
- Item `num` is the 1-based position within the invoice. Money values are numbers with two
  decimals; rates are plain percent numbers.
- Only TAXABLE and ZERO_RATED rows go to B2B/B2CL/B2CS/CDNR. Nil-rated, exempt and non-GST rows
  go to table 8 (`nil.inv[]` with `sply_ty` INTRB2B, INTRAB2B, INTRB2C or INTRAB2C, `nil_amt`,
  `expt_amt`, `ngsup_amt`), credit notes negative. An invoice with both kinds is in both places,
  each with its own rows; `val` stays the whole invoice value.
- The app stores a 0 % line as TAXABLE. The reports count it as nil rated when it is on a domestic
  sale or credit note without reverse charge (`Voucher.taxRows`), also for older documents. Exports,
  SEZ and reverse charge stay where they are. Exempt supplies cannot be told apart from nil-rated
  ones, so they are in `nil_amt` too; GSTR-3B 3.1(c) takes both. Not confirmed: whether the portal
  accepts a negative table 8 amount.
- The field names of the `nil` section come from an unofficial source and were not tried in the
  official offline tool. Table 8 has no field for an e-commerce operator, so a 0 % sale through
  one loses its operator there.
- HSN (table 12) includes taxable, zero, nil and exempt rows, credit notes negative, grouped
  by HSN, UQC and rate. From return period April 2025 it is written as `hsn.hsn_b2b` and
  `hsn.hsn_b2c` (registered vs unregistered recipient); earlier periods use `hsn.data`. UQC
  is mapped from the unit symbol (pcs/nos to NOS, kg to KGS, ...; unknown to OTH); services
  use `NA` with quantity 0. A charge without its own code is reported under the HSN and UQC of
  the voucher's principal line (largest taxable value, non-GST lines left out), at the charge's own rate and with no
  quantity. Lines without an HSN are exported blank and flagged; the portal rejects them.
- Document summary (table 13): nature 1 (invoices) and 5 (credit notes), one range per
  nature and number prefix (the text before the trailing digits), from the lowest to the
  highest number in numeric order, with cancelled counts.
- Schema 12: `rchrg` is `Y` on reverse-charge documents (b2b, cdnr). SEZ supplies go to b2b,
  and their credit notes to cdnr, with `inv_typ` `SEWP`/`SEWOP`. Exports go to `exp` (`WPAY`/`WOPAY`, with shipping bill
  number, date and port when recorded) and to summary row 6A. The e-commerce operator GSTIN
  is sent as `etin` on b2b and b2cl, and b2cs rows split by operator with `typ` `E`. A credit
  note against an export is skipped with a note because it belongs in CDNUR.
- Not supported: deemed exports, amendments, advances (AT/ATADJ), CDNUR, the e-commerce
  sections 14/15, `gt`/`cur_gt`, and the offline tool's `hash`.

**GSTR-3B summary.** 3.1(a) taxable outward (no exports, no reverse charge), 3.1(b) zero
rated plus export/SEZ, 3.1(c) nil/exempt (with domestic 0 % lines) plus reverse-charge outward (taxable value only),
3.1(d) inward supplies on reverse charge, 3.1(e) non-GST. ITC: 4(A)(3) reverse charge,
4(A)(5) all other ITC from purchases, debit notes (negative) and expense input GST, 4(C) net,
and 4(D)(2) ineligible ITC (shown, not claimed). Tax payable is 3.1(a) + 3.1(b) + 3.1(d)
output minus 4(C) per head, without cross-head set-off. RCM tax must be paid in cash. Working
only. Open point: the FAQ on the GST portal lists GSTR-1 table 4B (outward supplies under reverse
charge) under 3.1(a), not 3.1(c). Decide with an accountant; see "GST reports" in
[15-parity-remaining.md](15-parity-remaining.md).

**Tally XML.** One `ENVELOPE` / `IMPORTDATA` with `REPORTNAME` "Vouchers": ledger masters
(`LEDGER ACTION="Create"`, `PARENT`, `PARTYGSTIN`, GST `TAXTYPE`/`GSTDUTYHEAD`) then
`VOUCHER` messages (`DATE` yyyymmdd, `VOUCHERTYPENAME`, `VOUCHERNUMBER`, `PARTYLEDGERNAME`,
`ALLLEDGERENTRIES.LIST` with `ISDEEMEDPOSITIVE` Yes for debits and debit amounts negative).
Each voucher is its journal lines netted per account, so it balances and ties to the
ledger. Mapping: receivable/payable control lines go to the party's own ledger (Sundry
Debtors, or Sundry Creditors for suppliers); Output/Input GST is split into "Output CGST",
"Output SGST", "Output IGST", "Output Cess" (and Input ...) under Duties & Taxes; Sales,
Purchase, Round Off (Indirect Expenses), Cash (Tally's predefined ledger, not re-created),
bank accounts (Bank Accounts), expense categories (Indirect Expenses). Voucher types:
Sales, Purchase, Credit Note, Debit Note, Receipt, Payment (payments and expenses), Contra.
Of parties sharing a name (ignoring case) the oldest keeps it; the others get the last six
characters of their id added, so each has its own ledger.
Accounting-voucher view only: no stock items, bill-wise allocations or GST rate details on
the voucher; Tally recomputes nothing.

**Books lock.** A firm lock date and closed financial years block posting, cancelling and
restoring vouchers dated on or before the later of the two (enforced in the Room
repository). Closing a year creates the next one if missing; it can be reopened until a
voucher dated after the year is posted after the close. Balances need no carry-forward
because the ledger is continuous. Lock and close changes are written to the audit log.

## 16. Open questions for accountant review

- **Cess for specific goods.** 1.0 uses one explicit percentage rate per line, with no
  schedule or HSN mapping. Is a user-entered rate sufficient, or is a compensation-cess
  schedule expected?
- **Place of supply for services.** 1.0 applies only equality of firm state and
  place-of-supply codes. Which service or immovable-property rules must be added?
- **Credit-note sign convention.** Credit notes are separate positive-amount documents and
  negative lines are rejected. Should reports and GSTR-1 export show them as negative
  totals, and how?
- **Rounding policy.** The engine rounds per component, rounds the invoice to the rupee,
  defaults to `HALF_UP`, and allows `HALF_EVEN`. Which default is expected for
  filing-oriented output, and is per-line rupee rounding ever expected?
- **Additional charges.** Charges follow the supply they are billed with; on a mixed-rate
  invoice they are apportioned by taxable value by default (`PROPORTIONAL`), with
  `HIGHEST_RATE` and `LARGEST_VALUE` in the engine only (firm settings not built yet, section 7.1). No CBIC circular settles
  the method. Remaining for review: which policy a given business should use, whether a
  weight/volume basis is ever needed, and whether HSN summaries should report composite-supply
  charges under the goods' HSN rather than the charge's SAC.
- **Legacy state codes.** 25, 28, and 99 are accepted and documents keep their stored
  codes. How long should each remain valid, and how should old documents present them?

Resolve these questions before claiming a filing-ready or legally reviewed calculation.
This document describes the implemented 1.0 behavior only.
