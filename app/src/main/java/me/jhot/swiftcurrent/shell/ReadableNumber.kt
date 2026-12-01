package me.jhot.swiftcurrent.shell

import android.telephony.PhoneNumberUtils
import java.util.Locale

/** A phone number as people write it in the owner's country ("(555) 010-0100"); one it cannot place stays as stored. */
fun readableNumber(number: String): String =
    PhoneNumberUtils.formatNumber(number, Locale.getDefault().country.ifEmpty { Locale.US.country }) ?: number
