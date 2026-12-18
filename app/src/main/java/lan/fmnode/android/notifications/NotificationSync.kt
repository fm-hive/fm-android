package lan.fmnode.android.notifications

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import lan.fmnode.android.FmApplication

/**
 * Background notification pass. The vault must be opened with the password
 * saved by the user; without it Android cannot read the encrypted message DB.
 */
object NotificationSync {
    private val mutex = Mutex()

    suspend fun run(context: Context, onlineOnly: Boolean, force: Boolean = false) {
        mutex.withLock {
            val app = context.applicationContext as? FmApplication ?: return
            val container = app.container
            val password = container.passwordStore.load() ?: return
            if (container.session.isUnlocked) {
                // The foreground app already polls and notifies; avoid a second
                // vault open/close and duplicate notifications.
                return
            }
            if (!container.networkManager.openVault(password)) return
            try {
                val now = System.currentTimeMillis()
                for (profile in container.networkManager.profilesFirst()) {
                    val session = runCatching {
                        container.networkManager.openSession(profile, password)
                    }.getOrNull() ?: continue
                    val mode = runCatching { session.notificationMode() }.getOrDefault("active")
                    if (!force) {
                        if (onlineOnly) {
                            if (mode != "online") continue
                        } else {
                            if (mode != "periodic") continue
                            val interval = runCatching { session.notificationIntervalMinutes() }.getOrDefault(15) * 60_000L
                            val last = runCatching { session.lastNotificationCheckAt() }.getOrDefault(0L)
                            if (last > 0 && now - last < interval) continue
                        }
                    } else if (mode == "off") {
                        continue
                    }
                    UnifiedPushRegistration.endpoint(context)?.let { endpoint ->
                        session.registerPushEndpoint(endpoint)
                            .onSuccess { UnifiedPushRegistration.setNodeStatus(context, "registered") }
                            .onFailure { error ->
                                UnifiedPushRegistration.setNodeStatus(context, "error", error.message ?: "push_register_failed")
                            }
                    }
                    runCatching {
                        val outcome = session.sync()
                        val candidates = MessageNotifications.candidates(session, outcome.newMessages)
                        MessageNotifications.show(context, session, candidates)
                        session.setLastNotificationCheckAt(System.currentTimeMillis())
                    }
                }
            } finally {
                container.networkManager.closeVault()
            }
        }
    }
}
