package com.scanbuddy.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.scanbuddy.app.data.DocumentEntity
import com.scanbuddy.app.data.DocumentRepository
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class DocumentListActivity : AppCompatActivity() {
    private lateinit var container: LinearLayout
    private lateinit var repository: DocumentRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = DocumentRepository(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 20, 20, 20) }
        val heading = TextView(this).apply { text = "Saved documents"; textSize = 24f; setPadding(0, 8, 0, 18) }
        root.addView(heading)
        val newScan = Button(this).apply { text = "New scan"; setOnClickListener { finish() } }
        root.addView(newScan)
        container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 16, 0, 0) }
        root.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        lifecycleScope.launch { repository.observeDocuments().collect { render(it) } }
    }

    private fun render(documents: List<DocumentEntity>) {
        container.removeAllViews()
        if (documents.isEmpty()) {
            container.addView(TextView(this).apply { text = "No saved scans yet. Scan a page and tap Add page."; textSize = 16f; setPadding(8, 24, 8, 8) })
            return
        }
        documents.forEach { doc ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 12, 12, 12); setBackgroundColor(0xFFF1F5F9.toInt()) }
            val title = TextView(this).apply { text = doc.title; textSize = 18f; setTextColor(0xFF173B63.toInt()) }
            val meta = TextView(this).apply { text = "Updated ${DateFormat.getDateTimeInstance().format(Date(doc.updatedAt))}"; textSize = 12f }
            val actions = LinearLayout(this).apply { gravity = Gravity.END; orientation = LinearLayout.HORIZONTAL }
            actions.addView(Button(this).apply { text = "Open"; setOnClickListener { startActivity(Intent(this@DocumentListActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_DOCUMENT_ID, doc.id)); finish() } })
            actions.addView(Button(this).apply { text = "Pages"; setOnClickListener { startActivity(Intent(this@DocumentListActivity, PageManagementActivity::class.java).putExtra(PageManagementActivity.EXTRA_DOCUMENT_ID, doc.id)) } })
            actions.addView(Button(this).apply { text = "Rename"; setOnClickListener { rename(doc) } })
            actions.addView(Button(this).apply { text = "Delete"; setOnClickListener { confirmDelete(doc) } })
            row.addView(title); row.addView(meta); row.addView(actions)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12 }
            container.addView(row, lp)
        }
    }

    private fun rename(doc: DocumentEntity) {
        val input = TextInputEditText(this).apply { setText(doc.title) }
        val wrap = TextInputLayout(this).apply { hint = "Document name"; addView(input) }
        MaterialAlertDialogBuilder(this).setTitle("Rename document").setView(wrap)
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty()
                if (name.isNotEmpty()) lifecycleScope.launch { repository.renameDocument(doc.id, name) }
            }.show()
    }

    private fun confirmDelete(doc: DocumentEntity) {
        MaterialAlertDialogBuilder(this).setTitle("Delete ${doc.title}?")
            .setMessage("This permanently deletes the saved document and its page images.")
            .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch { repository.deleteDocument(doc.id); Toast.makeText(this@DocumentListActivity, "Document deleted", Toast.LENGTH_SHORT).show() }
            }.show()
    }
}
