package com.bilimusic.ui.screens.firstlaunch

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bilimusic.BiliMusicApp
import com.bilimusic.data.api.BilibiliApiClient
import com.bilimusic.data.api.netease.NeteaseApiClient
import com.bilimusic.data.preferences.AppPreferences
import com.bilimusic.ui.components.StarryBackground
import com.bilimusic.ui.screens.settings.BiliLoginWebView
import com.bilimusic.ui.screens.settings.CookieDialog
import com.bilimusic.ui.screens.settings.NeteaseLoginDialog
import com.bilimusic.ui.screens.settings.SettingsViewModel
import com.bilimusic.ui.screens.settings.SimpleCaptchaWebView
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/**
 * 首次打开引导（三页：免责声明 → 账号绑定 → 个性化）
 * 从 nextgen 项目迁移而来；登录复用原版 Settings 的登录流程。
 */
@Composable
fun FirstLaunchScreen(
    preferences: AppPreferences,
    onComplete: () -> Unit
) {
    val viewModel: FirstLaunchViewModel = viewModel()
    val settingsViewModel: SettingsViewModel = hiltViewModel()
    val settingsUiState by settingsViewModel.uiState.collectAsState()

    val pagerState = rememberPagerState(pageCount = { 3 })

    // 登录对话框状态（复用原版 Settings 登录）
    var showCookieDialog by remember { mutableStateOf(false) }
    var showBiliLoginWebView by remember { mutableStateOf(false) }
    var showCaptcha by remember { mutableStateOf(false) }
    var captchaUrl by remember { mutableStateOf("") }
    var captchaPhone by remember { mutableStateOf("") }

    // Captured at composable level so it can be used inside plain (non-composable) lambdas.
    val applicationScope = (LocalContext.current.applicationContext as BiliMusicApp)
        .applicationScope

    val accepted by viewModel.disclaimerAccepted.collectAsState()
    val cooldown by viewModel.cooldownRemaining.collectAsState()
    val currentPage by viewModel.currentPage.collectAsState()

    // Animate pager to match ViewModel page
    LaunchedEffect(currentPage) {
        if (currentPage != pagerState.currentPage) {
            pagerState.animateScrollToPage(currentPage)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Starry background layer
        StarryBackground(starCount = 150)

        // Content
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = false // Controlled by buttons only
        ) { page ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val pageOffset = (
                                pagerState.currentPage - page + pagerState.currentPageOffsetFraction
                                ).absoluteValue.coerceIn(0f, 1f)
                        alpha = 1f - pageOffset * 0.5f
                        scaleX = 1f - pageOffset * 0.08f
                        scaleY = 1f - pageOffset * 0.08f
                    }
            ) {
                when (page) {
                    0 -> DisclaimerPage(
                        accepted = accepted,
                        cooldownRemaining = cooldown,
                        onAcceptChanged = { viewModel.setDisclaimerAccepted(it) },
                        onNext = { viewModel.goToNextPage() }
                    )
                    1 -> AccountBindingPage(
                        bilibiliBound = BilibiliApiClient.userCookie.isNotBlank(),
                        neteaseBound = NeteaseApiClient.hasLogin(),
                        onBilibiliLogin = { showCookieDialog = true },
                        onNeteaseLogin = { settingsViewModel.showNeteaseLogin() },
                        onNext = { viewModel.goToNextPage() },
                        onSkip = { viewModel.goToNextPage() }
                    )
                    2 -> PersonalizationPage(
                        preferences = preferences,
                        selectedThemeMode = viewModel.selectedThemeMode.collectAsState().value,
                        onThemeModeChanged = { viewModel.setThemeMode(it) },
                        onStart = {
                            // Persist theme + first-launch-done on the app-level scope so the
                            // writes always complete even after this screen leaves composition.
                            applicationScope.launch {
                                preferences.setThemeMode(viewModel.selectedThemeMode.value)
                                preferences.setFirstLaunchDone()
                            }
                            onComplete()
                        }
                    )
                }

                // Back button overlay for pages 2 & 3
                if (page > 0) {
                    IconButton(
                        onClick = { viewModel.goToPreviousPage() },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }

        // Page indicator
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(3) { index ->
                val isCurrentPage = pagerState.currentPage == index
                val width by animateDpAsState(
                    targetValue = if (isCurrentPage) 24.dp else 8.dp,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow
                    ),
                    label = "indicator_width_$index"
                )
                val color by animateColorAsState(
                    targetValue = if (isCurrentPage) Color.White
                    else Color.White.copy(alpha = 0.4f),
                    animationSpec = tween(300),
                    label = "indicator_color_$index"
                )

                Box(
                    modifier = Modifier
                        .width(width)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(color)
                )
            }
        }

        // ===== 复用原版 Settings 的登录对话框 =====
        if (showCookieDialog) {
            CookieDialog(
                currentCookie = settingsUiState.bilibiliCookie,
                onConfirm = { settingsViewModel.loginWithCookie(it); showCookieDialog = false },
                onDismiss = { showCookieDialog = false },
                onCaptchaNeeded = { url, phone ->
                    showCookieDialog = false
                    captchaUrl = url
                    captchaPhone = phone
                    showCaptcha = true
                },
                onWebLogin = { showBiliLoginWebView = true }
            )
        }
        if (showCaptcha) {
            val scope = rememberCoroutineScope()
            SimpleCaptchaWebView(
                url = captchaUrl,
                phone = captchaPhone,
                onDismiss = { showCaptcha = false },
                onSmsSent = {
                    showCaptcha = false
                    scope.launch {
                        val (ok, _) = com.bilimusic.data.api.BilibiliLoginClient.sendSmsCode(captchaPhone)
                        if (ok) showCookieDialog = true
                    }
                }
            )
        }
        if (showBiliLoginWebView) {
            BiliLoginWebView(
                onDismiss = { showBiliLoginWebView = false },
                onLoginSuccess = { cookie ->
                    showBiliLoginWebView = false
                    settingsViewModel.loginWithCookie(cookie)
                }
            )
        }
        if (settingsUiState.showNeteaseLoginDialog) {
            NeteaseLoginDialog(
                onDismiss = { settingsViewModel.hideNeteaseLogin() },
                onLoginSuccess = { settingsViewModel.neteaseLoginWithCookie(it) },
                onLogout = { settingsViewModel.logoutNetease() },
                isLoggedIn = settingsUiState.netseaseLoggedIn,
                nickname = settingsUiState.neteaseNickname
            )
        }
    }
}
