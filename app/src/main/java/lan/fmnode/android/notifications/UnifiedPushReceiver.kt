package lan.fmnode.android.notifications

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.MessagingReceiver
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/** Receives UnifiedPush endpoints and content-free wake-up signals. */
class UnifiedPushReceiver : MessagingReceiver() {
    override fun onNewEndpoint(context: Context, endpoint: PushEndpoint, instance: String) {
        UnifiedPushRegistration.onEndpoint(context, endpoint.url)
        // The next sync registers the endpoint with the active node.
    }

    override fun onMessage(context: Context, message: PushMessage, instance: String) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                NotificationSync.run(context, onlineOnly = false, force = true)
            } finally {
                result.finish()
            }
        }
    }

    override fun onUnregistered(context: Context, instance: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ENDPOINT)
            .putString("unifiedpush_node_status", "idle")
            .apply()
    }

    override fun onRegistrationFailed(context: Context, reason: FailedReason, instance: String) {
        UnifiedPushRegistration.onRegistrationError(context, reason.toString())
    }

    companion object {
        const val PREFS = "fm_notifications"
        const val KEY_ENDPOINT = "unifiedpush_endpoint"
    }
}
