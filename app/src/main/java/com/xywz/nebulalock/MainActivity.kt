package com.xywz.nebulalock

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xywz.nebulalock.ui.home.HomeScreen
import com.xywz.nebulalock.ui.more.MoreScreen
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import kotlinx.coroutines.launch

// 添加 Activity 导入
import com.xywz.nebulalock.NfcTransferActivity
import com.xywz.nebulalock.AboutActivity

private enum class MainTab {
    HOME,
    MORE
}

private val AppBg = Color(0xFF0B1020)
private val TopBarBg = Color(0xFF10172A)
private val DrawerBg = Color(0xFF121A2E)
private val CardBg = Color(0xFF182239)
private val TextPrimary = Color(0xFFF3F6FF)
private val TextSecondary = Color(0xFF9EABC8)
private val BodyColor = Color(0xFF9EA7C3)
private val NavBg = Color(0xDD151C31)
private val NavSelected = Color(0xFF8A96FF)
private val NavUnselected = Color(0xFF6F7890)
private val FabBg = Color(0xFF7C8CFF)

class MainActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            NebulaLockTheme {
                var refreshTrigger by remember { mutableStateOf(0) }
                MainPage(
                    onOpenSettings = {
                        startActivity(Intent(this, SettingsActivity::class.java))
                    },
                    onOpenSecurity = {
                        startActivity(Intent(this, SecurityActivity::class.java))
                    },
                    onAddClick = {
                        startActivity(Intent(this, CreateVaultActivity::class.java))
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainPage(
    onOpenSettings: () -> Unit,
    onOpenSecurity: () -> Unit,
    onAddClick: () -> Unit
) {
    var currentTab by remember { mutableStateOf(MainTab.HOME) }
    var refreshTrigger by remember { mutableStateOf(0) }
    var fabExpanded by remember { mutableStateOf(false) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }

    val context = LocalContext.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val pageTitle = when (currentTab) {
        MainTab.HOME -> "首页"
        MainTab.MORE -> "其他"
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = DrawerBg,
                drawerContentColor = TextPrimary
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "NebulaLock",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "v1.2",
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text(
                        text = "星榫",
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextSecondary
                    )
                    Surface(
                        color = CardBg,
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "侧边栏",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "这里后面可以放账号信息、锁定、备份、帮助等内容。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            Button(
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    currentTab = MainTab.MORE
                                    onOpenSettings()
                                }
                            ) {
                                Text("进入设置")
                            }
                            Button(
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    currentTab = MainTab.MORE
                                    onOpenSecurity()
                                }
                            ) {
                                Text("软件安全")
                            }
                            // 新增：关于作者按钮
                            Button(
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    context.startActivity(Intent(context, AboutActivity::class.java))
                                }
                            ) {
                                Text("关于作者")
                            }
                        }
                    }
                }
            }
        }
    ) {
        Scaffold(
            containerColor = AppBg,
            topBar = {
                TopAppBar(
                    title = {
                        if (currentTab == MainTab.HOME && isSearchActive) {
                            BasicTextField(
                                value = searchText,
                                onValueChange = { searchText = it },
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = LocalTextStyle.current.copy(color = TextPrimary),
                                decorationBox = { innerTextField ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Search,
                                            contentDescription = null,
                                            tint = BodyColor,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(modifier = Modifier.weight(1f)) {
                                            if (searchText.isEmpty()) {
                                                Text(
                                                    text = "搜索密码本...",
                                                    color = BodyColor,
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                            }
                                            innerTextField()
                                        }
                                    }
                                }
                            )
                        } else {
                            Text(
                                text = pageTitle,
                                color = TextPrimary
                            )
                        }
                    },
                    navigationIcon = {
                        Box(
                            modifier = Modifier
                                .padding(start = 12.dp)
                                .size(36.dp)
                                .background(color = Color.Transparent, shape = CircleShape)
                                .clickable { scope.launch { drawerState.open() } },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Menu,
                                contentDescription = "菜单",
                                tint = TextPrimary
                            )
                        }
                    },
                    actions = {
                        if (currentTab == MainTab.HOME) {
                            if (isSearchActive) {
                                IconButton(onClick = {
                                    isSearchActive = false
                                    searchText = ""
                                }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "关闭搜索",
                                        tint = TextPrimary
                                    )
                                }
                            } else {
                                IconButton(onClick = { isSearchActive = true }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Search,
                                        contentDescription = "搜索",
                                        tint = TextPrimary
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = TopBarBg,
                        titleContentColor = TextPrimary,
                        navigationIconContentColor = TextPrimary,
                        actionIconContentColor = TextPrimary
                    )
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppBg)
                    .padding(innerPadding)
            ) {
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = {
                        if (targetState.ordinal > initialState.ordinal) {
                            slideInHorizontally { it } + fadeIn() togetherWith
                                    slideOutHorizontally { -it / 4 } + fadeOut()
                        } else {
                            slideInHorizontally { -it } + fadeIn() togetherWith
                                    slideOutHorizontally { it / 4 } + fadeOut()
                        }
                    },
                    label = "tab_switch_animation",
                    modifier = Modifier.fillMaxSize()
                ) { tab ->
                    when (tab) {
                        MainTab.HOME -> HomeScreen(
                            refreshTrigger = refreshTrigger,
                            searchQuery = searchText,
                            onRefreshRequest = { refreshTrigger++ },
                            isFabExpanded = fabExpanded,
                            onFabExpandedChange = { fabExpanded = it }
                        )
                        MainTab.MORE -> MoreScreen(
                            onOpenSettings = onOpenSettings,
                            onOpenSecurity = onOpenSecurity
                        )
                    }
                }

                if (currentTab == MainTab.HOME) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(end = 20.dp, bottom = 80.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (fabExpanded) {
                            FabMenuItem(
                                icon = Icons.Outlined.Add,
                                label = "添加",
                                onClick = {
                                    fabExpanded = false
                                    onAddClick()
                                }
                            )
                            FabMenuItem(
                                icon = Icons.Outlined.RestartAlt,
                                label = "重置",
                                onClick = {
                                    fabExpanded = false
                                    context.startActivity(Intent(context, ResetVaultActivity::class.java))
                                }
                            )
                            FabMenuItem(
                                icon = Icons.Outlined.Shuffle,
                                label = "随机数",
                                onClick = {
                                    fabExpanded = false
                                    context.startActivity(Intent(context, RandomGeneratorActivity::class.java))
                                }
                            )
                            FabMenuItem(
                                icon = Icons.Outlined.Nfc,
                                label = "NFC传输",
                                onClick = {
                                    fabExpanded = false
                                    context.startActivity(Intent(context, NfcTransferActivity::class.java))
                                }
                            )
                            FabMenuItem(
                                icon = Icons.Outlined.QrCodeScanner, // 或其他合适的图标
                                label = "2FA生成器",
                                onClick = {
                                    fabExpanded = false
                                    context.startActivity(Intent(context, TwoFactorActivity::class.java))
                                }
                            )
                        }

                        FloatingActionButton(
                            onClick = { fabExpanded = !fabExpanded },
                            containerColor = FabBg,
                            contentColor = Color.White
                        ) {
                            Icon(
                                imageVector = if (fabExpanded) Icons.Outlined.Close else Icons.Outlined.Add,
                                contentDescription = if (fabExpanded) "关闭菜单" else "打开菜单"
                            )
                        }
                    }
                }

                SlimFloatingBottomBar(
                    currentTab = currentTab,
                    onTabSelected = { currentTab = it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = 14.dp)
                )
            }
        }
    }
}

@Composable
private fun FabMenuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = FabBg,
        contentColor = Color.White
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun SlimFloatingBottomBar(
    currentTab: MainTab,
    onTabSelected: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = NavBg,
        shadowElevation = 8.dp,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            BottomBarIcon(
                selected = currentTab == MainTab.HOME,
                icon = Icons.Outlined.Home,
                contentDescription = "首页",
                onClick = { onTabSelected(MainTab.HOME) }
            )
            BottomBarIcon(
                selected = currentTab == MainTab.MORE,
                icon = Icons.Outlined.MoreHoriz,
                contentDescription = "其他",
                onClick = { onTabSelected(MainTab.MORE) }
            )
        }
    }
}

@Composable
private fun BottomBarIcon(
    selected: Boolean,
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .size(34.dp)
            .background(
                color = if (selected) Color(0x223E4DAA) else Color.Transparent,
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) NavSelected else NavUnselected,
            modifier = Modifier.size(24.dp)
        )
    }
}