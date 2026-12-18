package lan.fmnode.android.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import lan.fmnode.android.R
import lan.fmnode.android.crypto.Encoding
import lan.fmnode.android.network.ClientRefillStatus
import lan.fmnode.android.network.ClientRefillUi
import lan.fmnode.android.network.NetworkSession
import lan.fmnode.android.network.NetworkSnapshot
import lan.fmnode.android.network.nodeKEMPublicKeyFromPolicyJson
import lan.fmnode.android.network.ProxyKind
import lan.fmnode.android.notifications.UnifiedPushStatus
import lan.fmnode.android.network.ProxyMode
import lan.fmnode.android.storage.ProfileEntity

/** Validation error of the manual proxy fields. */
enum class ProxyFormError { HOST, PORT }

/** Draft of the global proxy settings shown in Settings → Network (#50). */
data class ProxySettingsUi(
    val mode: ProxyMode = ProxyMode.SYSTEM,
    val kind: ProxyKind = ProxyKind.HTTP,
    val host: String = "",
    val port: String = "",
    /** Proxy currently configured in Android, "host:port" or empty. */
    val systemProxy: String = "",
    val error: ProxyFormError? = null,
)

/** Callbacks of the network settings card, grouped to keep FmRoot short. */
data class NetworkSettingsCallbacks(
    val proxy: ProxySettingsUi = ProxySettingsUi(),
    /** Current Android network/VPN state; null until the first callback. */
    val network: NetworkSnapshot? = null,
    val onMode: (ProxyMode) -> Unit = {},
    val onKind: (ProxyKind) -> Unit = {},
    val onHost: (String) -> Unit = {},
    val onPort: (String) -> Unit = {},
    val onSave: () -> Unit = {},
)

/** Multi-device mailbox refill controls (#56, #391), grouped for FmRoot. */
data class ClientSyncCallbacks(
    val state: ClientRefillUi = ClientRefillUi(),
    val onStart: () -> Unit = {},
    val onCancel: () -> Unit = {},
    /** The user pressed Respond on an incoming request. */
    val onRespond: (String) -> Unit = {},
    /** The user dismissed an incoming request. */
    val onDismiss: (String) -> Unit = {},
    /** Opens the client synchronize container browser (#394). */
    val onContainers: () -> Unit = {},
    val onCloseContainers: () -> Unit = {},
    val onRefreshContainers: () -> Unit = {},
    val onDeleteContainer: (String) -> Unit = {},
)

