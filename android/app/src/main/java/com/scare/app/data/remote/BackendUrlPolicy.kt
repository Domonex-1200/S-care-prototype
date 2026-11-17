package com.scare.app.data.remote

import java.net.URI

/** Debug app graphs may reach the developer's machine; release graphs require HTTPS. */
internal fun backendUri(baseUrl: String, allowLocalHttp: Boolean = false): URI = URI(baseUrl).also {
    val local = allowLocalHttp && it.scheme == "http" && it.host in setOf("127.0.0.1", "localhost", "10.0.2.2")
    require((it.scheme == "https" || local) && !it.host.isNullOrBlank() && it.rawUserInfo == null &&
        it.rawQuery == null && it.rawFragment == null && (it.path.isNullOrEmpty() || it.path == "/"))
}
