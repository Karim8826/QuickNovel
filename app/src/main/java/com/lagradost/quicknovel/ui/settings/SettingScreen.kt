package com.lagradost.quicknovel.ui.settings

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.integerArrayResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.WhiteButton
import com.lagradost.cloudstream4.compose.circle
import com.lagradost.cloudstream4.compose.rounded
import com.lagradost.cloudstream4.rememberAppSettings
import com.lagradost.cloudstream4.theme.CloudStreamPreviewTheme
import com.lagradost.cloudstream4.theme.CloudStreamPrimaryColor
import com.lagradost.cloudstream4.theme.modeToTheme
import com.lagradost.cloudstream4.theme.perfToColor
import com.lagradost.cloudstream4.theme.perfToMode
import com.lagradost.cloudstream4.viewmodels.GithubAction
import com.lagradost.quicknovel.BuildConfig
import com.lagradost.quicknovel.CommonActivity.activity
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.ErrorLoadingException
import com.lagradost.quicknovel.FileHelper
import com.lagradost.quicknovel.FileStorage
import com.lagradost.quicknovel.update.GithubScreen
import com.lagradost.quicknovel.providers.AliceSWAuth
import com.lagradost.quicknovel.providers.WtrLabProvider
import com.lagradost.quicknovel.util.translation.ai.AiTranslationSettings
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.downloader.BookLimiter
import com.lagradost.quicknovel.mvvm.logError
import com.lagradost.quicknovel.ui.txt
import com.lagradost.quicknovel.util.Apis.Companion.apis
import com.lagradost.quicknovel.util.AppUtils.openInBrowser
import com.lagradost.quicknovel.util.BackupUtils
import com.lagradost.quicknovel.util.SubtitleHelper
import com.lagradost.quicknovel.util.UIHelper.clipboardHelper
import com.mihon.common.preference.AndroidPreferenceStore
import com.mihon.presentation.settings.Preference
import com.mihon.presentation.settings.SearchableSettings
import com.mihon.presentation.settings.widget.TextPreferenceWidget
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SettingScreen : SearchableSettings {
    @Composable
    override fun getTitleRes(): String = stringResource(R.string.title_settings)

    @Composable
    fun getFilePreference(
        storage: FileStorage,
        store: AndroidPreferenceStore,
        name: String,
    ): Preference.PreferenceItem.ListPreference<String> {
        val context = LocalContext.current
        val epubPathStore = storage.toPreference(context, store)

        val pathPicker =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                // It lies, it can be null if file manager quits.
                if (uri == null) return@rememberLauncherForActivityResult
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (t: Throwable) {
                    // remote shit can throw
                    logError(t)
                }
                storage.setLocation(context, uri)
            }
        return Preference.PreferenceItem.ListPreference(
            title = name,
            icon = painterResource(R.drawable.folder_24px),
            preference = epubPathStore,
            subtitleProvider = { _, _ ->
                storage.getVisualLocation(context)
            },
            entries =
                persistentMapOf(
                    storage.defaultLocation to storage.defaultLocation,
                    "Custom" to stringResource(R.string.select_location)
                ).toPersistentMap(),
            onValueChanged = { value ->
                when (value) {
                    "Custom" -> {
                        try {
                            pathPicker.launch(Uri.EMPTY)
                        } catch (t: Throwable) {
                            logError(t)
                            showToast(t.toString())
                        }
                    }

                    else -> storage.setLocation(context, null)
                }
                return@ListPreference false
            }
        )
    }

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val store = AndroidPreferenceStore(context)
        val scope = rememberCoroutineScope()
        val settings = rememberAppSettings()
        val githubViewModel = GithubScreen.githubViewModel()
        val logcat =
            getFilePreference(FileHelper.logcat, store, stringResource(R.string.log_cat_location))
        val backup =
            getFilePreference(FileHelper.backup, store, stringResource(R.string.backup_location))
        val downloads =
            getFilePreference(FileHelper.epub, store, stringResource(R.string.download_path_pref))

        val restoreFileSelector =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    BackupUtils.restoreFromUri(context, uri).onFailure { error ->
                        logError(error)
                        showToast(
                            txt(R.string.restore_failed_format, error.toString())
                        )
                    }.onSuccess {
                        showToast(
                            R.string.restore_success,
                            Toast.LENGTH_LONG
                        )
                        activity?.recreate()
                    }
                }
            }

        return persistentListOf(
            Preference.PreferenceGroup(
                title = stringResource(R.string.general_settings),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        icon = painterResource(R.drawable.language_korean_latin_24px),
                        title = stringResource(R.string.locale_settings),
                        preference = settings.ui.locale,
                        entries = arrayListOf(
                            /* begin language list */
                            ("en" to "English"),
                            ("tr" to "Türkçe"),
                            ("es" to "Español"),
                            ("ru" to "Русский"),
                            /* end language list */
                        ).sortedBy { it.second.lowercase() }.map { (code, name) ->
                            val flag = SubtitleHelper.getFlagFromIso(code) ?: "🌐"
                            code to "$flag $name"
                        }.associate { it }.toPersistentMap(),
                    ),
                    Preference.PreferenceItem.MultiSelectListPreference(
                        icon = painterResource(R.drawable.plugin_lang),
                        title = stringResource(R.string.provider_lang_settings),
                        preference = settings.provider.searchLangList,
                        entries = apis.map { api ->
                            val lang = api.lang
                            val langName = SubtitleHelper.fromTwoLettersToLanguage(lang) ?: "Unknown"
                            lang to langName
                        }.sortedBy { it.second.lowercase() }.map { (code, name) ->
                            val flag = SubtitleHelper.getFlagFromIso(code) ?: "🌐"
                            code to "$flag $name"
                        }.associate { it }.toPersistentMap(),
                    ),
                    Preference.PreferenceItem.MultiSelectListPreference(
                        icon = painterResource(R.drawable.extension_24px),
                        title = stringResource(R.string.search_providers),
                        preference = settings.provider.searchProvidersList,
                        entries = apis.associate { it.name to "${SubtitleHelper.getFlagFromIso(it.lang) ?: "🌐"} ${it.name}" }
                            .toPersistentMap(),
                        subtitleProvider = { v, _ ->
                            stringResource(R.string.active_providers, v.size)
                        }),
                )
            ),
            Preference.PreferenceGroup(
                title = "AI Translation",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.CustomPreference(
                        title = "AI providers & API keys",
                        content = { AiTranslationSettingsPreference() }
                    )
                )
            ),
            Preference.PreferenceGroup(
                title = "WTR-LAB account & reading",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.CustomPreference(
                        title = "WTR-LAB sign-in and translation",
                        content = { WtrLabSettingsPreference() }
                    )
                )
            ),
            Preference.PreferenceGroup(
                title = "AliceSW account",
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.CustomPreference(
                        title = "AliceSW login",
                        content = { AliceSWLoginPreference() }
                    )
                )
            ),
            Preference.PreferenceGroup(
                title = stringResource(R.string.theme),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        icon = painterResource(R.drawable.palette_24px),
                        title = stringResource(R.string.theme),
                        preference = settings.ui.theme,
                        entries = stringArrayResource(R.array.themes_names_values).zip(
                            stringArrayResource(R.array.themes_names)
                        ).associate { it }.toPersistentMap().let { mapping ->
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) { // remove monet on android 11 and less
                                mapping.removing("Monet")
                            } else {
                                mapping
                            }
                        },
                        iconProvider = { k, _ ->
                            val theme = modeToTheme(perfToMode(k), CloudStreamPrimaryColor.NORMAL)
                            RoundColor(theme.background)
                        }
                    ),
                    Preference.PreferenceItem.ListPreference(
                        icon = painterResource(R.drawable.colors_24px),
                        title = stringResource(R.string.primary_color_settings),
                        preference = settings.ui.primaryColor,
                        entries = stringArrayResource(R.array.themes_overlay_names_values).zip(
                            stringArrayResource(R.array.themes_overlay_names)
                        ).associate { it }.toPersistentMap().let { mapping ->
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) { // remove monet on android 11 and less
                                mapping.removing("Monet").removing("Monet2")
                            } else {
                                mapping
                            }
                        },
                        iconProvider = { k, _ ->
                            val color = perfToColor(k)
                            RoundColor(color.color)
                        }
                    ),
                    Preference.PreferenceItem.ListPreference(
                        icon = painterResource(R.drawable.star_24px),
                        title = stringResource(R.string.rating_format),
                        preference = settings.ui.ratingFormat,
                        entries = stringArrayResource(R.array.RatingFormatData).zip(
                            stringArrayResource(R.array.RatingFormat)
                        ).associate { it }.toPersistentMap()
                    ),
                )
            ),
            Preference.PreferenceGroup(
                title = stringResource(R.string.app_settings),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.TextPreference(
                        icon = painterResource(R.drawable.mobile_arrow_down_24px),
                        title = stringResource(R.string.check_for_update),
                        subtitle = BuildConfig.VERSION_NAME,
                        onClick = {
                            githubViewModel?.onAction(GithubAction.SearchForUpdate)
                        }
                    ),

                    Preference.PreferenceItem.ListPreference(
                        title = stringResource(R.string.apk_installer_settings),
                        subtitle = stringResource(R.string.apk_installer_settings_des),
                        icon = painterResource(R.drawable.mobile_wrench_24px),
                        entries = integerArrayResource(R.array.apk_installer_values).zip(
                            stringArrayResource(R.array.apk_installer_pref)
                        ).toMap(),
                        preference = settings.updates.apkInstaller
                    ),

                    Preference.PreferenceItem.SwitchPreference(
                        icon = painterResource(R.drawable.notifications_active_24px),
                        title = stringResource(R.string.show_app_updates),
                        subtitle = stringResource(R.string.show_app_updates_desc),
                        preference = settings.updates.showAppUpdates,
                    ),
                    Preference.PreferenceItem.TextPreference(
                        icon = painterResource(R.drawable.save_as_24px),
                        title = stringResource(R.string.backup_settings),
                        subtitle = null,
                        onClick = {
                            scope.launch {
                                BackupUtils.createBackupFile(context, activity)
                                    .onFailure { error ->
                                        logError(error)
                                        if (error.message != null) {
                                            showToast(
                                                txt(
                                                    R.string.backup_failed_error_format,
                                                    error.message
                                                ),
                                                Toast.LENGTH_LONG
                                            )
                                        } else {
                                            showToast(
                                                R.string.backup_failed,
                                                Toast.LENGTH_LONG
                                            )
                                        }
                                    }
                                    .onSuccess { location ->
                                        showToast(
                                            txt(R.string.backup_success, location),
                                            Toast.LENGTH_LONG
                                        )
                                    }
                            }
                        }
                    ),
                    backup,
                    Preference.PreferenceItem.TextPreference(
                        icon = painterResource(R.drawable.restore_page_24px),
                        title = stringResource(R.string.restore_settings),
                        onClick = {
                            try {
                                restoreFileSelector.launch(
                                    arrayOf(
                                        "text/plain",
                                        "text/str",
                                        "text/x-unknown",
                                        "application/json",
                                        "unknown/unknown",
                                        "content/unknown",
                                    )
                                )
                            } catch (t: Throwable) {
                                logError(t)
                                showToast(t.message)
                            }
                        }
                    ),
                )
            ),
            Preference.PreferenceGroup(
                title = stringResource(R.string.reader_settings),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        icon = painterResource(R.drawable.ic_baseline_menu_book_24),
                        title = stringResource(R.string.external_reader),
                        subtitle = stringResource(R.string.external_reader_desc),
                        preference = settings.reader.externalReader,
                    ),
                    Preference.PreferenceItem.SwitchPreference(
                        icon = painterResource(R.drawable.notes),
                        title = stringResource(R.string.show_authors_notes),
                        preference = settings.reader.authorNotes,
                    ),
                    // Removed as the actual bloat filtering is shit and not very useful,
                    // but can increase the time too much
                    /*Preference.PreferenceItem.SwitchPreference(
                        icon = painterResource(R.drawable.ic_baseline_edit_24),
                        title = stringResource(R.string.remove_bloat),
                        subtitle = stringResource(R.string.remove_bloat_desc),
                        pref = store.getBoolean(
                            stringResource(R.string.remove_external_key),
                            true,
                        ),
                    ),*/
                    downloads,
                    Preference.PreferenceItem.SliderPreference(
                        preference = settings.downloads.maxConcurrentDownloads,
                        title = stringResource(R.string.max_concurrent_downloads),
                        icon = painterResource(R.drawable.arrow_or_edge),
                        valueRange = 1..30,
                        onValueChanged = { newCapacity ->
                            BookLimiter.changeCapacity(newCapacity)
                            return@SliderPreference true
                        }
                    )
                )
            ),
            Preference.PreferenceGroup(
                title = stringResource(R.string.info),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.CustomPreference(
                        title = stringResource(R.string.show_log_cat),
                        content = {
                            var showDialog by remember { mutableStateOf(false) }
                            TextPreferenceWidget(
                                title = stringResource(R.string.show_log_cat),
                                subtitle = null,
                                icon = painterResource(R.drawable.article_24px),
                                onPreferenceClick = {
                                    showDialog = true
                                },
                            )
                            if (showDialog) {
                                LogcatDialog {
                                    showDialog = false
                                }
                            }
                        }
                    ),
                    logcat,

                    Preference.PreferenceItem.TextPreference(
                        icon = painterResource(R.drawable.ic_github_logo),
                        title = "Github",
                        subtitle = "https://github.com/LagradOst/QuickNovel",
                        onClick = {
                            openInBrowser("https://github.com/LagradOst/QuickNovel")
                        }
                    ),
                    Preference.PreferenceItem.TextPreference(
                        icon = painterResource(R.drawable.cs3_cloud),
                        title = "Anime and Movie app by the same devs",
                        subtitle = "https://github.com/recloudstream/cloudstream",
                        onClick = {
                            openInBrowser("https://github.com/recloudstream/cloudstream")
                        }
                    ),
                    Preference.PreferenceItem.TextPreference(
                        icon = painterResource(R.drawable.ic_baseline_discord_24),
                        title = "Join Discord",
                        subtitle = "https://discord.gg/5Hus6fM",
                        onClick = {
                            openInBrowser("https://discord.gg/5Hus6fM")
                        }
                    ),
                )
            ))
    }
}


