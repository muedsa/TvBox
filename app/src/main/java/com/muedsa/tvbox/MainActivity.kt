package com.muedsa.tvbox

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.WideButton
import com.muedsa.compose.tv.focusOnInitial
import com.muedsa.compose.tv.theme.TvTheme
import com.muedsa.compose.tv.widget.LoadingScreen
import com.muedsa.compose.tv.widget.Scaffold
import com.muedsa.tvbox.plugin.PluginManager
import com.muedsa.tvbox.screens.AppNavigation
import com.muedsa.tvbox.tool.IPv6Checker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        splash.setKeepOnScreenCondition {
            val state = PluginManager.initState.value
            state is PluginManager.InitState.Idle || state is PluginManager.InitState.Loading
        }
        super.onCreate(savedInstanceState)
        startPluginManagerInit()
        setContent {
            TvTheme {
                val state by PluginManager.initState.collectAsStateWithLifecycle()
                when (val current = state) {
                    is PluginManager.InitState.Ready -> {
                        Scaffold {
                            AppNavigation()
                        }
                    }

                    is PluginManager.InitState.Failed -> InitErrorScreen(
                        state = current,
                        onRetry = ::startPluginManagerInit,
                    )

                    else -> LoadingScreen()
                }
            }
        }
    }

    private fun startPluginManagerInit() {
        lifecycleScope.launch {
            // IPv6 探测失败不再阻断初始化
            val iPv6Status = withContext(Dispatchers.IO) {
                runCatching { IPv6Checker.checkIPv6Support() }
                    .getOrDefault(IPv6Checker.IPv6Status.NO_IPV6_CONNECTION)
            }
            PluginManager.init(context = applicationContext, iPv6Status = iPv6Status)
        }
    }
}

@Composable
private fun InitErrorScreen(
    state: PluginManager.InitState.Failed,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "初始化失败",
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = state.error.message ?: state.error.javaClass.name,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        WideButton(
            modifier = Modifier.focusOnInitial(),
            onClick = onRetry,
            title = { Text(text = "重试") },
        )
    }
}
