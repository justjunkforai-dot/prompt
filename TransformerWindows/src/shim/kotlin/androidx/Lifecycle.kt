package androidx.lifecycle

/** The whole app. On a PC it's always there; what counts is whether its window is, see the window. */
object ProcessLifecycleOwner : LifecycleOwner {
    val own = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = own
    fun get(): LifecycleOwner = this
}
