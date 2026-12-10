package com.muedsa.tvbox.screens.manage

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * 读取公共下载目录所需权限：
 * - Android 11+ 需要「所有文件访问」特殊权限（只能跳系统设置授予）
 * - Android 10 及以下需要 READ_EXTERNAL_STORAGE 运行时权限
 */
object DownloadsAccess {

    fun isGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }

    fun allFilesSettings(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
}

/** 当前设备是否有可用的系统文件选择器（部分 TV 固件会裁剪 DocumentsUI）。 */
fun canOpenDocumentPicker(context: Context): Boolean =
    Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
    }.resolveActivity(context.packageManager) != null