/** Local Android notification mode and interval controls. */
data class NotificationSettingsCallbacks(
    val mode: String = "active",
    val intervalMinutes: Int = 15,
    val pollSeconds: Int = 60,
    val onMode: (String) -> Unit = {},
    val onIntervalMinutes: (Int) -> Unit = {},
    val onPollSeconds: (Int) -> Unit = {},
    val unifiedPush: UnifiedPushStatus = UnifiedPushStatus(),
    val onEnableUnifiedPush: () -> Unit = {},
    val onDisableUnifiedPush: () -> Unit = {},
    val onRetryUnifiedPush: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    profile: ProfileEntity?,
    /** Network name from the accepted policy; shown instead of the node URL. */
    networkName: String = "",
    /** Opens the Networks screen where networks are added/selected/deleted (#75). */
    onOpenNetworks: () -> Unit = {},
    onEchoes: () -> Unit,
    onNetmail: () -> Unit,
    /** Opens the combined export/import page (#57). */
    onOpenDataTransfer: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenRecovery: () -> Unit,
    openNodes: List<NodeUi> = emptyList(),
    onRequestVoucher: (NodeUi) -> Unit = {},
    onCreateVoucher: () -> Unit,
    voucherCode: String?,
    voucherLoading: Boolean,
    voucherError: UiError?,
    onDismissVoucher: () -> Unit,
    onOpenDisplayName: () -> Unit = {},
    notifications: NotificationSettingsCallbacks = NotificationSettingsCallbacks(),
    tagline: String = "",
    showTearline: Boolean = false,
    onTagline: (String) -> Unit = {},
    onShowTearline: (Boolean) -> Unit = {},
    allowSendingWithoutRateLimit: Boolean = false,
    onAllowSendingWithoutRateLimit: (Boolean) -> Unit = {},
    voucherEnabled: Boolean = true,
    voucherType: String = NetworkSession.VOUCHER_INVITE,
    voucherTtl: String = "24h",
    voucherReusable: Boolean = false,
    voucherExpiresAt: String? = null,
    vouchers: List<VoucherUi> = emptyList(),
    vouchersLoading: Boolean = false,
    vouchersError: UiError? = null,
    onVoucherType: (String) -> Unit = {},
    onVoucherTtl: (String) -> Unit = {},
    onLoadVouchers: () -> Unit = {},
    onRevokeVoucher: (String) -> Unit = {},
    autoRequestPubkeys: Boolean = false,
    autoSendPubkey: Boolean = false,
    onAutoRequestPubkeys: (Boolean) -> Unit = {},
    onAutoSendPubkey: (Boolean) -> Unit = {},
    onOpenOutbox: () -> Unit,
    onOpenPolicyViewer: () -> Unit,
    onOpenLogs: () -> Unit = {},
    networkSettings: NetworkSettingsCallbacks = NetworkSettingsCallbacks(),
    clientSync: ClientSyncCallbacks = ClientSyncCallbacks(),
    onLock: () -> Unit,
    onLogout: () -> Unit,
    onBack: () -> Unit = {},
) {
    var showLockDialog by remember { mutableStateOf(false) }
    var showInviteDialog by remember { mutableStateOf(false) }
    if (voucherCode != null && profile != null) {
        InviteQrDialog(
            url = inviteUrl(profile, voucherCode),
            onDismiss = onDismissVoucher,
        )
    }
    if (showInviteDialog && profile != null) {
        InviteQrDialog(url = inviteUrl(profile), onDismiss = { showInviteDialog = false })
    }
    if (showLockDialog) {
        LockConfirmDialog(
            onConfirm = {
                showLockDialog = false
                onLock()
            },
            onDismiss = { showLockDialog = false },
        )
    }
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.settings_tab)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (profile != null) {
                MainBottomBar(AppScreen.Settings, onEchoes = onEchoes, onNetmail = onNetmail, onSettings = {})
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Global settings (proxy, diagnostics) work without keys or a
            // network: they are stored outside the encrypted vault.
            if (profile == null) {
                NetworkSettingsCard(
                    state = networkSettings.proxy,
                    callbacks = networkSettings,
                )
                OutlinedButton(onClick = onOpenLogs, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.logs_title))
                }
                return@Column
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        text = networkName.ifBlank { profile.title },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    LabeledValue(stringResource(R.string.address_label), profile.address)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.display_name) + ": " + profile.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onOpenDisplayName) {
                            Text(stringResource(R.string.display_name_change))
                        }
                    }
                    LabeledValue(stringResource(R.string.network_label), profile.apiUrl)
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (profile.isAdmin) {
                            AssistChip(onClick = {}, label = { Text(stringResource(R.string.role_admin)) })
                        }
                        if (profile.isModerator) {
                            AssistChip(onClick = {}, label = { Text(stringResource(R.string.role_moderator)) })
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.node_key_label),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = profile.nodePublicKeyB64,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }

            OutlinedButton(onClick = { showLockDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.lock))
            }
            OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.logout))
            }
            OutlinedButton(onClick = onOpenDataTransfer, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.data_transfer_title))
            }
            OutlinedButton(onClick = onOpenNetworks, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.networks_title))
            }
            OutlinedButton(
                onClick = {
                    if (voucherEnabled) {
                        // A voucher-enabled node refuses a plain invite with
                        // 502 camouflage: create a fresh voucher and show it in
                        // the QR code right away.
                        onCreateVoucher()
                    } else {
                        showInviteDialog = true
                    }
                },
                enabled = !voucherLoading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.show_invite_qr))
            }
            if (voucherEnabled) {
                Text(
                    text = stringResource(R.string.invite_qr_voucher_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Keys of other users only arrive in a pubkey_response, so a netmail
            // to an unknown recipient stays in the outbox unless we ask for it.
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.privacy_title),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.privacy_auto_request_pubkeys),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = stringResource(R.string.privacy_auto_request_pubkeys_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = autoRequestPubkeys, onCheckedChange = onAutoRequestPubkeys)
                    }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.privacy_auto_send_pubkey),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(checked = autoSendPubkey, onCheckedChange = onAutoSendPubkey)
                    }
                }
            }
            NetworkSettingsCard(
                state = networkSettings.proxy,
                callbacks = networkSettings,
            )
            NotificationSettingsCard(notifications)
            ClientSyncCard(clientSync)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.fm_settings_profiletagline),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = tagline,
                        onValueChange = onTagline,
                        placeholder = { Text(stringResource(R.string.fm_settings_profiletaglineplaceholder)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.fm_settings_profiletaglinehint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.fm_settings_profileshowtearline),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = showTearline, onCheckedChange = onShowTearline)
                    }
                    Text(
                        text = stringResource(R.string.fm_settings_profileshowtearlinehint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.fm_settings_ratelimit),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.fm_settings_allowsendingwithoutratelimit),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = allowSendingWithoutRateLimit,
                            onCheckedChange = onAllowSendingWithoutRateLimit,
                        )
                    }
                    Text(
                        text = stringResource(R.string.fm_settings_allowsendingwithoutratelimitdesc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (voucherEnabled) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.voucher_type),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        // Russian labels ("Одноразовое приглашение" and
                        // "Многоразовый (на время)") do not fit side by side.
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onVoucherType(NetworkSession.VOUCHER_INVITE) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.voucher_type_invite),
                                    fontWeight = if (voucherType == NetworkSession.VOUCHER_INVITE) FontWeight.Bold else FontWeight.Normal,
                                    color = if (voucherType == NetworkSession.VOUCHER_INVITE) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                            // Time vouchers are admin-only on the node.
                            OutlinedButton(
                                onClick = { onVoucherType(NetworkSession.VOUCHER_INVITE_TIME) },
                                enabled = profile.isAdmin,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.voucher_type_time),
                                    fontWeight = if (voucherType == NetworkSession.VOUCHER_INVITE_TIME) FontWeight.Bold else FontWeight.Normal,
                                    color = if (voucherType == NetworkSession.VOUCHER_INVITE_TIME) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                        if (voucherType == NetworkSession.VOUCHER_INVITE_TIME) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = voucherTtl,
                                onValueChange = onVoucherTtl,
                                label = { Text(stringResource(R.string.voucher_ttl)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onCreateVoucher,
                            enabled = !voucherLoading,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.send_voucher))
                        }
                        voucherCode?.let { code ->
                            Spacer(Modifier.height(8.dp))
                            Text(code, fontFamily = FontFamily.Monospace)
                            if (voucherReusable) {
                                Text(
                                    text = stringResource(R.string.voucher_type_time) +
                                        (voucherExpiresAt?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        voucherError?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(errorText(it), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (voucherEnabled) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.vouchers_title),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onLoadVouchers, enabled = !vouchersLoading) {
                                Text(stringResource(R.string.vouchers_refresh))
                            }
                        }
                        if (vouchers.isEmpty()) {
                            Text(
                                text = stringResource(R.string.vouchers_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        vouchers.forEach { voucher ->
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(voucher.code, fontFamily = FontFamily.Monospace)
                                    Text(
                                        text = stringResource(voucherStatusRes(voucher.status)) +
                                            " · " + stringResource(voucherTypeRes(voucher.type)) +
                                            if (voucher.expiresAt.isNotBlank()) " · ${voucher.expiresAt}" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (voucher.status == "active") {
                                    TextButton(onClick = { onRevokeVoucher(voucher.code) }) {
                                        Text(stringResource(R.string.voucher_revoke))
                                    }
                                }
                            }
                        }
                        vouchersError?.let { Text(errorText(it), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            OutlinedButton(onClick = onOpenOutbox, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.outbox_title))
            }
            OutlinedButton(onClick = onOpenPolicyViewer, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.view_policy))
            }
            OutlinedButton(onClick = onOpenLogs, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.logs_title))
            }
            OutlinedButton(onClick = onOpenRecovery, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.recovery_title))
            }
            if (openNodes.isNotEmpty()) {
                Text(stringResource(R.string.recovery_open_nodes), style = MaterialTheme.typography.labelLarge)
                openNodes.forEach { node ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(node.address, fontFamily = FontFamily.Monospace)
                            if (node.url.isNotBlank()) {
                                Text(node.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        TextButton(onClick = { onRequestVoucher(node) }) {
                            Text(stringResource(R.string.recovery_request_voucher))
                        }
                    }
                }
            }
            if (profile.isAdmin) {
                OutlinedButton(onClick = onOpenAdmin, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.admin_title))
                }
            }
        }
    }
}

