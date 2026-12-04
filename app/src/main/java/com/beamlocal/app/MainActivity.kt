package com.beamlocal.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.AppSection
import com.beamlocal.app.core.FileCategory
import com.beamlocal.app.core.IncomingConnectionRequest
import com.beamlocal.app.core.PeerDevice
import com.beamlocal.app.core.PermissionHelper
import com.beamlocal.app.ui.components.CraftIcons
import com.beamlocal.app.ui.components.LaunchSplash
import com.beamlocal.app.ui.components.TransferWheelOverlay
import com.beamlocal.app.ui.screens.DashboardScreen
import com.beamlocal.app.ui.screens.HomeScreen
import com.beamlocal.app.ui.screens.PcLinkScreen
import com.beamlocal.app.ui.screens.PickerScreen
import com.beamlocal.app.ui.screens.SettingsScreen
import com.beamlocal.app.ui.theme.BeamLocalTheme
import com.beamlocal.app.ui.theme.CraftShapes
import com.beamlocal.app.ui.theme.confirmHaptic
import com.beamlocal.app.ui.theme.tactileClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {

    private var requestedSection by mutableStateOf<AppSection?>(null)
    private var autoStartNetCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppRegistry.init(applicationContext)
        handleIncomingShare(intent)

        if (AppRegistry.trustStore.autoStartPcLink.value) {
            autoStartPcLinkIfPossible()
        }

        setContent {
            val darkGraphite by AppRegistry.trustStore.useDarkGraphite.collectAsState()
            var showSplash by rememberSaveable { mutableStateOf(requestedSection == null) }

            LaunchedEffect(darkGraphite, showSplash) {
                val style = if (darkGraphite || showSplash) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            BeamLocalTheme(darkGraphite = darkGraphite) {
                Box(modifier = Modifier.fillMaxSize()) {
                    GravitonShell(
                        externalTarget = requestedSection,
                        onConsumeExternalTarget = { requestedSection = null },
                        splashFinished = !showSplash
                    )
                    AnimatedVisibility(
                        visible = showSplash,
                        exit = fadeOut(animationSpec = tween(280))
                    ) {
                        LaunchSplash(onFinished = { showSplash = false })
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (AppRegistry.trustStore.autoStartPcLink.value) {
            autoStartPcLinkIfPossible()
        }
        registerAutoStartWifiWatcher()
    }

    override fun onStop() {
        unregisterAutoStartWifiWatcher()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShare(intent)
    }

    private fun autoStartPcLinkIfPossible() {
        if (!AppRegistry.serverState.value.isRunning && AppRegistry.hasLocalLanIp()) {
            runCatching { AppRegistry.startPcLink(applicationContext) }
        }
    }

    private fun registerAutoStartWifiWatcher() {
        if (autoStartNetCallback != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (AppRegistry.trustStore.autoStartPcLink.value) {
                    runOnUiThread { autoStartPcLinkIfPossible() }
                }
            }
        }
        runCatching {
            cm.registerNetworkCallback(req, cb)
            autoStartNetCallback = cb
        }
    }

    private fun unregisterAutoStartWifiWatcher() {
        val cb = autoStartNetCallback ?: return
        autoStartNetCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun queueExternalShareUris(uris: List<Uri>, caption: String? = null) {
        val appCtx = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            val maxCacheBytes = 40L * 1024L * 1024L
            val cacheDir = File(appCtx.cacheDir, "incoming_share").apply { mkdirs() }
            var queuedCount = 0

            for (uri in uris) {
                var displayName = "shared_${System.currentTimeMillis()}"
                var sizeBytes = -1L
                runCatching {
                    appCtx.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null
                    )?.use { c ->
                        if (c.moveToFirst()) {
                            val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                            if (nIdx >= 0) displayName = c.getString(nIdx) ?: displayName
                            if (sIdx >= 0 && !c.isNull(sIdx)) sizeBytes = c.getLong(sIdx)
                        }
                    }
                }
                val mime = appCtx.contentResolver.getType(uri) ?: "application/octet-stream"

                // Cache files <= 40 MB locally so temporary WhatsApp/app URI read grants never expire before PC download
                val cachedFile: File? = if (sizeBytes in 1L..maxCacheBytes) {
                    runCatching {
                        val safe = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
                        val outFile = File(cacheDir, "${System.currentTimeMillis() % 100000}_$safe")
                        appCtx.contentResolver.openInputStream(uri)?.use { ins ->
                            FileOutputStream(outFile).use { out -> ins.copyTo(out) }
                        } ?: return@runCatching null
                        if (outFile.length() > 0L) outFile else {
                            outFile.delete()
                            null
                        }
                    }.getOrNull()
                } else null

                if (cachedFile != null) {
                    AppRegistry.addLocalFile(cachedFile, mime, label = "Shared")
                } else {
                    AppRegistry.addSharedUris(appCtx, listOf(uri))
                }
                queuedCount++
            }

            if (!caption.isNullOrBlank()) {
                AppRegistry.chatRelay.addMessage("PHONE", caption, senderType = "SELF")
            }

            withContext(Dispatchers.Main) {
                autoStartPcLinkIfPossible()
                Toast.makeText(
                    appCtx,
                    "Queued $queuedCount file(s) for PC Link",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun handleIncomingShare(incoming: Intent?) {
        if (incoming == null) return
        when (incoming.action) {
            Intent.ACTION_SEND -> {
                val uri = IntentCompat.getParcelableExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java)
                val text = incoming.getStringExtra(Intent.EXTRA_TEXT)
                if (uri != null) {
                    requestedSection = AppSection.PC_LINK
                    queueExternalShareUris(listOf(uri), caption = text)
                } else if (!text.isNullOrBlank()) {
                    AppRegistry.chatRelay.addMessage("PHONE", text, senderType = "SELF")
                    autoStartPcLinkIfPossible()
                    requestedSection = AppSection.PC_LINK
                    Toast.makeText(this, "Shared text added to PC Link chat", Toast.LENGTH_SHORT).show()
                }
                setIntent(Intent())
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = IntentCompat.getParcelableArrayListExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java)
                val text = incoming.getStringExtra(Intent.EXTRA_TEXT)
                if (!uris.isNullOrEmpty()) {
                    requestedSection = AppSection.PC_LINK
                    queueExternalShareUris(uris, caption = text)
                }
                setIntent(Intent())
            }
        }
    }
}

@Composable
private fun GravitonShell(
    externalTarget: AppSection?,
    onConsumeExternalTarget: () -> Unit,
    splashFinished: Boolean
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val defaultStart = if (AppRegistry.trustStore.startOnPcLink.value) AppSection.PC_LINK else AppSection.HOME
    var currentSection by remember { mutableStateOf(defaultStart) }
    var pickerInitialCat by remember { mutableStateOf(FileCategory.DOCS) }
    var pickerCatNonce by remember { mutableIntStateOf(0) }
    var directSendPeer by remember { mutableStateOf<PeerDevice?>(null) }

    val transferProgress by AppRegistry.transferProgress.collectAsState()
    val incomingRequest by AppRegistry.incomingRequest.collectAsState()

    StartupPermissionFlow(splashFinished = splashFinished)

    incomingRequest?.let { req ->
        IncomingConnectionDialog(
            request = req,
            onAccept = { AppRegistry.respondToIncomingRequest(true) },
            onDecline = { AppRegistry.respondToIncomingRequest(false) }
        )
    }

    BackHandler(enabled = drawerState.isOpen || currentSection != AppSection.HOME) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            currentSection == AppSection.PICKER && directSendPeer != null -> {
                directSendPeer = null
                currentSection = AppSection.RADAR
            }
            else -> currentSection = AppSection.HOME
        }
    }

    LaunchedEffect(externalTarget) {
        if (externalTarget != null) {
            directSendPeer = null
            currentSection = externalTarget
            onConsumeExternalTarget()
        }
    }

    val alias by AppRegistry.trustStore.deviceAlias.collectAsState()
    val serverState by AppRegistry.serverState.collectAsState()
    val colors = MaterialTheme.colorScheme

    fun openDrawer() = scope.launch { drawerState.open() }
    fun navigate(target: AppSection) {
        if (target != AppSection.PICKER) directSendPeer = null
        currentSection = target
        scope.launch { drawerState.close() }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = colors.surface,
                    drawerShape = CraftShapes.Dialog,
                    modifier = Modifier.width(282.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(colors.primary, CircleShape)
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = "GRAVITON DROP",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                letterSpacing = 1.sp
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = alias,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = colors.onSurfaceVariant
                        )
                        if (serverState.isRunning) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (serverState.isWaitingForNetwork) "WAITING WI-FI" else "LIVE · PIN ${serverState.pin}",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp,
                                color = colors.primary,
                                modifier = Modifier
                                    .background(colors.primary.copy(alpha = 0.12f), CraftShapes.Pill)
                                    .border(1.dp, colors.primary.copy(alpha = 0.35f), CraftShapes.Pill)
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = colors.outline.copy(alpha = 0.65f))
                        Spacer(Modifier.height(12.dp))

                        DrawerNavRow(
                            icon = CraftIcons.Home,
                            label = "Home",
                            selected = currentSection == AppSection.HOME,
                            onClick = { navigate(AppSection.HOME) }
                        )
                        Spacer(Modifier.height(7.dp))
                        DrawerNavRow(
                            icon = CraftIcons.Laptop,
                            label = "PC Link & Chat",
                            selected = currentSection == AppSection.PC_LINK,
                            onClick = { navigate(AppSection.PC_LINK) }
                        )
                        Spacer(Modifier.height(7.dp))
                        DrawerNavRow(
                            icon = CraftIcons.PhoneShare,
                            label = "Phone File Share",
                            selected = currentSection == AppSection.RADAR,
                            onClick = { navigate(AppSection.RADAR) }
                        )
                        Spacer(Modifier.height(7.dp))
                        DrawerNavRow(
                            icon = CraftIcons.Folder,
                            label = "Smart Files & APKs",
                            selected = currentSection == AppSection.PICKER,
                            onClick = {
                                directSendPeer = null
                                navigate(AppSection.PICKER)
                            }
                        )
                        Spacer(Modifier.height(7.dp))
                        DrawerNavRow(
                            icon = CraftIcons.Settings,
                            label = "Settings",
                            selected = currentSection == AppSection.SETTINGS,
                            onClick = { navigate(AppSection.SETTINGS) }
                        )

                        Spacer(Modifier.weight(1f))
                        HorizontalDivider(color = colors.outline.copy(alpha = 0.65f))
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.background, CraftShapes.InnerCard)
                                .border(1.dp, colors.outline, CraftShapes.InnerCard)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "100% OFFLINE LOCAL LAN\nMADE BY GRAVITON LABS",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        ) {
            AnimatedContent(
                targetState = currentSection,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val slideSpec = spring<IntOffset>(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                    val enter = fadeIn(tween(220)) +
                        scaleIn(initialScale = 0.975f, animationSpec = tween(220)) +
                        slideInHorizontally(animationSpec = slideSpec) { fullWidth ->
                            if (forward) fullWidth / 11 else -fullWidth / 11
                        }
                    val exit = fadeOut(tween(150)) +
                        slideOutHorizontally(animationSpec = slideSpec) { fullWidth ->
                            if (forward) -fullWidth / 14 else fullWidth / 14
                        }
                    enter togetherWith exit
                },
                label = "sectionNav"
            ) { section ->
                when (section) {
                    AppSection.HOME -> DashboardScreen(
                        onOpenDrawer = ::openDrawer,
                        onNavigate = {
                            if (it != AppSection.PICKER) directSendPeer = null
                            currentSection = it
                        },
                        onOpenCategory = { cat ->
                            directSendPeer = null
                            pickerInitialCat = cat
                            pickerCatNonce++
                            currentSection = AppSection.PICKER
                        }
                    )
                    AppSection.PC_LINK -> PcLinkScreen(onOpenDrawer = ::openDrawer)
                    AppSection.RADAR -> HomeScreen(
                        onOpenDrawer = ::openDrawer,
                        onOpenPicker = {
                            directSendPeer = null
                            currentSection = AppSection.PICKER
                        },
                        onPickFilesForPeer = { peer ->
                            directSendPeer = peer
                            currentSection = AppSection.PICKER
                        }
                    )
                    AppSection.PICKER -> PickerScreen(
                        initialCategory = pickerInitialCat,
                        categoryNonce = pickerCatNonce,
                        directTargetPeer = directSendPeer,
                        onOpenDrawer = ::openDrawer,
                        onSendToRadar = {
                            directSendPeer = null
                            currentSection = AppSection.RADAR
                        },
                        onSendToPcLink = {
                            directSendPeer = null
                            currentSection = AppSection.PC_LINK
                        },
                        onCancelDirectTarget = {
                            directSendPeer = null
                            currentSection = AppSection.RADAR
                        },
                        onDirectSendStarted = {
                            directSendPeer = null
                            currentSection = AppSection.RADAR
                        }
                    )
                    AppSection.SETTINGS -> SettingsScreen(onOpenDrawer = ::openDrawer)
                }
            }
        }

        if (currentSection != AppSection.SETTINGS) {
            TransferWheelOverlay(
                state = transferProgress,
                onCancel = { AppRegistry.cancelActiveTransfer() },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 92.dp)
            )
        }
    }
}

