package com.yayacash.engine.ui

import androidx.annotation.StringRes
import com.yayacash.engine.R
import com.yayacash.engine.data.model.PaymentIntentStatus

@StringRes
fun PaymentIntentStatus.labelRes(): Int = when (this) {
    PaymentIntentStatus.CREATED -> R.string.status_created
    PaymentIntentStatus.PENDING -> R.string.status_pending
    PaymentIntentStatus.SUCCEEDED -> R.string.status_succeeded
    PaymentIntentStatus.FAILED -> R.string.status_failed
    PaymentIntentStatus.CANCELED -> R.string.status_canceled
    PaymentIntentStatus.EXPIRED -> R.string.status_expired
}
