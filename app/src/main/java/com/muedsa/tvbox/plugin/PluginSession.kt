package com.muedsa.tvbox.plugin

import dalvik.system.PathClassLoader

/**
 * 一次插件加载的会话：固定实例 + 创建它的 ClassLoader。
 * 销毁时先通知插件（协作式清理），再丢弃引用等待 GC。
 */
class PluginSession(
    val plugin: Plugin,
    val classLoader: PathClassLoader,
) {
    val pluginInfo: PluginInfo get() = plugin.pluginInfo

    fun matches(other: PluginInfo): Boolean =
        pluginInfo.packageName == other.packageName &&
                pluginInfo.versionCode == other.versionCode &&
                pluginInfo.sourcePath == other.sourcePath

    suspend fun destroy() {
        plugin.pluginInstance.onDestroy()
    }
}
