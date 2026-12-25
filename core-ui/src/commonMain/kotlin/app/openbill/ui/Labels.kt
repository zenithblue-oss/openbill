package app.openbill.ui

import app.openbill.core.domain.model.ExportType
import app.openbill.core.domain.model.OrderStatus
import app.openbill.core.domain.model.PaymentMethod
import app.openbill.core.domain.model.RecurrenceFrequency
import app.openbill.core.domain.model.Role
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.report.PeriodPreset
import app.openbill.core.domain.report.ReportGroup
import app.openbill.core.domain.report.ReportKind
import app.openbill.ui.nav.Tab
import app.openbill.ui.pdf.Accent
import app.openbill.ui.pdf.CopyMode
import app.openbill.ui.pdf.InvoiceTemplate
import app.openbill.ui.pdf.PdfAction
import app.openbill.ui.res.Res
import app.openbill.ui.res.lbl_accent_forest
import app.openbill.ui.res.lbl_accent_graphite
import app.openbill.ui.res.lbl_accent_indigo
import app.openbill.ui.res.lbl_accent_peacock
import app.openbill.ui.res.lbl_accent_rust
import app.openbill.ui.res.lbl_accent_wine
import app.openbill.ui.res.lbl_copy_all_three
import app.openbill.ui.res.lbl_copy_duplicate
import app.openbill.ui.res.lbl_copy_none
import app.openbill.ui.res.lbl_copy_original
import app.openbill.ui.res.lbl_copy_triplicate
import app.openbill.ui.res.lbl_doc_noun_credit_note
import app.openbill.ui.res.lbl_doc_noun_debit_note
import app.openbill.ui.res.lbl_doc_noun_delivery_challan
import app.openbill.ui.res.lbl_doc_noun_invoice
import app.openbill.ui.res.lbl_doc_noun_proforma
import app.openbill.ui.res.lbl_doc_noun_purchase
import app.openbill.ui.res.lbl_doc_noun_purchase_order
import app.openbill.ui.res.lbl_doc_noun_quotation
import app.openbill.ui.res.lbl_doc_noun_sales_order
import app.openbill.ui.res.lbl_doc_title_credit_note
import app.openbill.ui.res.lbl_doc_title_debit_note
import app.openbill.ui.res.lbl_doc_title_delivery_challan
import app.openbill.ui.res.lbl_doc_title_invoice
import app.openbill.ui.res.lbl_doc_title_proforma
import app.openbill.ui.res.lbl_doc_title_purchase
import app.openbill.ui.res.lbl_doc_title_purchase_order
import app.openbill.ui.res.lbl_doc_title_quotation
import app.openbill.ui.res.lbl_doc_title_sales_order
import app.openbill.ui.res.lbl_export_sez_under_lut
import app.openbill.ui.res.lbl_export_sez_with_tax
import app.openbill.ui.res.lbl_export_under_lut
import app.openbill.ui.res.lbl_export_with_tax
import app.openbill.ui.res.lbl_frequency_daily
import app.openbill.ui.res.lbl_frequency_monthly
import app.openbill.ui.res.lbl_frequency_unit_day
import app.openbill.ui.res.lbl_frequency_unit_month
import app.openbill.ui.res.lbl_frequency_unit_week
import app.openbill.ui.res.lbl_frequency_unit_year
import app.openbill.ui.res.lbl_frequency_weekly
import app.openbill.ui.res.lbl_frequency_yearly
import app.openbill.ui.res.lbl_order_cancelled
import app.openbill.ui.res.lbl_order_closed
import app.openbill.ui.res.lbl_order_draft
import app.openbill.ui.res.lbl_order_open
import app.openbill.ui.res.lbl_order_partial
import app.openbill.ui.res.lbl_payment_bank
import app.openbill.ui.res.lbl_payment_card
import app.openbill.ui.res.lbl_payment_cash
import app.openbill.ui.res.lbl_payment_cheque
import app.openbill.ui.res.lbl_payment_upi
import app.openbill.ui.res.lbl_pdf_action_image
import app.openbill.ui.res.lbl_pdf_action_open
import app.openbill.ui.res.lbl_pdf_action_print
import app.openbill.ui.res.lbl_pdf_action_save
import app.openbill.ui.res.lbl_pdf_action_share
import app.openbill.ui.res.lbl_period_last_fy
import app.openbill.ui.res.lbl_period_last_month
import app.openbill.ui.res.lbl_period_this_fy
import app.openbill.ui.res.lbl_period_this_month
import app.openbill.ui.res.lbl_period_this_week
import app.openbill.ui.res.lbl_period_today
import app.openbill.ui.res.lbl_period_this_quarter
import app.openbill.ui.res.lbl_report_batch_expiry
import app.openbill.ui.res.lbl_report_cash_bank_book
import app.openbill.ui.res.lbl_report_day_book
import app.openbill.ui.res.lbl_report_day_book_by_user
import app.openbill.ui.res.lbl_report_day_summary
import app.openbill.ui.res.lbl_report_expenses
import app.openbill.ui.res.lbl_report_group_gst
import app.openbill.ui.res.lbl_report_group_parties
import app.openbill.ui.res.lbl_report_group_stock
import app.openbill.ui.res.lbl_report_group_transactions
import app.openbill.ui.res.lbl_report_gstr1
import app.openbill.ui.res.lbl_report_gstr2
import app.openbill.ui.res.lbl_report_gstr3b
import app.openbill.ui.res.lbl_report_hsn_summary
import app.openbill.ui.res.lbl_report_item_profit
import app.openbill.ui.res.lbl_report_low_stock
import app.openbill.ui.res.lbl_report_outstanding
import app.openbill.ui.res.lbl_report_party_statement
import app.openbill.ui.res.lbl_report_profit_loss
import app.openbill.ui.res.lbl_report_purchase_register
import app.openbill.ui.res.lbl_report_sales_by_user
import app.openbill.ui.res.lbl_report_sales_register
import app.openbill.ui.res.lbl_report_stock_summary
import app.openbill.ui.res.lbl_role_accountant
import app.openbill.ui.res.lbl_role_accountant_summary
import app.openbill.ui.res.lbl_role_cashier
import app.openbill.ui.res.lbl_role_cashier_summary
import app.openbill.ui.res.lbl_role_manager
import app.openbill.ui.res.lbl_role_manager_summary
import app.openbill.ui.res.lbl_role_owner
import app.openbill.ui.res.lbl_role_owner_summary
import app.openbill.ui.res.lbl_tpl_desc_counter
import app.openbill.ui.res.lbl_tpl_desc_elegant
import app.openbill.ui.res.lbl_tpl_desc_gst_detailed
import app.openbill.ui.res.lbl_tpl_desc_gst_detailed_a5
import app.openbill.ui.res.lbl_tpl_desc_ledger
import app.openbill.ui.res.lbl_tpl_desc_modern
import app.openbill.ui.res.lbl_tpl_desc_receipt_58
import app.openbill.ui.res.lbl_tpl_desc_receipt_58_tax
import app.openbill.ui.res.lbl_tpl_desc_receipt_80
import app.openbill.ui.res.lbl_tpl_desc_receipt_80_tax
import app.openbill.ui.res.lbl_tpl_desc_simple
import app.openbill.ui.res.lbl_tpl_desc_simple_a5
import app.openbill.ui.res.lbl_tpl_title_counter
import app.openbill.ui.res.lbl_tpl_title_elegant
import app.openbill.ui.res.lbl_tpl_title_gst_detailed
import app.openbill.ui.res.lbl_tpl_title_gst_detailed_a5
import app.openbill.ui.res.lbl_tpl_title_ledger
import app.openbill.ui.res.lbl_tpl_title_modern
import app.openbill.ui.res.lbl_tpl_title_receipt_58
import app.openbill.ui.res.lbl_tpl_title_receipt_58_tax
import app.openbill.ui.res.lbl_tpl_title_receipt_80
import app.openbill.ui.res.lbl_tpl_title_receipt_80_tax
import app.openbill.ui.res.lbl_tpl_title_simple
import app.openbill.ui.res.lbl_tpl_title_simple_a5
import org.jetbrains.compose.resources.StringResource

