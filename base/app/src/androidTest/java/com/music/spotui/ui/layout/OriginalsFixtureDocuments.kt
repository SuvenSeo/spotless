/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

/** Test APK only. Only system DocumentsUI may browse; the user grants individual files.
 * Files are synthesized by CI. No library access, storage traversal or uploads. */
class OriginalsFixtureDocuments : DocumentsProvider() {
    private val rootId = "originals-root"
    private val files = linkedMapOf("QA16.flac" to "audio/flac", "QA24.flac" to "audio/flac",
        "QAALAC.m4a" to "audio/mp4", "QAAAC.m4a" to "audio/mp4", "QAWave.wav" to "audio/wav",
        "QABroken.flac" to "audio/flac")
    override fun onCreate() = true
    private fun row(c:MatrixCursor,d:Map<String,Any?>) { c.addRow(c.columnNames.map { d[it] }) }
    private fun cursor(p:Array<out String>?) = MatrixCursor(p ?: arrayOf(Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_FLAGS))
    private fun add(c:MatrixCursor,id:String) {
        if(id!=rootId && id !in files) throw FileNotFoundException()
        row(c,mapOf(Document.COLUMN_DOCUMENT_ID to id, Document.COLUMN_DISPLAY_NAME to if(id==rootId) "Spotless QA originals" else id,
            Document.COLUMN_MIME_TYPE to if(id==rootId) Document.MIME_TYPE_DIR else files.getValue(id),
            Document.COLUMN_FLAGS to 0,Document.COLUMN_LAST_MODIFIED to 1700000000000L))
    }
    override fun queryRoots(projection:Array<out String>?):Cursor =
        MatrixCursor(projection ?: arrayOf(Root.COLUMN_ROOT_ID,Root.COLUMN_DOCUMENT_ID,Root.COLUMN_TITLE,Root.COLUMN_FLAGS,Root.COLUMN_ICON,Root.COLUMN_MIME_TYPES)).also {
            row(it,mapOf(Root.COLUMN_ROOT_ID to rootId, Root.COLUMN_DOCUMENT_ID to rootId,Root.COLUMN_TITLE to "Spotless QA originals",
                Root.COLUMN_ICON to android.R.drawable.ic_media_play,Root.COLUMN_FLAGS to (Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_IS_CHILD),Root.COLUMN_MIME_TYPES to "audio/*"))
        }
    override fun queryDocument(documentId:String,projection:Array<out String>?):Cursor =
        cursor(projection).also { add(it,documentId) }
    override fun queryChildDocuments(parentDocumentId:String,projection:Array<out String>?,sortOrder:String?):Cursor =
        cursor(projection).also { c -> if(parentDocumentId!=rootId) throw FileNotFoundException(); files.keys.forEach { add(c,it) } }
    override fun isChildDocument(parentDocumentId:String,documentId:String) = parentDocumentId==rootId && documentId in files
    @Synchronized override fun openDocument(documentId:String,mode:String,signal:CancellationSignal?):ParcelFileDescriptor {
        if(mode!="r" || documentId !in files) throw FileNotFoundException()
        signal?.throwIfCanceled()
        val c=requireNotNull(context)
        val dst=File(c.cacheDir,documentId)
        if(!dst.exists()) c.assets.open("qa_originals/"+documentId).use { src -> dst.outputStream().use { src.copyTo(it) } }
        return ParcelFileDescriptor.open(dst,ParcelFileDescriptor.MODE_READ_ONLY)
    }
}

/** Creates fixed synthetic files as the TEST APK's UID, not the player. No storage grants or
 * ActivityResults are ever given to Spotless by this fixture. The Android picker stays in charge. */
class OriginalsDownloadsSeeder : android.app.Activity() {
    override fun onCreate(state:android.os.Bundle?) {
        super.onCreate(state)
        Thread {
            try {
                check(packageName != "app.spotless.music.dev")
                val folder=android.provider.MediaStore.Downloads.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val files=linkedMapOf("QA16.flac" to "audio/flac","QA24.flac" to "audio/flac",
                    "QAALAC.m4a" to "audio/mp4","QAAAC.m4a" to "audio/mp4","QAWave.wav" to "audio/wav","QABroken.flac" to "audio/flac")
                var first=0L
                files.forEach { (name,mime) ->
                    val cv=android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,name)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE,mime)
                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,android.os.Environment.DIRECTORY_DOWNLOADS+"/")
                        put(android.provider.MediaStore.MediaColumns.IS_PENDING,1)
                    }
                    val u=requireNotNull(contentResolver.insert(folder,cv))
                    val count=assets.open("qa_originals/"+name).use { src ->requireNotNull(contentResolver.openOutputStream(u)).use { dest->src.copyTo(dest) } }
                    check(count>0)
                    check(contentResolver.update(u,android.content.ContentValues().apply {put(android.provider.MediaStore.MediaColumns.IS_PENDING,0)},null,null)==1)
                    contentResolver.query(u,arrayOf(android.provider.MediaStore.MediaColumns.SIZE,android.provider.MediaStore.MediaColumns.IS_PENDING,
                        android.provider.MediaStore.MediaColumns.OWNER_PACKAGE_NAME),null,null,null)!!.use {
                        check(it.moveToFirst() && it.getLong(0)==count && it.getInt(1)==0 && it.getString(2)==packageName)
                    }
                    if(name=="QA16.flac") first=android.content.ContentUris.parseId(u)
                }
                check(first>0)
                android.util.Log.i("SpotlessQASeed","published=6 firstId="+first+" ownerUid="+android.os.Process.myUid())
            } catch(e:Exception) {
                android.util.Log.e("SpotlessQASeed","seed failed: "+e.javaClass.simpleName)
            } finally {runOnUiThread {finish()} }
        }.start()
    }
}
