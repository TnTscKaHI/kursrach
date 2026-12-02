package ru.silver.navigator

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.silver.navigator.network.ApiException
import ru.silver.navigator.network.ProfileUpdate
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

private val birthDateFormat = DateTimeFormatter.ofPattern("dd.MM.uuuu", Locale.ROOT)
private val birthDateInput = DateTimeFormatter.ofPattern("ddMMuuuu", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)
private val emailDomainLabel = Regex("[\\p{L}\\p{N}](?:[\\p{L}\\p{N}-]{0,61}[\\p{L}\\p{N}])?")
private const val AVATAR_SIZE = 384
private const val MAX_AVATAR_LENGTH = 240_000

internal fun displayBirthDate(value: String): String = try {
    LocalDate.parse(value).format(birthDateFormat)
} catch (_: DateTimeParseException) {
    value
}

internal fun parseBirthDate(digits: String): LocalDate? = try {
    LocalDate.parse(digits, birthDateInput).takeIf { it.year > 0 && !it.isAfter(LocalDate.now()) }
} catch (_: DateTimeParseException) {
    null
}

internal fun profileFieldsError(name: String, email: String, birth: LocalDate?): String? = when {
    name.trim().length !in 2..120 -> "Введите ФИО длиной от 2 до 120 символов"
    !isValidEmail(email.trim()) -> "Введите почту в формате имя@домен.ru"
    birth == null -> "Введите дату рождения в формате ДД.ММ.ГГГГ. Дата не может быть в будущем"
    else -> null
}

private fun isValidEmail(email: String): Boolean {
    val parts = email.split('@')
    if (email.length > 254 || parts.size != 2) return false
    val (name, domain) = parts
    val labels = domain.split('.')
    return name.length in 1..64 && name.split('.').all { it.isNotEmpty() } &&
        name.none { it.isWhitespace() || it.isISOControl() || it in "()<>[]:;,\\\"" } &&
        labels.size >= 2 && labels.all(emailDomainLabel::matches)
}

internal fun passwordError(password: String): String? =
    if (password.length in 8..128) null else "Пароль должен содержать от 8 до 128 символов"

private val birthDateMask = VisualTransformation { input ->
    val digits = input.text
    val formatted = listOf(digits.take(2), digits.drop(2).take(2), digits.drop(4))
        .filter(String::isNotEmpty).joinToString(".")
    val mapping = object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int =
            offset + (if (offset > 2) 1 else 0) + (if (offset > 4) 1 else 0)

        override fun transformedToOriginal(offset: Int): Int =
            offset - (if (offset > 2) 1 else 0) - (if (offset > 5) 1 else 0)
    }
    TransformedText(AnnotatedString(formatted), mapping)
}

private fun String.birthDigits() = filter { it in '0'..'9' }.take(8)

@Composable
internal fun BirthDateField(value: String, change: (String) -> Unit, enabled: Boolean = true) {
    Field(
        value, { change(it.birthDigits()) }, "Дата рождения", Icons.Default.CalendarMonth,
        KeyboardType.Number, enabled = enabled, hint = "ДД.ММ.ГГГГ",
        transformation = birthDateMask
    )
}

@Composable
internal fun EmailField(value: String, change: (String) -> Unit, enabled: Boolean = true) {
    Field(
        value,
        { raw ->
            val email = raw.filterNot { it.isWhitespace() || it.isISOControl() }
            if (email.count { it == '@' } <= 1) change(email)
        },
        "Электронная почта", Icons.Default.Email, KeyboardType.Email,
        enabled = enabled, hint = "имя@домен.ru"
    )
}

@Composable
internal fun Field(
    value: String,
    change: (String) -> Unit,
    label: String,
    icon: ImageVector,
    type: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
    enabled: Boolean = true,
    hint: String? = null,
    transformation: VisualTransformation = VisualTransformation.None
) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value, change,
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        leadingIcon = { Icon(icon, null) },
        visualTransformation = if (secret) PasswordVisualTransformation() else transformation,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surface,
            unfocusedContainerColor = colors.surface,
            focusedLeadingIconColor = colors.primary,
            unfocusedLeadingIconColor = colors.onSurfaceVariant
        ),
        shape = RoundedCornerShape(14.dp),
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
internal fun ProfileAvatar(avatar: String?) {
    val image = remember(avatar) {
        avatar?.takeIf(String::isNotEmpty)?.let {
            runCatching {
                val bytes = Base64.decode(it, Base64.NO_WRAP)
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                if (options.outWidth in 1..AVATAR_SIZE && options.outHeight in 1..AVATAR_SIZE) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                } else {
                    null
                }
            }.getOrNull()
        }
    }
    val size = Modifier.size(64.dp)
    if (image == null) {
        Icon(Icons.Default.AccountCircle, "Аватар профиля", tint = MaterialTheme.colorScheme.primary, modifier = size)
    } else {
        Image(image, "Аватар профиля", modifier = size.clip(CircleShape), contentScale = ContentScale.Crop)
    }
}