fun Role.labelRes(): StringResource = when (this) {
    Role.OWNER -> Res.string.lbl_role_owner
    Role.MANAGER -> Res.string.lbl_role_manager
    Role.CASHIER -> Res.string.lbl_role_cashier
    Role.ACCOUNTANT -> Res.string.lbl_role_accountant
}

fun Role.summaryRes(): StringResource = when (this) {
    Role.OWNER -> Res.string.lbl_role_owner_summary
    Role.MANAGER -> Res.string.lbl_role_manager_summary
    Role.CASHIER -> Res.string.lbl_role_cashier_summary
    Role.ACCOUNTANT -> Res.string.lbl_role_accountant_summary
}

fun RecurrenceFrequency.labelRes(): StringResource = when (this) {
    RecurrenceFrequency.DAILY -> Res.string.lbl_frequency_daily
    RecurrenceFrequency.WEEKLY -> Res.string.lbl_frequency_weekly
    RecurrenceFrequency.MONTHLY -> Res.string.lbl_frequency_monthly
    RecurrenceFrequency.YEARLY -> Res.string.lbl_frequency_yearly
}

fun RecurrenceFrequency.unitRes(): StringResource = when (this) {
    RecurrenceFrequency.DAILY -> Res.string.lbl_frequency_unit_day
    RecurrenceFrequency.WEEKLY -> Res.string.lbl_frequency_unit_week
    RecurrenceFrequency.MONTHLY -> Res.string.lbl_frequency_unit_month
    RecurrenceFrequency.YEARLY -> Res.string.lbl_frequency_unit_year
}

