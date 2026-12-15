package ru.newfastpizza.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONException

internal class SessionModel : ViewModel() {
    var gateway by mutableStateOf<Gateway?>(null)
        private set
    var role by mutableStateOf<Role?>(null)
        private set
    var address by mutableStateOf("")
        private set

    /** Пока true, приложение пытается восстановить вход по сохранённому токену и экран входа не показывается. */
    var restoring by mutableStateOf(true)

    lateinit var tokenStore: TokenStore

    fun connect(address: String) {
        this.address = address
        gateway = Gateway(address, tokenStore)
        role = null
    }

    var sessionNotice by mutableStateOf<String?>(null)
        private set

    fun signIn(role: Role) {
        sessionNotice = null
        this.role = role
    }

    fun exit() {
        sessionNotice = null
        tokenStore.clear()
        connect(address)
    }

    fun expire() {
        exit()
        sessionNotice = "Сессия истекла. Войдите снова."
    }
}

class MainActivity : ComponentActivity() {
    private val session by viewModels<SessionModel>()
    private var foreground by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val preferences = getSharedPreferences("gateway", MODE_PRIVATE)
        session.tokenStore = TokenStore(applicationContext)
        val default = if (BuildConfig.DEBUG) "http://10.0.2.2:8080" else ""
        if (session.gateway == null) session.connect(preferences.getString("address", default) ?: default)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFFA83C1F),
                onPrimary = Color.White,
                background = Color(0xFFF7F1E9),
                surface = Color(0xFFFFFCF8),
                surfaceVariant = Color(0xFFF0E1D4),
                onBackground = Color(0xFF171513),
                onSurface = Color(0xFF171513)
            )) {
                val gateway = session.gateway ?: return@MaterialTheme
                val role = session.role
                LaunchedEffect(gateway) {
                    if (session.restoring) {
                        try {
                            gateway.restore()?.let(session::signIn)
                        } catch (failure: Exception) {
                            if (failure is CancellationException) throw failure
                            // нет сети и т.п.: токен остаётся на устройстве, показываем экран входа
                        }
                        session.restoring = false
                    }
                }
                key(gateway, role) {
                    val scope = rememberCoroutineScope()
                    val operation = remember { Operation(scope, session::expire) }
                    var settings by rememberSaveable { mutableStateOf(session.address.isEmpty()) }
                    Scaffold { padding ->
                        Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("NewFastPizza", Modifier.weight(1f), color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                                if (role == null) TextButton(onClick = { settings = true }, enabled = !operation.busy) {
                                    Text("Сервер")
                                } else TextButton(onClick = session::exit, enabled = !operation.busy) {
                                    Text("Выйти")
                                }
                            }
                            if (operation.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            (operation.error ?: session.sessionNotice)?.let { Notice(it, true) }
                            operation.message?.let { Notice(it) }
                            HorizontalDivider()
                            when (role) {
                                null -> if (session.restoring) LinearProgressIndicator(Modifier.fillMaxWidth())
                                else AuthScreen(gateway, operation, session.address.isNotEmpty()) { session.signIn(it) }
                                Role.CUSTOMER -> CustomerScreen(gateway, operation, foreground)
                                Role.DRIVER -> DriverScreen(gateway, operation, foreground)
                            }
                        }
                    }
                    if (settings) ServerDialog(session.address, onDismiss = { settings = false }) { address ->
                        preferences.edit().putString("address", address).apply()
                        settings = false
                        session.tokenStore.clear()   // токен принадлежит старому серверу
                        session.connect(address)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        foreground = true
    }

    override fun onPause() {
        foreground = false
        super.onPause()
    }
}

internal class Operation(private val scope: CoroutineScope, private val expire: () -> Unit) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        message = null
        scope.launch {
            try {
                block()
            } catch (failure: Exception) {
                error = explain(failure)
            } finally {
                busy = false
            }
        }
    }

    fun explain(failure: Exception): String = when (failure) {
        is CancellationException -> throw failure
        is SessionExpired -> {
            expire()
            failure.message.orEmpty()
        }
        is ApiFailure, is IllegalArgumentException -> failure.message.orEmpty()
        is JSONException, is ClassCastException -> "Шлюз вернул данные в неожиданном формате."
        is UnknownHostException -> "Имя сервера не найдено. Проверьте адрес в меню «Сервер»."
        is ConnectException -> "Шлюз недоступен. Проверьте адрес и убедитесь, что бэкенд запущен."
        is SocketTimeoutException -> "Шлюз не ответил вовремя. Проверьте сеть и повторите запрос."
        is IOException -> "Связь со шлюзом потеряна. Проверьте сеть и обновите данные."
        else -> "Не удалось выполнить запрос."
    }
}

