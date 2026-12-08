package com.jsos.transport.rokid

/** Tracks Hi Rokid's untagged still-photo callback. All calls run on the carrier's main thread. */
internal class HiRokidPhotoRequests(
    private val scheduleTimeout: (Runnable) -> Unit,
    private val cancelTimeout: (Runnable) -> Unit,
    private val log: (String) -> Unit = {},
) {
    private inner class Request(val onResult: (ByteArray?, String?) -> Unit) {
        val timeout = Runnable { abandon(this, "the photo timed out") }
    }

    private var pending: Request? = null
    private var waitingForLateResult = false

    fun take(onResult: (ByteArray?, String?) -> Unit, requestPhoto: () -> Boolean) {
        if (pending != null) return onResult(null, "a photo is already being taken")
        if (waitingForLateResult) {
            return onResult(null, "the previous photo has not finished; wait or reconnect the glasses")
        }
        val request = Request(onResult)
        pending = request
        val started = runCatching(requestPhoto).getOrDefault(false)
        if (pending !== request) return
        if (started) {
            scheduleTimeout(request.timeout)
            log("hi-rokid: photo requested")
        } else {
            finish(request, null, "the glasses refused to take a photo")
        }
    }

    fun receive(bytes: ByteArray?, error: String?) {
        if (waitingForLateResult) {
            waitingForLateResult = false
            log("hi-rokid: late photo result ignored")
            return
        }
        pending?.let { finish(it, bytes, error) }
    }

    /** The same vendor link can still return the outstanding photo after coming back up. */
    fun linkDown() {
        pending?.let { abandon(it, "the glasses link is down") }
    }

    /** The carrier filters old callbacks by link identity, so a new link starts without a drain. */
    fun linkReplaced() {
        waitingForLateResult = false
        pending?.let { finish(it, null, "the glasses link is down") }
    }

    private fun abandon(request: Request, error: String) {
        if (pending !== request) return
        // This link cannot distinguish a late result from a new photo.
        waitingForLateResult = true
        finish(request, null, error)
    }

    private fun finish(request: Request, bytes: ByteArray?, error: String?) {
        pending = null
        cancelTimeout(request.timeout)
        if (bytes != null) log("hi-rokid: photo received, ${bytes.size / 1024} KiB") else log("hi-rokid: photo failed")
        request.onResult(bytes, error)
    }
}