@Composable
private fun IncomingConnectionDialog(
    request: IncomingConnectionRequest,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current

    LaunchedEffect(request.requestId) {
        view.confirmHaptic()
    }

    Dialog(onDismissRequest = onDecline) {
        Surface(
            color = colors.surface,
            shape = CraftShapes.Dialog,
            border = BorderStroke(1.5.dp, colors.primary),
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .background(colors.primary.copy(alpha = 0.14f), CircleShape)
                        .border(1.5.dp, colors.primary.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = CraftIcons.PhoneShare,
                        contentDescription = "Connection Request",
                        tint = colors.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = "CONNECTION REQUEST",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp,
                    color = colors.primary
                )

                Spacer(Modifier.height(6.dp))

                Text(
                    text = request.senderAlias,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = colors.onSurface,
                    textAlign = TextAlign.Center
                )

                if (request.senderIp.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = request.senderIp,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(10.dp))

                Text(
                    text = "Tap ACCEPT to connect both phones immediately for two-way offline sharing (no PIN needed).",
                    fontSize = 12.5.sp,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp
                )

                Spacer(Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            view.confirmHaptic()
                            onDecline()
                        },
                        shape = CraftShapes.Button,
                        border = BorderStroke(1.dp, colors.outline),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "DECLINE",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            color = colors.onSurface
                        )
                    }
                    Button(
                        onClick = {
                            view.confirmHaptic()
                            onAccept()
                        },
                        shape = CraftShapes.Button,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "ACCEPT",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StartupPermissionFlow(splashFinished: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = context as? LifecycleOwner
    val prefs = remember { context.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE) }

    var step by rememberSaveable { mutableIntStateOf(0) }
    var launchedStep by rememberSaveable { mutableIntStateOf(0) }
    var dontAskAgain by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        step = 2
    }

    val mediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        step = 3
    }

    val allFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (PermissionHelper.hasAllFilesAccess(context)) {
            step = 4
        }
    }

    DisposableEffect(lifecycleOwner, step) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && step == 3 && PermissionHelper.hasAllFilesAccess(context)) {
                step = 4
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    LaunchedEffect(splashFinished, step) {
        if (!splashFinished) return@LaunchedEffect
        if (prefs.getBoolean("skip_startup_perms", false)) {
            step = 4
            return@LaunchedEffect
        }

        when (step) {
            0 -> {
                delay(380L)
                step = 1
            }

            1 -> if (launchedStep < 1) {
                launchedStep = 1
                val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                if (needsNotif) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    step = 2
                }
            }

            2 -> if (launchedStep < 2) {
                launchedStep = 2
                delay(160L)
                val missingMedia = PermissionHelper.requiredMediaPermissions().filter { perm ->
                    ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
                }
                if (missingMedia.isNotEmpty()) {
                    mediaLauncher.launch(missingMedia.toTypedArray())
                } else {
                    step = 3
                }
            }

            3 -> if (PermissionHelper.hasAllFilesAccess(context)) {
                step = 4
            }
        }
    }

    if (step == 3 && !PermissionHelper.hasAllFilesAccess(context)) {
        val colors = MaterialTheme.colorScheme

        fun finishStep() {
            if (dontAskAgain) {
                prefs.edit().putBoolean("skip_startup_perms", true).apply()
            }
            step = 4
        }

        AlertDialog(
            onDismissRequest = { finishStep() },
            shape = CraftShapes.Dialog,
            title = {
                Text(
                    text = "Allow All Files Access",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enable All Files Access so Graviton Drop can list PDFs, Docs, and WhatsApp files automatically. You can also turn this on anytime later inside Smart Files or Settings.",
                        fontSize = 12.5.sp,
                        color = colors.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { dontAskAgain = !dontAskAgain }
                    ) {
                        Checkbox(
                            checked = dontAskAgain,
                            onCheckedChange = { dontAskAgain = it }
                        )
                        Text(
                            text = "Don't ask again on startup",
                            fontSize = 12.sp,
                            color = colors.onSurface
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (dontAskAgain) {
                            prefs.edit().putBoolean("skip_startup_perms", true).apply()
                        }
                        runCatching {
                            allFilesLauncher.launch(PermissionHelper.allFilesAccessIntent(context))
                        }.onFailure {
                            Toast.makeText(context, "Open Settings -> All Files Access to enable", Toast.LENGTH_LONG).show()
                        }
                    },
                    shape = CraftShapes.Button,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary)
                ) {
                    Text("ALLOW", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { finishStep() }) {
                    Text("SKIP", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
        )
    }
}

@Composable
private fun DrawerNavRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) colors.primary else colors.background, tween(200), label = "navBg")
    val border by animateColorAsState(if (selected) colors.primary else colors.outline, tween(200), label = "navBorder")
    val fg by animateColorAsState(if (selected) colors.onPrimary else colors.onSurface, tween(200), label = "navFg")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.96f, onClick = onClick)
            .background(bg, CraftShapes.Button)
            .border(1.dp, border, CraftShapes.Button)
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = fg
        )
    }
}