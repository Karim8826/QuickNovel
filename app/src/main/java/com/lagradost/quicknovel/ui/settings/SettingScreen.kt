package com.lagradost.quicknovel.ui.settings

import android.content.Context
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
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
import com.lagradost.quicknovel.util.QuickNovelDiagnostics
import android.os.Process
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
                        title = "AI models & API keys",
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


private data class AiSettingsSnapshot(
    val provider: String,
    val activeKeyIndex: Int,
    val autoKeyRotation: Boolean,
    val geminiKeys: String,
    val cohereKeys: String,
    val groqKeys: String,
    val cloudflareKeys: String,
    val cloudflareAccountIds: String,
)

@Composable private fun AiTranslationSettingsPreference() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDialog by remember { mutableStateOf(false) }
    var loadingSettings by remember { mutableStateOf(false) }
    var provider by remember { mutableStateOf(AiTranslationSettings.PROVIDER_GEMINI) }
    var activeKeyIndex by remember { mutableStateOf(0) }
    var autoKeyRotation by remember { mutableStateOf(false) }
    var geminiKeys by remember { mutableStateOf("") }
    var cohereKeys by remember { mutableStateOf("") }
    var groqKeys by remember { mutableStateOf("") }
    var cloudflareKeys by remember { mutableStateOf("") }
    var cloudflareAccountIds by remember { mutableStateOf("") }
    var keyStatusRefresh by remember { mutableStateOf(0) }
    var validationError by remember { mutableStateOf("") }
    var showGuide by remember { mutableStateOf(false) }

    fun selectProvider(nextProvider: String) {
        provider = nextProvider
        activeKeyIndex = 0
        autoKeyRotation = false
        scope.launch {
            val selection = withContext(Dispatchers.IO) {
                AiTranslationSettings.getActiveProviderKeyIndex(context, nextProvider) to
                    AiTranslationSettings.isAutomaticKeyRotationEnabled(context, nextProvider)
            }
            if (provider == nextProvider) {
                activeKeyIndex = selection.first
                autoKeyRotation = selection.second
            }
        }
    }

    suspend fun reloadValues() {
        val snapshot = withContext(Dispatchers.IO) {
            val selectedProvider = AiTranslationSettings.getProvider(context)
            AiSettingsSnapshot(
                provider = selectedProvider,
                activeKeyIndex = AiTranslationSettings.getActiveProviderKeyIndex(context, selectedProvider),
                autoKeyRotation = AiTranslationSettings.isAutomaticKeyRotationEnabled(context, selectedProvider),
                geminiKeys = AiTranslationSettings.getKeys(context).joinToString("\n"),
                cohereKeys = AiTranslationSettings.getCohereKeys(context).joinToString("\n"),
                groqKeys = AiTranslationSettings.getProviderKeys(context, AiTranslationSettings.PROVIDER_GROQ).joinToString("\n"),
                cloudflareKeys = AiTranslationSettings.getProviderKeys(context, AiTranslationSettings.PROVIDER_CLOUDFLARE).joinToString("\n"),
                cloudflareAccountIds = AiTranslationSettings.getCloudflareAccountIds(context).joinToString("\n"),
            )
        }
        provider = snapshot.provider
        activeKeyIndex = snapshot.activeKeyIndex
        autoKeyRotation = snapshot.autoKeyRotation
        geminiKeys = snapshot.geminiKeys
        cohereKeys = snapshot.cohereKeys
        groqKeys = snapshot.groqKeys
        cloudflareKeys = snapshot.cloudflareKeys
        cloudflareAccountIds = snapshot.cloudflareAccountIds
        validationError = ""
        showGuide = false
    }

    TextPreferenceWidget(
        title = "AI translation models",
        subtitle = "Choose one model and manage its encrypted API credentials on this device.",
        icon = painterResource(R.drawable.extension_24px),
        onPreferenceClick = {
            showDialog = true
            loadingSettings = true
            scope.launch {
                try {
                    reloadValues()
                } catch (error: Exception) {
                    validationError = error.message ?: "Could not load AI settings."
                } finally {
                    loadingSettings = false
                }
            }
        }
    )
    if (showDialog) {
        AlertDialog(
            modifier = Modifier.fillMaxWidth(0.94f),
            containerColor = MaterialTheme.colorScheme.background,
            onDismissRequest = { showDialog = false },
            title = { Text("AI translation models") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (loadingSettings) {
                        Text("Loading encrypted AI settings…")
                    } else {
                    Text(
                        text = context.getString(R.string.ai_translation_free_tier_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (provider == AiTranslationSettings.PROVIDER_GEMINI) {
                        Text(
                            text = context.getString(R.string.ai_translation_gemini_privacy_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text("Select exactly one AI model for chapter translation. Built-in translation is configured separately in the reader.")
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { selectProvider(AiTranslationSettings.PROVIDER_GEMINI) }) {
                            Text(if (provider == AiTranslationSettings.PROVIDER_GEMINI) "✓ Gemini" else "Gemini")
                        }
                        TextButton(onClick = { selectProvider(AiTranslationSettings.PROVIDER_COHERE) }) {
                            Text(if (provider == AiTranslationSettings.PROVIDER_COHERE) "✓ Cohere" else "Cohere")
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { selectProvider(AiTranslationSettings.PROVIDER_GROQ) }) {
                            Text(if (provider == AiTranslationSettings.PROVIDER_GROQ) "✓ Groq" else "Groq")
                        }
                        TextButton(onClick = { selectProvider(AiTranslationSettings.PROVIDER_CLOUDFLARE) }) {
                            Text(if (provider == AiTranslationSettings.PROVIDER_CLOUDFLARE) "✓ Cloudflare" else "Cloudflare")
                        }
                    }
                    Text(
                        AiTranslationSettings.getModelDisplayName(provider),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        when (provider) {
                            AiTranslationSettings.PROVIDER_GEMINI -> "Google AI Studio · Gemini 3.5 Flash-Lite"
                            AiTranslationSettings.PROVIDER_COHERE -> "Cohere · North Small Translate 1.0"
                            AiTranslationSettings.PROVIDER_GROQ -> "GroqCloud · Qwen 3.8 27B"
                            else -> "Cloudflare Workers AI · GLM-4.7-Flash"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(10.dp))
                    when (provider) {
                        AiTranslationSettings.PROVIDER_GEMINI -> OutlinedTextField(
                            value = geminiKeys,
                            onValueChange = { geminiKeys = it; validationError = "" },
                            label = { Text("Gemini API keys — one per line") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 4,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        AiTranslationSettings.PROVIDER_COHERE -> OutlinedTextField(
                            value = cohereKeys,
                            onValueChange = { cohereKeys = it; validationError = "" },
                            label = { Text("Cohere API keys — one per line") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 4,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        AiTranslationSettings.PROVIDER_GROQ -> OutlinedTextField(
                            value = groqKeys,
                            onValueChange = { groqKeys = it; validationError = "" },
                            label = { Text("Groq API keys — one per line") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 4,
                            visualTransformation = PasswordVisualTransformation()
                        )
                        else -> {
                            OutlinedTextField(
                                value = cloudflareAccountIds,
                                onValueChange = { cloudflareAccountIds = it; validationError = "" },
                                label = { Text("Cloudflare Account IDs — one per token, same order") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 2,
                                maxLines = 4
                            )
                            OutlinedTextField(
                                value = cloudflareKeys,
                                onValueChange = { cloudflareKeys = it; validationError = "" },
                                label = { Text("Cloudflare API tokens — one per line") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 2,
                                maxLines = 4,
                                visualTransformation = PasswordVisualTransformation()
                            )
                        }
                    }
                    Text(
                        when (provider) {
                            AiTranslationSettings.PROVIDER_GEMINI -> "Google's free-tier eligibility and limits depend on the account and project."
                            AiTranslationSettings.PROVIDER_COHERE -> "Cohere trial usage is limited. Trial keys must be used within Cohere's trial terms."
                            AiTranslationSettings.PROVIDER_GROQ -> "Qwen 3.8 27B is a Preview model. Free-plan limits apply only while your Groq account remains on the Free plan; paid-plan usage follows Groq billing."
                            else -> "Workers Free includes 10,000 Neurons per day. Requests above the allowance fail on Workers Free; Workers Paid can bill usage above the allowance."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (validationError.isNotBlank()) {
                        Text(validationError, color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { showGuide = !showGuide }) {
                        Text(if (showGuide) "Hide setup guide" else "Step-by-step setup guide")
                    }
                    if (showGuide) {
                        val guideUrl = when (provider) {
                            AiTranslationSettings.PROVIDER_GEMINI -> "https://aistudio.google.com/app/apikey"
                            AiTranslationSettings.PROVIDER_COHERE -> "https://dashboard.cohere.com/api-keys"
                            AiTranslationSettings.PROVIDER_GROQ -> "https://console.groq.com/keys"
                            else -> "https://dash.cloudflare.com/"
                        }
                        val guideSteps = when (provider) {
                            AiTranslationSettings.PROVIDER_GEMINI -> listOf(
                                "1. Open Google AI Studio and sign in.",
                                "2. Create an API key for a project eligible for the Gemini API free tier. Do not enable Cloud Billing if you want to avoid paid usage.",
                                "3. Copy the key once and paste it in the masked key field above. Add another key on a new line only if it belongs to a separate eligible project you control; Gemini quotas are shared by all keys in the same project.",
                                "4. Save. In the reader, open Settings → Translate, enable AI chapter translation, choose source and target languages, then tap Apply.",
                                "5. If you receive quota or rate-limit errors, wait for the provider's reset or choose another configured model. QuickNovel does not switch to a paid model. Keys from the same Google project share its quota."
                            )
                            AiTranslationSettings.PROVIDER_COHERE -> listOf(
                                "1. Open the Cohere dashboard and sign in or create an account.",
                                "2. Create an API key from the API Keys page. A trial key can be used within Cohere's trial limits; production keys follow your account's plan and billing.",
                                "3. Paste the key above. Put each additional key on its own line; keys are stored encrypted on this device.",
                                "4. Save. In the reader, enable AI chapter translation, select the language pair, and tap Apply.",
                                "5. Trial and production keys have different limits and billing terms. A quota error is not fixed by repeatedly retrying; wait for the reset or select another model."
                            )
                            AiTranslationSettings.PROVIDER_GROQ -> listOf(
                                "1. Open GroqCloud Console and create or sign in to your account.",
                                "2. Create an API key. Keep your account on the Free plan if you do not want paid usage.",
                                "3. Paste the key above and save. Qwen 3.8 27B is currently marked Preview, so availability and limits can change. Groq limits are organization-wide; keys in the same organization share the same quota.",
                                "4. In the reader, enable AI chapter translation, choose the language pair, and tap Apply.",
                                "5. Check Groq's current model and account limits before translating long chapters. Preview models can be changed or retired."
                            )
                            else -> listOf(
                                "1. Create or sign in to a Cloudflare account and open Workers AI → Use REST API.",
                                "2. Create a Workers AI API token with Workers AI - Read and Workers AI - Edit permissions. Copy the Account ID shown on that page.",
                                "3. Paste the 32-character Account ID and API token above, then save. The token is stored encrypted on this device.",
                                "4. In the reader, enable AI chapter translation, choose the language pair, and tap Apply.",
                                "5. Workers Free includes a daily 10,000-Neuron allowance. On Workers Paid, usage above the free allocation is billed. To avoid charges, remain on Workers Free; requests above the free allowance should fail rather than be treated as unlimited free use."
                            )
                        }
                        guideSteps.forEach { step ->
                            Text(step, modifier = Modifier.padding(vertical = 3.dp))
                        }
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(guideUrl)))
                            }.onFailure { showToast(it.message ?: "Could not open provider setup page.") }
                        }) {
                            Text("Open official ${AiTranslationSettings.getProviderDisplayName(provider)} setup page")
                        }
                    }
                    val selectedKeys = AiTranslationSettings.getProviderKeys(context, provider)
                    if (selectedKeys.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Saved API keys", style = MaterialTheme.typography.titleSmall)
                        selectedKeys.forEachIndexed { index, key ->
                            val status = remember(provider, key, keyStatusRefresh) {
                                AiTranslationSettings.getProviderKeyStatus(context, provider, key)
                            }
                            val keySuffix = if (key.length >= 4) key.takeLast(4) else "••••"
                            val label = "Key ${index + 1} · ••••$keySuffix"
                            Text(
                                "$label — $status",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (status == "Quota exhausted" || status == "Invalid key" || status == "Access denied")
                                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                            )
                            TextButton(
                                enabled = index != activeKeyIndex,
                                onClick = {
                                    AiTranslationSettings.setActiveProviderKeyIndex(context, provider, index)
                                    activeKeyIndex = index
                                }
                            ) {
                                Text(if (index == activeKeyIndex) "● Active for next request" else "Make this key active")
                            }
                            if (status != "Not checked") {
                                TextButton(
                                    onClick = {
                                        AiTranslationSettings.resetProviderKeyStatus(context, provider, key)
                                        keyStatusRefresh++
                                    }
                                ) { Text("Reset status") }
                            }
                        }
                        Text("Add keys on separate lines. Remove a key by deleting its line. There is no app-imposed key count limit.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Automatic key rotation", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (autoKeyRotation)
                                    "When enabled, QuickNovel may move to another saved key for this same model after a quota-exhausted or invalid-key response."
                                else
                                    "Manual mode: QuickNovel will keep using the key you selected and will not switch keys automatically.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = autoKeyRotation,
                            onCheckedChange = { enabled ->
                                AiTranslationSettings.setAutomaticKeyRotationEnabled(context, provider, enabled)
                                autoKeyRotation = enabled
                            }
                        )
                    }
                    Text(
                        when (provider) {
                            AiTranslationSettings.PROVIDER_GEMINI ->
                                "Important: keys from the same Google project share quota. Rotation only helps when keys belong to independently eligible projects."
                            AiTranslationSettings.PROVIDER_COHERE ->
                                "Important: keys belonging to the same Cohere organisation can share account limits. Rotation cannot bypass those shared limits."
                            AiTranslationSettings.PROVIDER_GROQ ->
                                "Important: Groq limits are organisation-level. Switching keys within the same organisation does not create extra quota."
                            else ->
                                "Important: Workers AI allowance is tied to the Cloudflare account, not each API token. Rotating tokens cannot increase the account allowance."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        when (provider) {
                            AiTranslationSettings.PROVIDER_GROQ -> "Free-plan limits apply, but this model is Preview and can change. Do not use it if your Groq account is configured for paid usage and you have not checked its pricing."
                            AiTranslationSettings.PROVIDER_CLOUDFLARE -> "Workers Free has a daily free allowance. Workers Paid can bill usage above it. QuickNovel cannot see or change your provider billing plan; check it before saving a token."
                            else -> "QuickNovel does not enable billing or buy credits. Provider quotas can be exhausted; wait for reset or choose another configured model. Billing eligibility is controlled by the provider account."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !loadingSettings,
                    onClick = {
                    val keySets = listOf(
                        AiTranslationSettings.PROVIDER_GEMINI to AiTranslationSettings.normalizeKeys(geminiKeys.lines()),
                        AiTranslationSettings.PROVIDER_COHERE to AiTranslationSettings.normalizeKeys(cohereKeys.lines()),
                        AiTranslationSettings.PROVIDER_GROQ to AiTranslationSettings.normalizeKeys(groqKeys.lines()),
                        AiTranslationSettings.PROVIDER_CLOUDFLARE to AiTranslationSettings.normalizeKeys(cloudflareKeys.lines())
                    )
                    when {
                        provider == AiTranslationSettings.PROVIDER_CLOUDFLARE && cloudflareAccountIds.lines().map { it.trim() }.filter { it.isNotBlank() }.size != keySets.first { it.first == AiTranslationSettings.PROVIDER_CLOUDFLARE }.second.size ->
                            validationError = "Enter one Cloudflare Account ID for every API token, in the same order."
                        provider == AiTranslationSettings.PROVIDER_CLOUDFLARE && cloudflareAccountIds.lines().map { it.trim() }.filter { it.isNotBlank() }.any { !it.matches(Regex("[a-fA-F0-9]{32}")) } ->
                            validationError = "Each Cloudflare Account ID should be 32 hexadecimal characters."
                        else -> {
                            runCatching {
                                keySets.forEach { (keyProvider, keys) ->
                                    AiTranslationSettings.saveProviderKeys(context, keyProvider, keys)
                                }
                                val cloudflareTokens = keySets.first { it.first == AiTranslationSettings.PROVIDER_CLOUDFLARE }.second
                                // Preserve blank rows: each Account ID belongs to the token
                                // at the same line index, even when Cloudflare is not selected.
                                val cloudflareIds = cloudflareAccountIds.lines().map { it.trim() }
                                AiTranslationSettings.saveCloudflareAccountIds(context, cloudflareTokens.zip(cloudflareIds).toMap())
                                AiTranslationSettings.setProvider(context, provider)
                            }.onSuccess {
                                showDialog = false
                                showToast("AI translation model settings saved.")
                            }.onFailure {
                                validationError = it.message ?: "Could not save AI translation settings."
                            }
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        )
    }
}


private fun buildQuickNovelDiagnosticExport(context: Context, items: List<LogcatItem>): String {
    val secrets = listOf(
        AiTranslationSettings.PROVIDER_GEMINI,
        AiTranslationSettings.PROVIDER_COHERE,
        AiTranslationSettings.PROVIDER_GROQ,
        AiTranslationSettings.PROVIDER_CLOUDFLARE
    ).flatMap { AiTranslationSettings.getProviderKeys(context, it) } +
        AiTranslationSettings.getCloudflareAccountId(context) +
        AiTranslationSettings.getCloudflareAccountIds(context)
    val raw = buildString {
        append("=== QuickNovel diagnostic export ===\n")
        append("appVersion=${BuildConfig.VERSION_NAME} sdk=${Build.VERSION.SDK_INT} device=${Build.MANUFACTURER} ${Build.MODEL}\n")
        append("capturedAt=${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}\n")
        append("=== QuickNovel diagnostic history (survives app restarts) ===\n")
        append(QuickNovelDiagnostics.readPersistentLog())
        append("\n=== Current app-process Logcat ===\n")
        append(items.joinToString(separator = "\n\n") { it.toString() })
    }
    var safe = raw
    secrets.filter { it.length >= 4 }.distinct().sortedByDescending { it.length }.forEach { secret ->
        safe = safe.replace(secret, "[REDACTED]")
    }
    safe = safe.replace(Regex("""(?i)(Bearer\s+)[A-Za-z0-9._~+/=-]+"""), "$1[REDACTED]")
    safe = safe.replace(
        Regex("""(?i)(["']?(?:api[_-]?key|access[_-]?token|refresh[_-]?token|authorization|cookie|set-cookie|password)["']?\s*[:=]\s*["']?)[^"'\s,}]+"""),
        "$1[REDACTED]"
    )
    safe = safe.replace(Regex("AIza[0-9A-Za-z_-]{20,}"), "[REDACTED_API_KEY]")
    safe = safe.replace(Regex("gsk_[A-Za-z0-9]{20,}"), "[REDACTED_API_KEY]")
    safe = safe.replace(Regex("sk-[A-Za-z0-9_-]{20,}"), "[REDACTED_API_KEY]")
    return safe
}

@Composable
fun LogcatDialog(dismiss: () -> Unit) {

    val list = remember { mutableStateOf(persistentListOf<LogcatItem>()) }
    LaunchedEffect(dismiss) {
        try {
            // https://developer.android.com/studio/command-line/logcat
            val process = Runtime.getRuntime().exec(
                arrayOf("logcat", "--binary", "-d", "--pid=${Process.myPid()}")
            )
            val items = arrayListOf<LogcatItem>()
            LogcatBinaryParser(process.inputStream).use { parser ->
                while (true) {
                    val item = parser.parseItem() ?: break
                    items.add(item)
                }
            }
            process.waitFor()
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

                                val file = FileHelper.logcat.createFile(context, "quicknovel_diagnostics_${date}")
                                    ?: throw ErrorLoadingException("Unable to create file")
                                val stream = file.openOutputStream(append = false)
                                    ?: throw ErrorLoadingException("Unable to create stream")

                                stream.bufferedWriter().use { writer ->
                                    writer.write(buildQuickNovelDiagnosticExport(context, list.value))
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
                        buildQuickNovelDiagnosticExport(context, list.value)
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
    var status by remember { mutableStateOf(WtrLabProvider.getSavedSignInLabel(context)) }
    var mode by remember { mutableStateOf(WtrLabProvider.getTranslationMode(context)) }
    var fallback by remember { mutableStateOf(WtrLabProvider.getFallbackToWeb(context)) }
    var showNotice by remember { mutableStateOf(WtrLabProvider.getShowTranslationNotice(context)) }
    var busy by remember { mutableStateOf(false) }
    val preferredLabel = when (mode) {
        "ai" -> "AI"
        "webplus" -> "Web+"
        else -> "Web"
    }

    TextPreferenceWidget(
        title = "WTR-LAB account & translation",
        subtitle = "$status · Preferred: $preferredLabel",
        icon = painterResource(R.drawable.extension_24px),
        onPreferenceClick = {
            status = WtrLabProvider.getSavedSignInLabel(context)
            mode = WtrLabProvider.getTranslationMode(context)
            fallback = WtrLabProvider.getFallbackToWeb(context)
            showNotice = WtrLabProvider.getShowTranslationNotice(context)
            showDialog = true
            busy = true
            scope.launch {
                try {
                    status = withContext(Dispatchers.IO) {
                        WtrLabProvider.refreshSessionStatus(context)
                    }
                } catch (_: Exception) {
                    status = "Session status unavailable"
                } finally {
                    busy = false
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
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    status = withContext(Dispatchers.IO) {
                                        WtrLabProvider.refreshSessionStatus(context)
                                    }
                                } catch (e: Exception) {
                                    status = "Session check failed: ${e.message ?: "network error"}"
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    ) { Text("Refresh session status") }
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            context.startActivity(
                                Intent(context, com.lagradost.quicknovel.providers.WtrLabLoginActivity::class.java)
                            )
                        }
                    ) { Text("Sign in / Manage WTR-LAB account") }
                    Text("Preferred chapter translation")
                    Text("QuickNovel requests this mode first. If it is unavailable, Web fallback can be used.")
                    Row {
                        listOf("ai" to "AI", "webplus" to "Web+", "web" to "Web").forEach { (value, label) ->
                            TextButton(
                                enabled = !busy,
                                onClick = { mode = value }
                            ) {
                                Text(if (mode == value) "✓ $label" else label)
                            }
                        }
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = { fallback = !fallback }
                    ) {
                        Text(if (fallback) "✓ Fall back to Web if unavailable" else "Fall back to Web if unavailable")
                    }
                    TextButton(
                        enabled = !busy,
                        onClick = { showNotice = !showNotice }
                    ) {
                        Text(if (showNotice) "✓ Show actual translation at chapter start" else "Show actual translation at chapter start")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        WtrLabProvider.setTranslationMode(context, mode)
                        WtrLabProvider.setFallbackToWeb(context, fallback)
                        WtrLabProvider.setShowTranslationNotice(context, showNotice)
                        showDialog = false
                        showToast("WTR-LAB settings saved.")
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { showDialog = false }
                ) { Text("Close") }
            }
        )
    }
}
