package com.transformer.anyformat.music

import com.transformer.anyformat.core.App
import com.transformer.anyformat.pc.Desk
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How the PC says that there are new songs. */
internal object News {
    fun ask(then: (Boolean) -> Unit) = then(true)
    fun show(title: String, text: String) = Desk.note(title, text, "transformer:show:fresh")
    private var looking: Job? = null
    /** While the app is open or waits next to the clock it looks by itself. When it's closed, nobody looks. */
    fun plan() { if (looking?.isActive != true) looking = App.scope.launch { while (true) { delay(6 * 3_600_000L); Fresh.wake() } } }
}
