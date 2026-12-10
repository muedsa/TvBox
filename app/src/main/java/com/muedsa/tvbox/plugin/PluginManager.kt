package com.muedsa.tvbox.plugin

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.pm.PackageInfoCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.muedsa.tvbox.api.plugin.IPlugin
import com.muedsa.tvbox.api.plugin.TvBoxContext
import com.muedsa.tvbox.store.PluginPerfStore
import com.muedsa.tvbox.tool.IPv6Checker
import com.muedsa.util.AppUtil
import dalvik.system.PathClassLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream


object PluginManager {
    private val mutex = Mutex()

    sealed interface InitState {
        data object Idle : InitState
        data object Loading : InitState
        data object Ready : InitState
        data class Failed(val error: Throwable) : InitState
    }

    private val _initState = MutableStateFlow<InitState>(InitState.Idle)
    val initState: StateFlow<InitState> = _initState.asStateFlow()

    const val PLUGIN_META_KEY = "tv_box_plugin_key"
    const val PLUGIN_META_API_VERSION_KEY = "tv_box_plugin_api_version"
    const val PLUGIN_META_ENTRY_POINT_KEY = "tv_box_plugin_entry_point_impl"
    const val PLUGIN_META_KEY_VALUE = "com.muedsa.tvbox"

    const val PLUGIN_FILE_SUFFIX = ".tbp"
    private const val MIN_SUPPORTED_PLUGIN_API = 1
    private const val MAX_PLUGIN_SIZE = 200L * 1024 * 1024
    private lateinit var pluginDir: File
    private lateinit var pluginOATDir: File
    lateinit var sharedTvBoxContext: SharedTvBoxContext
    private var initialized: Boolean = false

    private var _session: PluginSession? = null
    private val _runtimeState = MutableStateFlow<PluginRuntimeState>(PluginRuntimeState.Idle)
    val runtimeState: StateFlow<PluginRuntimeState> = _runtimeState
    private val _pluginFlow: MutableStateFlow<Plugin?> = MutableStateFlow(null)
    val pluginFlow: StateFlow<Plugin?> = _pluginFlow

    private fun setRuntimeState(state: PluginRuntimeState) {
        _runtimeState.value = state
        _pluginFlow.value = (state as? PluginRuntimeState.Running)?.plugin
    }

    fun getCurrentPlugin(): Plugin =
        _session?.plugin ?: throw PluginNotReadyException("插件还未启动")

    suspend fun init(context: Context, iPv6Status: IPv6Checker.IPv6Status): Boolean = mutex.withLock {
        if (initialized) return@withLock true
        _initState.value = InitState.Loading
        try {
            // 插件可执行载荷放内部存储；旧版外部目录的插件在下方迁移
            pluginDir = File(context.filesDir, "plugins")
            if (!pluginDir.exists() && !pluginDir.mkdirs()) {
                error("无法创建插件目录: ${pluginDir.absolutePath}")
            }
            Timber.i("init PluginManager pluginDir:${pluginDir.absolutePath}")
            pluginOATDir = pluginDir.resolve("oat")
            Timber.i("init PluginManager pluginOATDir:${pluginOATDir.absolutePath}")
            sharedTvBoxContext = SharedTvBoxContext(
                screenWidth = context.resources.configuration.screenWidthDp,
                screenHeight = context.resources.configuration.screenHeightDp,
                debug = AppUtil.debuggable(context),
                iPv6Status = iPv6Status
            )
            Timber.i("init PluginManager $sharedTvBoxContext")
            migrateLegacyPlugins(context)
            initialized = true
            _initState.value = InitState.Ready
            true
        } catch (throwable: Throwable) {
            if (throwable is CancellationException) throw throwable
            Timber.e(throwable, "init PluginManager error")
            _initState.value = InitState.Failed(throwable)
            false
        }
    }

    fun isInit(): Boolean = initialized

    fun getPluginDir() = pluginDir

