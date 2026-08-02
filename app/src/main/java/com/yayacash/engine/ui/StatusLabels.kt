package com.yayacash.engine.ui

import androidx.annotation.StringRes
import com.yayacash.engine.R
import com.yayacash.engine.data.model.PaymentIntentStatus

/**
 * Operator-facing label for a payment state. The enum name is an API contract
 * with the backend, so it must not be shown raw in the UI.
 */
@StringRes
fun PaymentIntentStatus.labelRes(): Int = when (this) {
    PaymentIntentStatus.CREATED -> R.string.status_created
    PaymentIntentStatus.PENDING -> R.string.status_pending
    PaymentIntentStatus.SUCCEEDED -> R.string.status_succeeded
    PaymentIntentStatus.FAILED -> R.string.status_failed
    PaymentIntentStatus.CANCELED -> R.string.status_canceled
    PaymentIntentStatus.EXPIRED -> R.string.status_expired
}
