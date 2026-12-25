package app.openbill.ui.setup

import app.openbill.core.domain.model.VoucherType
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.openbill.core.domain.model.Firm
import app.openbill.core.domain.model.FirmSettings
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.ui.AppContainer
import app.openbill.ui.BackHandlerSlot
import app.openbill.ui.Session
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.DiscardChangesDialog
import app.openbill.ui.components.FormColumn
import app.openbill.ui.components.LoadingState
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.PrimaryButton
import app.openbill.ui.components.pageGutter
import app.openbill.ui.nav.AskBeforeLeaving
import app.openbill.ui.pdf.ImageKind
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.biz_business_details
import app.openbill.ui.res.biz_business_logo
import app.openbill.ui.res.biz_business_logo_hint
import app.openbill.ui.res.biz_changing_state_hint
import app.openbill.ui.res.biz_could_not_save
import app.openbill.ui.res.biz_details_saved
import app.openbill.ui.res.biz_discard_message
import app.openbill.ui.res.biz_intro
import app.openbill.ui.res.biz_save_details
import app.openbill.ui.res.biz_saving
import app.openbill.ui.res.biz_signature
import app.openbill.ui.res.biz_signature_hint
import app.openbill.ui.res.biz_state_locked

/** Edits the existing business with the same form and rules as first-run setup. */
class BusinessEditModel(
    private val container: AppContainer,
    private val firmId: String,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<SetupForm?>(null)
    val state: StateFlow<SetupForm?> = _state
    var baseline: SetupForm? = null
        private set
    private var firm: Firm? = null
    private var settings: FirmSettings? = null

    /**
     * True once any invoice has been posted. Stored invoices do not record the seller's state,
     * so changing it afterwards would re-split their tax heads on screen; the state is locked.
     */
    var stateLocked: Boolean = true
        private set

    init {
        scope.launch {
            val repos = container.repositories.firms
            val f = repos.findFirm(firmId) ?: return@launch
            firm = f
            settings = repos.findSettings(firmId)
            // Counts in SQL instead of loading every voucher.
            stateLocked = container.repositories.vouchers
                .observeVoucherStats(firmId, VoucherType.entries.toSet(), LocalDate(2000, 1, 1), LocalDate(2099, 12, 31))
                .first()
                .any { (status, tally) -> status != VoucherStatus.DRAFT && tally.count > 0 }
            val form = FirmSetupRules.formFor(f, settings)
            baseline = form
            _state.value = form
        }
    }

    val originalStateCode: String? get() = firm?.stateCode

    fun edit(transform: (SetupForm) -> SetupForm) {
        _state.update { old ->
            old?.let { o ->
                val next = FirmSetupRules.applyEdit(o, transform)
                if (stateLocked) next.copy(stateCode = firm?.stateCode ?: next.stateCode) else next
            }
        }
    }

    fun save(onSaved: () -> Unit) {
        val form = _state.value ?: return
        val f = firm ?: return
        val errors = FirmSetupRules.validate(form)
        if (errors.isNotEmpty()) {
            _state.update { it?.copy(errors = errors, rejectedSubmits = it.rejectedSubmits + 1) }
            return
        }
        _state.update { it?.copy(saving = true, failure = null) }
        scope.launch {
            runCatching {
                val repos = container.repositories.firms
                repos.saveFirm(FirmSetupRules.applyTo(f, form, container.now()))
                val s = settings ?: FirmSettings(firmId = firmId)
                repos.saveSettings(s.copy(invoicePrefix = form.invoicePrefix.trim()))
            }.onSuccess {
                baseline = _state.value?.copy(saving = false)
                onSaved()
            }.onFailure { e ->
                _state.update { it?.copy(saving = false, failure = e.message ?: getString(Res.string.biz_could_not_save)) }
            }
        }
    }
}

@Composable
fun BusinessEditScreen(
    container: AppContainer,
    session: Session,
    onDone: () -> Unit,
    backHandler: BackHandlerSlot = { _, _ -> },
) {
    val scope = rememberCoroutineScope()
    val model = remember(session.firm.id) { BusinessEditModel(container, session.firm.id, scope) }
    val state by model.state.collectAsState()
    var pickState by remember { mutableStateOf(false) }
    /** How the user is leaving while the discard question is open. */
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    val scroll = rememberScrollState()
    val messages = LocalAppMessages.current
    val form = state
    LaunchedEffect(form?.rejectedSubmits) { if ((form?.rejectedSubmits ?: 0) > 0) scroll.animateScrollTo(0) }
    val prefix = form?.invoicePrefix?.trim().orEmpty()
    // A prefix the form refuses (blank, too long) has no next number; the field shows its error.
    val nextNumber by produceState<String?>(null, prefix) {
        value = if (prefix.isEmpty()) null else runCatching { container.repositories.firms.nextInvoiceNumber(session.firm.id, prefix, container.today()) }.getOrNull()
    }
    val dirty = form != null && !form.saving && FirmSetupRules.hasChanges(model.baseline, form)
    val requestClose = { if (dirty) leaving = onDone else onDone() }
    backHandler(dirty) { leaving = onDone }
    AskBeforeLeaving(dirty) { go -> leaving = { onDone(); go() } }
    val savedMessage = stringResource(Res.string.biz_details_saved)
    fun save(leave: () -> Unit = onDone) = model.save {
        messages?.show(savedMessage)
        leave()
    }

    Scaffold(topBar = { AppTopBar(stringResource(Res.string.biz_business_details), onBack = requestClose) }) { padding ->
        if (form == null) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        CenteredContent(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            FormColumn(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = pageGutter)) {
                Text(
                    stringResource(Res.string.biz_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FirmImagePicker(container, session.firm.id, ImageKind.LOGO, stringResource(Res.string.biz_business_logo), stringResource(Res.string.biz_business_logo_hint))
                FirmImagePicker(container, session.firm.id, ImageKind.SIGNATURE, stringResource(Res.string.biz_signature), stringResource(Res.string.biz_signature_hint))
                BusinessFields(
                    form,
                    model::edit,
                    onPickState = { pickState = true },
                    onPickYear = null,
                    stateLockedReason = if (model.stateLocked) stringResource(Res.string.biz_state_locked) else null,
                    nextNumber = nextNumber,
                )
                if (form.stateCode != null && form.stateCode != model.originalStateCode) {
                    Text(
                        stringResource(Res.string.biz_changing_state_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                form.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(Spacing.sm))
                PrimaryButton(stringResource(Res.string.biz_save_details), { save() }, Modifier.fillMaxWidth(), busy = form.saving, busyText = stringResource(Res.string.biz_saving))
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }
    if (pickState) {
        StatePickerSheet(form?.stateCode, onPick = { code -> model.edit { it.copy(stateCode = code) }; pickState = false }, onDismiss = { pickState = false })
    }
    leaving?.let { leave ->
        DiscardChangesDialog(
            message = stringResource(Res.string.biz_discard_message),
            onDiscard = { leaving = null; leave() },
            onKeepEditing = { leaving = null },
            onSave = { leaving = null; save(leave) },
            saveLabel = stringResource(Res.string.biz_save_details),
        )
    }
}