@Composable private fun AiTranslationSettingsPreference() {
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }
    var provider by remember { mutableStateOf(AiTranslationSettings.getProvider(context)) }
    var geminiKeys by remember { mutableStateOf(AiTranslationSettings.getKeys(context).joinToString("\n")) }
    var cohereKeys by remember { mutableStateOf(AiTranslationSettings.getCohereKeys(context).joinToString("\n")) }
    var validationError by remember { mutableStateOf("") }
    var showGuide by remember { mutableStateOf(false) }

    TextPreferenceWidget(
        title = "AI Translation setup",
        subtitle = "Manage providers and encrypted API keys on this device.",
        icon = painterResource(R.drawable.extension_24px),
        onPreferenceClick = {
            provider = AiTranslationSettings.getProvider(context)
            geminiKeys = AiTranslationSettings.getKeys(context).joinToString("\n")
            cohereKeys = AiTranslationSettings.getCohereKeys(context).joinToString("\n")
            validationError = ""
            showDialog = true
        }
    )
    if (showDialog) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.background,
            onDismissRequest = { showDialog = false },
            title = { Text("AI Translation") },
            text = {
                Column {
                    Text("Choose a provider. API keys are encrypted and stored locally.")
                    Row {
                        TextButton(onClick = { provider = AiTranslationSettings.PROVIDER_GEMINI }) {
                            Text(if (provider == AiTranslationSettings.PROVIDER_GEMINI) "✓ Gemini" else "Gemini")
                        }
                        TextButton(onClick = { provider = AiTranslationSettings.PROVIDER_COHERE }) {
                            Text(if (provider == AiTranslationSettings.PROVIDER_COHERE) "✓ Cohere" else "Cohere")
                        }
                    }
                    if (provider == AiTranslationSettings.PROVIDER_GEMINI) {
                        OutlinedTextField(
                            value = geminiKeys, onValueChange = { geminiKeys = it; validationError = "" },
                            label = { Text("Gemini API keys — one per line") },
                            modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        Text("Create a key in Google AI Studio. Free-tier access depends on Google's project eligibility.")
                    } else {
                        OutlinedTextField(
                            value = cohereKeys, onValueChange = { cohereKeys = it; validationError = "" },
                            label = { Text("Cohere trial keys — one per line") },
                            modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        Text("Cohere trial quota is limited. QuickNovel does not use paid fallback.")
                    }
                    if (validationError.isNotBlank()) {
                        Text(validationError, color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { showGuide = !showGuide }) {
                        Text(if (showGuide) "Hide setup guide" else "Step-by-step setup guide")
                    }
                    if (showGuide) {
                        Text("1. Open the selected provider's official dashboard.\n2. Create an API key using its free trial.\n3. Paste the key above and save.\n4. Return to a chapter and enable AI translation.\n5. If the free quota is exhausted, wait for reset. No billing or paid fallback is enabled.")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val normalizedGemini = AiTranslationSettings.normalizeKeys(geminiKeys.lines())
                    val normalizedCohere = AiTranslationSettings.normalizeKeys(cohereKeys.lines())
                    when {
                        normalizedGemini.size > AiTranslationSettings.MAX_KEYS_PER_PROVIDER ->
                            validationError = "Gemini: enter at most 3 unique keys. Remove the extra entries before saving."
                        normalizedCohere.size > AiTranslationSettings.MAX_KEYS_PER_PROVIDER ->
                            validationError = "Cohere: enter at most 3 unique keys. Remove the extra entries before saving."
                        else -> {
                            runCatching {
                                AiTranslationSettings.saveKeys(context, normalizedGemini)
                                AiTranslationSettings.saveCohereKeys(context, normalizedCohere)
                                AiTranslationSettings.setProvider(context, provider)
                            }.onSuccess {
                                showDialog = false
                                showToast("AI Translation settings saved.")
                            }.onFailure {
                                validationError = it.message ?: "Could not save AI Translation settings."
                            }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun LogcatDialog(dismiss: () -> Unit) {

    val list = remember { mutableStateOf(persistentListOf<LogcatItem>()) }
    LaunchedEffect(dismiss) {
        try {
            // https://developer.android.com/studio/command-line/logcat
            val process = Runtime.getRuntime().exec("logcat --binary -d")
            val items = arrayListOf<LogcatItem>()
            LogcatBinaryParser(process.inputStream).use { parser ->
                while (true) {
                    val item = parser.parseItem() ?: break
                    items.add(item)
                }
            }

            list.value = items.toPersistentList()
        } catch (e: Exception) {
            logError(e) // kinda ironic
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.background,
        onDismissRequest = dismiss,
        title = {
            Text(text = stringResource(R.string.log_cat))
        },
        text = {
            LazyColumn {
                items(items = list.value) { item ->
                    LogcatItem(item)
                }
            }
        },
        confirmButton = {
            WhiteButton(
                text = stringResource(R.string.save),
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            try {
                                val date = SimpleDateFormat(
                                    "yyyy_MM_dd_HH_mm",
                                    Locale.getDefault()
                                ).format(
                                    Date(System.currentTimeMillis())
                                )

                                val file = FileHelper.logcat.createFile(context, "logcat_${date}")
                                    ?: throw ErrorLoadingException("Unable to create file")
                                val stream = file.openOutputStream(append = false)
                                    ?: throw ErrorLoadingException("Unable to create stream")

                                stream.bufferedWriter()
                                    .use { writer ->
                                        list.value.forEach {
                                            writer.write(it.toString())
                                            writer.write("\n\n")
                                        }
                                    }
                                dismiss()
                                showToast(
                                    txt(
                                        R.string.logcat_success,
                                        file.absolutePath ?: file.uri.toString()
                                    ),
                                    Toast.LENGTH_LONG
                                )
                            } catch (t: Throwable) {
                                logError(t)
                                showToast(t.message)
                            }
                        }
                    }
                }
            )
            WhiteButton(
                text = stringResource(R.string.copylog),
                onClick = {
                    clipboardHelper(
                        txt("Logcat"),
                        list.value.joinToString(separator = "\n\n") { it.toString() }
                    )
                }
            )
            WhiteButton(
                text = stringResource(R.string.clear),
                onClick = {
                    try {
                        Runtime.getRuntime().exec("logcat -c")
                    } catch (t: Throwable) {
                        logError(t)
                    }
                    dismiss()
                }
            )
        },
        dismissButton = {
            BlackButton(
                text = stringResource(R.string.close),
                onClick = dismiss,
            )
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    )
}


@Composable
fun LogcatItem(item: LogcatItem) {
    val color = when (item.level) {
        LogcatLevel.Fatal -> Color.Magenta
        LogcatLevel.Error -> Color.Red
        LogcatLevel.Warning -> Color.Yellow
        LogcatLevel.Info -> Color.White
        LogcatLevel.Debug -> Color.Green
        LogcatLevel.Verbose -> Color.Gray
        null -> Color.Transparent
    }

    Row(modifier = Modifier.fillMaxWidth()) {
        item.level?.identifier?.let { value ->
            Text(
                value,
                modifier = Modifier
                    .padding(2.dp)
                    .rounded()
                    .background(MaterialTheme.colorScheme.onBackground)
                    .padding(4.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            )
        }
        Text(
            item.date.toHumanReadable(),
            modifier = Modifier
                .padding(2.dp)
                .rounded()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(4.dp),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            item.tag,
            modifier = Modifier
                .padding(2.dp)
                .rounded()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(4.dp),
            color = MaterialTheme.colorScheme.onBackground
        )
    }
    Row(
        modifier = Modifier
            .height(IntrinsicSize.Min)
            .fillMaxWidth()
            .clickable(
                onClick = {
                    clipboardHelper(txt("Logcat"), item.toString())
                })
            .rounded()
            .padding(5.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(4.dp)
                .circle()
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            item.message,
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 14.sp,
            lineHeight = 15.sp,
        )
    }
}

@Composable
fun RoundColor(color: Color) {
    Box(
        modifier = Modifier
            .padding(start = 15.dp)
            .size(20.dp)
            .border(
                width = 1.5.dp,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.onBackground
            )
            .background(color, CircleShape)
    )
}

@PreviewLightDark
@Composable
private fun SettingScreenPreview() {
    CloudStreamPreviewTheme {
        SettingScreen.Content()
    }
}

@Composable
private fun AliceSWLoginPreference() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDialog by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var captchaAnswer by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf<AliceSWAuth.Captcha?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var loggedIn by remember { mutableStateOf(AliceSWAuth.authorization(context) != null) }

    TextPreferenceWidget(
        title = "AliceSW account",
        subtitle = if (loggedIn) "Signed in. Tap to manage your account." else "Sign in to read chapters beyond guest access.",
        icon = painterResource(R.drawable.extension_24px),
        onPreferenceClick = {
            message = ""
            showDialog = true
            scope.launch {
                busy = true
                runCatching { AliceSWAuth.fetchCaptcha() }
                    .onSuccess { captcha = it }
                    .onFailure { message = it.message ?: "Could not load captcha." }
                busy = false
            }
        }
    )

    if (showDialog) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.background,
            onDismissRequest = { if (!busy) showDialog = false },
            title = { Text("Sign in to AliceSW") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(
                        "Use your AliceSW email and password. The site requires a 4-character image captcha."
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    captcha?.let { challenge ->
                        val bitmap = remember(challenge.id) {
                            BitmapFactory.decodeByteArray(challenge.image, 0, challenge.image.size)?.asImageBitmap()
                        }
                        bitmap?.let {
                            Image(
                                bitmap = it,
                                contentDescription = "AliceSW captcha",
                                modifier = Modifier.padding(vertical = 8.dp).height(64.dp)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = captchaAnswer,
                        onValueChange = { captchaAnswer = it.take(4).uppercase() },
                        label = { Text("Captcha (4 characters)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                busy = true
                                runCatching { AliceSWAuth.fetchCaptcha() }
                                    .onSuccess { captcha = it; captchaAnswer = "" }
                                    .onFailure { message = it.message ?: "Could not refresh captcha." }
                                busy = false
                            }
                        }
                    ) { Text("Refresh captcha") }
                    if (message.isNotBlank()) {
                        Text(message, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && captcha != null && email.isNotBlank() && password.isNotBlank() && captchaAnswer.length == 4,
                    onClick = {
                        val challenge = captcha ?: return@TextButton
                        scope.launch {
                            busy = true
                            val result = AliceSWAuth.login(context, email, password, challenge, captchaAnswer)
                            message = result.message
                            if (result.success) {
                                loggedIn = true
                                showDialog = false
                                password = ""
                            } else {
                                runCatching { AliceSWAuth.fetchCaptcha() }
                                    .onSuccess { captcha = it; captchaAnswer = "" }
                            }
                            busy = false
                        }
                    }
                ) { Text(if (busy) "Please wait…" else "Sign in") }
            },
            dismissButton = {
                androidx.compose.foundation.layout.Row {
                    if (loggedIn) {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                AliceSWAuth.logout(context)
                                loggedIn = false
                                showDialog = false
                            }
                        ) { Text("Sign out") }
                    }
                    TextButton(enabled = !busy, onClick = { showDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}


@Composable
private fun WtrLabSettingsPreference() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDialog by remember { mutableStateOf(false) }
    var signInLink by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(WtrLabProvider.getSavedSignInLabel(context)) }
    var mode by remember { mutableStateOf(WtrLabProvider.getTranslationMode(context)) }
    var fallback by remember { mutableStateOf(WtrLabProvider.getFallbackToWeb(context)) }
    var showNotice by remember { mutableStateOf(WtrLabProvider.getShowTranslationNotice(context)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    TextPreferenceWidget(
        title = "WTR-LAB account & translation",
        subtitle = "$status · Preferred: ${mode.uppercase()}",
        icon = painterResource(R.drawable.extension_24px),
        onPreferenceClick = {
            status = WtrLabProvider.getSavedSignInLabel(context)
            mode = WtrLabProvider.getTranslationMode(context)
            fallback = WtrLabProvider.getFallbackToWeb(context)
            showNotice = WtrLabProvider.getShowTranslationNotice(context)
            error = ""
            showDialog = true
            scope.launch {
                try {
                    status = withContext(Dispatchers.IO) { WtrLabProvider.refreshSessionStatus(context) }
                } catch (_: Exception) {
                    status = "Session status unavailable"
                }
            }
        }
    )
    if (showDialog) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.background,
            onDismissRequest = { if (!busy) showDialog = false },
            title = { Text("WTR-LAB settings") },
            text = {
                Column {
                    Text("Account: $status")
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                status = withContext(Dispatchers.IO) { WtrLabProvider.refreshSessionStatus(context) }
                            } catch (e: Exception) {
                                status = "Session check failed: ${e.message ?: "network error"}"
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text("Refresh session status") }
                    TextButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wtr-lab.com/en")))
                    }) { Text("Open WTR-LAB") }
                    OutlinedTextField(
                        value = signInLink,
                        onValueChange = { signInLink = it; error = "" },
                        label = { Text("Paste email magic link") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4
                    )
                    TextButton(enabled = !busy && signInLink.isNotBlank(), onClick = {
                        busy = true
                        error = ""
                        scope.launch {
                            try {
                                status = withContext(Dispatchers.IO) {
                                    WtrLabProvider.redeemMagicLink(context, signInLink)
                                }
                            } catch (e: Exception) {
                                error = e.message ?: "WTR-LAB sign-in failed"
                            } finally {
                                // Email magic links are single-use; never leave a stale token ready to be retried.
                                signInLink = ""
                                busy = false
                            }
                        }
                    }) { Text(if (busy) "Signing in…" else "Redeem magic link") }
                    Text("Preferred chapter translation")
                    Row {
                        listOf("ai" to "AI", "webplus" to "Web+", "web" to "Web").forEach { (value, label) ->
                            TextButton(onClick = { mode = value }) {
                                Text(if (mode == value) "✓ $label" else label)
                            }
                        }
                    }
                    TextButton(onClick = { fallback = !fallback }) {
                        Text(if (fallback) "✓ Fall back to Web if unavailable" else "Fall back to Web if unavailable")
                    }
                    TextButton(onClick = { showNotice = !showNotice }) {
                        Text(if (showNotice) "✓ Show actual translation in chapters" else "Show actual translation in chapters")
                    }
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    WtrLabProvider.setTranslationMode(context, mode)
                    WtrLabProvider.setFallbackToWeb(context, fallback)
                    WtrLabProvider.setShowTranslationNotice(context, showNotice)
                    showDialog = false
                    showToast("WTR-LAB settings saved.")
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        WtrLabProvider.signOut(context)
                        status = WtrLabProvider.getSavedSignInLabel(context)
                        showToast("WTR-LAB session cleared.")
                    }) { Text("Sign out") }
                    TextButton(onClick = { showDialog = false }) { Text("Close") }
                }
            }
        )
    }
}