fun OrderStatus.labelRes(): StringResource = when (this) {
    OrderStatus.DRAFT -> Res.string.lbl_order_draft
    OrderStatus.OPEN -> Res.string.lbl_order_open
    OrderStatus.PARTIAL -> Res.string.lbl_order_partial
    OrderStatus.CLOSED -> Res.string.lbl_order_closed
    OrderStatus.CANCELLED -> Res.string.lbl_order_cancelled
}

fun ExportType.labelRes(): StringResource = when (this) {
    ExportType.EXPORT_WITH_TAX -> Res.string.lbl_export_with_tax
    ExportType.EXPORT_UNDER_LUT -> Res.string.lbl_export_under_lut
    ExportType.SEZ_WITH_TAX -> Res.string.lbl_export_sez_with_tax
    ExportType.SEZ_UNDER_LUT -> Res.string.lbl_export_sez_under_lut
}

fun PaymentMethod.labelRes(): StringResource = when (this) {
    PaymentMethod.CASH -> Res.string.lbl_payment_cash
    PaymentMethod.UPI -> Res.string.lbl_payment_upi
    PaymentMethod.CARD -> Res.string.lbl_payment_card
    PaymentMethod.BANK -> Res.string.lbl_payment_bank
    PaymentMethod.CHEQUE -> Res.string.lbl_payment_cheque
}

fun PeriodPreset.labelRes(): StringResource = when (this) {
    PeriodPreset.TODAY -> Res.string.lbl_period_today
    PeriodPreset.THIS_WEEK -> Res.string.lbl_period_this_week
    PeriodPreset.THIS_MONTH -> Res.string.lbl_period_this_month
    PeriodPreset.LAST_MONTH -> Res.string.lbl_period_last_month
    PeriodPreset.THIS_QUARTER -> Res.string.lbl_period_this_quarter
    PeriodPreset.THIS_FY -> Res.string.lbl_period_this_fy
    PeriodPreset.LAST_FY -> Res.string.lbl_period_last_fy
}

fun ReportGroup.labelRes(): StringResource = when (this) {
    ReportGroup.TRANSACTIONS -> Res.string.lbl_report_group_transactions
    ReportGroup.PARTIES -> Res.string.lbl_report_group_parties
    ReportGroup.STOCK -> Res.string.lbl_report_group_stock
    ReportGroup.GST -> Res.string.lbl_report_group_gst
}

