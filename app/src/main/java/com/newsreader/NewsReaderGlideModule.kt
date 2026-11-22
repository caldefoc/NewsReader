package com.newsreader

import android.content.Context
import com.bumptech.glide.GlideBuilder
import com.bumptech.glide.annotation.GlideModule
import com.bumptech.glide.load.engine.cache.DiskLruCacheFactory
import com.bumptech.glide.module.AppGlideModule
import com.newsreader.data.prefs.SettingsRepository
import java.io.File

/**
 * Gives Glide one app-owned, size-capped disk cache.
 *
 * Glide's disk cache is an LRU keyed by the request, so old thumbnails are evicted when the user's
 * chosen ceiling is reached without any code of ours deciding what to delete. The size is read from the
 * Settings preference once per process; resizing a live cache is not supported by Glide, so the Settings
 * screen says the new limit applies after a restart rather than pretending otherwise.
 */
@GlideModule
class NewsReaderGlideModule : AppGlideModule() {

    override fun applyOptions(context: Context, builder: GlideBuilder) {
        val megabytes = SettingsRepository(context).imageCacheSizeMb
        val cacheDirectory = File(context.cacheDir, IMAGE_CACHE_DIRECTORY)
        builder.setDiskCache(
            DiskLruCacheFactory(
                cacheDirectory.absolutePath,
                megabytes.toLong() * BYTES_PER_MEGABYTE
            )
        )
    }

    /** No legacy Glide manifest modules exist in this app; skipping the scan keeps start-up lean. */
    override fun isManifestParsingEnabled(): Boolean = false

    companion object {
        const val IMAGE_CACHE_DIRECTORY = "image_cache"
        private const val BYTES_PER_MEGABYTE = 1024L * 1024L
    }
}
