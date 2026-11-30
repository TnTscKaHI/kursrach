package ru.silver.navigator

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import ru.silver.navigator.BuildConfig
import ru.silver.navigator.network.ApiException
import ru.silver.navigator.network.ApiService
import ru.silver.navigator.network.Recommendation
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private val LightInk = Color(0xFF102A43)
private val LightBlue = Color(0xFF075985)
private val LightPaper = Color(0xFFF3F8FC)
private val LightMist = Color(0xFFE5F1F7)
private val LightSecondaryInk = Color(0xFF2F4858)
private var Ink by mutableStateOf(LightInk)
private var Blue by mutableStateOf(LightBlue)
private var Paper by mutableStateOf(LightPaper)
private var Mist by mutableStateOf(LightMist)
private var SecondaryInk by mutableStateOf(LightSecondaryInk)
private var SurfaceColor by mutableStateOf(Color.White)
private const val CHANNEL = "silver_navigator_reminders"

private fun applyPalette(dark: Boolean, highContrast: Boolean) {
    when {
        dark -> {
            Ink = Color(0xFFF5FAFF)
            Blue = Color(0xFF8AD8F3)
            Paper = Color(0xFF0E1B26)
            Mist = Color(0xFF203849)
            SecondaryInk = Color(0xFFC4D5DE)
            SurfaceColor = Color(0xFF162936)
        }
        highContrast -> {
            Ink = Color.Black
            Blue = Color(0xFF004B6B)
            Paper = Color.White
            Mist = Color(0xFFEAF5FB)
            SecondaryInk = Color(0xFF1B1B1B)
            SurfaceColor = Color.White
        }
        else -> {
            Ink = LightInk
            Blue = LightBlue
            Paper = LightPaper
            Mist = LightMist
            SecondaryInk = LightSecondaryInk
            SurfaceColor = Color.White
        }
    }
}

private enum class Screen(val title: String) {
    LOGIN("Вход"), REGISTER("Регистрация"), HOME("Главная"),
    PROFILE("Личный кабинет"), EKP("Возможности ЕКП"),
    ASSISTANT("ИИ-ассистент"), REMINDERS("Напоминания"), ACCESSIBILITY("Доступность")
}
private data class Message(val text: String, val mine: Boolean)
private data class Reminder(val id: Int, val title: String, val place: String, val dateTime: String, val timestamp: Long, val notify: Boolean)
private data class Capability(val title: String, val text: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) { super.onCreate(state); setContent { App() } }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Напоминания о записях", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(intent.getStringExtra("title") ?: "Напоминание")
            .setContentText(intent.getStringExtra("place") ?: "Пора подготовиться к записи")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()
        context.getSystemService(NotificationManager::class.java).notify(intent.getIntExtra("id", 0), notification)
    }
}

