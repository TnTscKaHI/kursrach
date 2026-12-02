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
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import ru.silver.navigator.BuildConfig
import ru.silver.navigator.network.ApiException
import ru.silver.navigator.network.ApiService
import ru.silver.navigator.network.AuthUser
import ru.silver.navigator.network.ProfileUpdate
import ru.silver.navigator.network.Recommendation
import ru.silver.navigator.network.ReminderPayload
import ru.silver.navigator.network.SavedReminder
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

private val LightInk = Color(0xFF0B213B)
private val LightBlue = Color(0xFF124A6D)
private val LightPaper = Color(0xFFF2F6FB)
private val LightMist = Color(0xFFD8EAF9)
private val LightSecondaryInk = Color(0xFF2F4858)
private val Ink @Composable get() = MaterialTheme.colorScheme.onSurface
private val Blue @Composable get() = MaterialTheme.colorScheme.primary
private val Paper @Composable get() = MaterialTheme.colorScheme.background
private val Mist @Composable get() = MaterialTheme.colorScheme.secondaryContainer
private val SecondaryInk @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val SurfaceColor @Composable get() = MaterialTheme.colorScheme.surface
private const val CHANNEL = "silver_navigator_reminders"

private fun appColorScheme(dark: Boolean, highContrast: Boolean): ColorScheme {
    val ink = when {
        dark && highContrast -> Color.White
        dark -> Color(0xFFF5FAFF)
        highContrast -> Color.Black
        else -> LightInk
    }
    val primary = when {
        dark && highContrast -> Color(0xFFB4ECFF)
        dark -> Color(0xFF8AD8F3)
        highContrast -> Color(0xFF004B6B)
        else -> LightBlue
    }
    val background = when {
        dark && highContrast -> Color.Black
        dark -> Color(0xFF0E1B26)
        highContrast -> Color.White
        else -> LightPaper
    }
    val surface = when {
        dark && highContrast -> Color(0xFF111111)
        dark -> Color(0xFF162936)
        else -> Color.White
    }
    val container = when {
        dark && highContrast -> Color(0xFF252525)
        dark -> Color(0xFF203849)
        highContrast -> Color(0xFFEAF5FB)
        else -> LightMist
    }
    val secondaryInk = when {
        highContrast -> ink
        dark -> Color(0xFFC4D5DE)
        else -> LightSecondaryInk
    }
    val defaults = if (dark) darkColorScheme() else lightColorScheme()
    return defaults.copy(
        primary = primary,
        onPrimary = if (dark) LightInk else Color.White,
        background = background,
        onBackground = ink,
        surface = surface,
        onSurface = ink,
        surfaceVariant = container,
        onSurfaceVariant = secondaryInk,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = container,
        secondaryContainer = container,
        onSecondaryContainer = ink,
        outline = secondaryInk,
        outlineVariant = when {
            highContrast -> secondaryInk
            dark -> Color(0xFF365161)
            else -> Color(0xFFDCE6EF)
        }
    )
}

