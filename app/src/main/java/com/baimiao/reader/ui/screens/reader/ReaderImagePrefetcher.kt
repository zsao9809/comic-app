package com.baimiao.reader.ui.screens.reader

import android.content.Context
import coil3.ImageLoader
import coil3.request.ImageRequest

/** Warms Coil's cache for page images that are about to enter the reader viewport. */
fun interface ReaderImagePrefetcher {
    fun prefetch(urls: List<String>)
}

internal class CoilReaderImagePrefetcher(
    context: Context,
    private val imageLoader: ImageLoader,
) : ReaderImagePrefetcher {
    private val appContext = context.applicationContext

    override fun prefetch(urls: List<String>) {
        urls.asSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("file:", ignoreCase = true) }
            .distinct()
            .forEach { url ->
                imageLoader.enqueue(
                    ImageRequest.Builder(appContext)
                        .data(url)
                        .build(),
                )
            }
    }
}
