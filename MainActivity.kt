package com.mymoneytracker.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.Telephony
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MoneyTransaction(
    val id: String,
    val wallet: String,
    val direction: String,
    val amount: Double,
    val sender: String,
    val phone: String,
    val reference: String,
    val date: Long,
    val raw: String,
    val balanceAfter: Double = -1.0
)

object TransactionStore {
    private const val PREFS = "money_tracker_data"
    private const val KEY = "transactions"

    fun all(context: Context): List<MoneyTransaction> {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val array = JSONArray(json)
        return (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                MoneyTransaction(
                    id = o.optString("id"),
                    wallet = o.optString("wallet"),
                    direction = o.optString("direction"),
                    amount = o.optDouble("amount"),
                    sender = o.optString("sender"),
                    phone = o.optString("phone"),
                    reference = o.optString("reference"),
                    date = o.optLong("date"),
                    raw = o.optString("raw"),
                    balanceAfter = o.optDouble("balanceAfter", -1.0)
                )
            }.getOrNull()
        }.sortedByDescending { it.date }
    }

    fun save(context: Context, transactions: List<MoneyTransaction>) {
        val array = JSONArray()
        transactions.distinctBy { it.id }.forEach { t ->
            array.put(JSONObject().apply {
                put("id", t.id); put("wallet", t.wallet); put("direction", t.direction)
                put("amount", t.amount); put("sender", t.sender); put("phone", t.phone)
                put("reference", t.reference); put("date", t.date); put("raw", t.raw)
                put("balanceAfter", t.balanceAfter)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, array.toString()).apply()
    }

    fun add(context: Context, transaction: MoneyTransaction) {
        save(context, listOf(transaction) + all(context))
    }
}

object SmsTransactionParser {
    fun parse(body: String, address: String?, timestamp: Long): MoneyTransaction? {
        val text = body.replace("\n", " ").trim()
        if (text.isBlank()) return null
        val lower = text.lowercase(Locale.ROOT)
        val sender = address.orEmpty().lowercase(Locale.ROOT)

        val wallet = when {
            lower.contains("evcplus") || lower.contains("evc plus") || sender.contains("evc") -> "EVC Plus"
            lower.contains("edahab") || lower.contains("e-dahab") || sender.contains("dahab") ||
                lower.contains("you received from") || lower.contains("your new balance is") -> "eDahab"
            else -> return null
        }

        val amountMatch = Regex("""(?:\$|USD\s*)\s*([0-9]+(?:[.,][0-9]{1,2})?)""", RegexOption.IGNORE_CASE).find(text)
            ?: Regex("""([0-9]+(?:[.,][0-9]{1,2})?)\s*(?:USD|Dollar|Dollars)""", RegexOption.IGNORE_CASE).find(text)
            ?: return null
        val amount = amountMatch.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null

        val direction = when {
            lower.contains("ka heshay") || lower.contains("received from") || lower.contains("you received") -> "IN"
            lower.contains("ayaad uwareejisay") || lower.contains("uwareejisay") ||
                lower.contains("you sent") || lower.contains("you have sent") ||
                lower.contains("sent to") || lower.contains("paid to") -> "OUT"
            else -> return null
        }

        val reference = Regex("""(?:txn\s*id|transaction\s*id|ref(?:erence)?|trn\s*id)\s*[:#\-]?\s*([A-Za-z0-9.\-]+)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1).orEmpty()

        val balanceMatch = Regex("""(?:haraagagu\s*waa|haraagaagu\s*waa|haraagagu|haraagaagu)\s*[:=]?\s*\$\s*([0-9]+(?:[.,][0-9]{1,2})?)""", RegexOption.IGNORE_CASE).find(text)
            ?: Regex("""(?:your\s+new\s+balance\s+is|new\s+balance\s*:)\s*([0-9]+(?:[.,][0-9]{1,2})?)\s*(?:Dollar|USD)""", RegexOption.IGNORE_CASE).find(text)
        val balanceAfter = balanceMatch?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() ?: -1.0

        val phone = Regex("""(?:\+?252)?\s?6[0-9]{8}""").find(text)?.value?.trim().orEmpty()
        val id = if (reference.isNotBlank()) "$wallet-$reference" else "$wallet-${timestamp}-${amount}-${direction}"
        return MoneyTransaction(
            id = id, wallet = wallet, direction = direction, amount = amount,
            sender = address.orEmpty(), phone = phone, reference = reference,
            date = timestamp, raw = text, balanceAfter = balanceAfter
        )
    }
}

class MainActivity : ComponentActivity() {
    private val permissions = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MoneyTrackerScreen() }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun MoneyTrackerScreen() {
        var transactions by remember { mutableStateOf(TransactionStore.all(this)) }
        var message by remember { mutableStateOf("Tap Sync SMS to import available EVC Plus and eDahab messages.") }
        var hasPermission by remember {
            mutableStateOf(permissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED })
        }

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { result ->
            hasPermission = permissions.all { result[it] == true || ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
            if (hasPermission) {
                val count = importSms()
                transactions = TransactionStore.all(this)
                message = "Imported $count matching transaction(s)."
            } else {
                message = "SMS permission is needed to read wallet transaction messages."
            }
        }

        val exportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("text/csv")
        ) { uri: Uri? ->
            if (uri != null) {
                runCatching { writeCsv(uri, transactions) }
                    .onSuccess { message = "CSV report saved. Open it with Excel." }
                    .onFailure { message = "Could not export: ${it.message}" }
            }
        }

        val evcIn = transactions.filter { it.wallet == "EVC Plus" && it.direction == "IN" }.sumOf { it.amount }
        val evcOut = transactions.filter { it.wallet == "EVC Plus" && it.direction == "OUT" }.sumOf { it.amount }
        val dahabIn = transactions.filter { it.wallet == "eDahab" && it.direction == "IN" }.sumOf { it.amount }
        val dahabOut = transactions.filter { it.wallet == "eDahab" && it.direction == "OUT" }.sumOf { it.amount }
        val evcBalance = transactions.firstOrNull { it.wallet == "EVC Plus" && it.balanceAfter >= 0 }?.balanceAfter
        val dahabBalance = transactions.firstOrNull { it.wallet == "eDahab" && it.balanceAfter >= 0 }?.balanceAfter

        MaterialTheme {
            Scaffold(
                topBar = {
                    TopAppBar(title = { Text("My Money Tracker") })
                }
            ) { padding ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text("EVC Plus & eDahab", style = MaterialTheme.typography.titleMedium)
                        Text("All amounts are shown in USD.", style = MaterialTheme.typography.bodySmall)
                    }
                    item {
                        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Combined net movement", style = MaterialTheme.typography.titleMedium)
                                Text("$${money((evcIn - evcOut) + (dahabIn - dahabOut))}", style = MaterialTheme.typography.headlineMedium)
                                Text("This is calculated from imported transactions, not a live wallet balance.")
                            }
                        }
                    }
                    item { WalletCard("EVC Plus", evcIn, evcOut, evcBalance) }
                    item { WalletCard("eDahab", dahabIn, dahabOut, dahabBalance) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                if (hasPermission) {
                                    val count = importSms()
                                    transactions = TransactionStore.all(this@MainActivity)
                                    message = "Imported $count matching transaction(s)."
                                } else permissionLauncher.launch(permissions)
                            }, modifier = Modifier.weight(1f)) { Text("Sync SMS") }
                            OutlinedButton(onClick = { exportLauncher.launch("money_tracker_transactions.csv") }, modifier = Modifier.weight(1f)) {
                                Text("Export CSV")
                            }
                        }
                    }
                    item { Text(message, style = MaterialTheme.typography.bodySmall) }
                    item { Text("Transaction history (${transactions.size})", style = MaterialTheme.typography.titleLarge) }
                    if (transactions.isEmpty()) {
                        item { Text("No transactions imported yet.") }
                    } else {
                        items(transactions, key = { it.id }) { t ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${t.wallet} • ${if (t.direction == "IN") "Received" else "Sent"}", style = MaterialTheme.typography.titleSmall)
                                        Text("${if (t.direction == "IN") "+" else "-"}$${money(t.amount)}")
                                    }
                                    Text("Date: ${SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(t.date))}")
                                    if (t.phone.isNotBlank()) Text("Phone: ${t.phone}")
                                    if (t.reference.isNotBlank()) Text("Txn ID: ${t.reference}")
                                    Text(t.raw, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun WalletCard(name: String, incoming: Double, outgoing: Double, latestBalance: Double?) {
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text("Latest SMS balance: ${latestBalance?.let { "$${money(it)}" } ?: "Not available"}")
                Text("Received (imported): $${money(incoming)}")
                Text("Sent (imported): $${money(outgoing)}")
                Text("Net movement: $${money(incoming - outgoing)}", style = MaterialTheme.typography.titleSmall)
            }
        }
    }

    private fun importSms(): Int {
        var count = 0
        val uri = Telephony.Sms.CONTENT_URI
        val projection = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
        val cursor: Cursor? = contentResolver.query(uri, projection, null, null, "${Telephony.Sms.DATE} DESC")
        cursor?.use {
            val addressIndex = it.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIndex = it.getColumnIndex(Telephony.Sms.BODY)
            val dateIndex = it.getColumnIndex(Telephony.Sms.DATE)
            while (it.moveToNext()) {
                val address = it.getString(addressIndex)
                val body = it.getString(bodyIndex) ?: continue
                val date = it.getLong(dateIndex)
                val transaction = SmsTransactionParser.parse(body, address, date) ?: continue
                val before = TransactionStore.all(this).size
                TransactionStore.add(this, transaction)
                if (TransactionStore.all(this).size > before) count++
            }
        }
        return count
    }

    private fun writeCsv(uri: Uri, rows: List<MoneyTransaction>) {
        contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { out ->
            out.write("Date,Wallet,Direction,Amount USD,Phone,Reference,Sender,Original SMS,Balance After USD\n")
            rows.forEach { t ->
                val values = listOf(
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(t.date)),
                    t.wallet, t.direction, t.amount.toString(), t.phone, t.reference, t.sender, t.raw,
                    if (t.balanceAfter >= 0) t.balanceAfter.toString() else ""
                )
                out.write(values.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" })
                out.write("\n")
            }
        } ?: error("Unable to open selected file")
    }

    private fun money(value: Double) = String.format(Locale.US, "%,.2f", value)
}