private enum class Screen(val title: String) {
    LOGIN("Вход"), REGISTER("Регистрация"), HOME("Главная"),
    PROFILE("Личный кабинет"), EKP("Возможности ЕКП"),
    ASSISTANT("ИИ-ассистент"), REMINDERS("Мои напоминания"), ACCESSIBILITY("Настройки доступности"),
    SILVER("Серебряный возраст"), MUSEUMS("Музеи по сертификату"), CERTIFICATE_HELP("Как оформить")
}
private data class Message(val text: String, val mine: Boolean)
private data class Reminder(val id: Int, val title: String, val place: String, val startsAt: LocalDateTime, val notify: Boolean) {
    val timestamp: Long get() = startsAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
private data class ReminderDraft(val title: String = "", val place: String = "")
private data class Capability(val title: String, val text: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val reminderDateFormat = DateTimeFormatter.ofPattern("dd.MM.uuuu")
private val reminderTimeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val reminderInputFormat = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm").withResolverStyle(ResolverStyle.STRICT)

private val drawerScreens = listOf(Screen.HOME, Screen.EKP, Screen.SILVER, Screen.REMINDERS, Screen.PROFILE, Screen.ACCESSIBILITY)

private fun Screen.parentScreen(): Screen = when (this) {
    Screen.MUSEUMS, Screen.CERTIFICATE_HELP -> Screen.SILVER
    else -> Screen.HOME
}

private fun SavedReminder.toReminder(): Reminder? = try {
    Reminder(id, title, place, LocalDateTime.parse(startsAt), notificationsEnabled)
} catch (_: DateTimeParseException) {
    null
}

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        setContent {
            App { dark ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
    }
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
@Composable private fun App(updateSystemBars: (Boolean) -> Unit) {
    val context = LocalContext.current
    val api = remember { ApiService(BuildConfig.API_BASE_URL) }
    val prefs = remember { context.getSharedPreferences("silver_navigator", Context.MODE_PRIVATE) }
    var screen by remember { mutableStateOf(Screen.LOGIN) }
    var restoringSession by remember { mutableStateOf(prefs.getBoolean("remember", false)) }
    var userId by remember { mutableStateOf(prefs.getInt("user_id", 0).takeIf { it > 0 && restoringSession }) }
    var fullName by remember { mutableStateOf(prefs.getString("name", "Анна Петрова") ?: "Анна Петрова") }
    var email by remember { mutableStateOf(prefs.getString("email", "") ?: "") }
    var birthDate by remember { mutableStateOf(prefs.getString("birth", "") ?: "") }
    var avatar by remember { mutableStateOf(prefs.getString("avatar", null)) }
    var darkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
    var highContrast by remember { mutableStateOf(prefs.getBoolean("high_contrast", false)) }
    var largeText by remember { mutableStateOf(prefs.getBoolean("large_text", false)) }
    var recommendations by remember { mutableStateOf<List<Recommendation>>(emptyList()) }
    var recommendationsLoading by remember { mutableStateOf(false) }
    var startupError by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val reminders = remember(userId) { mutableStateListOf<Reminder>() }
    var reminderLoading by remember(userId) { mutableStateOf(userId != null) }
    var reminderError by remember(userId) { mutableStateOf<String?>(null) }
    var reminderRefresh by remember(userId) { mutableIntStateOf(0) }
    var reminderDraft by remember(userId) { mutableStateOf<ReminderDraft?>(null) }
    var journal by remember(userId) { mutableStateOf(userId?.let { CertificateJournal.load(prefs, it) } ?: CertificateJournal()) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    SideEffect { updateSystemBars(darkMode) }

    fun applyProfile(user: AuthUser, remember: Boolean) {
        userId = user.id
        email = user.email
        fullName = user.fullName
        birthDate = user.birthDate
        avatar = user.avatar
        prefs.edit().putBoolean("remember", remember).putInt("user_id", user.id)
            .putString("email", user.email).putString("name", user.fullName)
            .putString("birth", user.birthDate).putString("avatar", user.avatar.takeIf { remember }).apply()
    }

    LaunchedEffect(Unit) {
        if (restoringSession) {
            try {
                api.health()
                if (prefs.getInt("user_id", 0) > 0) {
                    userId = prefs.getInt("user_id", 0)
                    screen = Screen.HOME
                }
            } catch (exception: ApiException) {
                prefs.edit().putBoolean("remember", false).remove("user_id").remove("avatar").apply()
                userId = null
                startupError = "Сервер недоступен. Вход невозможен без подключения к серверу."
            } finally {
                restoringSession = false
            }
        }
    }

    LaunchedEffect(userId, reminderRefresh) {
        val id = userId ?: return@LaunchedEffect
        reminderLoading = true
        reminderError = null
        try {
            val stored = api.reminders(id).mapNotNull { it.toReminder() }
            val locallyAdded = reminders.filter { current -> stored.none { it.id == current.id } }
            reminders.clear()
            reminders.addAll(stored + locallyAdded)
        } catch (_: ApiException) {
            reminderError = "Не удалось загрузить напоминания"
        } finally {
            reminderLoading = false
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
    val appColors = remember(darkMode, highContrast) { appColorScheme(darkMode, highContrast) }
    MaterialTheme(
        colorScheme = appColors,
        typography = Typography(
            bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
            titleLarge = TextStyle(fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
            titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
        ),
        shapes = Shapes(medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp))
    ) {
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
                    try {
                        val user = if (screen == Screen.REGISTER) api.register(e, n, b, p) else api.login(e, p)
                        applyProfile(user, remember)
                        startupError = null
                        screen = Screen.HOME
                        null
                    } catch (exception: ApiException) {
                        exception.message
                    }
                },
                switch = {
                    startupError = null
                    screen = if (screen == Screen.LOGIN) Screen.REGISTER else Screen.LOGIN
                }
            )
        } else {
            BackHandler(enabled = drawer.isOpen || screen != Screen.HOME) {
                if (drawer.isOpen) scope.launch { drawer.close() }
                else screen = screen.parentScreen()
            }
            ModalNavigationDrawer(drawerState = drawer, drawerContent = {
                ModalDrawerSheet(drawerContainerColor = SurfaceColor) {
                    Column(
                        Modifier.widthIn(max = 306.dp).verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        NavigatorBrand(compact = true)
                        HorizontalDivider(Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                        drawerScreens.forEach { item ->
                            val selected = screen == item || item == Screen.SILVER && screen.parentScreen() == Screen.SILVER
                            NavigationDrawerItem(
                                label = { Text(item.title, style = MaterialTheme.typography.bodyLarge) },
                                selected = selected,
                                onClick = { screen = item; scope.launch { drawer.close() } },
                                icon = { Icon(drawerIcon(item), null, tint = Blue) },
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                        NavigationDrawerItem(
                            label = { Text("Выйти", style = MaterialTheme.typography.bodyLarge) },
                            selected = false,
                            onClick = {
                                prefs.edit().putBoolean("remember", false).remove("user_id").remove("avatar").apply()
                                userId = null
                                avatar = null
                                screen = Screen.LOGIN
                                scope.launch { drawer.snapTo(DrawerValue.Closed) }
                            },
                            icon = { Icon(Icons.AutoMirrored.Filled.ExitToApp, null, tint = Blue) },
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                        NavigatorSkyline(Modifier.fillMaxWidth().height(62.dp))
                    }
                }
            }) {
                Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(snackbarHostState) }, topBar = {
                    TopAppBar(
                        title = { if (screen != Screen.HOME) Text(screen.title, style = MaterialTheme.typography.titleMedium) },
                        navigationIcon = {
                            if (screen == Screen.HOME) {
                                IconButton(onClick = { scope.launch { drawer.open() } }) {
                                    Icon(Icons.Default.Menu, "Открыть меню", tint = Blue)
                                }
                            } else {
                                IconButton(onClick = { screen = screen.parentScreen() }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = Blue)
                                }
                            }
                        },
                        actions = {
                            if (screen == Screen.HOME) {
                                IconButton(onClick = { screen = Screen.REMINDERS }) {
                                    Icon(Icons.Default.Notifications, "Мои напоминания", tint = Blue)
                                }
                            } else {
                                IconButton(onClick = { scope.launch { drawer.open() } }) {
                                    Icon(Icons.Default.Menu, "Открыть меню", tint = Blue)
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)
                    )
                }) { padding ->
                    val content = Modifier.padding(padding)
                    val nextReminder = reminders.filter { it.timestamp >= System.currentTimeMillis() }.minByOrNull { it.startsAt }
                    when (screen) {
                        Screen.HOME -> Dashboard(
                            content, fullName, recommendations, recommendationsLoading, nextReminder,
                            openEkp = { screen = Screen.EKP },
                            openSilver = { screen = Screen.SILVER },
                            openReminders = { screen = Screen.REMINDERS }
                        )
                        Screen.PROFILE -> Profile(
                            content, fullName, email, birthDate, avatar,
                            open = { screen = Screen.EKP },
                            save = { update ->
                                val id = userId ?: throw ApiException(message = "Войдите в аккаунт снова")
                                val user = api.updateProfile(id, email, update)
                                applyProfile(user, prefs.getBoolean("remember", false))
                            }
                        )
                        Screen.EKP -> Ekp(content) { screen = Screen.SILVER }
                        Screen.SILVER -> SilverAgeScreen(
                            content, journal,
                            save = { updated -> userId?.let { updated.save(prefs, it); journal = updated } },
                            showMuseums = { screen = Screen.MUSEUMS },
                            showHelp = { screen = Screen.CERTIFICATE_HELP }
                        )
                        Screen.MUSEUMS -> MuseumsScreen(content) { museum ->
                            reminderDraft = ReminderDraft(museum.name, museum.address)
                        }
                        Screen.CERTIFICATE_HELP -> CertificateHelpScreen(content)
                        Screen.ASSISTANT -> Assistant(content, api, userId, snackbarHostState)
                        Screen.ACCESSIBILITY -> AccessibilitySettings(content, darkMode, highContrast, largeText) { dark, contrast, large ->
                            darkMode = dark
                            highContrast = contrast
                            largeText = large
                            prefs.edit().putBoolean("dark_mode", dark).putBoolean("high_contrast", contrast).putBoolean("large_text", large).apply()
                        }
                        Screen.REMINDERS -> Reminders(
                            content, reminders, reminderLoading, reminderError,
                            refresh = { reminderRefresh++ },
                            add = { reminderDraft = ReminderDraft() }
                        )
                        else -> Unit
                    }
                    reminderDraft?.let { draft ->
                        ReminderDialog(draft, close = { reminderDraft = null }) { title, place, date, notify ->
                            val id = userId ?: throw ApiException(message = "Войдите в аккаунт снова")
                            val savedId = api.createReminder(ReminderPayload(title, place, date.toString(), id, notify))
                            if (userId == id) {
                                val newReminder = Reminder(savedId, title, place, date, notify)
                                if (reminders.none { it.id == savedId }) reminders.add(newReminder)
                                scheduleReminder(context, newReminder)
                                if (notify && Build.VERSION.SDK_INT >= 33 && context is Activity &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    context.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
                                }
                                screen = Screen.REMINDERS
                            }
                        }
                    }
                }
            }
        }
    }
    }
}
private fun drawerIcon(s: Screen) = when (s) {
    Screen.HOME -> Icons.Default.Home; Screen.PROFILE -> Icons.Default.AccountCircle; Screen.EKP -> Icons.Default.CreditCard
    Screen.SILVER -> Icons.Default.AccountBalance; Screen.REMINDERS -> Icons.Default.CalendarMonth
    Screen.ACCESSIBILITY -> Icons.Default.Settings; else -> Icons.Default.Info
}

@Composable private fun Auth(register: Boolean, initialEmail: String, serverError: String?, submit: suspend (String, String, String, String, Boolean) -> String?, switch: () -> Unit) {
    var email by remember(initialEmail) { mutableStateOf(initialEmail) }
    var password by remember(register) { mutableStateOf("") }
    var repeatedPassword by remember(register) { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var birth by remember { mutableStateOf("") }
    var rememberMe by remember { mutableStateOf(true) }
    var error by remember(serverError) { mutableStateOf(serverError.orEmpty()) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = register && !loading, onBack = switch)
    Surface(Modifier.fillMaxSize(), color = Paper) {
        LazyColumn(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Mist, Paper, Paper)))
                .safeDrawingPadding().imePadding(),
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                if (register) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(switch, enabled = !loading) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад ко входу", tint = Blue)
                        }
                        NavigatorHeading("Регистрация")
                    }
                } else {
                    Spacer(Modifier.height(12.dp))
                    NavigatorBrand()
                    NavigatorSkyline(Modifier.fillMaxWidth().height(80.dp))
                }
            }
            if (register) {
                item { Field(name, { name = it }, "ФИО", Icons.Default.Person) }
                item { BirthDateField(birth, { birth = it }) }
            }
            item {
                if (register) EmailField(email, { email = it })
                else Field(email, { email = it }, "Электронная почта", Icons.Default.Email, KeyboardType.Email)
            }
            item { Field(password, { password = it }, "Пароль", Icons.Default.Lock, KeyboardType.Password, true) }
            if (register) {
                item { Field(repeatedPassword, { repeatedPassword = it }, "Повторите пароль", Icons.Default.Lock, KeyboardType.Password, true) }
            } else {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Checkbox(rememberMe, { rememberMe = it })
                        Text("Запомнить меня")
                    }
                }
            }
            item {
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth())
                NavigatorButton(
                    if (loading) "Подождите…" else if (register) "Создать аккаунт" else "Войти", enabled = !loading
                ) {
                    val parsedBirth = if (register) parseBirthDate(birth) else null
                    error = if (register) {
                        profileFieldsError(name, email, parsedBirth) ?: passwordError(password)
                            ?: if (password != repeatedPassword) "Пароли не совпадают" else ""
                    } else {
                        when {
                            !email.contains("@") -> "Введите корректную электронную почту"
                            password.length < 8 -> "Пароль должен содержать минимум 8 символов"
                            else -> ""
                        }
                    }
                    if (error.isBlank() && !loading) {
                        scope.launch {
                            loading = true
                            try {
                                error = submit(email.trim(), password, name.trim(), parsedBirth?.toString().orEmpty(), rememberMe).orEmpty()
                            } finally {
                                loading = false
                            }
                        }
                    }
                }
            }
            item {
                if (!register) HorizontalDivider(Modifier.padding(top = 4.dp))
                TextButton(onClick = switch, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                    Text(if (register) "Уже есть аккаунт" else "Зарегистрироваться", fontSize = 17.sp)
                }
                if (register) NavigatorSkyline(Modifier.fillMaxWidth().height(74.dp))
            }
        }
    }
}
@Composable private fun Dashboard(
    modifier: Modifier,
    name: String,
    recommendations: List<Recommendation>,
    loading: Boolean,
    nextReminder: Reminder?,
    openEkp: () -> Unit,
    openSilver: () -> Unit,
    openReminders: () -> Unit
) {
    var details by remember { mutableStateOf<Recommendation?>(null) }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Здравствуйте,\n${name.trim()}!", color = Ink, fontSize = 28.sp,
                lineHeight = 34.sp, fontWeight = FontWeight.Bold
            )
        }
        item {
            NavigatorRow("Ваши возможности", Icons.Default.Star,
                "Льготы и сервисы Единой карты петербуржца", CardTone.Green, openEkp)
        }
        item { NavigatorHeading("Рекомендуем") }
        if (loading) item { CircularProgressIndicator(Modifier.padding(10.dp)) }
        if (!loading && recommendations.isEmpty()) item { Text("Рекомендации пока недоступны.") }
        items(recommendations) { recommendation ->
            val icon = when (recommendation.kind) {
                "transport" -> Icons.Default.DirectionsBus
                "housing" -> Icons.Default.Home
                "health" -> Icons.Default.LocalHospital
                else -> Icons.Default.Star
            }
            NavigatorRow(recommendation.title, icon, onClick = { details = recommendation })
        }
        if (nextReminder != null) {
            item {
                NavigatorRow("Ближайшая запись", Icons.Default.CalendarMonth,
                    nextReminder.title + "\n" + formatReminderDate(nextReminder.startsAt), CardTone.Blue, openReminders)
            }
        }
        item { NavigatorButton("Открыть «Серебряный возраст»", Icons.Default.CreditCard, onClick = openSilver) }
    }
    details?.let { recommendation ->
        AlertDialog(
            onDismissRequest = { details = null }, title = { Text(recommendation.title) },
            text = { Text(recommendation.text) },
            confirmButton = { TextButton({ details = null }) { Text("Закрыть") } }
        )
    }
}
@Composable private fun Profile(
    modifier: Modifier,
    name: String,
    email: String,
    birth: String,
    avatar: String?,
    open: () -> Unit,
    save: suspend (ProfileUpdate) -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ProfileAvatar(avatar)
            Text(name, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        NavigatorCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Контактные данные", color = Blue, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Почта: " + email.ifBlank { "не указана" }, color = Ink)
                Text("Дата рождения: " + displayBirthDate(birth).ifBlank { "не указана" }, color = Ink)
            }
        }
        OutlinedButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
            Text("Редактировать профиль", fontSize = 18.sp)
        }
        NavigatorButton("Возможности моей ЕКП", Icons.Default.CreditCard, onClick = open)
    }
    if (editing) ProfileEditor(name, email, birth, avatar, close = { editing = false }, save = save)
}

