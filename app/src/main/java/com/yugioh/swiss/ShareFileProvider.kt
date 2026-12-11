package com.yugioh.swiss

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Serves share images from the app cache (v2.1, item 6). The manual build
 * has no AndroidX dependency, so androidx FileProvider is not available —
 * this minimal provider does the same job for one folder only:
 * the share folder under the app cache. Only read access, only that folder.
 */
class ShareFileProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    // v2.2: also serves the JSON backup file shared from Settings.
    override fun getType(uri: Uri): String? =
        if (uri.lastPathSegment?.endsWith(".json") == true) "application/json" else "image/png"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val name = uri.lastPathSegment ?: throw FileNotFoundException(uri.toString())
        if (name.contains("/") || name.contains("..")) throw FileNotFoundException(uri.toString())
        val file = File(File(context!!.cacheDir, "share"), name)
        if (!file.isFile) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}