private fun scheduleReminder(context: Context, reminder: Reminder) {
    if (!reminder.notify || reminder.timestamp <= System.currentTimeMillis()) return
    val intent = Intent(context, ReminderReceiver::class.java).apply {
        putExtra("id", reminder.id); putExtra("title", reminder.title); putExtra("place", reminder.place)
    }
    val pending = PendingIntent.getBroadcast(context, reminder.id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.timestamp, pending)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun App() {
    val context = LocalContext.current
    val api = remember { ApiService(BuildConfig.API_BASE_URL) }
    val prefs = remember { context.getSharedPreferences("silver_navigator", Context.MODE_PRIVATE) }
    var screen by remember { mutableStateOf(Screen.LOGIN) }
    var restoringSession by remember { mutableStateOf(prefs.getBoolean("remember", false)) }
    var userId by remember { mutableStateOf(prefs.getInt("user_id", 0).takeIf { it > 0 }) }
    var fullName by remember { mutableStateOf(prefs.getString("name", "Анна Петрова") ?: "Анна Петрова") }
    var email by remember { mutableStateOf(prefs.getString("email", "") ?: "") }
    var birthDate by remember { mutableStateOf(prefs.getString("birth", "") ?: "") }
    var darkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
    var highContrast by remember { mutableStateOf(prefs.getBoolean("high_contrast", false)) }
    var largeText by remember { mutableStateOf(prefs.getBoolean("large_text", false)) }
    var recommendations by remember { mutableStateOf<List<Recommendation>>(emptyList()) }
    var recommendationsLoading by remember { mutableStateOf(false) }
    var startupError by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val reminders = remember { mutableStateListOf(Reminder(1, "Приём в поликлинике", "Городская поликлиника № 12", "28.11.2026, 10:30", 0, true)) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    SideEffect { applyPalette(darkMode, highContrast) }

    LaunchedEffect(Unit) {
        if (restoringSession) {
            try {
                api.health()
                if (prefs.getInt("user_id", 0) > 0) {
                    userId = prefs.getInt("user_id", 0)
                    screen = Screen.HOME
                } else {
                    restoringSession = false
                }
            } catch (exception: ApiException) {
                restoringSession = false
                prefs.edit().putBoolean("remember", false).remove("user_id").apply()
                startupError = "Сервер недоступен. Вход невозможен без подключения к серверу."
            }
        }
    }

    LaunchedEffect(screen, userId) {
        if (screen == Screen.HOME) {
            recommendationsLoading = true
            try {
                recommendations = api.recommendations()
            } catch (exception: ApiException) {
                snackbarHostState.showSnackbar(exception.message)
            } finally {
                recommendationsLoading = false
            }
        }
    }

    val baseDensity = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, baseDensity.fontScale * if (largeText) 1.18f else 1f)) {
    val appColors = if (darkMode) {
        darkColorScheme(primary = Blue, background = Paper, surface = SurfaceColor, onPrimary = LightInk, onBackground = Ink, onSurface = Ink, onSurfaceVariant = SecondaryInk, outline = SecondaryInk)
    } else {
        lightColorScheme(primary = Blue, background = Paper, surface = SurfaceColor, onPrimary = Color.White, onBackground = Ink, onSurface = Ink, onSurfaceVariant = SecondaryInk, outline = SecondaryInk)
    }
    MaterialTheme(colorScheme = appColors,
        typography = Typography(bodyLarge = androidx.compose.ui.text.TextStyle(fontSize = 18.sp), bodyMedium = androidx.compose.ui.text.TextStyle(fontSize = 17.sp),
            titleLarge = androidx.compose.ui.text.TextStyle(fontSize = 25.sp, fontWeight = FontWeight.Bold))) {
        if (restoringSession) {
            Surface(Modifier.fillMaxSize(), color = Paper) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = Blue)
                        Text("Проверяем подключение к серверу...", color = Ink, fontSize = 18.sp)
                    }
                }
            }
        } else if (screen == Screen.LOGIN || screen == Screen.REGISTER) {
            Auth(
                register = screen == Screen.REGISTER,
                initialEmail = email,
                serverError = startupError,
                submit = { e, p, n, b, remember ->
                    startupError = null
                    try {
                        val user = if (screen == Screen.REGISTER) api.register(e, n, b, p) else api.login(e, p)
                        userId = user.id
                        email = user.email
                        fullName = user.fullName
                        birthDate = user.birthDate
                        prefs.edit().putBoolean("remember", remember).putInt("user_id", user.id).putString("email", email).putString("name", fullName).putString("birth", birthDate).apply()
                        screen = Screen.HOME
                        null
                    } catch (exception: ApiException) {
                        exception.message
                    }
                },
                switch = { screen = if (screen == Screen.LOGIN) Screen.REGISTER else Screen.LOGIN }
            )
        } else {
            ModalNavigationDrawer(drawerState = drawer, drawerContent = {
                ModalDrawerSheet(drawerContainerColor = Paper) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Image(painterResource(ru.silver.navigator.R.drawable.silver_navigator_icon), "Логотип Серебряного навигатора", contentScale = ContentScale.Fit, modifier = Modifier.size(52.dp))
                        Text("Серебряный", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("навигатор", color = Blue, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text(fullName, color = Ink, fontSize = 18.sp)
                    }
                    Divider()
                    Screen.values().drop(2).forEach { item ->
                        NavigationDrawerItem(label = { Text(item.title) }, selected = screen == item,
                            onClick = { screen = item; scope.launch { drawer.close() } },
                            icon = { Icon(drawerIcon(item), item.title) }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                    }
                    TextButton(onClick = { prefs.edit().putBoolean("remember", false).remove("user_id").apply(); userId = null; screen = Screen.LOGIN; scope.launch { drawer.close() } },
                        modifier = Modifier.padding(12.dp)) { Icon(Icons.Default.ArrowBack, ""); Spacer(Modifier.width(8.dp)); Text("Выйти", color = Blue) }
                }
            }) {
                Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(snackbarHostState) }, topBar = {
                    TopAppBar(title = { Text(screen.title, color = Ink) }, navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }, modifier = Modifier.semantics { contentDescription = "Открыть меню" }) {
                            Icon(Icons.Default.Menu, "Открыть меню", tint = Blue)
                        }
                    })
                }) { padding ->
                    when (screen) {
                        Screen.HOME -> Dashboard(Modifier.padding(padding), fullName, recommendations, recommendationsLoading) { screen = Screen.ASSISTANT }
                        Screen.PROFILE -> Profile(Modifier.padding(padding), fullName, email, birthDate) { screen = Screen.EKP }
                        Screen.EKP -> Ekp(Modifier.padding(padding))
                        Screen.ASSISTANT -> Assistant(Modifier.padding(padding), api, userId, snackbarHostState)
                        Screen.ACCESSIBILITY -> AccessibilitySettings(Modifier.padding(padding), darkMode, highContrast, largeText) { dark, contrast, large ->
                            darkMode = dark
                            highContrast = contrast
                            largeText = large
                            prefs.edit().putBoolean("dark_mode", dark).putBoolean("high_contrast", contrast).putBoolean("large_text", large).apply()
                        }
                        Screen.REMINDERS -> Reminders(Modifier.padding(padding), reminders) { item ->
                            scope.launch {
                                try {
                                    val startsAt = runCatching {
                                        LocalDateTime.parse(item.dateTime.replace(", ", " "), DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")).toString()
                                    }.getOrDefault(item.dateTime)
                                    api.createReminder(ru.silver.navigator.network.ReminderPayload(item.title, item.place, startsAt, userId, item.notify))
                                    reminders.add(item)
                                    scheduleReminder(context, item)
                                } catch (exception: ApiException) {
                                    snackbarHostState.showSnackbar(exception.message)
                                }
                            }
                            if (Build.VERSION.SDK_INT >= 33 && context is Activity) context.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
    }
}
private fun drawerIcon(s: Screen) = when (s) {
    Screen.HOME -> Icons.Default.Home; Screen.PROFILE -> Icons.Default.AccountCircle; Screen.EKP -> Icons.Default.CreditCard
    Screen.ASSISTANT -> Icons.Default.Language; Screen.REMINDERS -> Icons.Default.Alarm; Screen.ACCESSIBILITY -> Icons.Default.Accessibility; else -> Icons.Default.Info
}

@Composable private fun Auth(register: Boolean, initialEmail: String, serverError: String?, submit: suspend (String, String, String, String, Boolean) -> String?, switch: () -> Unit) {
    var email by remember(initialEmail) { mutableStateOf(initialEmail) }; var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }; var birth by remember { mutableStateOf("") }; var rememberMe by remember { mutableStateOf(true) }
    var error by remember(serverError) { mutableStateOf(serverError.orEmpty()) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Surface(Modifier.fillMaxSize(), color = Paper) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Spacer(Modifier.height(28.dp)); Image(painterResource(ru.silver.navigator.R.drawable.silver_navigator_icon), "Логотип Серебряного навигатора", contentScale = ContentScale.Fit, modifier = Modifier.size(78.dp))
                Text("Серебряный", color = Ink, fontSize = 31.sp, fontWeight = FontWeight.Bold); Text("навигатор", color = Blue, fontSize = 31.sp, fontWeight = FontWeight.Bold)
                Text("Помощник по льготам и услугам Санкт-Петербурга", color = Ink, fontSize = 17.sp)
                Text(if (register) "Создание аккаунта" else "С возвращением!", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
            }
            if (register) {
                item { Field(name, { name = it }, "ФИО", Icons.Default.Person) }
                item { Field(birth, { birth = it }, "Дата рождения (ДД.ММ.ГГГГ)", Icons.Default.CalendarMonth, KeyboardType.Number) }
            }
            item { Field(email, { email = it }, "Электронная почта", Icons.Default.Email, KeyboardType.Email) }
            item { Field(password, { password = it }, "Пароль", Icons.Default.Lock, KeyboardType.Password, true) }
            if (!register) item { Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) { Checkbox(rememberMe, { rememberMe = it }); Text("Запомнить меня", color = Ink) } }
            item {
                if (error.isNotBlank()) Text(error, color = Color(0xFFB3261E), modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    val validationError = when {
                        !email.contains("@") -> "Введите корректную электронную почту"
                        register && name.isBlank() -> "Введите ФИО"
                        register && birth.isBlank() -> "Введите дату рождения"
                        password.length < 8 -> "Пароль должен содержать минимум 8 символов"
                        else -> ""
                    }
                    error = validationError
                    if (validationError.isBlank() && !loading) {
                        scope.launch {
                            loading = true
                            error = submit(email.trim(), password, name.trim(), birth.trim(), rememberMe).orEmpty()
                            loading = false
                        }
                    }
                }, enabled = !loading, colors = ButtonDefaults.buttonColors(containerColor = Blue), modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(if (loading) "Подождите..." else if (register) "Создать аккаунт" else "Войти", fontSize = 19.sp)
                }
                TextButton(onClick = switch) { Text(if (register) "Уже есть аккаунт" else "Зарегистрироваться", color = Blue, fontSize = 17.sp) }
                Image(painterResource(ru.silver.navigator.R.drawable.spb_skyline), "Силуэт Санкт-Петербурга", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().height(92.dp).alpha(0.48f))
            }
        }
    }
}
@Composable private fun Field(value: String, change: (String) -> Unit, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, type: KeyboardType = KeyboardType.Text, secret: Boolean = false) {
    OutlinedTextField(value, change, label = { Text(label, color = Ink) }, leadingIcon = { Icon(icon, null, tint = Blue) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ink, unfocusedTextColor = Ink, focusedLabelColor = Blue, unfocusedLabelColor = SecondaryInk, focusedBorderColor = Blue, unfocusedBorderColor = SecondaryInk, cursorColor = Blue, focusedLeadingIconColor = Blue, unfocusedLeadingIconColor = SecondaryInk),
        singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable private fun Dashboard(modifier: Modifier, name: String, recommendations: List<Recommendation>, loading: Boolean, open: () -> Unit) {
    LazyColumn(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Здравствуйте, $name!", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold); Text("Подборка возможностей для вас", color = Ink, fontSize = 19.sp) }
        item { Button(open, colors = ButtonDefaults.buttonColors(containerColor = Blue), modifier = Modifier.fillMaxWidth().height(56.dp)) { Icon(Icons.Default.Language, ""); Spacer(Modifier.width(10.dp)); Text("Спросить ИИ-ассистента", fontSize = 18.sp) } }
        item { Text("Рекомендации", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        if (loading) item { CircularProgressIndicator(color = Blue, modifier = Modifier.padding(20.dp)) }
        if (!loading && recommendations.isEmpty()) item { Text("Рекомендации пока недоступны. Попробуйте обновить экран позже.", color = Ink) }
        items(recommendations) { recommendation -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(recommendation.title, color = Blue, fontSize = 20.sp, fontWeight = FontWeight.Bold); Text(recommendation.text, color = Ink); Text("Подобрано сервером рекомендаций", color = SecondaryInk, fontSize = 14.sp) } } }
    }
}
@Composable private fun Profile(modifier: Modifier, name: String, email: String, birth: String, open: () -> Unit) {
    Column(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.AccountCircle, "Профиль", tint = Blue, modifier = Modifier.size(64.dp)); Spacer(Modifier.width(14.dp)); Column { Text(name, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold); Text("Получатель рекомендаций", color = Ink) } }
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Контактные данные", color = Blue, fontSize = 20.sp, fontWeight = FontWeight.Bold); Text("Почта: " + email.ifBlank { "не указана" }, color = Ink); Text("Дата рождения: " + birth.ifBlank { "не указана" }, color = Ink) } }
        Button(open, colors = ButtonDefaults.buttonColors(containerColor = Blue), modifier = Modifier.fillMaxWidth().height(54.dp)) { Icon(Icons.Default.CreditCard, ""); Spacer(Modifier.width(10.dp)); Text("Возможности моей ЕКП", fontSize = 18.sp) }
    }
}