@Composable private fun AccessibilitySettings(
    modifier: Modifier,
    darkMode: Boolean,
    highContrast: Boolean,
    largeText: Boolean,
    onChange: (Boolean, Boolean, Boolean) -> Unit
) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            NavigatorRow("Удобство чтения", Icons.Default.Accessibility,
                "Настройки применяются сразу и сохраняются автоматически.", CardTone.Blue)
        }
        item { AccessibilityToggle("Увеличить текст", Icons.Default.FormatSize, largeText) { onChange(darkMode, highContrast, it) } }
        item { AccessibilityToggle("Высокая контрастность", Icons.Default.Contrast, highContrast) { onChange(darkMode, it, largeText) } }
        item { AccessibilityToggle("Тёмная тема", Icons.Default.DarkMode, darkMode) { onChange(it, highContrast, largeText) } }
        item { NavigatorSkyline(Modifier.fillMaxWidth().height(76.dp).alpha(0.7f)) }
    }
}

@Composable private fun AccessibilityToggle(
    title: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    checked: Boolean, onCheckedChange: (Boolean) -> Unit
) {
    NavigatorCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 15.dp, vertical = 7.dp).heightIn(min = 52.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = Blue)
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.semantics { contentDescription = title })
        }
    }
}

@Composable private fun Ekp(modifier: Modifier, showSilver: () -> Unit) {
    val context = LocalContext.current
    var details by remember { mutableStateOf<Capability?>(null) }
    val data = listOf(
        Capability("Подтверждение личности", "Идентификационные сервисы ЕКП позволяют использовать сведения, привязанные к карте.", Icons.Default.VerifiedUser),
        Capability("Оплата проезда", "Специальный тариф и запись проездных билетов в транспорте Петербурга.", Icons.Default.DirectionsBus),
        Capability("Льготы и скидки", "Скидки и предложения партнёров, сервис «Мои льготы» и социальный калькулятор.", Icons.Default.Discount),
        Capability("Оплата покупок и услуг", "Оплата покупок и получение пенсий, пособий и других выплат.", Icons.Default.ShoppingBag),
        Capability("Городские сервисы", "Афиша, электронные голосования, читательский билет и другие возможности ЕКП.", Icons.Default.AccountBalance),
        Capability("Цифровое здравоохранение", "ЕКП можно предъявить в государственных медучреждениях как аналог полиса ОМС.", Icons.Default.VerifiedUser),
        Capability("Электронная подпись", "Квалифицированная электронная подпись на карте для цифровых документов.", Icons.Default.VerifiedUser),
        Capability("Активность и сертификаты", "Мониторинг шагов, социальные сертификаты и льготные услуги.", Icons.Default.Event)
    )
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { EkpArtwork() }
        item { NavigatorRow("Серебряный возраст", Icons.Default.AccountBalance, "Сертификат на посещение музеев", CardTone.Blue, showSilver) }
        items(data) { capability -> NavigatorRow(capability.title, capability.icon, onClick = { details = capability }) }
        item {
            Text("Доступность функций зависит от подключённых сервисов и статуса карты.", color = SecondaryInk)
            Spacer(Modifier.height(8.dp))
            NavigatorButton("Подробнее о карте", Icons.AutoMirrored.Filled.OpenInNew) {
                openNavigatorLink(context, "https://ekp.spb.ru/capabilities")
            }
        }
    }
    details?.let { capability ->
        AlertDialog(
            onDismissRequest = { details = null }, title = { Text(capability.title) },
            text = { Text(capability.text) }, confirmButton = { TextButton({ details = null }) { Text("Закрыть") } }
        )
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
        if (recognizerError != null) Text(recognizerError.orEmpty(), color = MaterialTheme.colorScheme.error, fontSize = 15.sp)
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
                trailingIcon = { IconButton(onClick = { startVoiceInput() }, modifier = Modifier.semantics { contentDescription = "Говорить" }) { Icon(if (listening) Icons.Default.Stop else Icons.Default.Mic, "Голосовой ввод", tint = if (listening) MaterialTheme.colorScheme.error else Blue) } }
            )
            IconButton(onClick = { sendMessage() }, enabled = !loading, modifier = Modifier.size(56.dp).semantics { contentDescription = "Отправить вопрос" }) { Icon(Icons.AutoMirrored.Filled.Send, "Отправить", tint = Blue) }
        }
    }
}
private fun formatReminderDate(date: LocalDateTime): String =
    date.format(reminderDateFormat) + " • " + date.format(reminderTimeFormat)

