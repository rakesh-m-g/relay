package com.dote.relay.ios

import com.dote.relay.data.Files
import com.dote.relay.data.Platform
import com.dote.relay.data.Store
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSBundle
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.decomposedStringWithCanonicalMapping
import platform.Foundation.setValue
import platform.UIKit.UIDevice
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait

/**
 * Fills in [Platform] for the iPhone, the way RelayApp does on Android and Main.kt on Windows:
 * where files go, the settings store, accents and web requests. Called once as the app starts.
 */
@OptIn(ExperimentalForeignApi::class)
object IosPlatform {
    private val stores = HashMap<String, Store>()

    fun setUp(apiId: Int, apiHash: String) {
        // Application Support is kept and backed up; Caches may be cleared by iOS when space is low.
        val support = Files.dir(Files.join(directory(NSApplicationSupportDirectory), "Relay"))
        val caches = Files.dir(Files.join(directory(NSCachesDirectory), "Relay"))
        Platform.filesDir = support
        Platform.cacheDir = caches
        Platform.store = { name -> stores.getOrPut(name) { JsonFileStore(Files.join(Files.dir(Files.join(support, "prefs")), "$name.json")) } }
        Platform.appVersion = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "0.1.0"
        Platform.deviceModel = UIDevice.currentDevice.model
        Platform.systemVersion = "iOS " + UIDevice.currentDevice.systemVersion
        Platform.kind = "iPhone music player"
        Platform.builtInKeys = apiId to apiHash
        Platform.foldAccents = { s -> NSString.create(string = s).decomposedStringWithCanonicalMapping }
        Platform.httpGet = ::httpGet
    }

    private fun directory(kind: ULong): String =
        NSSearchPathForDirectoriesInDomains(kind, NSUserDomainMask, true).firstOrNull() as? String ?: ""

    /** A blocking GET through NSURLSession; the shared code calls it off the main thread. */
    private fun httpGet(url: String, userAgent: String): String? {
        val request = NSMutableURLRequest.requestWithURL(NSURL.URLWithString(url) ?: return null)
        request.setValue(userAgent, forHTTPHeaderField = "User-Agent")
        request.timeoutInterval = 8.0
        var body: String? = null
        val done = dispatch_semaphore_create(0)
        NSURLSession.sharedSession.dataTaskWithRequest(request) { data, response, _ ->
            if ((response as? NSHTTPURLResponse)?.statusCode == 200L && data != null) {
                body = NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
            }
            dispatch_semaphore_signal(done)
        }.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        return body
    }
}