@Composable private fun AccessibilitySettings(
    modifier: Modifier,
    darkMode: Boolean,
    highContrast: Boolean,
    largeText: Boolean,
    onChange: (Boolean, Boolean, Boolean) -> Unit
) {
    LazyColumn(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Доступность", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Настройте приложение под свои потребности. Изменения сохраняются автоматически.", color = Ink, modifier = Modifier.padding(top = 5.dp))
        }
        item { AccessibilityToggle("Тёмная тема", "Снижает яркость экрана и помогает при чувствительности к свету.", darkMode) { onChange(it, highContrast, largeText) } }
        item { AccessibilityToggle("Высокий контраст", "Использует чёрный текст и более заметные границы элементов.", highContrast) { onChange(darkMode, it, largeText) } }
        item { AccessibilityToggle("Крупный текст", "Увеличивает размер текста интерфейса.", largeText) { onChange(darkMode, highContrast, it) } }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceColor), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Поддержка управления", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Все кнопки имеют подписи для TalkBack. Голосовой ввод доступен в ИИ-ассистенте.", color = Ink)
                    Text("Для системного увеличения используйте настройки Android.", color = SecondaryInk, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable private fun AccessibilityToggle(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = SurfaceColor), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(description, color = SecondaryInk, fontSize = 15.sp)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.semantics { contentDescription = title })
        }
    }
}

