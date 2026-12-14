package com.dparadox.bondcam.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.ChatInfo
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.TopicStrategy
import com.dparadox.bondcam.logic.TopicNaming
import com.dparadox.bondcam.telegram.BotBackup
import com.dparadox.bondcam.telegram.BotCheck
import com.dparadox.bondcam.telegram.BotProblemCode
import com.dparadox.bondcam.telegram.TelegramSession
import com.dparadox.bondcam.core.model.TopicRole
import kotlinx.coroutines.withTimeout
import com.dparadox.bondcam.telegram.TopicResolver
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.ConfirmDialog
import com.dparadox.bondcam.ui.components.NavRow
import com.dparadox.bondcam.ui.components.NoticeCard
import com.dparadox.bondcam.ui.components.ErrorText
import com.dparadox.bondcam.ui.components.RadioRow
import com.dparadox.bondcam.ui.components.SwitchRow
import com.dparadox.bondcam.ui.components.ScreenScaffold
import com.dparadox.bondcam.ui.components.SectionTitle
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class TelegramViewModel @Inject constructor(
    private val gateway: TelegramGateway,
    private val session: TelegramSession,
    private val settingsStore: SettingsDataStore,
    private val bot: BotBackup,
    private val topics: TopicResolver,
) : ViewModel() {

    val auth: StateFlow<AuthState> = gateway.authState
    val sessionLoss: StateFlow<String?> = gateway.sessionLoss
    val settings: StateFlow<AppSettings> = settingsStore.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    val hasCredentials: Boolean get() = session.hasCredentials()
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val chats = MutableStateFlow<List<ChatInfo>>(emptyList())
    val botToken = MutableStateFlow(bot.hasToken())
    val botCheck = MutableStateFlow<BotCheck?>(null)
    val mirrorResult = MutableStateFlow<TopicResolver.MirrorResult?>(null)

    /** The bot controls have their own busy flag and a time limit, so a slow Telegram call can never lock the whole screen. */
    val botBusy = MutableStateFlow(false)
    val botMembership = MutableStateFlow<Map<Long, String>>(emptyMap())

    data class TestStep(@androidx.annotation.StringRes val label: Int, val state: StepState, val detail: String = "")
    enum class StepState { RUNNING, OK, FAILED }
    val testSteps = MutableStateFlow<List<TestStep>>(emptyList())
    val testPassed = MutableStateFlow(false)

    private fun runBot(block: suspend () -> Unit) {
        viewModelScope.launch {
            botBusy.value = true
            error.value = null
            try {
                withTimeout(120_000) { block() }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                error.value = "Telegram did not answer in time. Check the internet connection and try again."
            } catch (e: Exception) {
                error.value = e.message ?: e.javaClass.simpleName
            } finally {
                botBusy.value = false
            }
        }
    }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            busy.value = true
            error.value = null
            try { block() } catch (e: Exception) { error.value = e.message ?: e.javaClass.simpleName } finally { busy.value = false }
        }
    }

    fun acknowledgeRisk() { viewModelScope.launch { settingsStore.update { it.copy(telegramRiskAcknowledged = true) } } }

    fun connect(apiId: String, apiHash: String) = run {
        val id = apiId.trim().toIntOrNull() ?: error("api_id must be a number")
        require(apiHash.trim().length >= 16) { "api_hash looks too short" }
        session.saveCredentials(id, apiHash)
        check(session.ensureStarted()) { "Telegram could not start" }
    }

    fun resume() = run { session.ensureStarted() }
    fun resetData() = run { session.resetLocalData() }
    val startError: StateFlow<String?> = session.startError
    fun phone(v: String) = run { gateway.submitPhone(v.trim()) }
    fun code(v: String) = run { gateway.submitCode(v.trim()) }
    fun password(v: String) = run { gateway.submitPassword(v) }
    fun logOut() = run { gateway.logOut() }

    fun loadChats() = run {
        chats.value = gateway.listChats(200).filter { it.canPost }
        refreshBotMembership()
    }

    /** With a token saved, marks which of the user's groups the bot is already in, so no chat id has to be typed. */
    private suspend fun refreshBotMembership() {
        if (!bot.hasToken()) { botMembership.value = emptyMap(); return }
        val result = HashMap<Long, String>()
        for (c in chats.value.filter { it.isForum }) {
            val m = bot.memberOf(c.id)
            result[c.id] = when {
                m == null -> "none"
                m.isAdmin -> "admin"
                else -> "member"
            }
        }
        botMembership.value = result
    }

    fun setPrimary(chat: ChatInfo) { viewModelScope.launch { settingsStore.update { it.copy(primaryChatId = chat.id, primaryChatTitle = chat.title) } } }
    fun setBackup(chat: ChatInfo) { viewModelScope.launch { settingsStore.update { it.copy(backupChatId = chat.id, backupChatTitle = chat.title) } } }
    fun saveBotToken(token: String) = runBot {
        bot.saveToken(token)
        botToken.value = true
        botCheck.value = bot.check()
        botCheck.value?.username?.let { u -> settingsStore.update { it.copy(botUsername = u) } }
    }

    fun testBot() = runBot {
        botCheck.value = bot.check()
        botCheck.value?.username?.let { u -> settingsStore.update { it.copy(botUsername = u) } }
    }

    fun removeBot() {
        bot.clearToken()
        botToken.value = false
        botCheck.value = null
        viewModelScope.launch { settingsStore.update { it.copy(backupViaBot = false, botUsername = "") } }
    }

    fun setBotMode(on: Boolean) { viewModelScope.launch { settingsStore.update { it.copy(backupViaBot = on && bot.hasToken()) } } }

    fun mirror() = runBot {
        mirrorResult.value = topics.mirrorBackupTopics(settingsStore.settings.first())
    }

    /** For a backup group the user account cannot see in its chat list. The title is read from Telegram through the bot. */
    fun setBackupById(id: String) = runBot {
        val chat = id.trim().toLongOrNull() ?: error("The group ID must be a number like -1001234567890")
        val title = bot.chatTitle(chat) ?: chats.value.firstOrNull { it.id == chat }?.title ?: chat.toString()
        settingsStore.update { it.copy(backupChatId = chat, backupChatTitle = title) }
    }

    /**
     * End-to-end test of the whole path: the user account creates a topic and posts a message in the primary group, the same
     * topic is created in the backup group, and the bot copies the message there. Every step is shown with its result.
     */
    fun runSelfTest() = runBot {
        testPassed.value = false
        testSteps.value = emptyList()
        val before = settingsStore.settings.first()
        class Stop : Exception()

        suspend fun <T> step(label: Int, block: suspend () -> Pair<T, String>): T {
            testSteps.value = testSteps.value + TestStep(label, StepState.RUNNING)
            try {
                val (value, detail) = block()
                testSteps.value = testSteps.value.dropLast(1) + TestStep(label, StepState.OK, detail)
                return value
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                testSteps.value = testSteps.value.dropLast(1) + TestStep(label, StepState.FAILED, e.message ?: e.javaClass.simpleName)
                throw Stop()
            }
        }

        try {
            require(gateway.authState.value == AuthState.Ready) { "Log in to Telegram first" }
            require(before.primaryConfigured) { "Choose the primary group first" }
            require(before.backupConfigured) { "Choose the backup group first (tap Use as backup, or enter its ID)" }
            require(before.primaryChatId != before.backupChatId) { "Primary and backup must be different groups" }

            step(R.string.test_step_token) {
                val c = bot.check()
                botCheck.value = c
                require(c.username != null) { c.problems.firstOrNull()?.code?.name ?: "The bot token does not work" }
                Unit to "@${c.username}"
            }
            step(R.string.test_step_rights) {
                val c = bot.check()
                botCheck.value = c
                val real = c.problems.filter { it.code != BotProblemCode.MAIN_NOT_ADMIN_NOTE }
                require(real.isEmpty()) { "See the red lines above: " + real.joinToString { it.code.name } }
                Unit to "ok"
            }
            // The bot switch has to be on for the backup group's topics to be created by the bot.
            if (!before.backupViaBot) settingsStore.update { it.copy(backupViaBot = true) }

            val mainTopic = step(R.string.test_step_topic) {
                val t = topics.resolveService(TopicRole.STATUS, before.primaryChatId)
                require(t != 0L) { "The primary group does not have Topics turned on (Group settings, Topics)" }
                t to "topic $t"
            }
            val sent = step(R.string.test_step_msg) {
                val m = gateway.sendText(before.primaryChatId, mainTopic, "BondCam test message " + java.time.LocalTime.now().withNano(0))
                m to "message ${m.messageId shr 20}"
            }
            val backupTopic = step(R.string.test_step_mirror) {
                topics.mirrorBackupTopics(settingsStore.settings.first())
                val t = topics.resolveService(TopicRole.STATUS, before.backupChatId)
                require(t != 0L) { "The backup group does not have Topics turned on (Group settings, Topics)" }
                t to "topic $t"
            }
            step(R.string.test_step_copy) {
                val c = bot.copy(before.primaryChatId, sent.messageId, before.backupChatId, backupTopic)
                Unit to "message ${c.messageId shr 20}"
            }
            testPassed.value = true
        } catch (e: Stop) {
            // The failed step is already shown. Put the bot switch back as it was.
            settingsStore.update { it.copy(backupViaBot = before.backupViaBot) }
        }
    }

    fun setStrategy(s: TopicStrategy) { viewModelScope.launch { settingsStore.update { it.copy(topicStrategy = s) } } }
}

