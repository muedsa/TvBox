package com.muedsa.tvbox.plugin

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.pluginTrustDataStore: DataStore<Preferences> by preferencesDataStore(name = "plugin_trust")

/**
 * 按包名钉住首次安装时确认过的签名指纹（TOFU）。
 * 同一包名的后续安装/启动必须使用相同签名，除非用户卸载后重新安装。
 */
object PluginTrustStore {

    private fun key(packageName: String) = stringPreferencesKey("pin:$packageName")

    suspend fun pinned(context: Context, packageName: String): String? =
        context.pluginTrustDataStore.data.first()[key(packageName)]

    suspend fun pin(context: Context, packageName: String, fingerprint: String) {
        context.pluginTrustDataStore.edit { it[key(packageName)] = fingerprint }
    }

    suspend fun unpin(context: Context, packageName: String) {
        context.pluginTrustDataStore.edit { it.remove(key(packageName)) }
    }
}
