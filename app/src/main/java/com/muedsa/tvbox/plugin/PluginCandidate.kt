package com.muedsa.tvbox.plugin

import java.io.File

/**
 * 待安装插件的候选信息。由 [PluginManager.inspectPlugin] 生成，
 * 只有在用户确认后才通过 [PluginManager.installPlugin] 落盘。
 */
data class PluginCandidate(
    val file: File,
    val info: PluginInfo,
    val signerSha256: String,
    val sizeBytes: Long,
    /** file 是否为临时文件（来自 content:// 或 URL 下载），取消/安装后需要清理。 */
    val temporary: Boolean,
)