@Composable
private fun ServerDialog(value: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var address by rememberSaveable { mutableStateOf(value) }
    var error by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Адрес API Gateway") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Адрес шлюза", address, { address = it }, KeyboardType.Uri)
                if (BuildConfig.DEBUG) Text("Эмулятор использует http://10.0.2.2:8080. На телефоне укажите IP компьютера.")
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = {
                try { onSave(gatewayAddress(address, BuildConfig.DEBUG)) }
                catch (failure: IllegalArgumentException) { error = failure.message.orEmpty() }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}


private enum class AuthMode(val title: String, val action: String) {
    LOGIN("Вход в аккаунт", "Войти"),
    REGISTER("Регистрация клиента", "Зарегистрироваться"),
    APPLY("Заявка водителя", "Отправить заявку")
}

/** Варианты транспорта в анкете водителя; значение уходит в поле `vehicle` как есть. */
private val vehicles = listOf("Личный автомобиль", "Автомобиль компании", "Мотоцикл или скутер", "Велосипед", "Пешком")

/** Срок действия удостоверения: пусто, либо дата `ГГГГ-ММ-ДД` не раньше сегодняшней. */
private fun licenseDateError(value: String): String? {
    if (value.isBlank()) return null
    val date = try { LocalDate.parse(value.trim()) } catch (_: DateTimeParseException) {
        return "Укажите дату в формате ГГГГ-ММ-ДД, например 2030-05-01."
    }
    return if (date.isBefore(LocalDate.now())) "Срок действия удостоверения уже истёк." else null
}

