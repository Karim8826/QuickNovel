package com.lagradost.quicknovel

import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Selects the chapter range for a persistent AliceSW AI EPUB export. */
class AliceSWAiExportActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_BOOK_URL = "alicesw_ai_export_book_url"
        const val EXTRA_BOOK_TITLE = "alicesw_ai_export_book_title"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bookUrl = intent.getStringExtra(EXTRA_BOOK_URL)?.takeIf {
            it.startsWith("https://alicesw5.homes/api/v1/books/")
        }
        if (bookUrl == null) {
            Toast.makeText(this, "Invalid AliceSW book reference", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        showSelection(bookUrl, intent.getStringExtra(EXTRA_BOOK_TITLE).orEmpty())
    }

    private fun showSelection(bookUrl: String, title: String) {
        AlertDialog.Builder(this)
            .setTitle("AI Translate EPUB")
            .setMessage(if (title.isBlank()) "Choose the chapters to translate." else "Choose chapters for $title.")
            .setItems(arrayOf("First 10 chapters", "All chapters", "Custom range")) { _, choice ->
                when (choice) {
                    0 -> enqueue(bookUrl, 0, 10)
                    1 -> enqueue(bookUrl, 0, -1)
                    2 -> showCustomRange(bookUrl)
                }
            }
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun showCustomRange(bookUrl: String) {
        val input = EditText(this).apply {
            hint = "1-50"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Custom chapter range")
            .setMessage("Enter an inclusive range, for example 1-50.")
            .setView(input)
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setPositiveButton("Start translation") { _, _ ->
                val match = Regex("^(\\d+)\\s*[-–]\\s*(\\d+)$").matchEntire(input.text.toString().trim())
                val first = match?.groupValues?.getOrNull(1)?.toIntOrNull()
                val last = match?.groupValues?.getOrNull(2)?.toIntOrNull()
                if (first == null || last == null || first < 1 || last < first) {
                    Toast.makeText(this, "Enter a valid range such as 1-50.", Toast.LENGTH_LONG).show()
                    showCustomRange(bookUrl)
                } else {
                    enqueue(bookUrl, first - 1, last)
                }
            }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun enqueue(bookUrl: String, startIndex: Int, endExclusive: Int) {
        AliceSWAiExportWorker.enqueue(applicationContext, bookUrl, startIndex, endExclusive)
        Toast.makeText(this, "AI EPUB translation queued. It will continue in the background.", Toast.LENGTH_LONG).show()
        finish()
    }
}
