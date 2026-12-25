package com.mymoneytracker.app

import android.Manifest
import android.content.Context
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Tx(
    val id: String, val wallet: String, val direction: String,
    val amount: Double, val date: Long, val raw: String,
    val balance: Double = -1.0
)

object TxStore {
    private const val PREF = "money_tracker"
    fun all(c: Context): List<Tx> {
        val a = JSONArray(c.getSharedPreferences(PREF, 0).getString("rows", "[]") ?: "[]")
        return (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                Tx(o.getString("id"), o.getString("wallet"), o.getString("direction"),
                    o.getDouble("amount"), o.getLong("date"), o.getString("raw"),
                    o.optDouble("balance", -1.0))
            }.getOrNull()
        }.sortedByDescending { it.date }
    }
    fun add(c: Context, tx: Tx) {
        val rows = (listOf(tx) + all(c)).distinctBy { it.id }
        val a = JSONArray()
        rows.forEach { t ->
            a.put(JSONObject().put("id",t.id).put("wallet",t.wallet)
                .put("direction",t.direction).put("amount",t.amount)
                .put("date",t.date).put("raw",t.raw).put("balance",t.balance))
        }
        c.getSharedPreferences(PREF,0).edit().putString("rows",a.toString()).apply()
    }
}

object SmsParser {
    fun parse(body: String, address: String?, date: Long): Tx? {
        val s = body.replace("\n"," ").trim()
        val l = s.lowercase(Locale.ROOT)
        val wallet = when {
            l.contains("evcplus") || l.contains("evc plus") ||
                address.orEmpty().contains("evc",true) -> "EVC Plus"
            l.contains("edahab") || l.contains("e-dahab") ||
                address.orEmpty().contains("dahab",true) -> "eDahab"
            else -> return null
        }
        val direction = when {
            listOf("ka heshay","received from","you received").any { l.contains(it) } -> "IN"
            listOf("uwareejisay","you sent","sent to","paid to").any { l.contains(it) } -> "OUT"
            else -> return null
        }
        val amountText = Regex("""(?:\$|USD\s*)\s*([0-9]+(?:[.,][0-9]{1,2})?)""",
            RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1)
            ?: Regex("""([0-9]+(?:[.,][0-9]{1,2})?)\s*(?:USD|Dollar|Dollars)""",
                RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1) ?: return null
        val amount = amountText.replace(",","").toDoubleOrNull() ?: return null
        val ref = Regex("""(?:txn\s*id|transaction\s*id|ref(?:erence)?)\s*[:#-]?\s*([A-Za-z0-9.-]+)""",
            RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1)
        val bal = Regex("""(?:your new balance is|new balance:)\s*\$?\s*([0-9]+(?:[.,][0-9]{1,2})?)""",
            RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1)?.replace(",","")?.toDoubleOrNull() ?: -1.0
        return Tx("$wallet-${ref ?: "$date-$amount-$direction"}",wallet,direction,amount,date,s,bal)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Screen() }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Screen() {
        var rows by remember { mutableStateOf(TxStore.all(this)) }
        var note by remember { mutableStateOf("Riix Sync SMS si aad u soo geliso fariimaha EVC Plus iyo eDahab.") }
        val permission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            if (it.values.any { granted -> granted } ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) {
                val n = syncSms()
                rows = TxStore.all(this)
                note = "Waxaa la helay $n transaction."
            } else note = "SMS permission lama oggolaan."
        }
        val export = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("text/csv")
        ) { uri -> if (uri != null) exportCsv(uri, rows) { note = it } }

        val evcIn = rows.filter { it.wallet=="EVC Plus" && it.direction=="IN" }.sumOf { it.amount }
        val evcOut = rows.filter { it.wallet=="EVC Plus" && it.direction=="OUT" }.sumOf { it.amount }
        val dahabIn = rows.filter { it.wallet=="eDahab" && it.direction=="IN" }.sumOf { it.amount }
        val dahabOut = rows.filter { it.wallet=="eDahab" && it.direction=="OUT" }.sumOf { it.amount }

        MaterialTheme {
            Scaffold(topBar = { TopAppBar(title = { Text("My Money Tracker") }) }) { pad ->
                LazyColumn(Modifier.fillMaxSize().padding(pad).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item { Text("EVC Plus & eDahab • USD", style = MaterialTheme.typography.titleMedium) }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Wadarta dhaqdhaqaaqa", style = MaterialTheme.typography.titleMedium)
                                Text("\$${fmt(evcIn-evcOut+dahabIn-dahabOut)}",
                                    style = MaterialTheme.typography.headlineMedium)
                                Text("Waa xisaab laga sameeyay SMS-yada la helay; ma aha live wallet balance.")
                            }
                        }
                    }
                    item { Wallet("EVC Plus",evcIn,evcOut) }
                    item { Wallet("eDahab",dahabIn,dahabOut) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val ok = ContextCompat.checkSelfPermission(this@MainActivity,
                                    Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
                                if (ok) {
                                    val n=syncSms(); rows=TxStore.all(this@MainActivity)
                                    note="Waxaa la helay $n transaction."
                                } else permission.launch(arrayOf(Manifest.permission.READ_SMS,Manifest.permission.RECEIVE_SMS))
                            }, modifier=Modifier.weight(1f)) { Text("Sync SMS") }
                            OutlinedButton(onClick={export.launch("money_tracker.csv")},
                                modifier=Modifier.weight(1f)) { Text("Export CSV") }
                        }
                    }
                    item { Text(note) }
                    item { Text("Transaction history (${rows.size})",style=MaterialTheme.typography.titleLarge) }
                    items(rows,key={it.id}) { t ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("${t.wallet} • ${if(t.direction=="IN") "Received" else "Sent"}",
                                    style=MaterialTheme.typography.titleMedium)
                                Text("${if(t.direction=="IN") "+" else "-"}\$${fmt(t.amount)}")
                                Text(SimpleDateFormat("dd MMM yyyy HH:mm",Locale.getDefault()).format(Date(t.date)))
                                Text(t.raw,style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Wallet(name:String, incoming:Double, outgoing:Double) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text(name,style=MaterialTheme.typography.titleMedium)
                Text("Lacag soo gashay: \$${fmt(incoming)}")
                Text("Lacag baxday: \$${fmt(outgoing)}")
                Text("Farqiga: \$${fmt(incoming-outgoing)}")
            }
        }
    }

    private fun syncSms(): Int {
        var count=0
        val cursor=contentResolver.query(Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS,Telephony.Sms.BODY,Telephony.Sms.DATE),
            null,null,"${Telephony.Sms.DATE} DESC")
        cursor?.use {
            val ai=it.getColumnIndex(Telephony.Sms.ADDRESS)
            val bi=it.getColumnIndex(Telephony.Sms.BODY)
            val di=it.getColumnIndex(Telephony.Sms.DATE)
            while(it.moveToNext()) {
                val tx=SmsParser.parse(it.getString(bi) ?: "",it.getString(ai),it.getLong(di)) ?: continue
                val before=TxStore.all(this).size
                TxStore.add(this,tx)
                if(TxStore.all(this).size>before) count++
            }
        }
        return count
    }

    private fun exportCsv(uri: Uri, data: List<Tx>, done:(String)->Unit) {
        runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { w ->
                w.write("Date,Wallet,Direction,Amount USD,Original SMS\n")
                data.forEach { t ->
                    val fields=listOf(
                        SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US).format(Date(t.date)),
                        t.wallet,t.direction,t.amount.toString(),t.raw)
                    w.write(fields.joinToString(",") { "\"${it.replace("\"","\"\"")}\"" }+"\n")
                }
            } ?: error("File lama furin")
        }.onSuccess { done("CSV waa la kaydiyey.") }
            .onFailure { done("Export error: ${it.message}") }
    }
    private fun fmt(v:Double)=String.format(Locale.US,"%,.2f",v)
}
