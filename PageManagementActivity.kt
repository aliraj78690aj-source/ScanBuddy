package com.scanbuddy.app

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.scanbuddy.app.data.DocumentRepository
import com.scanbuddy.app.data.PageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class PageManagementActivity : AppCompatActivity() {
    private lateinit var repository: DocumentRepository
    private lateinit var list: LinearLayout
    private var documentId: Long = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        documentId = intent.getLongExtra(EXTRA_DOCUMENT_ID, -1L)
        if (documentId <= 0L) { finish(); return }
        repository = DocumentRepository(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 16) }
        root.addView(TextView(this).apply { text = "Manage pages"; textSize = 24f; setPadding(0, 4, 0, 16) })
        root.addView(Button(this).apply { text = "Back to documents"; setOnClickListener { finish() } })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        refresh()
    }

    private fun refresh() {
        lifecycleScope.launch {
            val pages = withContext(Dispatchers.IO) { repository.getPageRecords(documentId) }
            list.removeAllViews()
            if (pages.isEmpty()) {
                list.addView(TextView(this@PageManagementActivity).apply { text = "This document has no pages."; textSize = 16f; setPadding(8, 24, 8, 8) })
                return@launch
            }
            pages.forEachIndexed { index, page -> list.addView(pageRow(page, index, pages.size)) }
        }
    }

    private fun pageRow(page: PageEntity, index: Int, count: Int): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(10, 10, 10, 10)
            setBackgroundColor(0xFFF1F5F9.toInt())
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            val bmp = BitmapFactory.decodeFile(page.imagePath)
            if (bmp != null) setImageBitmap(bmp)
        }
        row.addView(thumb, LinearLayout.LayoutParams(76, 96))
        val center = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 0, 4, 0) }
        center.addView(TextView(this).apply { text = page.pageName.ifBlank { "Page ${index + 1}" }; textSize = 17f })
        center.addView(TextView(this).apply { text = "Page ${index + 1} of $count"; textSize = 12f })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        actions.addView(Button(this).apply { text = "Rename"; setOnClickListener { rename(page) } })
        val move = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        move.addView(Button(this).apply { text = "↑"; isEnabled = index > 0; contentDescription = "Move page up"; setOnClickListener { move(page, -1) } })
        move.addView(Button(this).apply { text = "↓"; isEnabled = index < count - 1; contentDescription = "Move page down"; setOnClickListener { move(page, 1) } })
        actions.addView(move)
        actions.addView(Button(this).apply { text = "Delete"; setOnClickListener { confirmDelete(page) } })
        center.addView(actions)
        row.addView(center, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row.apply {
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = 10
            layoutParams = lp
        }
    }

    private fun rename(page: PageEntity) {
        val input = TextInputEditText(this).apply { setText(page.pageName) }
        val field = TextInputLayout(this).apply { hint = "Page name"; addView(input) }
        MaterialAlertDialogBuilder(this).setTitle("Rename page").setView(field)
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty()
                if (name.isNotEmpty()) lifecycleScope.launch { repository.renamePage(page.id, name); refresh() }
            }.show()
    }

    private fun move(page: PageEntity, direction: Int) {
        lifecycleScope.launch { withContext(Dispatchers.IO) { repository.movePage(page.id, direction) }; refresh() }
    }

    private fun confirmDelete(page: PageEntity) {
        MaterialAlertDialogBuilder(this).setTitle("Delete ${page.pageName}?")
            .setMessage("This removes the page image from this document.")
            .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { repository.deletePage(page.id) }
                    Toast.makeText(this@PageManagementActivity, "Page deleted", Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }.show()
    }

    companion object { const val EXTRA_DOCUMENT_ID = "com.scanbuddy.app.EXTRA_MANAGE_DOCUMENT_ID" }
}