fun ReportKind.titleRes(): StringResource = when (this) {
    ReportKind.SALES_REGISTER -> Res.string.lbl_report_sales_register
    ReportKind.PURCHASE_REGISTER -> Res.string.lbl_report_purchase_register
    ReportKind.DAY_BOOK -> Res.string.lbl_report_day_book
    ReportKind.SALES_BY_USER -> Res.string.lbl_report_sales_by_user
    ReportKind.DAY_BOOK_BY_USER -> Res.string.lbl_report_day_book_by_user
    ReportKind.DAY_SUMMARY -> Res.string.lbl_report_day_summary
    ReportKind.CASH_BANK_BOOK -> Res.string.lbl_report_cash_bank_book
    ReportKind.EXPENSES -> Res.string.lbl_report_expenses
    ReportKind.OUTSTANDING -> Res.string.lbl_report_outstanding
    ReportKind.PARTY_STATEMENT -> Res.string.lbl_report_party_statement
    ReportKind.STOCK_SUMMARY -> Res.string.lbl_report_stock_summary
    ReportKind.LOW_STOCK -> Res.string.lbl_report_low_stock
    ReportKind.BATCH_EXPIRY -> Res.string.lbl_report_batch_expiry
    ReportKind.ITEM_PROFIT -> Res.string.lbl_report_item_profit
    ReportKind.PROFIT_LOSS -> Res.string.lbl_report_profit_loss
    ReportKind.GSTR1 -> Res.string.lbl_report_gstr1
    ReportKind.GSTR3B -> Res.string.lbl_report_gstr3b
    ReportKind.GSTR2 -> Res.string.lbl_report_gstr2
    ReportKind.HSN_SUMMARY -> Res.string.lbl_report_hsn_summary
}

fun PdfAction.labelRes(): StringResource = when (this) {
    PdfAction.SHARE -> Res.string.lbl_pdf_action_share
    PdfAction.PRINT -> Res.string.lbl_pdf_action_print
    PdfAction.SAVE -> Res.string.lbl_pdf_action_save
    PdfAction.OPEN -> Res.string.lbl_pdf_action_open
    PdfAction.IMAGE -> Res.string.lbl_pdf_action_image
}

fun CopyMode.labelRes(): StringResource = when (this) {
    CopyMode.ORIGINAL -> Res.string.lbl_copy_original
    CopyMode.DUPLICATE -> Res.string.lbl_copy_duplicate
    CopyMode.TRIPLICATE -> Res.string.lbl_copy_triplicate
    CopyMode.ALL_THREE -> Res.string.lbl_copy_all_three
    CopyMode.NONE -> Res.string.lbl_copy_none
}

fun Accent.labelRes(): StringResource = when (this) {
    Accent.PEACOCK -> Res.string.lbl_accent_peacock
    Accent.INDIGO -> Res.string.lbl_accent_indigo
    Accent.FOREST -> Res.string.lbl_accent_forest
    Accent.WINE -> Res.string.lbl_accent_wine
    Accent.RUST -> Res.string.lbl_accent_rust
    Accent.GRAPHITE -> Res.string.lbl_accent_graphite
}

fun InvoiceTemplate.titleRes(): StringResource = when (this) {
    InvoiceTemplate.GST_DETAILED -> Res.string.lbl_tpl_title_gst_detailed
    InvoiceTemplate.LEDGER -> Res.string.lbl_tpl_title_ledger
    InvoiceTemplate.SIMPLE -> Res.string.lbl_tpl_title_simple
    InvoiceTemplate.MODERN -> Res.string.lbl_tpl_title_modern
    InvoiceTemplate.ELEGANT -> Res.string.lbl_tpl_title_elegant
    InvoiceTemplate.COUNTER -> Res.string.lbl_tpl_title_counter
    InvoiceTemplate.GST_DETAILED_A5 -> Res.string.lbl_tpl_title_gst_detailed_a5
    InvoiceTemplate.SIMPLE_A5 -> Res.string.lbl_tpl_title_simple_a5
    InvoiceTemplate.RECEIPT_80_TAX -> Res.string.lbl_tpl_title_receipt_80_tax
    InvoiceTemplate.RECEIPT_80 -> Res.string.lbl_tpl_title_receipt_80
    InvoiceTemplate.RECEIPT_58_TAX -> Res.string.lbl_tpl_title_receipt_58_tax
    InvoiceTemplate.RECEIPT_58 -> Res.string.lbl_tpl_title_receipt_58
}

