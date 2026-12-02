package ru.silver.navigator

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val CERTIFICATE_LIMIT = 150_000
private const val PROGRAM_URL = "https://ekp.spb.ru/silverage"
private const val BANKS_URL = "https://ekp.spb.ru/getcard"
private const val APPLICATION_URL = "https://gu.spb.ru/732071/"
private const val BALANCE_GUIDE = "https://ekp.spb.ru/assets/static/instruction_silver_age.4Le6B4WB.pdf"
private val russian = Locale.forLanguageTag("ru-RU")
private val journalDate = DateTimeFormatter.ofPattern("d MMMM uuuu", russian)

internal data class Museum(val name: String, val address: String, val phone: String, val website: String)

private val museums = listOf(
    Museum(
        "Государственный Эрмитаж", "Дворцовая площадь, 2", "+7 (812) 710-90-79",
        "https://www.hermitagemuseum.org/news/news_70_25"
    ),
    Museum(
        "Петропавловская крепость", "Петропавловская крепость, 3, лит. А", "+7 (812) 230-64-31",
        "https://spbmuseum.ru/themuseum/museum_complex/peterpaul_fortress/"
    ),
    Museum(
        "Музей «Анна Ахматова. Серебряный век»", "Автовская улица, 14", "+7 (812) 785-04-42",
        "https://akhmatova-museum.ru/"
    )
)

internal data class CertificateOperation(val amount: Int, val description: String, val date: LocalDate)

internal data class CertificateJournal(
    val lastDigits: String = "",
    val issuer: String = "",
    val operations: List<CertificateOperation> = emptyList()
) {
    val balance: Int get() = operations.sumOf { it.amount }

    fun withOperation(amount: Int, description: String): CertificateJournal? {
        if (amount == 0 || amount !in -CERTIFICATE_LIMIT..CERTIFICATE_LIMIT ||
            balance + amount !in 0..CERTIFICATE_LIMIT
        ) return null
        return copy(operations = operations + CertificateOperation(amount, description, LocalDate.now()))
    }

    companion object {
        fun load(prefs: SharedPreferences, userId: Int): CertificateJournal {
            val saved = prefs.getString("certificate_$userId", null) ?: return CertificateJournal()
            return try {
                val json = JSONObject(saved)
                val items = json.getJSONArray("operations")
                val operations = List(items.length()) { index ->
                    val item = items.getJSONObject(index)
                    CertificateOperation(item.getInt("amount"), item.getString("description"), LocalDate.parse(item.getString("date")))
                }
                CertificateJournal(json.getString("digits"), json.optString("issuer"), operations)
            } catch (_: IllegalArgumentException) {
                CertificateJournal()
            } catch (_: java.time.format.DateTimeParseException) {
                CertificateJournal()
            } catch (_: JSONException) {
                CertificateJournal()
            }
        }
    }

    fun save(prefs: SharedPreferences, userId: Int) {
        val items = JSONArray()
        operations.forEach { operation ->
            items.put(JSONObject().put("amount", operation.amount).put("description", operation.description)
                .put("date", operation.date.toString()))
        }
        val data = JSONObject().put("digits", lastDigits).put("issuer", issuer).put("operations", items)
        prefs.edit().putString("certificate_$userId", data.toString()).apply()
    }
}

internal fun parseRubles(input: String): Int? {
    val value = input.trim()
    if (!Regex("[0-9]{1,4}([,.][0-9]{1,2})?").matches(value)) return null
    val parts = value.replace(',', '.').split('.')
    return parts[0].toInt() * 100 + (parts.getOrNull(1)?.padEnd(2, '0')?.toInt() ?: 0)
}

private fun rubles(amount: Int): String {
    val format = NumberFormat.getNumberInstance(russian)
    format.maximumFractionDigits = 2
    format.minimumFractionDigits = if (amount % 100 == 0) 0 else 2
    return format.format(amount / 100.0) + "\u00A0₽"
}

@Composable
internal fun SilverAgeScreen(
    modifier: Modifier,
    journal: CertificateJournal,
    save: (CertificateJournal) -> Unit,
    showMuseums: () -> Unit,
    showHelp: () -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    var credit by remember { mutableStateOf<Boolean?>(null) }
    val context = LocalContext.current

    LazyColumn(
        modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            val detail = listOfNotNull(journal.issuer.takeIf(String::isNotBlank),
                journal.lastDigits.takeIf(String::isNotBlank)?.let { "•••• $it" })
                .joinToString("  ").ifBlank { null }
            EkpArtwork(silver = true, detail = detail)
        }
        item {
            NavigatorCard(Modifier.fillMaxWidth(), CardTone.Blue) {
                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Остаток по вашим записям")
                    Text(rubles(journal.balance), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Номинал сертификата — 1 500 ₽ в год. Вносите начисления и траты вручную.")
                    TextButton(onClick = { openNavigatorLink(context, BALANCE_GUIDE) }) {
                        Text("Как узнать официальный остаток")
                    }
                }
            }
        }
        item {
            NavigatorRow(
                if (journal.lastDigits.isEmpty()) "Добавить данные карты" else "Изменить данные карты",
                Icons.Default.CreditCard, onClick = { editing = true }
            )
        }
        if (journal.lastDigits.isNotEmpty()) {
            item { NavigatorButton("Записать трату", Icons.Default.Remove, enabled = journal.balance > 0) { credit = false } }
            item {
                OutlinedButton(
                    onClick = { credit = true }, enabled = journal.balance < CERTIFICATE_LIMIT,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("Записать пополнение") }
            }
        }
        item { NavigatorRow("Музеи по сертификату", Icons.Default.AccountBalance, onClick = showMuseums) }
        item { NavigatorRow("Как оформить карту и сертификат", Icons.Default.Info, onClick = showHelp) }
        item {
            NavigatorHeading("История операций")
            if (journal.operations.isEmpty()) Text("Записей пока нет.", modifier = Modifier.padding(top = 6.dp))
        }
        items(journal.operations.asReversed()) {
            val sign = if (it.amount > 0) "+" else "−"
            NavigatorRow(
                (if (it.amount > 0) "Пополнение" else "Трата") + "  " + sign + rubles(kotlin.math.abs(it.amount)),
                if (it.amount > 0) Icons.Default.Add else Icons.Default.Remove,
                listOf(it.date.format(journalDate), it.description).filter(String::isNotBlank).joinToString("\n")
            )
        }
    }
    if (editing) CertificateCardDialog(journal, { editing = false }) {
        save(it)
        editing = false
    }
    credit?.let { adding ->
        CertificateOperationDialog(journal, adding, { credit = null }) {
            save(it)
            credit = null
        }
    }
}