    @SuppressLint("QueryPermissionsNeeded")
    suspend fun loadPlugins(context: Context): LoadedPlugins = mutex.withLock {
        val packageManager = context.packageManager
        val pluginMap = mutableMapOf<String, PluginInfo>()
        Timber.d("插件目录: ${pluginDir.absolutePath}")
        val invalidFiles = mutableListOf<File>()
        pluginDir.listFiles()
            ?.filter {
                if (!it.isFile) {
                    Timber.d("扫描到非文件 ${it.name}")
                    invalidFiles.add(it)
                    return@filter false
                }
                if (!it.absolutePath.endsWith(PLUGIN_FILE_SUFFIX)) {
                    Timber.d("扫描到非插件文件 ${it.name}")
                    invalidFiles.add(it)
                    return@filter false
                }
                if (!it.canRead()) {
                    Timber.d("扫描到无文件读取权限插件 ${it.name}")
                    invalidFiles.add(it)
                    return@filter false
                }
                return@filter true
            }?.forEach { pluginFile ->
                runCatching {
                    Timber.d("尝试加载插件 ${pluginFile.name}")
                    parsePluginInfo(packageManager, pluginFile.absolutePath)
                        .also {
                            pluginMap[it.packageName] = it
                        }
                }.onFailure {
                    Timber.e(it, "加载插件失败 ${pluginFile.absolutePath}")
                }
            }

        if (AppUtil.debuggable(context)) {
            packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { it.packageName != "com.muedsa.tvbox" && it.packageName != "com.muedsa.tvbox.debug" }
                .filter { it.metaData?.getString(PLUGIN_META_KEY) == PLUGIN_META_KEY_VALUE }
                .forEach { info ->
                    val path = info.sourceDir
                    Timber.d("尝试加载外部插件 $path")
                    kotlin.runCatching {
                        parsePluginInfo(packageManager, path).also {
                            it.isExternalPlugin = true
                            pluginMap[it.packageName] = it
                        }
                    }.onFailure {
                        Timber.e(it, "加载外部插件失败 ${info.packageName}")
                    }
                }
        }

        return@withLock LoadedPlugins(
            plugins = pluginMap.values.toList(),
            invalidFiles = invalidFiles
        )
    }

    private fun parsePluginInfo(
        packageManager: PackageManager,
        pluginPackagePath: String
    ): PluginInfo {
        val packageArchiveInfo =
            packageManager.getPackageArchiveInfo(pluginPackagePath, PackageManager.GET_META_DATA)
                ?: throw RuntimeException("不能解析插件文件 $pluginPackagePath")
        packageArchiveInfo.applicationInfo?.apply {
            if (publicSourceDir.isNullOrEmpty())
                publicSourceDir = pluginPackagePath
            if (sourceDir.isNullOrEmpty())
                sourceDir = pluginPackagePath
        }
        return parsePluginInfo(packageManager, packageArchiveInfo)
    }

    private fun parsePluginInfo(
        packageManager: PackageManager,
        pluginPackageInfo: PackageInfo
    ): PluginInfo {
        val pluginApplicationInfo = pluginPackageInfo.applicationInfo!!
        val apiVersion = pluginApplicationInfo.metaData.getInt(PLUGIN_META_API_VERSION_KEY, -1)
        if (apiVersion < 1) {
            throw RuntimeException("$PLUGIN_META_API_VERSION_KEY not found")
        }
        val entryPointImpl =
            pluginApplicationInfo.metaData.getString(PLUGIN_META_ENTRY_POINT_KEY)
                ?: throw RuntimeException("$PLUGIN_META_ENTRY_POINT_KEY not found")
        return PluginInfo(
            apiVersion = apiVersion,
            entryPointImpl = entryPointImpl,
            packageName = pluginApplicationInfo.packageName,
            name = pluginApplicationInfo.loadLabel(packageManager).toString(),
            versionName = pluginPackageInfo.versionName ?: "",
            versionCode = PackageInfoCompat.getLongVersionCode(pluginPackageInfo),
            icon = pluginApplicationInfo.loadIcon(packageManager),
            sourcePath = pluginApplicationInfo.sourceDir
        )
    }

    suspend fun launchPlugin(
        context: Context,
        pluginInfo: PluginInfo,
        pluginDataStore: DataStore<Preferences>
    ): Plugin = mutex.withLock {
        val current = _session
        if (current != null && current.matches(pluginInfo)) {
            // 同一插件复用实例，只重新通知前台，避免重复 onInit
            current.plugin.pluginInstance.onLaunched()
            return@withLock current.plugin
        }
        current?.let { stopSession(it) }

        setRuntimeState(PluginRuntimeState.Launching(pluginInfo.packageName))
        val session = try {
            createSession(context, pluginInfo, pluginDataStore)
        } catch (throwable: Throwable) {
            if (throwable is CancellationException) {
                setRuntimeState(PluginRuntimeState.Idle)
            } else {
                Timber.e(throwable, "创建插件会话失败")
                setRuntimeState(PluginRuntimeState.Failed(pluginInfo.packageName, throwable))
            }
            throw throwable
        }

        try {
            session.plugin.pluginInstance.onLaunched()
        } catch (throwable: Throwable) {
            withContext(NonCancellable) { stopSession(session) }
            if (throwable is CancellationException) {
                setRuntimeState(PluginRuntimeState.Idle)
            } else {
                Timber.e(throwable, "插件 onLaunched 失败")
                setRuntimeState(PluginRuntimeState.Failed(pluginInfo.packageName, throwable))
            }
            throw throwable
        }

        _session = session
        setRuntimeState(PluginRuntimeState.Running(session.plugin))
        session.plugin
    }

