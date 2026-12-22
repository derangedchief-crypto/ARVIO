package tv.streamguide.app

/** Active cache owners only; never traverses or deletes the saved TV library. Main thread. */
object GuideImageCaches {
    private val owners = mutableMapOf<Any, () -> Unit>()
    fun register(owner: Any, clear: () -> Unit): () -> Unit {
        owners[owner] = clear
        return { owners.remove(owner); Unit }
    }
    fun clear() { owners.values.toList().forEach { it() } }
}
