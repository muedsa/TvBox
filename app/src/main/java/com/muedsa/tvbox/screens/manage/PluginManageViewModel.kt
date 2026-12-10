package com.muedsa.tvbox.screens.manage

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.muedsa.tvbox.plugin.LoadedPlugins
import com.muedsa.tvbox.plugin.PluginInfo
import com.muedsa.tvbox.plugin.PluginManager
import com.muedsa.tvbox.room.dao.EpisodeProgressDao
import com.muedsa.tvbox.room.dao.FavoriteMediaDao
import com.muedsa.tvbox.store.DataStoreRepo
import com.muedsa.tvbox.store.PluginKeyCache
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import javax.inject.Inject

@HiltViewModel
class PluginManageScreenViewModel @Inject constructor(
    @param:ApplicationContext val context: Context,
    private val favoriteMediaDao: FavoriteMediaDao,
    private val episodeProgressDao: EpisodeProgressDao,
    private val dateStoreRepo: DataStoreRepo,
    private val okHttpClient: OkHttpClient,
) : ViewModel() {

    private val internalUiState = MutableSharedFlow<PluginManageUiState>()
    val uiState = internalUiState.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(60_000),
        initialValue = PluginManageUiState.Loading
    )

    fun refreshPluginInfoList() {
        viewModelScope.launch(Dispatchers.IO) {
            val state = try {
                val loadedPlugins = PluginManager.loadPlugins(context)
                PluginManageUiState.Ready(
                    loadedPlugins = loadedPlugins,
                    apiVersion = PluginManager.getAppApiVersion(context)
                )
            } catch (throwable: Throwable) {
                Timber.e(throwable, "加载插件列表失败")
                PluginManageUiState.Error(throwable.message ?: "加载插件列表失败", throwable)
            }
            withContext(Dispatchers.Main) {
                internalUiState.emit(state)
            }
        }
    }

    fun launchPlugin(
        pluginInfo: PluginInfo,
        onSuccess: () -> Unit,
        onFailure: (e: Throwable) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                PluginManager.launchPlugin(
                    context = context,
                    pluginInfo = pluginInfo,
                    pluginDataStore = dateStoreRepo.pluginDataStore
                )
            }.onSuccess {
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            }.onFailure {
                withContext(Dispatchers.Main) {
                    Timber.e(it)
                    onFailure(it)
                }
            }
        }
    }

    fun installPlugin(uri: Uri, onSuccess: () -> Unit, onFailure: (Throwable) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                PluginManager.installPlugin(context, uri)
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (throwable: Throwable) {
                Timber.e(throwable)
                withContext(Dispatchers.Main) { onFailure(throwable) }
            }
        }
    }

    fun installPlugin(file: File, onSuccess: () -> Unit, onFailure: (Throwable) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                PluginManager.installPlugin(context, file)
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (throwable: Throwable) {
                Timber.e(throwable)
                withContext(Dispatchers.Main) { onFailure(throwable) }
            }
        }
    }

    fun installPluginFromUrl(url: String, onSuccess: () -> Unit, onFailure: (Throwable) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                require(url.startsWith("http://") || url.startsWith("https://")) {
                    "仅支持 http/https 链接"
                }
                val request = Request.Builder().url(url).build()
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("下载失败: HTTP ${response.code}")
                    }
                    val tempFile = File.createTempFile("plugin_", ".tbp", context.cacheDir)
                    try {
                        response.body.byteStream().use { input ->
                            tempFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (tempFile.length() > MAX_PLUGIN_SIZE) {
                            error("插件文件过大")
                        }
                        PluginManager.installPlugin(context, tempFile)
                    } finally {
                        tempFile.delete()
                    }
                }
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (throwable: Throwable) {
                Timber.e(throwable)
                withContext(Dispatchers.Main) { onFailure(throwable) }
            }
        }
    }

    private val _downloadPluginFilesSF = MutableStateFlow<List<File>>(emptyList())
    val downloadPluginFilesSF = _downloadPluginFilesSF.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(60_000),
        initialValue = emptyList(),
    )

    fun loadDownloadPluginFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            val downloadsDir =
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val files = listOf(downloadsDir, File(downloadsDir, "tvbox"))
                .flatMap { dir ->
                    dir.listFiles()
                        ?.filter {
                            it.isFile &&
                                    it.canRead() &&
                                    it.name.endsWith(PluginManager.PLUGIN_FILE_SUFFIX, ignoreCase = true)
                        }
                        .orEmpty()
                }
            _downloadPluginFilesSF.value = files
        }
    }

    fun uninstallPlugin(pluginInfo: PluginInfo, onSuccess: () -> Unit, onFailure: (Throwable?) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (PluginManager.uninstallPlugin(pluginInfo)) {
                    favoriteMediaDao.deleteByPluginPackage(pluginPackage = pluginInfo.packageName)
                    episodeProgressDao.deleteByPluginPackage(pluginPackage = pluginInfo.packageName)
                    dateStoreRepo.pluginDataStore.edit { prefs ->
                        val keys = prefs.asMap().keys
                        keys.forEach { key ->
                            if (key.name.startsWith(PluginKeyCache.getGlobalKeyPrefix(pluginPackage = pluginInfo.packageName))) {
                                prefs.remove(key)
                            }
                        }
                    }
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        onFailure(null)
                    }
                }
            } catch (throwable: Throwable) {
                Timber.e(throwable)
                withContext(Dispatchers.Main) {
                    onFailure(throwable)
                }
            }
        }
    }

    fun deleteFile(file: File, onSuccess: () -> Unit, onFailure: (Throwable?) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (file.deleteRecursively()) {
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        onFailure(null)
                    }
                }
            } catch (throwable: Throwable) {
                Timber.e(throwable)
                withContext(Dispatchers.Main) {
                    onFailure(throwable)
                }
            }
        }
    }

    init {
        viewModelScope.launch {
            val state = PluginManager.initState.first {
                it is PluginManager.InitState.Ready || it is PluginManager.InitState.Failed
            }
            when (state) {
                is PluginManager.InitState.Failed -> internalUiState.emit(
                    PluginManageUiState.Error(
                        error = state.error.message ?: "初始化插件管理器失败",
                        exception = state.error
                    )
                )

                else -> refreshPluginInfoList()
            }
        }
    }

    private companion object {
        const val MAX_PLUGIN_SIZE = 200L * 1024 * 1024
    }
}

@Immutable
sealed interface PluginManageUiState {
    data object Loading : PluginManageUiState
    data class Error(val error: String, val exception: Throwable? = null) : PluginManageUiState
    data class Ready(val loadedPlugins: LoadedPlugins, val apiVersion: Int) : PluginManageUiState
}