fun InvoiceTemplate.descriptionRes(): StringResource = when (this) {
    InvoiceTemplate.GST_DETAILED -> Res.string.lbl_tpl_desc_gst_detailed
    InvoiceTemplate.LEDGER -> Res.string.lbl_tpl_desc_ledger
    InvoiceTemplate.SIMPLE -> Res.string.lbl_tpl_desc_simple
    InvoiceTemplate.MODERN -> Res.string.lbl_tpl_desc_modern
    InvoiceTemplate.ELEGANT -> Res.string.lbl_tpl_desc_elegant
    InvoiceTemplate.COUNTER -> Res.string.lbl_tpl_desc_counter
    InvoiceTemplate.GST_DETAILED_A5 -> Res.string.lbl_tpl_desc_gst_detailed_a5
    InvoiceTemplate.SIMPLE_A5 -> Res.string.lbl_tpl_desc_simple_a5
    InvoiceTemplate.RECEIPT_80_TAX -> Res.string.lbl_tpl_desc_receipt_80_tax
    InvoiceTemplate.RECEIPT_80 -> Res.string.lbl_tpl_desc_receipt_80
    InvoiceTemplate.RECEIPT_58_TAX -> Res.string.lbl_tpl_desc_receipt_58_tax
    InvoiceTemplate.RECEIPT_58 -> Res.string.lbl_tpl_desc_receipt_58
}

fun Tab.labelRes(): StringResource = this.labelRes

data class DocLabels(val title: StringResource, val noun: StringResource) {
    val titleRes: StringResource get() = title
    val nounRes: StringResource get() = noun
}

fun docLabels(type: VoucherType): DocLabels = when (type) {
    VoucherType.PURCHASE -> DocLabels(Res.string.lbl_doc_title_purchase, Res.string.lbl_doc_noun_purchase)
    VoucherType.DEBIT_NOTE -> DocLabels(Res.string.lbl_doc_title_debit_note, Res.string.lbl_doc_noun_debit_note)
    VoucherType.CREDIT_NOTE -> DocLabels(Res.string.lbl_doc_title_credit_note, Res.string.lbl_doc_noun_credit_note)
    VoucherType.QUOTATION -> DocLabels(Res.string.lbl_doc_title_quotation, Res.string.lbl_doc_noun_quotation)
    VoucherType.PROFORMA -> DocLabels(Res.string.lbl_doc_title_proforma, Res.string.lbl_doc_noun_proforma)
    VoucherType.DELIVERY_CHALLAN -> DocLabels(Res.string.lbl_doc_title_delivery_challan, Res.string.lbl_doc_noun_delivery_challan)
    VoucherType.SALES_ORDER -> DocLabels(Res.string.lbl_doc_title_sales_order, Res.string.lbl_doc_noun_sales_order)
    VoucherType.PURCHASE_ORDER -> DocLabels(Res.string.lbl_doc_title_purchase_order, Res.string.lbl_doc_noun_purchase_order)
    VoucherType.SALE,
    VoucherType.PAYMENT_IN,
    VoucherType.PAYMENT_OUT,
    VoucherType.EXPENSE,
    VoucherType.STOCK_ADJUSTMENT,
    VoucherType.STOCK_TRANSFER,
    VoucherType.CONTRA -> DocLabels(Res.string.lbl_doc_title_invoice, Res.string.lbl_doc_noun_invoice)
}
