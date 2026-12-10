package com.muedsa.tvbox.screens.manage

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.muedsa.compose.tv.theme.outline
import com.muedsa.compose.tv.widget.RightSideDrawerController
import com.muedsa.compose.tv.widget.ToastMessageBoxController
import com.muedsa.tvbox.plugin.PluginCandidate
import java.io.File

private enum class InstallMode {
    Menu,
    Download,
    Url,
    Permission,
}

fun popPluginInstall(
    drawerController: RightSideDrawerController,
    toastController: ToastMessageBoxController,
    pluginManageScreenViewModel: PluginManageScreenViewModel,
    onCandidateReady: (PluginCandidate) -> Unit,
) {
    drawerController.pop {
        val context = LocalContext.current
        val activity = context as? Activity
        val downloadFiles by pluginManageScreenViewModel.downloadPluginFilesSF.collectAsState()
        var mode by remember { mutableStateOf(InstallMode.Menu) }
        var installing by remember { mutableStateOf(false) }
        var url by rememberSaveable { mutableStateOf("") }
        val canPickFile = remember { canOpenDocumentPicker(context) }

        fun onCandidate(candidate: PluginCandidate) {
            installing = false
            drawerController.close()
            onCandidateReady(candidate)
        }

        fun onPrepareFailed(throwable: Throwable) {
            installing = false
            toastController.error(throwable)
        }

        val pickerLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                installing = true
                pluginManageScreenViewModel.prepareCandidate(
                    uri = uri,
                    onReady = { onCandidate(it) },
                    onFailure = { onPrepareFailed(it) },
                )
            }
        }

        val readPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                pluginManageScreenViewModel.loadDownloadPluginFiles()
                mode = InstallMode.Download
            } else {
                toastController.warning("未授予存储读取权限，无法扫描下载目录")
            }
        }

        fun openDownloadList() {
            if (DownloadsAccess.isGranted(context)) {
                pluginManageScreenViewModel.loadDownloadPluginFiles()
                mode = InstallMode.Download
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                mode = InstallMode.Permission
            } else {
                readPermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }

        fun openFilePicker() {
            try {
                pickerLauncher.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                toastController.warning("当前设备没有文件选择器")
            }
        }

        fun openAllFilesSettings() {
            val intent = DownloadsAccess.allFilesSettings(context)
            if (activity == null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                (activity ?: context).startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                toastController.warning("无法打开授权页面，请在系统设置中手动允许「所有文件访问」")
                mode = InstallMode.Menu
            }
        }

        // 从系统设置返回后自动继续读取下载目录
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner, mode) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME &&
                    mode == InstallMode.Permission &&
                    DownloadsAccess.isGranted(context)
                ) {
                    pluginManageScreenViewModel.loadDownloadPluginFiles()
                    mode = InstallMode.Download
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        BackHandler(enabled = mode != InstallMode.Menu) {
            mode = InstallMode.Menu
        }

        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .fillMaxHeight(),
        ) {
            Text(
                text = when (mode) {
                    InstallMode.Menu -> "安装插件"
                    InstallMode.Download -> "从下载目录安装"
                    InstallMode.Url -> "从链接安装"
                    InstallMode.Permission -> "需要文件访问权限"
                },
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(16.dp))

            when (mode) {
                InstallMode.Menu -> InstallMenu(
                    canPickFile = canPickFile,
                    onDownload = { openDownloadList() },
                    onUrl = { mode = InstallMode.Url },
                    onPickFile = { openFilePicker() },
                )

                InstallMode.Permission -> InstallPermissionGuide(
                    onOpenSettings = { openAllFilesSettings() },
                    onUseUrl = { mode = InstallMode.Url },
                    onBack = { mode = InstallMode.Menu },
                )

                InstallMode.Download -> InstallDownloadList(
                    files = downloadFiles,
                    installing = installing,
                    onInstall = { file ->
                        installing = true
                        pluginManageScreenViewModel.prepareCandidate(
                            file = file,
                            onReady = { onCandidate(it) },
                            onFailure = { onPrepareFailed(it) },
                        )
                    },
                    onRefresh = { pluginManageScreenViewModel.loadDownloadPluginFiles() },
                    onBack = { mode = InstallMode.Menu },
                )

                InstallMode.Url -> InstallUrlInput(
                    url = url,
                    onUrlChange = { url = it },
                    installing = installing,
                    onInstall = {
                        installing = true
                        pluginManageScreenViewModel.prepareCandidateFromUrl(
                            url = url.trim(),
                            onReady = { onCandidate(it) },
                            onFailure = { onPrepareFailed(it) },
                        )
                    },
                    onBack = { mode = InstallMode.Menu },
                )
            }
        }
    }
}

