package lan.fmnode.android.network

/** One client synchronize container shown by the container browser (#394). */
data class ClientContainerUi(
    val name: String,
    val entries: Long = 0,
    val bytes: Long = 0,
    val oldest: String = "",
    val newest: String = "",
)