@Composable
internal fun ProfileEditor(
    name: String,
    email: String,
    birth: String,
    avatar: String?,
    close: () -> Unit,
    save: suspend (ProfileUpdate) -> Unit
) {
    var draftName by remember { mutableStateOf(name) }
    var draftEmail by remember { mutableStateOf(email) }
    var draftBirth by remember { mutableStateOf(displayBirthDate(birth).birthDigits()) }
    var avatarChange by remember { mutableStateOf<String?>(null) }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var preparingAvatar by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val preview = avatarChange ?: avatar
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            preparingAvatar = true
            scope.launch {
                try {
                    avatarChange = withContext(Dispatchers.IO) { readAvatar(resolver, uri) }
                    error = null
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: Exception) {
                    error = "Не удалось открыть фото. Попробуйте выбрать другое."
                } finally {
                    preparingAvatar = false
                }
            }
        }
    }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(dismissOnBackPress = !saving, dismissOnClickOutside = false)
    ) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Редактировать профиль", style = MaterialTheme.typography.titleLarge)
                ProfileAvatar(preview)
                OutlinedButton(
                    onClick = { picker.launch("image/*") },
                    enabled = !preparingAvatar && !saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(if (preparingAvatar) "Открываем фото…" else "Выбрать фото")
                }
                if (!preview.isNullOrEmpty()) {
                    TextButton(
                        onClick = { avatarChange = "" },
                        enabled = !preparingAvatar && !saving,
                        modifier = Modifier.align(Alignment.Start)
                    ) { Text("Удалить фото") }
                }
                Field(draftName, { draftName = it }, "ФИО", Icons.Default.Person, enabled = !saving)
                BirthDateField(draftBirth, { draftBirth = it }, enabled = !saving)
                EmailField(draftEmail, { draftEmail = it }, enabled = !saving)
                Field(
                    newPassword, { newPassword = it }, "Новый пароль (необязательно)", Icons.Default.Lock,
                    KeyboardType.Password, secret = true, enabled = !saving
                )
                Field(
                    currentPassword, { currentPassword = it }, "Текущий пароль", Icons.Default.Lock,
                    KeyboardType.Password, secret = true, enabled = !saving
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(
                    onClick = {
                        val date = parseBirthDate(draftBirth)
                        error = profileFieldsError(draftName, draftEmail, date)
                            ?: newPassword.takeIf(String::isNotEmpty)?.let(::passwordError)
                            ?: if (currentPassword.isEmpty()) "Введите текущий пароль" else null
                        if (error == null && date != null) {
                            saving = true
                            scope.launch {
                                try {
                                    save(ProfileUpdate(
                                        draftName.trim(), draftEmail.trim(), date.toString(), currentPassword,
                                        newPassword.takeIf(String::isNotEmpty), avatarChange
                                    ))
                                    close()
                                } catch (exception: ApiException) {
                                    error = exception.message
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    },
                    enabled = !preparingAvatar && !saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text(if (saving) "Сохраняем…" else "Сохранить") }
                TextButton(onClick = close, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                    Text("Отмена")
                }
            }
        }
    }
}

private fun readAvatar(resolver: ContentResolver, uri: Uri): String {
    val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (width, height) = avatarDimensions(info.size.width, info.size.height)
            decoder.setTargetSize(width, height)
        }
    } else {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Invalid image dimensions")
        val largestSide = maxOf(options.outWidth, options.outHeight)
        options.inSampleSize = 1
        while (largestSide / options.inSampleSize / 2 >= AVATAR_SIZE) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val sampled = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Image could not be decoded")
        val (width, height) = avatarDimensions(sampled.width, sampled.height)
        Bitmap.createScaledBitmap(sampled, width, height, true).also {
            if (it !== sampled) sampled.recycle()
        }
    }
    return try {
        val output = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)) throw IOException("Image could not be encoded")
        Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP).also {
            if (it.length > MAX_AVATAR_LENGTH) throw IOException("Image is too large")
        }
    } finally {
        bitmap.recycle()
    }
}

private fun avatarDimensions(width: Int, height: Int): Pair<Int, Int> {
    val scale = (AVATAR_SIZE.toDouble() / maxOf(width, height)).coerceAtMost(1.0)
    return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
}