@Composable
fun TelegramLoginScreen(onGroups: () -> Unit, viewModel: TelegramViewModel = hiltViewModel()) {
    val auth by viewModel.auth.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val loss by viewModel.sessionLoss.collectAsStateWithLifecycle()
    val startError by viewModel.startError.collectAsStateWithLifecycle()
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var ack by remember { mutableStateOf(settings.telegramRiskAcknowledged) }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    if (confirmLogout) {
        ConfirmDialog(R.string.tg_log_out, R.string.confirm_logout, R.string.tg_log_out, onConfirm = viewModel::logOut, onDismiss = { confirmLogout = false })
    }
    if (confirmReset) {
        ConfirmDialog(R.string.tg_reset_data, R.string.confirm_reset, R.string.tg_reset_data, onConfirm = viewModel::resetData, onDismiss = { confirmReset = false })
    }

    ScreenScaffold(title = R.string.tg_title) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.tg_risk), style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = ack, onCheckedChange = { ack = it; if (it) viewModel.acknowledgeRisk() })
                Text(stringResource(R.string.tg_risk_ack), modifier = Modifier.weight(1f))
            }
            loss?.let { NoticeCard(stringResource(R.string.tg_session_lost, it)) }
            startError?.let { NoticeCard(it) }
            if (loss != null || startError != null || auth is AuthState.Failed) {
                ActionButton(R.string.tg_reset_data, { confirmReset = true }, enabled = !busy, primary = false)
            }
            when (auth) {
                AuthState.NotInstalled -> ErrorText(stringResource(R.string.tg_not_installed))
                AuthState.Ready -> {
                    Text(stringResource(R.string.tg_logged_in), style = MaterialTheme.typography.titleMedium)
                    ActionButton(R.string.tg_choose_groups, onGroups)
                    ActionButton(R.string.tg_log_out, { confirmLogout = true }, primary = false)
                }
                AuthState.WaitPhone -> {
                    OutlinedTextField(phone, { phone = it }, label = { Text(stringResource(R.string.tg_phone)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                    ActionButton(R.string.tg_send_code, { viewModel.phone(phone) }, enabled = phone.length > 5 && !busy)
                }
                AuthState.WaitCode -> {
                    OutlinedTextField(code, { code = it }, label = { Text(stringResource(R.string.tg_code)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                    ActionButton(R.string.tg_submit, { viewModel.code(code) }, enabled = code.isNotBlank() && !busy)
                }
                AuthState.WaitPassword -> {
                    OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.tg_password)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    ActionButton(R.string.tg_submit, { viewModel.password(password) }, enabled = password.isNotEmpty() && !busy)
                }
                AuthState.Connecting -> Text(stringResource(R.string.dash_tg_connecting), style = MaterialTheme.typography.bodyMedium)
                else -> {
                    if (viewModel.hasCredentials) {
                        ActionButton(R.string.tg_reconnect, viewModel::resume, enabled = ack && !busy)
                    }
                    Text(stringResource(R.string.tg_credentials_help), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(apiId, { apiId = it }, label = { Text(stringResource(R.string.tg_api_id)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(apiHash, { apiHash = it }, label = { Text(stringResource(R.string.tg_api_hash)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    ActionButton(R.string.tg_connect, { viewModel.connect(apiId, apiHash) }, enabled = ack && apiId.isNotBlank() && apiHash.isNotBlank() && !busy)
                    if (auth is AuthState.Failed) ErrorText((auth as AuthState.Failed).message)
                }
            }
            error?.let { ErrorText(it) }
        }
    }
}

@Composable
fun GroupsScreen(onBot: () -> Unit, viewModel: TelegramViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val chats by viewModel.chats.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val membership by viewModel.botMembership.collectAsStateWithLifecycle()

    ScreenScaffold(title = R.string.groups_title) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Text(stringResource(R.string.groups_intro), style = MaterialTheme.typography.bodyMedium) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.groups_current), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.groups_current_primary, settings.primaryChatTitle.ifEmpty { stringResource(R.string.sum_not_set) }))
                        Text(stringResource(R.string.groups_current_backup, settings.backupChatTitle.ifEmpty { stringResource(R.string.sum_not_set) }))
                    }
                }
            }
            if (settings.primaryConfigured && settings.primaryChatId == settings.backupChatId) {
                item { NoticeCard(stringResource(R.string.groups_same_chat)) }
            }
            item { ActionButton(R.string.groups_load, viewModel::loadChats, enabled = !busy) }
            error?.let { item { NoticeCard(it) } }
            items(chats, key = { it.id }) { chat ->
                val isPrimary = settings.primaryChatId == chat.id
                val isBackup = settings.backupChatId == chat.id
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(chat.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(if (chat.isForum) R.string.groups_forum else R.string.groups_not_forum),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (chat.isForum) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                        membership[chat.id]?.let { st ->
                            Text(
                                stringResource(
                                    when (st) { "admin" -> R.string.bot_status_admin; "member" -> R.string.bot_status_member; else -> R.string.bot_status_none },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (st == "none") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (isPrimary || isBackup) {
                            Text(
                                stringResource(if (isPrimary) R.string.groups_is_primary else R.string.groups_is_backup),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton(R.string.groups_use_primary, { viewModel.setPrimary(chat) }, enabled = !isPrimary)
                            ActionButton(R.string.groups_use_backup, { viewModel.setBackup(chat) }, enabled = !isBackup, primary = false)
                        }
                    }
                }
            }
            item {
                NavRow(
                    R.string.settings_open_bot, onBot,
                    summary = stringResource(if (settings.backupViaBot) R.string.sum_on else R.string.sum_off),
                )
            }
            item { SectionTitle(R.string.groups_strategy) }
            items(TopicStrategy.entries) { s ->
                // One topic per day for all cameras is 366 topics a year in total, however many cameras there are.
                // The other choices grow with the number of cameras, so they are counted per camera.
                val perYear = TopicNaming.estimatedTopicsPerYear(s, 1)
                val estimate = if (s == TopicStrategy.DAY_ALL_CAMERAS) {
                    pluralStringResource(R.plurals.groups_topics_year_total, perYear, perYear)
                } else {
                    pluralStringResource(R.plurals.groups_topics_year_per_camera, perYear, perYear)
                }
                RadioRow(
                    label = stringResource(strategyLabel(s)) + " (~" + estimate + ")",
                    selected = settings.topicStrategy == s,
                    onClick = { viewModel.setStrategy(s) },
                )
            }
        }
    }
}

/** Everything about the optional backup bot on one screen: token, check, full test, extras. */
@Composable
fun BotScreen(viewModel: TelegramViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hasToken by viewModel.botToken.collectAsStateWithLifecycle()
    val check by viewModel.botCheck.collectAsStateWithLifecycle()
    val mirrored by viewModel.mirrorResult.collectAsStateWithLifecycle()
    val botBusy by viewModel.botBusy.collectAsStateWithLifecycle()
    val steps by viewModel.testSteps.collectAsStateWithLifecycle()
    val passed by viewModel.testPassed.collectAsStateWithLifecycle()
    var token by remember { mutableStateOf("") }
    var manualId by remember { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf(false) }
    val groupsReady = settings.primaryConfigured && settings.backupConfigured

    if (confirmRemove) {
        ConfirmDialog(R.string.bot_remove, R.string.confirm_remove_bot, R.string.bot_remove, onConfirm = viewModel::removeBot, onDismiss = { confirmRemove = false })
    }

    ScreenScaffold(title = R.string.bot_title) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text(stringResource(R.string.bot_intro), style = MaterialTheme.typography.bodyMedium) }

            item {
                BotCard(R.string.bot_card_token) {
                    Text(
                        when {
                            hasToken && settings.botUsername.isNotEmpty() -> stringResource(R.string.bot_saved_for, settings.botUsername)
                            hasToken -> stringResource(R.string.bot_has_token)
                            else -> stringResource(R.string.bot_no_token)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (hasToken) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedTextField(
                        token, { token = it }, label = { Text(stringResource(R.string.bot_token_label)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(R.string.bot_save, { viewModel.saveBotToken(token); token = "" }, enabled = token.isNotBlank() && !botBusy)
                        if (hasToken) ActionButton(R.string.bot_remove, { confirmRemove = true }, primary = false)
                    }
                }
            }

            item {
                BotCard(R.string.bot_card_check) {
                    SwitchRow(R.string.bot_use, settings.backupViaBot, { viewModel.setBotMode(it) }, enabled = hasToken)
                    ActionButton(R.string.bot_test, viewModel::testBot, enabled = hasToken && !botBusy, primary = false)
                    check?.let { c ->
                        c.username?.let { if (c.ok) Text(stringResource(R.string.bot_ready, it), color = MaterialTheme.colorScheme.primary) }
                        c.problems.forEach { p ->
                            val text = stringResource(botProblemText(p.code), p.chat)
                            if (p.code == BotProblemCode.MAIN_NOT_ADMIN_NOTE) Text(text, style = MaterialTheme.typography.bodySmall) else ErrorText(text)
                        }
                    }
                }
            }

            item {
                BotCard(R.string.bot_card_test) {
                    Text(stringResource(R.string.bot_selftest_help), style = MaterialTheme.typography.bodySmall)
                    ActionButton(R.string.bot_selftest, viewModel::runSelfTest, enabled = hasToken && groupsReady && !botBusy)
                    if (!groupsReady) Text(stringResource(R.string.bot_need_groups), style = MaterialTheme.typography.bodySmall)
                    steps.forEach { st ->
                        val mark = stringResource(
                            when (st.state) {
                                TelegramViewModel.StepState.RUNNING -> R.string.status_running
                                TelegramViewModel.StepState.OK -> R.string.status_ok
                                TelegramViewModel.StepState.FAILED -> R.string.status_failed
                            },
                        )
                        Text(
                            stringResource(st.label) + ": " + mark + if (st.detail.isNotEmpty()) " (" + st.detail + ")" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (st.state == TelegramViewModel.StepState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (passed) Text(stringResource(R.string.test_passed), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                    if (botBusy) Text(stringResource(R.string.bot_working), style = MaterialTheme.typography.bodySmall)
                }
            }

            item {
                BotCard(R.string.bot_card_more) {
                    ActionButton(R.string.bot_mirror, viewModel::mirror, enabled = groupsReady && !botBusy, primary = false)
                    mirrored?.let { Text(stringResource(R.string.bot_mirror_result, it.created, it.alreadyThere, it.remaining), style = MaterialTheme.typography.bodySmall) }
                    Text(stringResource(R.string.bot_manual_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.bot_manual_help), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        manualId, { manualId = it }, label = { Text(stringResource(R.string.bot_manual_id)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text), modifier = Modifier.fillMaxWidth(),
                    )
                    ActionButton(R.string.bot_manual_set, { viewModel.setBackupById(manualId) }, enabled = manualId.isNotBlank() && !botBusy, primary = false)
                }
            }
        }
    }
}

@Composable
private fun BotCard(@androidx.annotation.StringRes title: Int, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

private fun strategyLabel(s: TopicStrategy): Int = when (s) {
    TopicStrategy.CAMERA_DAY -> R.string.strategy_camera_day
    TopicStrategy.CAMERA_MONTH -> R.string.strategy_camera_month
    TopicStrategy.DAY_ALL_CAMERAS -> R.string.strategy_day_all
    TopicStrategy.CAMERA_PERMANENT -> R.string.strategy_permanent
}

private fun botProblemText(code: BotProblemCode): Int = when (code) {
    BotProblemCode.NO_TOKEN -> R.string.bot_problem_no_token
    BotProblemCode.TOKEN_REJECTED -> R.string.bot_problem_rejected
    BotProblemCode.UNREACHABLE -> R.string.bot_problem_unreachable
    BotProblemCode.NO_BACKUP_GROUP -> R.string.bot_problem_no_backup
    BotProblemCode.MAIN_NOT_MEMBER -> R.string.bot_problem_main_member
    BotProblemCode.MAIN_NOT_ADMIN_NOTE -> R.string.bot_problem_main_admin
    BotProblemCode.BACKUP_NOT_ADMIN -> R.string.bot_problem_backup_admin
    BotProblemCode.BACKUP_NO_TOPIC_RIGHT -> R.string.bot_problem_backup_topics
    BotProblemCode.BACKUP_NOT_FORUM -> R.string.bot_problem_backup_forum
}
