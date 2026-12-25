package com.mymoneytracker.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        for (sms in Telephony.Sms.Intents.getMessagesFromIntent(intent)) {
            val parsed = SmsTransactionParser.parse(sms.messageBody.orEmpty(), sms.originatingAddress, sms.timestampMillis)
            if (parsed != null) TransactionStore.add(context, parsed)
        }
    }
}
