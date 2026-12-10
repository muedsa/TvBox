package com.muedsa.tvbox

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.lifecycle.lifecycleScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import com.muedsa.compose.tv.theme.TvTheme
import com.muedsa.compose.tv.widget.FillTextScreen
import com.muedsa.tvbox.plugin.PluginCandidate
import com.muedsa.tvbox.plugin.PluginManager
import com.muedsa.tvbox.plugin.PluginTrustStore
import com.muedsa.tvbox.screens.manage.PluginInstallConfirmContent
import com.muedsa.tvbox.tool.IPv6Checker
import com.muedsa.util.AppUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

class InstallPluginActivity : ComponentActivity() {

    private var uiState by mutableStateOf<InstallUiState>(InstallUiState.Loading)
    private var candidateRef: PluginCandidate? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        setContent {
            TvTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RectangleShape,
                    colors = SurfaceDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                ) {
                    val state = uiState
                    if (state is InstallUiState.Finished) {
                        LaunchedEffect(state) {
                            delay(1500L)
                            finish()
                        }
                    }
                    when (state) {
                        InstallUiState.Loading -> FillTextScreen("正在解析插件…")
                        InstallUiState.Installing -> FillTextScreen("正在安装插件…")
                        is InstallUiState.Confirm -> PluginInstallConfirmContent(
                            candidate = state.candidate,
                            pinnedSigner = state.pinnedSigner,
                            apiCompatible = PluginManager.isApiCompatible(
                                applicationContext,
                                state.candidate.info.apiVersion,
                            ),
                            installed = state.installed,
                            debuggable = AppUtil.debuggable(applicationContext),
                            onConfirm = { install(state.candidate) },
                            onCancel = { cancel(state.candidate) },
                            onUninstallOld = { uninstallOld(state.candidate) },
                        )

                        is InstallUiState.Finished -> FillTextScreen("✅ ${state.message}")
                        is InstallUiState.Failed -> FillTextScreen("❌ ${state.message}")
                    }
                }
            }
        }
        lifecycleScope.launch { prepare(uri) }
    }

    override fun onDestroy() {
        candidateRef?.takeIf { it.temporary }?.file?.delete()
        candidateRef = null
        super.onDestroy()
    }

    private suspend fun prepare(uri: Uri) {
        val context = applicationContext
        val iPv6Status = withContext(Dispatchers.IO) {
            runCatching { IPv6Checker.checkIPv6Support() }
                .getOrDefault(IPv6Checker.IPv6Status.NO_IPV6_CONNECTION)
        }
        if (!PluginManager.init(context, iPv6Status)) {
            val error = (PluginManager.initState.value as? PluginManager.InitState.Failed)?.error
            uiState = InstallUiState.Failed(error?.message ?: "插件管理器初始化失败")
            return
        }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val candidate = PluginManager.inspectPlugin(context, uri)
                val pinnedSigner = PluginTrustStore.pinned(context, candidate.info.packageName)
                val installed = File(
                    PluginManager.getPluginDir(),
                    candidate.info.packageName + PluginManager.PLUGIN_FILE_SUFFIX,
                ).exists()
                Triple(candidate, pinnedSigner, installed)
            }
        }
        result.onSuccess { (candidate, pinnedSigner, installed) ->
            candidateRef = candidate
            uiState = InstallUiState.Confirm(
                candidate = candidate,
                pinnedSigner = pinnedSigner,
                installed = installed,
            )
        }.onFailure {
            Timber.e(it, "解析插件失败")
            uiState = InstallUiState.Failed(it.message ?: "解析插件失败")
        }
    }

    private fun install(candidate: PluginCandidate) {
        uiState = InstallUiState.Installing
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { PluginManager.installPlugin(applicationContext, candidate) }
            }
            cleanup(candidate)
            result.onSuccess {
                uiState = InstallUiState.Finished(getString(R.string.plugin_install_success))
            }.onFailure {
                Timber.e(it, "安装插件失败")
                uiState = InstallUiState.Failed(it.message ?: getString(R.string.plugin_install_failed))
            }
        }
    }

    private fun uninstallOld(candidate: PluginCandidate) {
        uiState = InstallUiState.Installing
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    PluginManager.uninstallPluginByPackage(
                        applicationContext,
                        candidate.info.packageName,
                    )
                }
            }
            cleanup(candidate)
            result.onSuccess {
                uiState = InstallUiState.Finished("已卸载旧版本，请重新选择文件安装")
            }.onFailure {
                Timber.e(it, "卸载旧版本失败")
                uiState = InstallUiState.Failed(it.message ?: "卸载旧版本失败")
            }
        }
    }

    private fun cancel(candidate: PluginCandidate) {
        cleanup(candidate)
        finish()
    }

    private fun cleanup(candidate: PluginCandidate) {
        if (candidate.temporary) {
            candidate.file.delete()
        }
        if (candidateRef === candidate) {
            candidateRef = null
        }
    }

    private sealed interface InstallUiState {
        data object Loading : InstallUiState
        data class Confirm(
            val candidate: PluginCandidate,
            val pinnedSigner: String?,
            val installed: Boolean,
        ) : InstallUiState

        data object Installing : InstallUiState
        data class Finished(val message: String) : InstallUiState
        data class Failed(val message: String) : InstallUiState
    }
}
