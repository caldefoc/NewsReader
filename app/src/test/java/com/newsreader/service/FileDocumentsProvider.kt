package com.newsreader.service

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * File-backed documents provider for resolver tests: real `openFile` semantics (including "wt"
 * truncation) without a device, and recording of opens/deletes so a test can prove nothing was
 * deleted behind the caller's back.
 */
class FileDocumentsProvider : ContentProvider() {

    lateinit var root: File
    // Opened on the caller's IO thread, read from the test thread.
    val openedUris: MutableList<Uri> = java.util.concurrent.CopyOnWriteArrayList()
    val deletedUris: MutableList<Uri> = java.util.concurrent.CopyOnWriteArrayList()
    var openFailure: Exception? = null
    var nullStream = false

    override fun onCreate(): Boolean {
        root = File(context!!.cacheDir, "test-documents").apply { mkdirs() }
        return true
    }

    fun fileFor(uri: Uri): File = File(root, uri.lastPathSegment!!)

    fun uriFor(name: String): Uri = Uri.parse("content://$AUTHORITY/$name")

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        openedUris.add(uri)
        openFailure?.let { throw it }
        if (nullStream) return null
        val flags = when (mode) {
            "r" -> ParcelFileDescriptor.MODE_READ_ONLY
            "w", "wt" -> ParcelFileDescriptor.MODE_WRITE_ONLY or
                ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_TRUNCATE
            else -> throw IllegalArgumentException("Unsupported mode: $mode")
        }
        return ParcelFileDescriptor.open(fileFor(uri), flags)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        deletedUris.add(uri)
        return 0
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String = "application/octet-stream"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    companion object {
        const val AUTHORITY = "com.newsreader.testdocuments"
    }
}