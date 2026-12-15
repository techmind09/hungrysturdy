package com.hungrysturdy.support

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.math.BigDecimal

/** Payment handoff only; never treats launching an app as payment confirmation. */
object DonationManager {
    const val DEFAULT_UPI_ID = "7409811853@nyes"
    const val DEFAULT_PAYEE_NAME = "HungrySturdy"
    const val DEFAULT_NOTE = "Voluntary support for HungrySturdy plugins"
    const val TELEGRAM_URL = "https://t.me/moviefoxchat"
    val DEFAULT_PRESETS = listOf(21, 51, 101, 251)

    data class Options(
        val upiId: String = DEFAULT_UPI_ID,
        val payeeName: String = DEFAULT_PAYEE_NAME,
        val note: String = DEFAULT_NOTE,
        val presets: List<Int> = DEFAULT_PRESETS,
        val initialAmount: Int? = null
    )

    /** Plain INR values only: no exponent notation, negatives or fractional paise. */
    fun amount(raw: String): BigDecimal? {
        val clean = raw.trim()
        if (clean.length > 12 || !Regex("[0-9]{1,9}(\\.[0-9]{1,2})?").matches(clean)) return null
        return clean.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
    }

    fun buildUpiUri(options: Options = Options(), amount: BigDecimal? = null): Uri {
        require(options.upiId.matches(Regex("[A-Za-z0-9._-]+@[A-Za-z0-9.-]+"))) { "Invalid HungrySturdy ID" }
        require(options.payeeName.isNotBlank()) { "Payee name required" }
        require(amount == null || (amount.signum() > 0 && amount.stripTrailingZeros().scale() <= 2)) { "Invalid amount" }
        return Uri.Builder().scheme("upi").authority("pay")
            .appendQueryParameter("pa", options.upiId)
            .appendQueryParameter("pn", options.payeeName.trim())
            .appendQueryParameter("tn", options.note.trim().take(80))
            .appendQueryParameter("cu", "INR")
            .apply { if (amount != null) appendQueryParameter("am", amount.setScale(2).toPlainString()) }
            .build()
    }

    fun copyToClipboard(context: Context, label: String, value: String): Boolean {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
            clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
            Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
            true
        } catch (_: SecurityException) {
            Toast.makeText(context, "Unable to copy. $value", Toast.LENGTH_LONG).show()
            false
        }
    }

    fun openTelegram(context: Context): String =
        open(context, Uri.parse(TELEGRAM_URL), "Telegram group URL", TELEGRAM_URL, "Opening HungrySturdy Telegram…")

    fun launchUpi(context: Context, options: Options, amount: BigDecimal): String {
        val uri = buildUpiUri(options, amount)
        return open(
            context,
            uri,
            "HungrySturdy ID",
            options.upiId,
            "Opening your payment app for HungrySturdy…"
        )
    }

    private fun open(context: Context, uri: Uri, label: String, fallback: String, message: String): String {
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            message
        } catch (_: ActivityNotFoundException) {
            if (copyToClipboard(context, label, fallback)) "No payment app found. $label copied."
            else "No payment app found. Use $fallback manually."
        } catch (_: SecurityException) {
            if (copyToClipboard(context, label, fallback)) "Unable to open app. $label copied."
            else "Unable to open app. Use $fallback manually."
        }
    }
}
