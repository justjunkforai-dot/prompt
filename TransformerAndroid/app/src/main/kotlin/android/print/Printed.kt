package android.print

/** Android lets nobody else make these two, unless he lives in this package. They tell when a page made by the web engine is ready, without its print dialog. */
internal object Printed {
    fun laidOut(done: (Boolean) -> Unit) = object : PrintDocumentAdapter.LayoutResultCallback() {
        override fun onLayoutFinished(info: PrintDocumentInfo, changed: Boolean) { done(true) }
        override fun onLayoutFailed(error: CharSequence?) { done(false) }
        override fun onLayoutCancelled() { done(false) }
    }
    fun written(done: (Boolean) -> Unit) = object : PrintDocumentAdapter.WriteResultCallback() {
        override fun onWriteFinished(pages: Array<PageRange>) { done(true) }
        override fun onWriteFailed(error: CharSequence?) { done(false) }
        override fun onWriteCancelled() { done(false) }
    }
}