private val AuthTerracotta = Color(0xFFC6532D)
private val AuthInk = Color(0xFF292725)
private val AuthMuted = Color(0xFF77716C)
private val AuthCream = Color(0xFFFFF7F1)
private val AuthBorder = Color(0xFFEBD7CA)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthScreen(gateway: Gateway, operation: Operation, configured: Boolean, onLogin: (Role) -> Unit) {
    var mode by rememberSaveable { mutableStateOf(AuthMode.LOGIN) }
    var login by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var firstName by rememberSaveable { mutableStateOf("") }
    var lastName by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("Нижний Новгород") }
    var experience by rememberSaveable { mutableStateOf("") }
    var licenseCategory by rememberSaveable { mutableStateOf("") }
    var licenseValidUntil by rememberSaveable { mutableStateOf("") }
    var vehicle by rememberSaveable { mutableStateOf("") }
    var schedule by rememberSaveable { mutableStateOf("") }
    var about by rememberSaveable { mutableStateOf("") }
    var dataConsent by rememberSaveable { mutableStateOf(false) }
    val creatingAccount = mode != AuthMode.LOGIN
    val isApplication = mode == AuthMode.APPLY
    val loginLength = login.trim().length
    val loginError = when {
        !creatingAccount || loginLength == 0 -> null
        loginLength < 3 -> "Логин слишком короткий. Введите от 3 до 20 символов."
        loginLength > 20 -> "Логин слишком длинный. Введите от 3 до 20 символов."
        else -> null
    }
    val invalidPassword = creatingAccount && password.length !in 8..72
    val invalidPhone = isApplication && phone.isNotEmpty() && phone.length != 10
    val cleanFirstName = firstName.trim()
    val cleanLastName = lastName.trim()
    val firstNameError = nameError(cleanFirstName, "Имя")
    val lastNameError = nameError(cleanLastName, "Фамилия")
    val namesFilled = cleanFirstName.isNotEmpty() && cleanLastName.isNotEmpty()
    val languageError = namesFilled && firstNameError == null && lastNameError == null &&
            !sameNameLanguage(cleanFirstName, cleanLastName)
    val validNames = !creatingAccount || (namesFilled && firstNameError == null && lastNameError == null && !languageError)
    val licenseError = if (isApplication) licenseDateError(licenseValidUntil) else null
    // Город, транспорт и согласие обязательны и на бэкенде (POST /api/drivers/applications)
    val validApplication = !isApplication || (city.trim().length in 1..100 && vehicle.isNotBlank() &&
            about.length <= 1000 && licenseError == null && dataConsent)

    Screen {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Welcome / brand block
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        if (mode == AuthMode.LOGIN) "Добро\nпожаловать!" else mode.title,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineLarge,
                        color = AuthInk,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = MaterialTheme.typography.headlineLarge.lineHeight
                    )
                    Spacer(Modifier.size(8.dp))
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .background(
                                color = Color(0xFFF7E2D5),
                                shape = RoundedCornerShape(30.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("🍕", style = MaterialTheme.typography.displayMedium)
                    }
                }
                Text(
                    when (mode) {
                        AuthMode.LOGIN -> "Войдите в аккаунт, чтобы заказать любимую пиццу"
                        AuthMode.REGISTER -> "Создайте аккаунт и заказывайте любимую пиццу"
                        AuthMode.APPLY -> "Заполните данные, чтобы присоединиться к команде доставки"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = AuthMuted
                )
            }

            if (mode == AuthMode.APPLY) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = AuthCream,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        "Войти можно после одобрения заявки администратором.",
                        modifier = Modifier.padding(14.dp),
                        color = AuthTerracotta,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (mode != AuthMode.LOGIN) {
                    AuthInput("Имя", firstName, { firstName = it }, enabled = !operation.busy)
                    firstNameError?.let { InputHint(it) }
                    AuthInput("Фамилия", lastName, { lastName = it }, enabled = !operation.busy)
                    lastNameError?.let { InputHint(it) }
                    if (languageError) InputHint("Укажите имя и фамилию на одном языке.")
                }

                if (isApplication) {
                    AuthInput(
                        label = "Телефон (необязательно)",
                        value = phone,
                        onValueChange = { phone = phoneDigits(it) },
                        keyboard = KeyboardType.Phone,
                        enabled = !operation.busy
                    )
                    if (invalidPhone) InputHint(PhoneHint)
                }

                if (isApplication) {
                    AuthInput("Город", city, { city = it }, enabled = !operation.busy)
                    AuthInput("Опыт работы (например, 2 года курьером)", experience, { experience = it }, enabled = !operation.busy)
                    AuthInput("Категория удостоверения (например, B)", licenseCategory, { licenseCategory = it }, enabled = !operation.busy)
                    AuthInput("Срок действия удостоверения (ГГГГ-ММ-ДД)", licenseValidUntil, { licenseValidUntil = it }, enabled = !operation.busy)
                    licenseError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Транспорт", color = AuthInk, style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        vehicles.forEach { option ->
                            FilterChip(
                                selected = vehicle == option,
                                onClick = { vehicle = option },
                                enabled = !operation.busy,
                                label = { Text(option) }
                            )
                        }
                    }
                    AuthInput("Предпочтительный график (например, 5/2, вечер)", schedule, { schedule = it }, enabled = !operation.busy)
                    OutlinedTextField(
                        value = about,
                        onValueChange = { if (it.length <= 1000) about = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("О себе (необязательно)") },
                        enabled = !operation.busy,
                        minLines = 3,
                        shape = RoundedCornerShape(17.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = dataConsent, onCheckedChange = { dataConsent = it }, enabled = !operation.busy)
                        Text(
                            "Согласен на обработку персональных данных",
                            color = AuthInk,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                AuthInput(
                    label = "Логин",
                    value = login,
                    onValueChange = { login = it },
                    enabled = !operation.busy
                )
                loginError?.let { InputHint(it) }

                AuthInput(
                    label = "Пароль",
                    value = password,
                    onValueChange = { password = it },
                    keyboard = KeyboardType.Password,
                    enabled = !operation.busy,
                    passwordVisible = passwordVisible,
                    onTogglePassword = { passwordVisible = !passwordVisible }
                )
                if (password.isNotEmpty() && invalidPassword) {
                    Text(
                        "Пароль должен содержать 8–72 символа.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Button(
                enabled = configured && !operation.busy && login.isNotBlank() && password.isNotBlank() &&
                        validNames && validApplication && loginError == null && !invalidPassword && !invalidPhone,
                onClick = {
                    val request = json("login" to login.trim(), "password" to password)
                    if (creatingAccount) request.put("firstName", firstName.trim()).put("lastName", lastName.trim())
                    if (isApplication && phone.isNotBlank()) request.put("phone", "+7" + phone)
                    if (isApplication) {
                        request.put("city", city.trim())
                            .put("vehicle", vehicle)
                            .put("dataConsent", dataConsent)
                        // Необязательные поля отправляем, только если они заполнены
                        mapOf(
                            "experience" to experience, "licenseCategory" to licenseCategory,
                            "licenseValidUntil" to licenseValidUntil, "schedule" to schedule, "about" to about
                        ).forEach { (key, value) -> if (value.isNotBlank()) request.put(key, value.trim()) }
                    }
                    operation.run {
                        when (mode) {
                            AuthMode.LOGIN -> onLogin(gateway.authenticate("login", request))
                            AuthMode.REGISTER -> onLogin(gateway.authenticate("register", request))
                            AuthMode.APPLY -> {
                                gateway.apply(request)
                                phone = ""
                                password = ""
                                experience = ""
                                licenseCategory = ""
                                licenseValidUntil = ""
                                vehicle = ""
                                schedule = ""
                                about = ""
                                dataConsent = false
                                mode = AuthMode.LOGIN
                                operation.message = "Заявка отправлена. После одобрения войдите по своему логину и паролю."
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(58.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AuthTerracotta,
                    contentColor = Color.White,
                    disabledContainerColor = Color(0xFFE4DAD3),
                    disabledContentColor = Color(0xFF9A918B)
                )
            ) {
                Text(
                    text = if (mode == AuthMode.LOGIN) "Войти   →" else mode.action,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (mode == AuthMode.LOGIN) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(Modifier.weight(1f), color = AuthBorder)
                    Text("или", color = AuthMuted, style = MaterialTheme.typography.bodyMedium)
                    HorizontalDivider(Modifier.weight(1f), color = AuthBorder)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AuthOptionCard(
                    title = if (mode == AuthMode.REGISTER) "Вернуться ко входу" else "Регистрация клиента",
                    subtitle = if (mode == AuthMode.REGISTER) "Уже есть аккаунт?" else "Создайте аккаунт и начните заказывать",
                    symbol = if (mode == AuthMode.REGISTER) "←" else "＋",
                    enabled = !operation.busy
                ) {
                    operation.error = null
                    operation.message = null
                    password = ""
                    mode = if (mode == AuthMode.REGISTER) AuthMode.LOGIN else AuthMode.REGISTER
                }
                AuthOptionCard(
                    title = if (mode == AuthMode.APPLY) "Вернуться ко входу" else "Заявка водителя",
                    subtitle = if (mode == AuthMode.APPLY) "Вернитесь к авторизации" else "Станьте частью команды доставки",
                    symbol = if (mode == AuthMode.APPLY) "←" else "⌁",
                    enabled = !operation.busy
                ) {
                    operation.error = null
                    operation.message = null
                    password = ""
                    mode = if (mode == AuthMode.APPLY) AuthMode.LOGIN else AuthMode.APPLY
                }
            }
        }
    }
}

@Composable
private fun AuthInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
    passwordVisible: Boolean = false,
    onTogglePassword: (() -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = when {
            keyboard == KeyboardType.Phone -> RussianPhoneMask
            keyboard == KeyboardType.Password && !passwordVisible -> PasswordVisualTransformation()
            else -> VisualTransformation.None
        },
        trailingIcon = if (onTogglePassword != null) {
            {
                TextButton(onClick = onTogglePassword, enabled = enabled) {
                    Text(if (passwordVisible) "Скрыть" else "Показать", color = AuthTerracotta)
                }
            }
        } else null,
        shape = RoundedCornerShape(17.dp),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AuthTerracotta,
            unfocusedBorderColor = Color(0xFFD8C8BE),
            focusedLabelColor = AuthTerracotta,
            cursorColor = AuthTerracotta,
            focusedContainerColor = Color(0xFFFFFBF8),
            unfocusedContainerColor = Color(0xFFFFFBF8)
        )
    )
}

@Composable
private fun AuthOptionCard(
    title: String,
    subtitle: String,
    symbol: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = AuthCream,
            disabledContainerColor = AuthCream.copy(alpha = 0.6f)
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .background(Color(0xFFF7E2D5), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(symbol, color = AuthTerracotta, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = AuthInk, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, color = AuthMuted, style = MaterialTheme.typography.bodySmall)
            }
            Text("›", color = AuthTerracotta, style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@Composable
internal fun Screen(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        content()
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
internal fun Panel(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun Notice(text: String, error: Boolean = false) {
    Text(
        text, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    )
}

@Composable
internal fun Field(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
    hidden: Boolean = false
) {
    OutlinedTextField(
        value, onValue, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        enabled = enabled, keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None
    )
}
