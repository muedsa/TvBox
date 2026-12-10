package com.muedsa.tvbox.plugin

/**
 * 插件宿主运行时状态。单一活动插件：Running 最多一个。
 */
sealed interface PluginRuntimeState {
    data object Idle : PluginRuntimeState
    data class Launching(val packageName: String) : PluginRuntimeState
    data class Running(val plugin: Plugin) : PluginRuntimeState
    data class Failed(val packageName: String?, val error: Throwable) : PluginRuntimeState
}

class PluginNotReadyException(message: String) : IllegalStateException(message)