    private suspend fun createSession(
        context: Context,
        pluginInfo: PluginInfo,
        pluginDataStore: DataStore<Preferences>,
    ): PluginSession {
        val pluginFile = File(pluginInfo.sourcePath)
        if (!pluginFile.exists() || !pluginFile.isFile) {
            throw RuntimeException("plugin file not found")
        }
        verifyPluginFile(context, pluginInfo)

        val classLoader = PathClassLoader(pluginFile.path, context.classLoader)
        var pluginInstance: IPlugin? = null
        try {
            val pluginClz = classLoader.loadClass(pluginInfo.entryPointImpl)
            val instance = pluginClz.getDeclaredConstructor(TvBoxContext::class.java)
                .newInstance(
                    sharedTvBoxContext.createTvBoxContext(
                        store = PluginPerfStore(
                            pluginPackage = pluginInfo.packageName,
                            pluginDataStore = pluginDataStore
                        )
                    )
                ) as IPlugin
            pluginInstance = instance
            instance.onInit()
            return PluginSession(
                plugin = Plugin(pluginInfo = pluginInfo, pluginInstance = instance),
                classLoader = classLoader,
            )
        } catch (throwable: Throwable) {
            withContext(NonCancellable) {
                runCatching { pluginInstance?.onDestroy() }
            }
            throw throwable
        }
    }

    private suspend fun stopSession(session: PluginSession) {
        _session = null
        setRuntimeState(PluginRuntimeState.Idle)
        withContext(NonCancellable) {
            runCatching { session.destroy() }
        }
    }

    fun inspectPlugin(
        context: Context,
        file: File,
        temporary: Boolean = false,
    ): PluginCandidate {
        require(file.exists() && file.isFile) { "插件文件不存在" }
        require(file.length() >= 1L && file.length() <= MAX_PLUGIN_SIZE) { "插件文件大小异常" }
        val info = parsePluginInfo(context.packageManager, file.absolutePath)
        val signer = PluginSignature.certSha256(context, file.absolutePath)
            ?: throw IllegalStateException("插件未签名，拒绝安装")
        return PluginCandidate(
            file = file,
            info = info,
            signerSha256 = signer,
            sizeBytes = file.length(),
            temporary = temporary,
        )
    }

    suspend fun inspectPlugin(context: Context, uri: Uri): PluginCandidate {
        val tempFile = withContext(Dispatchers.IO) {
            File.createTempFile("plugin_", ".tbp", context.cacheDir)
        }
        try {
            copyToFile(context = context, uri = uri, file = tempFile)
            return inspectPlugin(context = context, file = tempFile, temporary = true)
        } catch (throwable: Throwable) {
            tempFile.delete()
            throw throwable
        }
    }

