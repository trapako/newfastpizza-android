package ru.newfastpizza.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import java.io.IOException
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

    fun connect(address: String) {
        this.address = address
        gateway = Gateway(address)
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
                                null -> AuthScreen(gateway, operation, session.address.isNotEmpty()) { session.signIn(it) }
                                Role.CUSTOMER -> CustomerScreen(gateway, operation, foreground)
                                Role.DRIVER -> DriverScreen(gateway, operation, foreground)
                            }
                        }
                    }
                    if (settings) ServerDialog(session.address, onDismiss = { settings = false }) { address ->
                        preferences.edit().putString("address", address).apply()
                        settings = false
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

private val accountLogin = Regex("[A-Za-z0-9._-]{3,64}")
internal val accountPhone = Regex("[+]?[0-9]{10,15}")

private enum class AuthMode(val title: String, val action: String) {
    LOGIN("Вход в аккаунт", "Войти"),
    REGISTER("Регистрация клиента", "Зарегистрироваться"),
    APPLY("Заявка водителя", "Отправить заявку")
}

@Composable
private fun AuthScreen(gateway: Gateway, operation: Operation, configured: Boolean, onLogin: (Role) -> Unit) {
    var mode by rememberSaveable { mutableStateOf(AuthMode.LOGIN) }
    var login by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var firstName by rememberSaveable { mutableStateOf("") }
    var lastName by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    val creatingAccount = mode != AuthMode.LOGIN
    val isApplication = mode == AuthMode.APPLY
    val invalidLogin = creatingAccount && !accountLogin.matches(login.trim())
    val invalidPassword = creatingAccount && password.length !in 8..72
    val invalidPhone = isApplication && phone.isNotBlank() && !accountPhone.matches(phone.trim())
    val validNames = !creatingAccount || (firstName.trim().length in 1..100 && lastName.trim().length in 1..100)

    Screen {
        Text(mode.title, style = MaterialTheme.typography.headlineMedium)
        if (mode == AuthMode.APPLY) Text("Войти можно после одобрения заявки администратором.")
        if (mode != AuthMode.LOGIN) {
            Field("Имя", firstName, { firstName = it })
            Field("Фамилия", lastName, { lastName = it })
        }
        if (isApplication) {
            Field("Телефон (необязательно)", phone, { phone = it }, KeyboardType.Phone, enabled = !operation.busy)
            if (invalidPhone) Text("Телефон должен содержать 10–15 цифр. Можно начать с +.")
        }
        Field("Логин", login, { login = it }, enabled = !operation.busy)
        if (login.isNotBlank() && invalidLogin) Text("Для логина нужно 3–64 символа: латиница, цифры, точка, дефис или подчёркивание.")
        Field("Пароль", password, { password = it }, KeyboardType.Password, enabled = !operation.busy, hidden = true)
        if (password.isNotEmpty() && invalidPassword) Text("Пароль должен содержать 8–72 символа.")
        Button(
            enabled = configured && !operation.busy && login.isNotBlank() && password.isNotBlank() &&
                validNames && !invalidLogin && !invalidPassword && !invalidPhone,
            onClick = {
                val request = json("login" to login.trim(), "password" to password)
                if (creatingAccount) request.put("firstName", firstName.trim()).put("lastName", lastName.trim())
                if (isApplication && phone.isNotBlank()) request.put("phone", phone.trim())
                operation.run {
                    when (mode) {
                        AuthMode.LOGIN -> onLogin(gateway.authenticate("login", request))
                        AuthMode.REGISTER -> onLogin(gateway.authenticate("register", request))
                        AuthMode.APPLY -> {
                            gateway.apply(request)
                            phone = ""
                            password = ""
                            mode = AuthMode.LOGIN
                            operation.message = "Заявка отправлена. После одобрения войдите по своему логину и паролю."
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(mode.action) }
        AuthMode.entries.filter { it != mode }.forEach { option ->
            TextButton(
                enabled = !operation.busy,
                onClick = {
                    operation.error = null
                    operation.message = null
                    password = ""
                    mode = option
                }
            ) { Text(option.title) }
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