@Composable private fun Ekp(modifier: Modifier) {
    val data = listOf(
        Capability("Платёжное приложение", "Оплата покупок и получение пенсий, пособий и других выплат.", Icons.Default.CreditCard),
        Capability("Оплата проезда", "Специальный тариф и запись проездных билетов в транспорте Петербурга.", Icons.Default.DirectionsBus),
        Capability("Цифровое здравоохранение", "ЕКП можно предъявить в государственных медучреждениях как аналог полиса ОМС.", Icons.Default.VerifiedUser),
        Capability("Идентификационное приложение", "ФИО, дата рождения, паспортные данные, СНИЛС, полис ОМС и фотография.", Icons.Default.Person),
        Capability("Персональные предложения", "Скидки и предложения партнёров на основе ваших интересов.", Icons.Default.ShoppingBag),
        Capability("Электронная подпись", "Квалифицированная электронная подпись на карте для цифровых документов.", Icons.Default.VerifiedUser),
        Capability("Скидки и бонусы", "Скидки у участников программы лояльности и баллы в магазине поощрений.", Icons.Default.ShoppingBag),
        Capability("Социальное обеспечение", "Перевод пенсий, пособий и мер социальной поддержки на карту.", Icons.Default.Accessibility),
        Capability("Городской диалог и афиша", "Электронные голосования и городские события Санкт-Петербурга.", Icons.Default.Language),
        Capability("Активность и сертификаты", "Мониторинг шагов, социальные сертификаты, читательский билет и льготные услуги.", Icons.Default.Event)
    )
    LazyColumn(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Возможности Единой карты петербуржца", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold); Text("Банковские, транспортные, социальные и городские сервисы.", color = Ink) }
        items(data) { c -> Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) { Icon(c.icon, c.title, tint = Blue, modifier = Modifier.size(31.dp)); Spacer(Modifier.width(14.dp)); Column { Text(c.title, color = Blue, fontSize = 19.sp, fontWeight = FontWeight.Bold); Text(c.text, color = Ink) } } } }
        item { Text("Источник: ekp.spb.ru/capabilities", color = Color(0xFF4B6475), fontSize = 14.sp) }
    }
}
@Composable private fun Assistant(modifier: Modifier, api: ApiService, userId: Int?, snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages = remember { mutableStateListOf<Message>() }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var recognizerError by remember { mutableStateOf<String?>(null) }
    val recognizer = remember(context) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    }

    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true; recognizerError = null }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { listening = false }
            override fun onError(error: Int) {
                listening = false
                recognizerError = when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Разрешите доступ к микрофону в настройках приложения"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Голосовой ввод недоступен: проверьте подключение к сети"
                    SpeechRecognizer.ERROR_NO_MATCH -> "Не удалось разобрать речь. Попробуйте ещё раз"
                    else -> "Голосовой ввод временно недоступен"
                }
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val result = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!result.isNullOrBlank()) draft = result
            }
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        onDispose { recognizer?.destroy() }
    }

    LaunchedEffect(Unit) {
        try {
            val history = api.assistantHistory(userId)
            messages.clear()
            history.forEach { reply ->
                messages.add(Message(reply.question, true))
                messages.add(Message(reply.answer, false))
            }
            if (messages.isEmpty()) {
                messages.add(Message("Здравствуйте! Я помогу разобраться с льготами, ЕКП и городскими услугами.", false))
                messages.add(Message("Например, спросите: «Какие льготы на проезд мне доступны?»", false))
            }
        } catch (exception: ApiException) {
            messages.add(Message("История пока недоступна. ${exception.message}", false))
        }
    }

    fun startVoiceInput() {
        if (recognizer == null) {
            recognizerError = "На устройстве нет службы распознавания речи"
            return
        }
        if (Build.VERSION.SDK_INT >= 23 && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (context is Activity) context.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            recognizerError = "Разрешите доступ к микрофону и нажмите кнопку ещё раз"
            return
        }
        recognizer.cancel()
        recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Скажите вопрос о льготах или услугах")
        })
    }

    fun sendMessage() {
        val question = draft.trim()
        if (question.isBlank() || loading) return
        messages.add(Message(question, true))
        draft = ""
        loading = true
        scope.launch {
            try {
                val reply = api.assistant(question, userId)
                messages.add(Message(reply.answer, false))
            } catch (exception: ApiException) {
                messages.add(Message("Не удалось получить ответ. ${exception.message}", false))
                snackbarHostState.showSnackbar(exception.message)
            } finally {
                loading = false
            }
        }
    }

    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("История обращений", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (recognizerError != null) Text(recognizerError.orEmpty(), color = Color(0xFF9B1C1C), fontSize = 15.sp)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { message ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.mine) Arrangement.End else Arrangement.Start) {
                    Surface(color = if (message.mine) Mist else SurfaceColor, shape = RoundedCornerShape(16.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth(.88f)) {
                        Text(message.text, color = Ink, modifier = Modifier.padding(14.dp), fontSize = 17.sp)
                    }
                }
            }
            if (loading) item { CircularProgressIndicator(color = Blue, modifier = Modifier.padding(12.dp)) }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text("Напишите вопрос") },
                modifier = Modifier.weight(1f),
                maxLines = 3,
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ink, unfocusedTextColor = Ink, focusedLabelColor = Blue, unfocusedLabelColor = SecondaryInk, focusedBorderColor = Blue, unfocusedBorderColor = SecondaryInk, cursorColor = Blue),
                trailingIcon = { IconButton(onClick = { startVoiceInput() }, modifier = Modifier.semantics { contentDescription = "Говорить" }) { Icon(if (listening) Icons.Default.Stop else Icons.Default.Mic, "Голосовой ввод", tint = if (listening) Color(0xFF9B1C1C) else Blue) } }
            )
            IconButton(onClick = { sendMessage() }, enabled = !loading, modifier = Modifier.size(56.dp).semantics { contentDescription = "Отправить вопрос" }) { Icon(Icons.Default.Send, "Отправить", tint = Blue) }
        }
    }
}
@Composable private fun Reminders(modifier: Modifier, reminders: MutableList<Reminder>, add: (Reminder) -> Unit) {
    var show by remember { mutableStateOf(false) }; var enabled by remember { mutableStateOf(true) }
    Column(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Мои напоминания", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold); Text("Важные записи и визиты", color = Ink) }; Icon(Icons.Default.Notifications, "Уведомления", tint = Blue, modifier = Modifier.size(34.dp)) }
        Card(colors = CardDefaults.cardColors(containerColor = Mist), modifier = Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Notifications, ""); Spacer(Modifier.width(8.dp)); Text("Уведомления", color = Ink, modifier = Modifier.weight(1f)); Switch(enabled, { enabled = it }) } }
        Button({ show = true }, colors = ButtonDefaults.buttonColors(containerColor = Blue), modifier = Modifier.fillMaxWidth().height(54.dp)) { Icon(Icons.Default.CalendarMonth, ""); Spacer(Modifier.width(8.dp)); Text("Добавить запись", fontSize = 18.sp) }
        reminders.forEach { r -> Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) { Icon(Icons.Default.Event, "Запись", tint = Blue, modifier = Modifier.size(30.dp)); Spacer(Modifier.width(12.dp)); Column { Text(r.title, color = Blue, fontSize = 19.sp, fontWeight = FontWeight.Bold); Text(r.dateTime, color = Ink, fontSize = 18.sp); Text(r.place, color = Ink); Text(if (enabled) "Напоминание будет отправлено" else "Уведомления отключены", color = Color(0xFF4B6475), fontSize = 14.sp) } } } }
    }
    if (show) ReminderDialog({ show = false }, { t, p, d, time -> val parsed = LocalDateTime.parse(d + " " + time, DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")); add(Reminder((reminders.maxOfOrNull { it.id } ?: 0) + 1, t, p, d + ", " + time, parsed.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), enabled)); show = false })
}
@Composable private fun ReminderDialog(close: () -> Unit, create: (String, String, String, String) -> Unit) {
    var title by remember { mutableStateOf("") }; var place by remember { mutableStateOf("") }; var date by remember { mutableStateOf("28.11.2026") }; var time by remember { mutableStateOf("10:30") }; var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("Новая запись", color = Ink, fontSize = 23.sp) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(title, { title = it }, label = { Text("Название") }, singleLine = true); OutlinedTextField(place, { place = it }, label = { Text("Место") }, singleLine = true); OutlinedTextField(date, { date = it }, label = { Text("Дата (ДД.ММ.ГГГГ)") }, singleLine = true); OutlinedTextField(time, { time = it }, label = { Text("Время (ЧЧ:ММ)") }, singleLine = true); if (error.isNotBlank()) Text(error, color = Color(0xFFB3261E)) }
    }, confirmButton = { Button({ try { if (title.isBlank()) throw IllegalArgumentException("Введите название записи"); LocalDateTime.parse(date + " " + time, DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")); create(title.trim(), place.trim(), date.trim(), time.trim()) } catch (_: DateTimeParseException) { error = "Проверьте дату и время" } catch (e: IllegalArgumentException) { error = e.message ?: "Проверьте данные" } }, colors = ButtonDefaults.buttonColors(containerColor = Blue)) { Text("Сохранить") } }, dismissButton = { TextButton(close) { Text("Отмена", color = Blue) } })
}