@Composable
private fun CertificateCardDialog(journal: CertificateJournal, close: () -> Unit, save: (CertificateJournal) -> Unit) {
    var digits by remember { mutableStateOf(journal.lastDigits) }
    var issuer by remember { mutableStateOf(journal.issuer) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Данные карты") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Эти данные хранятся на устройстве.")
                Field(digits, { digits = it.filter { char -> char in '0'..'9' }.take(4) },
                    "Последние 4 цифры", Icons.Default.CreditCard, KeyboardType.Number)
                Field(issuer, { issuer = it.take(50) }, "Банк (необязательно)", Icons.Default.AccountBalance)
            }
        },
        confirmButton = {
            Button(onClick = { save(journal.copy(lastDigits = digits, issuer = issuer.trim())) },
                enabled = digits.length == 4) { Text("Сохранить") }
        },
        dismissButton = { TextButton(close) { Text("Отмена") } }
    )
}

@Composable
private fun CertificateOperationDialog(
    journal: CertificateJournal,
    credit: Boolean,
    close: () -> Unit,
    save: (CertificateJournal) -> Unit
) {
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val maximum = if (credit) CERTIFICATE_LIMIT - journal.balance else journal.balance
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (credit) "Записать пополнение" else "Записать трату") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Можно записать до " + rubles(maximum))
                Field(amount, { amount = it.take(8); error = null }, "Сумма в рублях", Icons.Default.Payments,
                    KeyboardType.Decimal, hint = "Например, 250,50")
                Field(note, { note = it.take(100) }, "Комментарий (необязательно)", Icons.Default.Edit)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val amountInKopecks = parseRubles(amount)
                if (amountInKopecks == null || amountInKopecks !in 1..maximum) {
                    error = "Введите сумму больше нуля и не больше " + rubles(maximum)
                } else {
                    journal.withOperation(if (credit) amountInKopecks else -amountInKopecks, note.trim())?.let(save)
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(close) { Text("Отмена") } }
    )
}

@Composable
internal fun MuseumsScreen(modifier: Modifier, planVisit: (Museum) -> Unit) {
    val context = LocalContext.current
    LazyColumn(
        modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            NavigatorCard(Modifier.fillMaxWidth(), CardTone.Blue) {
                Text(
                    "По сертификату билеты оформляют в кассе. Если нужна экскурсия или визит по времени, уточните порядок записи у музея.",
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        items(museums, key = { it.name }) { museum ->
            NavigatorCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(museum.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(museum.address)
                    TextButton(
                        onClick = { openNavigatorLink(context, "tel:" + museum.phone.filter { it == '+' || it.isDigit() }) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.Phone, null)
                        Spacer(Modifier.width(8.dp))
                        Text(museum.phone)
                    }
                    TextButton(onClick = { openNavigatorLink(context, museum.website) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Сайт музея")
                    }
                    NavigatorButton("Запланировать визит", Icons.Default.CalendarMonth) { planVisit(museum) }
                }
            }
        }
        item {
            NavigatorRow("Полный список музеев на портале ЕКП", Icons.AutoMirrored.Filled.OpenInNew) {
                openNavigatorLink(context, PROGRAM_URL)
            }
        }
    }
}

@Composable
internal fun CertificateHelpScreen(modifier: Modifier) {
    val context = LocalContext.current
    LazyColumn(
        modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { NavigatorHeading("Получите ЕКП") }
        item { Text("Карту оформляют в банках-партнёрах. Если у вас уже есть действующая ЕКП, к ней тоже можно привязать сертификат.") }
        item { NavigatorRow("Банки и документы для ЕКП", Icons.Default.AccountBalance) { openNavigatorLink(context, BANKS_URL) } }
        item { NavigatorHeading("Подайте заявление на сертификат") }
        item {
            Text("Сертификат доступен держателям ЕКП с постоянной регистрацией в Санкт-Петербурге: женщинам от 55 лет и мужчинам от 60 лет.")
            Spacer(Modifier.height(8.dp))
            Text("Подготовьте паспорт, СНИЛС и реквизиты ЕКП.")
        }
        item { NavigatorRow("МФЦ «Мои документы»", Icons.Default.Place, "Найти ближайший центр") { openNavigatorLink(context, "https://gu.spb.ru/mfc/") } }
        item { NavigatorRow("Госуслуги Санкт-Петербурга", Icons.Default.Description, "Подать заявление онлайн") { openNavigatorLink(context, APPLICATION_URL) } }
        item { NavigatorRow("Районная администрация", Icons.Default.AccountBalance, "Найти контакты своего района") { openNavigatorLink(context, "https://www.gov.spb.ru/gov/terr/") } }
        item { NavigatorRow("Условия и список музеев на ЕКП", Icons.AutoMirrored.Filled.OpenInNew) { openNavigatorLink(context, PROGRAM_URL) } }
    }
}