@Composable private fun Reminders(
    modifier: Modifier,
    reminders: List<Reminder>,
    loading: Boolean,
    error: String?,
    refresh: () -> Unit,
    add: () -> Unit
) {
    val now = LocalDateTime.now()
    val upcoming = reminders.filter { !it.startsAt.isBefore(now) }.sortedBy { it.startsAt }
    val past = reminders.filter { it.startsAt.isBefore(now) }.sortedByDescending { it.startsAt }
    Column(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f), contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (loading) item { CircularProgressIndicator() }
            if (error != null) {
                item { NavigatorRow(error, Icons.Default.Refresh, "Попробовать ещё раз", onClick = refresh) }
            }
            if (!loading && error == null && upcoming.isEmpty()) {
                item {
                    NavigatorRow("Предстоящих записей нет", Icons.Default.CalendarMonth,
                        "Добавьте визит или другое важное событие.", CardTone.Blue)
                }
            }
            items(upcoming, key = { it.id }) { reminder ->
                ReminderCard(reminder, highlighted = reminder.id == upcoming.first().id)
            }
            if (past.isNotEmpty()) item { NavigatorHeading("Прошедшие записи") }
            items(past, key = { it.id }) { reminder -> ReminderCard(reminder) }
        }
        Box(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp, top = 6.dp)) {
            NavigatorButton("Добавить напоминание", Icons.Default.Add, onClick = add)
        }
    }
}

