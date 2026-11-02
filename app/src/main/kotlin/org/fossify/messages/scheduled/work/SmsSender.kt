package org.fossify.messages.scheduled.work

import android.content.Context
import android.telephony.PhoneNumberUtils
import android.telephony.SmsManager
import android.telephony.SmsMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.messagingUtils
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.messaging.getSendMessageSettings

object SmsSender {

    /**
     * Sends [body] to [number] through the Messages pipeline, so the text is saved to the
     * conversation and gets the same sent/delivered tracking as one typed by hand.
     */
    fun send(context: Context, number: String, body: String) {
        context.messagingUtils.sendSmsMessage(
            text = body,
            addresses = setOf(clean(number)),
            subId = SmsManager.getDefaultSmsSubscriptionId(),
            requireDeliveryReport = context.config.enableDeliveryReports,
        )
        refreshMessages()
        refreshConversations()
    }

    /**
     * Sends [body] to all [numbers] as one group MMS, the same way Messages sends a group
     * conversation. The result arrives later through MmsSentReceiver, so this only queues it.
     */
    suspend fun sendGroup(context: Context, numbers: List<String>, body: String) {
        val settings = context.getSendMessageSettings().apply {
            group = true
            subscriptionId = SmsManager.getDefaultSmsSubscriptionId()
        }
        // Messages starts MMS sends from the main thread (see ScheduledMessageReceiver)
        withContext(Dispatchers.Main) {
            context.messagingUtils.sendMmsMessage(body, numbers.map(::clean).distinct(), null, settings)
        }
        refreshMessages()
        refreshConversations()
    }

    /**
     * "(555) 123-4567" → "5551234567". The MMS encoder only tags an address as a phone number
     * (/TYPE=PLMN) when it's digits, "+", "-" or "."; spaces or brackets make the carrier accept
     * the group MMS but deliver it to no one. Stored numbers keep their original formatting.
     */
    private fun clean(number: String): String = PhoneNumberUtils.normalizeNumber(number)

    fun segments(body: String): Int =
        if (body.isEmpty()) 0 else SmsMessage.calculateLength(body, false)[0]
}
