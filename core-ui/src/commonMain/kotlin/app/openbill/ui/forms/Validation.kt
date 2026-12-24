package app.openbill.ui.forms

import app.openbill.core.tax.Gstin
import app.openbill.core.tax.GstinError
import app.openbill.core.tax.GstinValidation
import app.openbill.ui.UiText
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.res.Res
import app.openbill.ui.res.val_gstin_length
import app.openbill.ui.res.val_gstin_chars
import app.openbill.ui.res.val_gstin_state_code
import app.openbill.ui.res.val_gstin_pan
import app.openbill.ui.res.val_gstin_entity
import app.openbill.ui.res.val_gstin_z
import app.openbill.ui.res.val_gstin_checksum
import app.openbill.ui.res.val_gstin_state_mismatch
import app.openbill.ui.res.val_required
import app.openbill.ui.res.val_money_format
import app.openbill.ui.res.val_money_non_negative
import app.openbill.ui.res.val_phone_format
import app.openbill.ui.res.val_hsn_format

object Validation {
    /** Returns an error message, or null when the GSTIN is blank (optional) or valid. */
    fun gstinError(raw: String): UiText? {
        if (raw.isBlank()) return null
        return when (val result = Gstin.validate(raw)) {
            is GstinValidation.Valid -> null
            is GstinValidation.Invalid -> when (result.reason) {
                GstinError.LENGTH -> UiText(Res.string.val_gstin_length)
                GstinError.CHARACTERS -> UiText(Res.string.val_gstin_chars)
                GstinError.STATE_CODE -> UiText(Res.string.val_gstin_state_code)
                GstinError.PAN_FORMAT -> UiText(Res.string.val_gstin_pan)
                GstinError.ENTITY_CODE -> UiText(Res.string.val_gstin_entity)
                GstinError.DEFAULT_Z -> UiText(Res.string.val_gstin_z)
                GstinError.CHECKSUM -> UiText(Res.string.val_gstin_checksum)
            }
        }
    }

    /** State code implied by a valid GSTIN, or null. */
    fun stateFromGstin(raw: String): String? =
        (Gstin.validate(raw) as? GstinValidation.Valid)?.gstin?.stateCode?.code

    /**
     * Keeps the state in step with the GSTIN. Returns the state to show and whether it is still
     * GSTIN-derived. A state the user picked by hand is never overwritten; a derived (or empty)
     * state follows the GSTIN whenever it becomes valid.
     */
    fun syncStateWithGstin(
        oldState: String?,
        newState: String?,
        derived: Boolean,
        gstin: String,
    ): Pair<String?, Boolean> {
        val pickedByHand = newState != oldState
        if (pickedByHand) return newState to (newState != null && newState == stateFromGstin(gstin))
        val implied = stateFromGstin(gstin) ?: return newState to derived
        return if (newState == null || derived) implied to true else newState to false
    }

    fun normalizedGstin(raw: String): String? = raw.takeIf { it.isNotBlank() }?.let { Gstin.normalize(it) }

    fun gstinStateMismatch(gstin: String, stateCode: String?): UiText? {
        val fromGstin = stateFromGstin(gstin) ?: return null
        return if (stateCode != null && stateCode != fromGstin) {
            UiText(Res.string.val_gstin_state_mismatch, Fmt.stateName(fromGstin) ?: fromGstin, Fmt.stateName(stateCode) ?: stateCode)
        } else {
            null
        }
    }

    fun moneyError(text: String, required: Boolean = false): UiText? {
        if (text.isBlank()) return if (required) UiText(Res.string.val_required) else null
        val v = Parse.money(text) ?: return UiText(Res.string.val_money_format)
        return if (v.paise < 0) UiText(Res.string.val_money_non_negative) else null
    }

    fun phoneError(text: String): UiText? {
        if (text.isBlank()) return null
        val digits = text.filter { it.isDigit() }
        return if (digits.length < 10 || digits.length > 13) UiText(Res.string.val_phone_format) else null
    }

    fun hsnError(text: String): UiText? {
        if (text.isBlank()) return null
        val t = text.trim()
        return if (t.all { it.isDigit() } && t.length in 4..8) null else UiText(Res.string.val_hsn_format)
    }
}
