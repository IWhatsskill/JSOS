package com.jsos.transport.rokid

import com.rokid.cxr.link.CXRLink
import com.rokid.cxr.link.callbacks.ICXRLinkCbk
import com.rokid.sprite.aiapp.externalapp.IAiEventCallback
import com.rokid.sprite.aiapp.externalapp.IMediaStreamService
import java.util.Collections
import java.util.WeakHashMap

/**
 * Keeps the native Hi Rokid assistant alive while JSOS uses CXR-L (ported from JSOS 2.x): the
 * client's built-in AI callback sends an exit before forwarding `onAiKeyDown`, so it is swapped
 * for a passive one that only reports the key and delegates everything else to the vendor's.
 */
internal object CxrLinkAiEventGuard {
    private class Registration(
        val service: IMediaStreamService,
        val original: IAiEventCallback,
        val passive: IAiEventCallback,
    )

    private val registrations = Collections.synchronizedMap(WeakHashMap<CXRLink, Registration>())

    fun install(
        link: CXRLink,
        log: (String) -> Unit,
    ): Boolean =
        runCatching {
            if (registrations.containsKey(link)) return true
            val service =
                HiRokidCarrier
                    .findField(
                        link,
                        IMediaStreamService::class.java,
                    ).get(link) as IMediaStreamService
            val original = HiRokidCarrier.findField(link, IAiEventCallback::class.java).get(link) as IAiEventCallback
            val linkCallback = HiRokidCarrier.findField(link, ICXRLinkCbk::class.java).get(link) as ICXRLinkCbk
            val passive =
                object : IAiEventCallback.Stub() {
                    override fun onAiKeyDown() = linkCallback.onGlassAiAssistStart()

                    override fun onAiKeyUp() = original.onAiKeyUp()

                    override fun onAiExit() = original.onAiExit()

                    override fun onGlassAppResumeChange(
                        packageName: String?,
                        state: String?,
                    ) = original.onGlassAppResumeChange(packageName, state)
                }
            check(service.unregistAiEventCallback(original)) { "vendor AI callback not unregistered" }
            if (!service.registAiEventCallback(passive)) {
                service.registAiEventCallback(original)
                error("passive AI callback not registered")
            }
            registrations[link] = Registration(service, original, passive)
            log("hi-rokid: automatic AI exit disabled")
            true
        }.getOrElse {
            log("hi-rokid: AI event guard failed (${it.message})")
            false
        }

    fun uninstall(
        link: CXRLink,
        log: (String) -> Unit,
    ) {
        val registration = registrations.remove(link) ?: return
        runCatching {
            registration.service.unregistAiEventCallback(registration.passive)
            registration.service.registAiEventCallback(registration.original)
        }.onFailure { log("hi-rokid: vendor AI callback not restored") }
    }
}
