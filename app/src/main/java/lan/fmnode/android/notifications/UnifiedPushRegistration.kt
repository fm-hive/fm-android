package lan.fmnode.android.notifications

import android.app.Activity
import android.content.Context
import org.unifiedpush.android.connector.UnifiedPush

/** Status of the device UnifiedPush connector, shown in Settings. */
data class UnifiedPushStatus(
    val distributors: List<String> = emptyList(),
    val savedDistributor: String? = null,
    val endpoint: String? = null,
    /** idle | pending | registered | error */
    val nodeStatus: String = "idle",
    val error: String? = null,
)

/** Thin wrapper around the UnifiedPush connector (default distributor). */
object UnifiedPushRegistration {
    fun distributors(context: Context): List<String> =
        runCatching { UnifiedPush.getDistributors(context) }.getOrDefault(emptyList())

    fun savedDistributor(context: Context): String? =
        runCatching { UnifiedPush.getAckDistributor(context) ?: UnifiedPush.getSavedDistributor(context) }
            .getOrNull()

    fun register(activity: Activity, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        val distributors = distributors(activity)
        if (distributors.isEmpty()) {
            onResult(false, "no_distributor")
            return
        }
        UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { success ->
            if (!success) {
                onResult(false, "distributor_not_selected")
                return@tryUseCurrentOrDefaultDistributor
            }
            val ok = runCatching { UnifiedPush.register(activity) }.isSuccess
            onResult(ok, if (ok) null else "register_failed")
        }
    }

    fun endpoint(context: Context): String? = prefs(context).getString(KEY_ENDPOINT, null)

    fun status(context: Context): UnifiedPushStatus = UnifiedPushStatus(
        distributors = distributors(context),
        savedDistributor = savedDistributor(context),
        endpoint = endpoint(context),
        nodeStatus = prefs(context).getString(KEY_NODE_STATUS, "idle") ?: "idle",
        error = prefs(context).getString(KEY_ERROR, null),
    )

    fun setNodeStatus(context: Context, status: String, error: String? = null) {
        prefs(context).edit()
            .putString(KEY_NODE_STATUS, status)
            .apply {
                if (error == null) remove(KEY_ERROR) else putString(KEY_ERROR, error)
            }
            .apply()
    }

    /** Called by the receiver when the distributor reports an endpoint. */
    fun onEndpoint(context: Context, endpoint: String) {
        prefs(context).edit()
            .putString(KEY_ENDPOINT, endpoint)
            .putString(KEY_NODE_STATUS, "pending")
            .remove(KEY_ERROR)
            .apply()
    }

    fun onRegistrationError(context: Context, reason: String) {
        prefs(context).edit()
            .putString(KEY_NODE_STATUS, "error")
            .putString(KEY_ERROR, reason)
            .apply()
    }

    fun unregister(context: Context) {
        runCatching { UnifiedPush.unregister(context) }
        prefs(context).edit()
            .remove(KEY_ENDPOINT)
            .putString(KEY_NODE_STATUS, "idle")
            .remove(KEY_ERROR)
            .apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(UnifiedPushReceiver.PREFS, Context.MODE_PRIVATE)

    private const val KEY_NODE_STATUS = "unifiedpush_node_status"
    private const val KEY_ERROR = "unifiedpush_error"
    const val KEY_ENDPOINT = "unifiedpush_endpoint"
}
