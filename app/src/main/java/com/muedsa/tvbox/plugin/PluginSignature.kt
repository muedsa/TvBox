package com.muedsa.tvbox.plugin

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import timber.log.Timber
import java.security.MessageDigest

object PluginSignature {

    /**
     * 读取 APK 签名证书的 SHA-256 指纹。
     * 多签名时按签名内容排序后拼接再哈希，保证同一组证书得到稳定结果。
     */
    fun certSha256(context: Context, apkPath: String): String? {
        val archiveInfo = context.packageManager.getPackageArchiveInfo(apkPath, signatureFlags())
            ?: return null
        val current: List<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.signingInfo?.apkContentsSigners?.toList().orEmpty()
        } else {
            emptyList()
        }
        @Suppress("DEPRECATION")
        val legacy: List<Signature> = archiveInfo.signatures?.toList().orEmpty()
        Timber.d(
            "PluginSignature archiveSigningInfo=%s currentSigners=%d legacySigners=%d",
            archiveInfo.signingInfo != null,
            current.size,
            legacy.size,
        )
        val signatures = current.ifEmpty { legacy }
        if (signatures.isEmpty()) return null
        val digest = MessageDigest.getInstance("SHA-256")
        signatures
            .map { it.toByteArray() }
            .sortedBy { it.contentToString() }
            .forEach { digest.update(it) }
        return digest.digest().joinToString("") { byte -> "%02X".format(byte) }
    }

    /** 用于界面展示的指纹（AA:BB:CC…），默认截取前 8 字节。 */
    fun formatForDisplay(fingerprint: String, full: Boolean = false): String {
        val hex = if (full) fingerprint else fingerprint.take(16)
        val suffix = if (!full && fingerprint.length > 16) "…" else ""
        return hex.chunked(2).joinToString(":") + suffix
    }

    private fun signatureFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES or
                    @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
}