    suspend fun copyToFile(context: Context, uri: Uri, file: File) = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(file).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("不能获取文件内容: $uri")
    }

    suspend fun installPlugin(context: Context, candidate: PluginCandidate): PluginInfo = mutex.withLock {
        requireApiCompatible(context, candidate.info.apiVersion)
        val packageName = candidate.info.packageName
        val pinned = PluginTrustStore.pinned(context, packageName)
        if (!AppUtil.debuggable(context) && pinned != null && pinned != candidate.signerSha256) {
            throw IllegalStateException("插件签名与已安装版本不一致，请先卸载旧版本")
        }
        // 覆盖安装前先销毁同包名的运行中会话
        _session?.takeIf { it.pluginInfo.packageName == packageName }?.let { stopSession(it) }
        val target = pluginDir.resolve("$packageName$PLUGIN_FILE_SUFFIX")
        val tempTarget = pluginDir.resolve("$packageName.tmp")
        try {
            candidate.file.copyTo(tempTarget, overwrite = true)
            if (!tempTarget.renameTo(target)) {
                error("安装插件失败")
            }
        } finally {
            if (tempTarget.exists()) tempTarget.delete()
        }
        target.setReadOnly()
        try {
            PluginTrustStore.pin(context, packageName, candidate.signerSha256)
        } catch (throwable: Throwable) {
            target.delete()
            throw throwable
        }

        // 当前会话已在上方销毁；下次启动会使用新文件
        candidate.info.apply { sourcePath = target.absolutePath }
    }

    suspend fun uninstallPlugin(context: Context, pluginInfo: PluginInfo): Boolean = mutex.withLock {
        _session?.takeIf { it.pluginInfo.packageName == pluginInfo.packageName }?.let { stopSession(it) }
        val pluginFile = File(pluginInfo.sourcePath)
        var flag = false
        if (pluginFile.exists()) {
            flag = pluginFile.deleteRecursively()
            if (flag) Timber.d("delete file ${pluginFile.absolutePath}")
            if (pluginOATDir.exists() && pluginOATDir.isDirectory) {
                pluginOATDir.listFiles()
                    ?.filter { it.isDirectory }
                    ?.forEach { childDir ->
                        childDir.listFiles()
                            ?.filter {
                                it.isFile && (it.name == "${pluginInfo.packageName}.odex"
                                        || it.name == "${pluginInfo.packageName}.vdex")
                            }
                            ?.forEach { if (it.deleteRecursively()) Timber.d("delete file ${it.absolutePath}") }
                    }
            }
        }
        PluginTrustStore.unpin(context, pluginInfo.packageName)
        return@withLock flag
    }
    suspend fun uninstallPluginByPackage(context: Context, packageName: String): Boolean = mutex.withLock {
        _session?.takeIf { it.pluginInfo.packageName == packageName }?.let { stopSession(it) }
        val pluginFile = File(pluginDir, "$packageName$PLUGIN_FILE_SUFFIX")
        val flag = if (pluginFile.exists()) pluginFile.deleteRecursively() else true
        PluginTrustStore.unpin(context, packageName)
        flag
    }

    fun isApiCompatible(context: Context, pluginApiVersion: Int): Boolean {
        val appApiVersion = getAppApiVersion(context)
        return appApiVersion >= 1 && pluginApiVersion in MIN_SUPPORTED_PLUGIN_API..appApiVersion
    }

    private fun requireApiCompatible(context: Context, pluginApiVersion: Int) {
        require(isApiCompatible(context, pluginApiVersion)) {
            "插件 API 版本 $pluginApiVersion 与当前应用（${getAppApiVersion(context)}）不兼容"
        }
    }

    private suspend fun verifyPluginFile(context: Context, pluginInfo: PluginInfo) {
        requireApiCompatible(context, pluginInfo.apiVersion)
        if (AppUtil.debuggable(context)) return
        val pinned = PluginTrustStore.pinned(context, pluginInfo.packageName)
            ?: throw IllegalStateException("插件缺少信任记录，请重新安装")
        val actual = PluginSignature.certSha256(context, pluginInfo.sourcePath)
            ?: throw IllegalStateException("插件签名读取失败")
        if (actual != pinned) {
            throw IllegalStateException("插件签名校验失败，已拒绝加载")
        }
    }

    private suspend fun migrateLegacyPlugins(context: Context) {
        val legacyDir = context.getExternalFilesDir("plugins") ?: return
        if (!legacyDir.isDirectory) return
        legacyDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(PLUGIN_FILE_SUFFIX) }
            ?.forEach { legacyFile ->
                val staged = File(pluginDir, "legacy_${legacyFile.name}")
                runCatching {
                    legacyFile.copyTo(staged, overwrite = true)
                    val info = parsePluginInfo(context.packageManager, staged.absolutePath)
                    val fingerprint = PluginSignature.certSha256(context, staged.absolutePath)
                        ?: error("无法读取插件签名")
                    val target = File(pluginDir, "${info.packageName}$PLUGIN_FILE_SUFFIX")
                    if (target.exists()) {
                        staged.delete()
                    } else {
                        if (!staged.renameTo(target)) error("迁移插件失败")
                        target.setReadOnly()
                        if (isApiCompatible(context, info.apiVersion) &&
                            PluginTrustStore.pinned(context, info.packageName) == null
                        ) {
                            PluginTrustStore.pin(context, info.packageName, fingerprint)
                        }
                    }
                    legacyFile.delete()
                }.onFailure {
                    staged.delete()
                    Timber.e(it, "迁移旧插件失败 ${legacyFile.name}")
                }
            }
        runCatching { legacyDir.delete() }
    }

    fun getAppApiVersion(context: Context): Int {
        return context.packageManager.getApplicationInfo(
            context.applicationInfo.packageName,
            PackageManager.GET_META_DATA
        ).metaData.getInt(PLUGIN_META_API_VERSION_KEY, -1)
    }
}