@Composable private fun ReminderCard(reminder: Reminder, highlighted: Boolean = false) {
    NavigatorCard(Modifier.fillMaxWidth(), if (highlighted) CardTone.Rose else CardTone.Plain) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.Event, null, tint = Blue, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(reminder.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(formatReminderDate(reminder.startsAt))
                if (reminder.place.isNotBlank()) Text(reminder.place)
                if (reminder.notify) Text("Уведомление включено", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable private fun ReminderDialog(
    draft: ReminderDraft,
    close: () -> Unit,
    create: suspend (String, String, LocalDateTime, Boolean) -> Unit
) {
    var title by remember { mutableStateOf(draft.title) }
    var place by remember { mutableStateOf(draft.place) }
    var date by remember { mutableStateOf(LocalDate.now().plusDays(1).format(reminderDateFormat)) }
    var time by remember { mutableStateOf("10:00") }
    var notify by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text(if (draft.title.isEmpty()) "Новое напоминание" else "Запланировать визит") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(title, { title = it.take(160) }, "Название", Icons.Default.Edit, enabled = !saving)
                Field(place, { place = it.take(240) }, "Место", Icons.Default.Place, enabled = !saving)
                Field(date, { date = it.take(10) }, "Дата", Icons.Default.CalendarMonth,
                    enabled = !saving, hint = "ДД.ММ.ГГГГ")
                Field(time, { time = it.take(5) }, "Время", Icons.Default.Schedule,
                    enabled = !saving, hint = "ЧЧ:ММ")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Прислать уведомление", Modifier.weight(1f))
                    Switch(notify, { notify = it }, enabled = !saving,
                        modifier = Modifier.semantics { contentDescription = "Прислать уведомление" })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !saving, onClick = {
                val startsAt = try {
                    LocalDateTime.parse(date.trim() + " " + time.trim(), reminderInputFormat)
                } catch (_: DateTimeParseException) {
                    null
                }
                error = when {
                    title.isBlank() -> "Введите название"
                    startsAt == null -> "Проверьте дату и время"
                    !startsAt.isAfter(LocalDateTime.now()) -> "Выберите дату и время в будущем"
                    else -> null
                }
                if (error == null && startsAt != null) {
                    saving = true
                    scope.launch {
                        try {
                            create(title.trim(), place.trim(), startsAt, notify)
                            close()
                        } catch (exception: ApiException) {
                            error = exception.message
                        } finally {
                            saving = false
                        }
                    }
                }
            }) { Text(if (saving) "Сохраняем…" else "Сохранить") }
        },
        dismissButton = { TextButton(close, enabled = !saving) { Text("Отмена") } }
    )
}
