package com.muedsa.tvbox.screens.manage

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.muedsa.compose.tv.focusOnInitial
import com.muedsa.compose.tv.widget.FullWidthDialogProperties
import com.muedsa.tvbox.R
import com.muedsa.tvbox.plugin.PluginCandidate
import com.muedsa.tvbox.plugin.PluginManager
import com.muedsa.tvbox.plugin.PluginSignature
import com.muedsa.tvbox.plugin.PluginTrustStore
import com.muedsa.util.AppUtil
import java.io.File

/**
 * 应用内安装确认：读取信任状态后弹出全屏确认框。
 */
@Composable
fun PluginInstallConfirmHost(
    candidate: PluginCandidate,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onUninstallOld: () -> Unit,
) {
    val context = LocalContext.current
    var pinnedSigner by remember(candidate) { mutableStateOf<String?>(null) }
    var installed by remember(candidate) { mutableStateOf(false) }
    var ready by remember(candidate) { mutableStateOf(false) }

    LaunchedEffect(candidate) {
        pinnedSigner = PluginTrustStore.pinned(context, candidate.info.packageName)
        installed = File(
            PluginManager.getPluginDir(),
            candidate.info.packageName + PluginManager.PLUGIN_FILE_SUFFIX,
        ).exists()
        ready = true
    }
    if (!ready) return

    Dialog(
        onDismissRequest = onCancel,
        properties = FullWidthDialogProperties(dismissOnClickOutside = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            colors = SurfaceDefaults.colors(
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
            ),
        ) {
            PluginInstallConfirmContent(
                candidate = candidate,
                pinnedSigner = pinnedSigner,
                apiCompatible = PluginManager.isApiCompatible(context, candidate.info.apiVersion),
                installed = installed,
                debuggable = AppUtil.debuggable(context),
                onConfirm = onConfirm,
                onCancel = onCancel,
                onUninstallOld = onUninstallOld,
            )
        }
    }
}

@Composable
fun PluginInstallConfirmContent(
    candidate: PluginCandidate,
    pinnedSigner: String?,
    apiCompatible: Boolean,
    installed: Boolean,
    debuggable: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onUninstallOld: () -> Unit,
) {
    val context = LocalContext.current
    val risks = stringArrayResource(R.array.plugin_install_risks).toList()
    val signatureChanged = pinnedSigner != null && pinnedSigner != candidate.signerSha256
    val blocked = signatureChanged && !debuggable
    val isUpdate = pinnedSigner != null && !signatureChanged
    val signerStatus = when {
        pinnedSigner == null -> stringResource(R.string.plugin_install_signer_first)
        signatureChanged -> stringResource(R.string.plugin_install_signer_changed)
        else -> ""
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 32.dp),
    ) {
        Text(
            text = stringResource(
                if (isUpdate) R.string.plugin_install_update_title else R.string.plugin_install_title
            ),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(16.dp))

        MetaRow(
            label = stringResource(R.string.plugin_install_label_package),
            value = candidate.info.packageName,
        )
        MetaRow(
            label = stringResource(R.string.plugin_install_label_version),
            value = "${candidate.info.versionName} (${candidate.info.versionCode})",
        )
        MetaRow(
            label = stringResource(R.string.plugin_install_label_api),
            value = candidate.info.apiVersion.toString(),
        )
        MetaRow(
            label = stringResource(R.string.plugin_install_label_size),
            value = Formatter.formatFileSize(context, candidate.sizeBytes),
        )
        MetaRow(
            label = stringResource(R.string.plugin_install_label_signer),
            value = PluginSignature.formatForDisplay(candidate.signerSha256) +
                    if (signerStatus.isEmpty()) "" else "  $signerStatus",
        )

        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.plugin_install_warning_title),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            items(risks) { risk ->
                Text(
                    modifier = Modifier.padding(vertical = 4.dp),
                    text = "· $risk",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        if (blocked) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.plugin_install_signer_changed_guide),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!apiCompatible) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.plugin_install_api_incompatible),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (debuggable) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.plugin_install_debug_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = onCancel) {
                Text(stringResource(R.string.plugin_install_cancel))
            }
            Spacer(modifier = Modifier.width(16.dp))
            if (blocked) {
                if (installed) {
                    Button(onClick = onUninstallOld) {
                        Text(stringResource(R.string.plugin_install_uninstall_old))
                    }
                }
            } else {
                Button(
                    modifier = Modifier.focusOnInitial(),
                    onClick = onConfirm,
                    enabled = apiCompatible,
                ) {
                    Text(
                        stringResource(
                            if (isUpdate) R.string.plugin_install_update_confirm
                            else R.string.plugin_install_confirm
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Text(
            modifier = Modifier.width(88.dp),
            text = label,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = value,
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
