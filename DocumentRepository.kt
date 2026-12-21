package com.scanbuddy.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream

class DocumentRepository(context: Context) {
    private val app = context.applicationContext
    private val dao = ScanDatabase.get(app).documentDao()
    private val pagesDir = File(app.filesDir, "scans/pages").apply { mkdirs() }

    fun observeDocuments() = dao.observeDocuments()

    suspend fun createDocument(title: String): Long = dao.insertDocument(DocumentEntity(title = title))

    suspend fun addPage(documentId: Long, bitmap: Bitmap) {
        val file = File(pagesDir, "doc_${documentId}_${System.nanoTime()}.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val order = dao.pageCount(documentId)
        dao.insertPage(PageEntity(documentId = documentId, imagePath = file.absolutePath, pageOrder = order))
        dao.getDocument(documentId)?.let { dao.updateDocument(it.copy(updatedAt = System.currentTimeMillis())) }
    }

    suspend fun loadPages(documentId: Long): List<Bitmap> = dao.getPages(documentId).mapNotNull { page ->
        BitmapFactory.decodeFile(page.imagePath)
    }

    suspend fun getPageRecords(documentId: Long): List<PageEntity> = dao.getPages(documentId)

    suspend fun renamePage(pageId: Long, name: String) {
        dao.getPage(pageId)?.let { dao.updatePage(it.copy(pageName = name.trim())) }
    }

    suspend fun deletePage(pageId: Long) {
        dao.getPage(pageId)?.let { page ->
            File(page.imagePath).delete()
            dao.deletePage(pageId)
            val remaining = dao.getPages(page.documentId)
            remaining.forEachIndexed { index, item ->
                if (item.pageOrder != index) dao.updatePage(item.copy(pageOrder = index))
            }
            dao.getDocument(page.documentId)?.let { dao.updateDocument(it.copy(updatedAt = System.currentTimeMillis())) }
        }
    }

    suspend fun movePage(pageId: Long, direction: Int) {
        val page = dao.getPage(pageId) ?: return
        val ordered = dao.getPages(page.documentId).toMutableList()
        val from = ordered.indexOfFirst { it.id == pageId }
        val to = from + direction
        if (from < 0 || to !in ordered.indices) return
        val other = ordered[to]
        dao.updatePage(page.copy(pageOrder = -1))
        dao.updatePage(other.copy(pageOrder = page.pageOrder))
        dao.updatePage(page.copy(pageOrder = other.pageOrder))
        dao.getDocument(page.documentId)?.let { dao.updateDocument(it.copy(updatedAt = System.currentTimeMillis())) }
    }

    suspend fun renameDocument(documentId: Long, title: String) {
        dao.getDocument(documentId)?.let { dao.updateDocument(it.copy(title = title.trim(), updatedAt = System.currentTimeMillis())) }
    }

    suspend fun deleteDocument(documentId: Long) {
        dao.getPages(documentId).forEach { File(it.imagePath).delete() }
        dao.deleteDocument(documentId) // pages cascade through the foreign key
    }

    suspend fun getTitle(documentId: Long): String? = dao.getDocument(documentId)?.title
}
