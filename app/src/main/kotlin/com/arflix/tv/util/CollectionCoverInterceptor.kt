package com.arflix.tv.util

import coil.intercept.Interceptor
import coil.request.ImageResult
import com.arflix.tv.data.repository.CollectionTemplateManifest

/** Resolve bundled covers before Coil checks the network, including old profile snapshots. */
internal object CollectionCoverInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val url = request.data as? String ?: return chain.proceed(request)
        if (!url.startsWith("https://raw.githubusercontent.com/") && !url.startsWith("https://i.postimg.cc/")) {
            return chain.proceed(request)
        }
        val local = CollectionTemplateManifest.bundledCover(url) ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().data(local).build())
    }
}
