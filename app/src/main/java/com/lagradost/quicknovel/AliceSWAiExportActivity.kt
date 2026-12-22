package com.lagradost.quicknovel

import android.os.Bundle
import android.widget.Toast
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Observer
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.lagradost.cloudstream4.compose.CloudStreamThemeAppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Selects the chapter range and displays progress for a persistent AliceSW AI EPUB export. */
class AliceSWAiExportActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_BOOK_URL = "alicesw_ai_export_book_url"
        const val EXTRA_BOOK_TITLE = "alicesw_ai_export_book_title"
    }

    private var queued by mutableStateOf(false)
    private var progressPercent by mutableIntStateOf(0)
    private var currentChapter by mutableIntStateOf(0)
    private var completedChapters by mutableIntStateOf(0)
    private var totalChapters by mutableIntStateOf(0)
    private var progressStatus by mutableStateOf("Waiting for the export to start…")
    private var finished by mutableStateOf(false)
    private var stopped by mutableStateOf(false)
    private var partialEpubSaved by mutableStateOf(true)
    private var failed by mutableStateOf(false)
    private var paused by mutableStateOf(false)
    private var workObserver: Observer<List<WorkInfo>>? = null
    private var activeWorkName: String? = null
    private var activeWorkId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        queued = savedInstanceState?.getBoolean("export_queued") ?: false
        activeWorkName = savedInstanceState?.getString("export_work_name")
        activeWorkId = savedInstanceState?.getString("export_work_id")
        progressPercent = savedInstanceState?.getInt("export_progress") ?: 0
        currentChapter = savedInstanceState?.getInt("export_current_chapter") ?: 0
        completedChapters = savedInstanceState?.getInt("export_completed_chapters") ?: 0
        totalChapters = savedInstanceState?.getInt("export_total_chapters") ?: 0
        progressStatus = savedInstanceState?.getString("export_status")
            ?: "Waiting for the export to start…"
        finished = savedInstanceState?.getBoolean("export_finished") ?: false
        stopped = savedInstanceState?.getBoolean("export_stopped") ?: false
        partialEpubSaved = savedInstanceState?.getBoolean("export_partial_epub_saved") ?: true
        failed = savedInstanceState?.getBoolean("export_failed") ?: false
        paused = savedInstanceState?.getBoolean("export_paused") ?: false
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
                    var selection by rememberSaveable { mutableStateOf(ExportRange.FirstTen) }
                    var customRange by rememberSaveable { mutableStateOf("1-50") }

                    Surface(
                        modifier = Modifier.fillMaxSize().imePadding(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        if (queued) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 24.dp, vertical = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                Text(
                                    "AI EPUB export",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    title.ifBlank { "AliceSW novel" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                                Spacer(Modifier.height(18.dp))
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        if (finished && !stopped) "100%" else "$progressPercent%",
                                        style = MaterialTheme.typography.displaySmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (totalChapters > 0 || finished) {
                                        LinearProgressIndicator(
                                            progress = { if (finished && !stopped) 1f else progressPercent / 100f },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(8.dp)
                                                .semantics {
                                                    progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(
                                                        if (finished && !stopped) 1f else progressPercent / 100f,
                                                        0f..1f
                                                    )
                                                }
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            modifier = Modifier.fillMaxWidth().height(8.dp)
                                        )
                                    }
                                    Text(
                                        if (totalChapters > 0) {
                                            "$completedChapters of $totalChapters selected chapters completed"
                                        } else "Preparing chapter list",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            when {
                                                stopped -> "Partial EPUB saved"
                                                finished -> "EPUB ready"
                                                failed -> "Export failed"
                                                else -> "Translating your novel"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            progressStatus,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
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
                                        if (stopped && partialEpubSaved) {
                                            "Your partial translated EPUB has been saved in the QuickNovel library. Start the export again to continue; completed chapter checkpoints will be reused."
                                        } else if (stopped) {
                                            "The export stopped before any chapters were completed. No partial EPUB was created. You can start the export again when ready."
                                        } else if (finished) {
                                            "Your translated EPUB has been saved in the QuickNovel library."
                                        } else {
                                            "You can leave this screen. Translation continues in the background and its notification shows the current status."
                                        },
                                        modifier = Modifier.padding(16.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!finished && !failed) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { updatePauseCommand(!paused) },
                                            modifier = Modifier.weight(1f).height(54.dp),
                                            shape = RoundedCornerShape(16.dp)
                                        ) { Text(if (paused) "Resume" else "Pause") }
                                        Button(
                                            onClick = { stopAndFinalize() },
                                            modifier = Modifier.weight(1f).height(54.dp),
                                            shape = RoundedCornerShape(16.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                        ) { Text("Stop and save") }
                                    }
                                }
                                Button(
                                    onClick = { finish() },
                                    modifier = Modifier.fillMaxWidth().height(54.dp),
                                    shape = RoundedCornerShape(16.dp)
                                ) { Text(if (finished || failed) "Close" else "Continue in background") }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 22.dp, vertical = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                Text(
                                    "AI EPUB export",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    title.ifBlank { "Translate and save this AliceSW novel as an EPUB." },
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
                                        ExportRange.values().forEach { option ->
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
                                                    Text(option.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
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
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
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
                                        "Translated chapters are saved into an EPUB in your library. The export can continue in the background.",
                                        modifier = Modifier.padding(16.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Button(
                                    onClick = {
                                        val range = when (selection) {
                                            ExportRange.FirstTen -> 0 to 10
                                            ExportRange.All -> 0 to -1
                                            ExportRange.Custom -> parseRange(customRange) ?: run {
                                                Toast.makeText(this@AliceSWAiExportActivity, "Enter a valid range such as 1-50.", Toast.LENGTH_LONG).show()
                                                return@Button
                                            }
                                        }
                                        enqueue(bookUrl, range.first, range.second)
                                    },
                                    modifier = Modifier.fillMaxWidth().height(56.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Text("Start translation", fontWeight = FontWeight.SemiBold)
                                }
                                OutlinedButton(
                                    onClick = { finish() },
                                    modifier = Modifier.fillMaxWidth().height(52.dp),
                                    shape = RoundedCornerShape(16.dp)
                                ) { Text("Cancel") }
                            }
                        }
                    }
                }
            }
        })
        activeWorkName?.let { observeExportWork(it) } ?: discoverActiveExport(bookUrl)
    }

    /** Reopen an existing background export instead of presenting a second range picker. */
    private fun discoverActiveExport(bookUrl: String) {
        lifecycleScope.launch {
            val activeWorkInfo = withContext(Dispatchers.IO) {
                runCatching {
                    WorkManager.getInstance(applicationContext)
                        .getWorkInfosByTag(AliceSWAiExportWorker.bookWorkTag(bookUrl)).get()
                        .firstNotNullOfOrNull { info ->
                            if (info.state != WorkInfo.State.RUNNING &&
                                info.state != WorkInfo.State.ENQUEUED &&
                                info.state != WorkInfo.State.BLOCKED
                            ) return@firstNotNullOfOrNull null
                            val hasValidRangeTags =
                                info.tags.any { it.removePrefix("alicesw-ai-start-").toIntOrNull() != null &&
                                    it.startsWith("alicesw-ai-start-") } &&
                                info.tags.any { it.removePrefix("alicesw-ai-end-").toIntOrNull() != null &&
                                    it.startsWith("alicesw-ai-end-") }
                            if (!hasValidRangeTags) return@firstNotNullOfOrNull null
                            info
                        }
                }.getOrNull()
            } ?: return@launch
            activeWorkId = activeWorkInfo.id.toString()
            activeWorkName = AliceSWAiExportWorker.uniqueWorkName(bookUrl)
            queued = true
            observeExportWork(activeWorkName!!)
        }
    }

    private fun parseRange(value: String): Pair<Int, Int>? {
        val match = Regex("^(\\d+)\\s*[-–]\\s*(\\d+)$").matchEntire(value.trim())
            ?: return null
        val first = match.groupValues[1].toIntOrNull() ?: return null
        val last = match.groupValues[2].toIntOrNull() ?: return null
        if (first < 1 || last < first) return null
        return (first - 1) to last
    }

    private fun enqueue(bookUrl: String, startIndex: Int, endExclusive: Int) {
        activeWorkName = AliceSWAiExportWorker.uniqueWorkName(bookUrl)
        AliceSWAiExportWorker.enqueue(applicationContext, bookUrl, startIndex, endExclusive)
        queued = true
        finished = false
        stopped = false
        partialEpubSaved = true
        failed = false
        paused = false
        progressPercent = 0
        currentChapter = 0
        completedChapters = 0
        totalChapters = 0
        progressStatus = "Queued. Waiting for the export to start…"
        observeExportWork(activeWorkName!!)
    }

    private fun observeExportWork(uniqueName: String) {
        val observer = Observer<List<WorkInfo>> { infos ->
            val info = infos?.firstOrNull {
                it.state == WorkInfo.State.RUNNING ||
                    it.state == WorkInfo.State.ENQUEUED ||
                    it.state == WorkInfo.State.BLOCKED
            } ?: infos?.firstOrNull() ?: return@Observer
            activeWorkId = info.id.toString()
            val data = info.progress
            currentChapter = data.getInt("current_chapter", data.getInt("chapter", 0))
            val completed = data.getInt("completed", 0)
            completedChapters = completed.coerceAtLeast(0)
            totalChapters = data.getInt("total", 0)
            if (totalChapters > 0) {
                val part = data.getInt("translation_part", 0)
                val parts = data.getInt("translation_parts", 0)
                val inProgressChapter = if (parts > 0) {
                    (part.toFloat() / parts).coerceIn(0f, 1f)
                } else 0f
                progressPercent = (((completed + inProgressChapter) * 100f) / totalChapters)
                    .toInt().coerceIn(0, 99)
            }
            val stage = data.getString("stage").orEmpty()
            val part = data.getInt("translation_part", 0)
            val parts = data.getInt("translation_parts", 0)
            progressStatus = when (info.state) {
                WorkInfo.State.ENQUEUED -> "Waiting for a network connection or available worker…"
                WorkInfo.State.RUNNING -> when (stage) {
                    "paused" -> "Paused. Completed chapters are saved; resume whenever you want."
                    "stopping" -> "Stopping after the current chapter and saving the partial EPUB…"
                    "fetching" -> "Fetching chapter $currentChapter…"
                    "translating" -> if (parts > 0) "Translating chapter $currentChapter — part $part of $parts…" else "Translating chapter $currentChapter…"
                    "saving" -> "Saving chapter $currentChapter…"
                    "cover" -> "Preparing the book cover…"
                    "building_epub" -> "Building your EPUB…"
                    else -> if (currentChapter > 0) "Preparing chapter $currentChapter…" else "Preparing translation…"
                }
                WorkInfo.State.SUCCEEDED -> when {
                    info.outputData.getBoolean("stopped_by_user", false) &&
                        !info.outputData.getBoolean("partial_epub_saved", true) ->
                        "Stopped before any translated chapters were completed."
                    info.outputData.getBoolean("stopped_by_user", false) ->
                        "Stopped. Partial AI EPUB saved."
                    else -> "The translated EPUB is ready."
                }
                WorkInfo.State.FAILED -> info.outputData.getString("error") ?: "The export failed. Check the notification for details."
                WorkInfo.State.CANCELLED -> "The export was cancelled."
                WorkInfo.State.BLOCKED -> "Waiting for another export to finish…"
            }
            paused = info.state == WorkInfo.State.RUNNING && stage == "paused"
            finished = info.state == WorkInfo.State.SUCCEEDED
            stopped = finished && info.outputData.getBoolean("stopped_by_user", false)
            partialEpubSaved = info.outputData.getBoolean("partial_epub_saved", true)
            failed = info.state == WorkInfo.State.FAILED || info.state == WorkInfo.State.CANCELLED
            if (finished && !stopped) progressPercent = 100
        }
        workObserver = observer
        WorkManager.getInstance(applicationContext)
            .getWorkInfosForUniqueWorkLiveData(uniqueName)
            .observe(this, observer)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("export_queued", queued)
        outState.putString("export_work_name", activeWorkName)
        outState.putString("export_work_id", activeWorkId)
        outState.putInt("export_progress", progressPercent)
        outState.putInt("export_current_chapter", currentChapter)
        outState.putInt("export_completed_chapters", completedChapters)
        outState.putInt("export_total_chapters", totalChapters)
        outState.putString("export_status", progressStatus)
        outState.putBoolean("export_finished", finished)
        outState.putBoolean("export_stopped", stopped)
        outState.putBoolean("export_partial_epub_saved", partialEpubSaved)
        outState.putBoolean("export_failed", failed)
        outState.putBoolean("export_paused", paused)
        super.onSaveInstanceState(outState)
    }

    private fun updatePauseCommand(value: Boolean) {
        val workId = activeWorkId ?: return
        AliceSWAiExportWorker.setControl(applicationContext, workId, if (value) "pause" else "run")
        paused = value
        progressStatus = if (value) "Pause requested. The current chapter will finish safely first." else "Resume requested…"
    }

    /** Stop gracefully: finish the current chapter, then finalize an EPUB from saved chapters. */
    private fun stopAndFinalize() {
        val workId = activeWorkId ?: return
        AliceSWAiExportWorker.setControl(applicationContext, workId, "stop")
        progressStatus = "Stop requested. Saving completed chapters into your AI download…"
    }

    override fun onDestroy() {
        workObserver?.let { observer ->
            activeWorkName?.let { name ->
                WorkManager.getInstance(applicationContext)
                    .getWorkInfosForUniqueWorkLiveData(name)
                    .removeObserver(observer)
            }
        }
        super.onDestroy()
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