@StringRes
private fun voucherStatusRes(status: String): Int = when (status) {
    "used" -> R.string.voucher_status_used
    "expired" -> R.string.voucher_status_expired
    "revoked" -> R.string.voucher_status_revoked
    else -> R.string.voucher_status_active
}

@StringRes
private fun voucherTypeRes(type: String): Int = when (type) {
    NetworkSession.VOUCHER_INVITE_TIME -> R.string.voucher_type_time
    else -> R.string.voucher_type_invite
}

private fun inviteUrl(profile: ProfileEntity, voucher: String? = null): String =
    lan.fmnode.android.network.buildInviteUrl(profile, voucher)

@Composable
private fun InviteQrDialog(url: String, onDismiss: () -> Unit) {
    val bitmap = remember(url) { qrImageBitmap(url, 512) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.invite_qr_title)) },
        text = {
            Column {
                if (bitmap != null) {
                    Image(bitmap = bitmap, contentDescription = null)
                }
                Spacer(Modifier.height(8.dp))
                Text(url, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}

@Composable
internal fun ExportPasswordDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_password_title)) },
        text = {
            Column {
                Text(stringResource(R.string.export_password_hint), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (password.isNotBlank()) onConfirm(password) }) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

private fun shortClient(id: String): String =
    if (id.length > 8) id.take(8) + "…" else id

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotificationSettingsCard(callbacks: NotificationSettingsCallbacks) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var permissionGranted by remember {
        mutableStateOf(
            android.os.Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.notification_settings_title),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = stringResource(R.string.notification_settings_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val modes = listOf(
                "active" to R.string.notification_mode_active,
                "periodic" to R.string.notification_mode_periodic,
                "online" to R.string.notification_mode_online,
                "off" to R.string.notification_mode_off,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                modes.forEach { (value, label) ->
                    FilterChip(
                        selected = callbacks.mode == value,
                        onClick = { callbacks.onMode(value) },
                        label = { Text(stringResource(label), maxLines = 1, softWrap = false) },
                    )
                }
            }
            if (callbacks.mode == "periodic") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.notification_interval_minutes), modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = callbacks.intervalMinutes.toString(),
                        onValueChange = { it.filter(Char::isDigit).toIntOrNull()?.let(callbacks.onIntervalMinutes) },
                        singleLine = true,
                        modifier = Modifier.width(90.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.notification_interval_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (callbacks.mode == "online") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.notification_poll_seconds), modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = callbacks.pollSeconds.toString(),
                        onValueChange = { it.filter(Char::isDigit).toIntOrNull()?.let(callbacks.onPollSeconds) },
                        singleLine = true,
                        modifier = Modifier.width(90.dp),
                    )
                }
            }
            if (!permissionGranted && android.os.Build.VERSION.SDK_INT >= 33) {
                OutlinedButton(onClick = {
                    val activity = context as? android.app.Activity
                    activity?.requestPermissions(
                        arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                        4001,
                    )
                }) {
                    Text(stringResource(R.string.notification_permission_button))
                }
            }
            val up = callbacks.unifiedPush
            Text(
                text = stringResource(R.string.notification_unifiedpush_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (up.distributors.isEmpty()) {
                Text(
                    text = stringResource(R.string.notification_unifiedpush_no_distributor),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Text(
                    text = stringResource(
                        R.string.notification_unifiedpush_distributor,
                        up.savedDistributor ?: up.distributors.first(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            up.endpoint?.let { endpoint ->
                Text(
                    text = stringResource(R.string.notification_unifiedpush_endpoint, endpoint.take(48) + if (endpoint.length > 48) "…" else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val nodeStatus = when (up.nodeStatus) {
                "registered" -> stringResource(R.string.notification_unifiedpush_registered)
                "pending" -> stringResource(R.string.notification_unifiedpush_pending)
                "error" -> stringResource(R.string.notification_unifiedpush_error, up.error ?: "?")
                else -> stringResource(R.string.notification_unifiedpush_not_connected)
            }
            Text(text = nodeStatus, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (up.endpoint == null) {
                    OutlinedButton(onClick = callbacks.onEnableUnifiedPush) {
                        Text(stringResource(R.string.notification_unifiedpush_button))
                    }
                } else {
                    OutlinedButton(onClick = callbacks.onDisableUnifiedPush) {
                        Text(stringResource(R.string.notification_unifiedpush_disable))
                    }
                    if (up.nodeStatus != "registered") {
                        OutlinedButton(onClick = callbacks.onRetryUnifiedPush) {
                            Text(stringResource(R.string.notification_unifiedpush_retry))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClientSyncCard(callbacks: ClientSyncCallbacks) {
    val state = callbacks.state
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.client_sync_title),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = stringResource(R.string.client_sync_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Incoming requests are never answered automatically: the user
            // presses Respond on exactly one device (#391).
            if (state.pending.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.client_refill_pending_title),
                    style = MaterialTheme.typography.labelLarge,
                )
                state.pending.forEach { pending ->
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.client_refill_pending_from,
                                shortClient(pending.from),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { callbacks.onRespond(pending.requestId) },
                                enabled = state.responding.isEmpty(),
                            ) {
                                Text(
                                    if (state.responding == pending.requestId) {
                                        stringResource(R.string.client_refill_sending)
                                    } else {
                                        stringResource(R.string.client_refill_respond)
                                    },
                                )
                            }
                            TextButton(
                                onClick = { callbacks.onDismiss(pending.requestId) },
                                enabled = state.responding.isEmpty(),
                            ) {
                                Text(stringResource(R.string.client_refill_dismiss))
                            }
                        }
                    }
                }
                if (state.error == "respond") {
                    Text(
                        text = stringResource(R.string.client_refill_respond_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            val status = when (state.status) {
                ClientRefillStatus.Waiting -> stringResource(
                    R.string.client_refill_waiting,
                    state.expected,
                )
                ClientRefillStatus.Receiving -> stringResource(
                    R.string.client_refill_progress,
                    state.messages,
                    shortClient(state.servedBy),
                )
                ClientRefillStatus.Done -> stringResource(
                    R.string.client_refill_done,
                    state.messages,
                )
                ClientRefillStatus.Partial -> stringResource(
                    R.string.client_refill_partial,
                    state.messages,
                    shortClient(state.servedBy),
                )
                ClientRefillStatus.NoClients -> stringResource(R.string.client_refill_no_clients)
                ClientRefillStatus.Error -> when (state.error) {
                    "disabled" -> stringResource(R.string.client_refill_disabled)
                    else -> stringResource(R.string.client_refill_error)
                }
                ClientRefillStatus.Idle -> ""
            }
            if (status.isNotEmpty()) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.status == ClientRefillStatus.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            if (state.active) {
                OutlinedButton(
                    onClick = callbacks.onCancel,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.client_refill_cancel))
                }
            } else {
                OutlinedButton(
                    onClick = callbacks.onStart,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.client_refill_start))
                }
            }
            OutlinedButton(
                onClick = callbacks.onContainers,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.client_containers_open))
            }
        }
    }
}

@Composable
private fun NetworkSettingsCard(
    state: ProxySettingsUi,
    callbacks: NetworkSettingsCallbacks,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = stringResource(R.string.network_proxy_title),
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.network_proxy_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val network = callbacks.network
            if (network == null) {
                Text(
                    text = stringResource(R.string.network_state_unknown),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = stringResource(
                        if (network.vpn) R.string.network_vpn_active else R.string.network_vpn_inactive,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (network.vpn) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (network.transports.isNotEmpty()) {
                    Text(
                        text = stringResource(
                            R.string.network_transport,
                            network.transports.joinToString(", "),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = state.mode == ProxyMode.SYSTEM,
                    onClick = { callbacks.onMode(ProxyMode.SYSTEM) },
                    label = { Text(stringResource(R.string.network_proxy_system)) },
                )
                FilterChip(
                    selected = state.mode == ProxyMode.DIRECT,
                    onClick = { callbacks.onMode(ProxyMode.DIRECT) },
                    label = { Text(stringResource(R.string.network_proxy_direct)) },
                )
                FilterChip(
                    selected = state.mode == ProxyMode.MANUAL,
                    onClick = { callbacks.onMode(ProxyMode.MANUAL) },
                    label = { Text(stringResource(R.string.network_proxy_manual)) },
                )
            }
            when (state.mode) {
                ProxyMode.SYSTEM -> Text(
                    text = stringResource(
                        R.string.network_proxy_system_current,
                        state.systemProxy.ifBlank {
                            stringResource(R.string.network_proxy_system_none)
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ProxyMode.DIRECT -> Text(
                    text = stringResource(R.string.network_proxy_direct_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ProxyMode.MANUAL -> {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = state.kind == ProxyKind.HTTP,
                            onClick = { callbacks.onKind(ProxyKind.HTTP) },
                            label = { Text(stringResource(R.string.network_proxy_http)) },
                        )
                        FilterChip(
                            selected = state.kind == ProxyKind.SOCKS,
                            onClick = { callbacks.onKind(ProxyKind.SOCKS) },
                            label = { Text(stringResource(R.string.network_proxy_socks)) },
                        )
                    }
                    OutlinedTextField(
                        value = state.host,
                        onValueChange = callbacks.onHost,
                        label = { Text(stringResource(R.string.network_proxy_host)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.port,
                        onValueChange = callbacks.onPort,
                        label = { Text(stringResource(R.string.network_proxy_port)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.error?.let {
                        Text(
                            text = stringResource(
                                when (it) {
                                    ProxyFormError.HOST -> R.string.network_proxy_error_host
                                    ProxyFormError.PORT -> R.string.network_proxy_error_port
                                },
                            ),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = callbacks.onSave, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.network_proxy_save))
            }
        }
    }
}

@Composable
private fun LabeledValue(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = "$label: ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}