@Composable
private fun InstallMenu(
    canPickFile: Boolean,
    onDownload: () -> Unit,
    onUrl: () -> Unit,
    onPickFile: () -> Unit,
) {
    Column(modifier = Modifier.width(340.dp)) {
        InstallOption(
            title = "从下载目录安装",
            subtitle = "扫描 Download 目录中的 .tbp 文件",
            onClick = onDownload,
        )
        Spacer(modifier = Modifier.height(10.dp))
        InstallOption(
            title = "从链接安装",
            subtitle = "输入插件下载地址（http/https）",
            onClick = onUrl,
        )
        if (canPickFile) {
            Spacer(modifier = Modifier.height(10.dp))
            InstallOption(
                title = "选择文件",
                subtitle = "使用系统文件选择器",
                onClick = onPickFile,
            )
        }
    }
}

@Composable
private fun InstallOption(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                modifier = Modifier.fillMaxWidth(),
                text = subtitle,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InstallPermissionGuide(
    onOpenSettings: () -> Unit,
    onUseUrl: () -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.width(340.dp)) {
        Text(
            text = "读取 Download 目录需要授予「所有文件访问」权限。",
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "也可以改用「从链接安装」，或在文件管理器中打开 .tbp 安装。",
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onOpenSettings) {
                Text("去授权")
            }
            Button(onClick = onUseUrl) {
                Text("改用链接")
            }
            Button(onClick = onBack) {
                Text("返回")
            }
        }
    }
}

@Composable
private fun InstallDownloadList(
    files: List<File>,
    installing: Boolean,
    onInstall: (File) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.width(340.dp)) {
        if (files.isEmpty()) {
            Text(
                text = "没有在下载目录找到 .tbp 文件",
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            LazyColumn(modifier = Modifier.height(220.dp)) {
                items(files, key = { it.absolutePath }) { file ->
                    InstallOption(
                        title = file.name,
                        subtitle = file.parent ?: "",
                        onClick = {
                            if (!installing) {
                                onInstall(file)
                            }
                        },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
        if (installing) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "正在安装，请稍候...",
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onRefresh, enabled = !installing) {
                Text("重新扫描")
            }
            Button(onClick = onBack) {
                Text("返回")
            }
        }
    }
}

@Composable
private fun InstallUrlInput(
    url: String,
    onUrlChange: (String) -> Unit,
    installing: Boolean,
    onInstall: () -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.width(340.dp)) {
        Text(
            text = "插件下载地址",
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            value = url,
            onValueChange = onUrlChange,
            singleLine = true,
            enabled = !installing,
            textStyle = MaterialTheme.typography.bodyMedium,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.outline,
                cursorColor = MaterialTheme.colorScheme.onSurface,
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "支持 http/https 直链，下载后安装到内部。",
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodySmall,
        )
        if (installing) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "正在下载并安装，请稍候...",
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onInstall,
                enabled = !installing && url.isNotBlank(),
            ) {
                Text("安装")
            }
            Button(onClick = onBack) {
                Text("返回")
            }
        }
    }
}
