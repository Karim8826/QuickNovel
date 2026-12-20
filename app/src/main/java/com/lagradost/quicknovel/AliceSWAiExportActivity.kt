package com.lagradost.quicknovel

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.lagradost.cloudstream4.compose.CloudStreamThemeAppSettings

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

        val title = intent.getStringExtra(EXTRA_BOOK_TITLE).orEmpty()
        setContentView(ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                CloudStreamThemeAppSettings {
                    var selection by remember { mutableStateOf(ExportRange.FirstTen) }
                    var customRange by remember { mutableStateOf("1-50") }

                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 22.dp, vertical = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            Text(
                                text = "AI EPUB export",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = title.ifBlank { "Translate and save this AliceSW novel as an EPUB." },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )

                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "Chapter range",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Choose how much of the novel to translate.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ExportRange.entries.forEach { option ->
                                        val selected = selection == option
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.45f),
                                                    shape = RoundedCornerShape(14.dp)
                                                )
                                                .clickable { selection = option }
                                                .padding(horizontal = 10.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = selected,
                                                onClick = { selection = option }
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    option.title,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    option.description,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    if (selection == ExportRange.Custom) {
                                        OutlinedTextField(
                                            value = customRange,
                                            onValueChange = { customRange = it },
                                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                            label = { Text("Chapter range") },
                                            placeholder = { Text("1-50") },
                                            supportingText = { Text("Inclusive range, for example 1-50") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                        )
                                    }
                                }
                            }

                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                                )
                            ) {
                                Text(
                                    "Translated chapters are saved into an EPUB in your library. You can leave QuickNovel while the export continues in the background.",
                                    modifier = Modifier.padding(16.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Spacer(Modifier.weight(1f))
                            Button(
                                onClick = {
                                    val range = when (selection) {
                                        ExportRange.FirstTen -> 0 to 10
                                        ExportRange.All -> 0 to -1
                                        ExportRange.Custom -> parseRange(customRange)
                                            ?: run {
                                                Toast.makeText(this@AliceSWAiExportActivity, "Enter a valid range such as 1-50.", Toast.LENGTH_LONG).show()
                                                return@Button
                                            }
                                    }
                                    enqueue(bookUrl, range.first, range.second)
                                },
                                modifier = Modifier.fillMaxWidth().height(56.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                )
                            ) {
                                Text("Start translation", fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = { finish() },
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text("Cancel")
                            }
                        }
                    }
                }
            }
        })
    }

    private fun parseRange(value: String): Pair<Int, Int>? {
        val match = Regex("^(\\\\d+)\\\\s*[-–]\\\\s*(\\\\d+)$").matchEntire(value.trim())
            ?: return null
        val first = match.groupValues[1].toIntOrNull() ?: return null
        val last = match.groupValues[2].toIntOrNull() ?: return null
        if (first < 1 || last < first) return null
        return (first - 1) to last
    }

    private fun enqueue(bookUrl: String, startIndex: Int, endExclusive: Int) {
        AliceSWAiExportWorker.enqueue(applicationContext, bookUrl, startIndex, endExclusive)
        Toast.makeText(this, "AI EPUB translation queued. It will continue in the background.", Toast.LENGTH_LONG).show()
        finish()
    }

    private enum class ExportRange(
        val title: String,
        val description: String
    ) {
        FirstTen("First 10 chapters", "Quick preview before exporting the full novel"),
        All("All chapters", "Translate the entire novel"),
        Custom("Custom range", "Choose the chapter range yourself")
    }
}
