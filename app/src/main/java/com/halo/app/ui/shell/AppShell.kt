@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.halo.app.ui.shell

import com.halo.app.ui.presence.invokePageAction

import com.halo.app.language.uiText
import com.halo.app.ui.everyday.*

import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.material3.Scaffold
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import com.halo.app.ui.theme.rememberReducedMotion
import androidx.compose.material3.Text
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import com.halo.app.ui.zone6.Zone6SheetLayer
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import androidx.lifecycle.viewmodel.compose.viewModel
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.ai.readRuntimeAiContextPolicy
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.screens.activity.ActivityScreen
import com.halo.app.ui.screens.devices.BuddyBotControlScreen
import com.halo.app.ui.screens.devices.DevicesScreen
import com.halo.app.ui.screens.devices.HeyCyanControlScreen
import com.halo.app.ui.screens.discovery.PairingScreen
import com.halo.app.ui.screens.home.HomeScreen
import com.halo.app.ui.screens.notebook.ConversationDetailScreen
import com.halo.app.ui.screens.notebook.ConversationsListScreen
import com.halo.app.ui.screens.notebook.CanvasEditorScreen
import com.halo.app.ui.screens.notebook.CanvasEditorViewModel
import com.halo.app.ui.screens.notebook.NoteEditorScreen
import com.halo.app.ui.screens.notebook.NoteEditorViewModel
import com.halo.app.ui.screens.study.StudyScreen
import com.halo.app.ui.screens.study.StudyViewModel
import com.halo.app.ui.screens.study.captureStudyCourseAuthority
import com.halo.app.ui.screens.notebook.NotebookNavigation
import com.halo.app.ui.screens.notebook.NotebookScreen
import com.halo.app.ui.screens.notebook.WorkspaceObjectDetailScreen
import com.halo.app.ui.screens.settings.AndroidAssistantScreen
import com.halo.app.ui.screens.settings.IntelligenceScreen
import com.halo.app.ui.screens.settings.RuntimeScreen
import com.halo.app.ui.screens.settings.SettingsScreen
import com.halo.app.ui.screens.settings.SkillsScreen
import com.halo.app.ui.screens.settings.VoiceSettingsScreen
import com.halo.app.ui.screens.settings.StorageBackupScreen
import com.halo.app.ui.screens.settings.SystemCheckScreen
import com.halo.app.ui.screens.settings.SystemCheckViewModel
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

sealed class Screen(val route: String, val title: String, val glyph: HaloGlyph) {
    data object Home : Screen("home", "Home", HaloGlyph.HOME)
    data object Study : Screen("study", "Study", HaloGlyph.QUESTION)
    data object Activity : Screen("activity", "Activity", HaloGlyph.ACTIVITY)
    data object Notebook : Screen("notebook", "Library", HaloGlyph.NOTE)
    data object Devices : Screen("devices", "Devices", HaloGlyph.DEVICE)
    data object Settings : Screen("settings", "Settings", HaloGlyph.SETTINGS)
}

val bottomNavItems = listOf(Screen.Home, Screen.Notebook, Screen.Devices, Screen.Settings)

@Composable
fun AppShell(
    onRequestPermissions: () -> Unit,
    onRequestBluetoothPermissions: () -> Unit,
    onRequestBluetoothEnable: () -> Unit,
    onRequestSkillPermissions: (Set<com.halo.sdk.runtime.skills.HostPermission>, Set<String>) -> Unit = { _, _ -> },
    onCompactChanged: (Boolean) -> Unit = {},
) {
    val navController = rememberNavController()
    val reducedMotion by rememberReducedMotion()
    val setupStore = ManualDependencyGraph.setupProgress
    val setupContext = LocalContext.current
    val initialSetupNeeded = remember {
        @Suppress("DEPRECATION")
        val install = setupContext.packageManager.getPackageInfo(setupContext.packageName, 0)
        install.firstInstallTime == install.lastUpdateTime && setupStore.shouldOpenWelcome13()
    }
    var setupSession by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val homeViewModel = ManualDependencyGraph.homeViewModel
    // Activity foreground owns voice; route disposal must not end a global session.
    val shellLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val shellActivity = com.halo.app.ui.mini.miniHaloActivityOwner(LocalContext.current)
    androidx.compose.runtime.DisposableEffect(shellLifecycle, homeViewModel, shellActivity) {
        val binding = bindShellSpeechLifecycle(shellLifecycle, {
            val host = shellActivity as? com.halo.app.MainActivity
            if (host != null) host.speechHandoff.preservesSpeechOnStop(host.isChangingConfigurations, host.isFinishing)
            else shellActivity?.isChangingConfigurations == true
        }) {
            homeViewModel.onHomeStopped()
            homeViewModel.cancelVoiceInput()
        }
        onDispose { binding.close() }
    }
    val kidsMode by ManualDependencyGraph.kidsPreferences.enabled.collectAsStateWithLifecycle()
    val kidsReady by ManualDependencyGraph.kidsPreferences.loadedState.collectAsStateWithLifecycle()
    val kidsLoadError by ManualDependencyGraph.kidsPreferences.loadError.collectAsStateWithLifecycle()
    if (!kidsReady) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(uiText("Starting halo…")) }
        return
    }
    val todayRoute = HaloHomeTab.TODAY.route
    var wasInKidsMode by remember { mutableStateOf(kidsMode) }
    LaunchedEffect(kidsMode) {
        if (kidsMode) homeViewModel.removeSavedArticle()
        val returningToAdultHome = wasInKidsMode && !kidsMode
        wasInKidsMode = kidsMode
        if (kidsMode || returningToAdultHome) {
            navController.awaitNavigationReady()
            navController.navigateToPrimary(Screen.Home.route, restoreSavedState = false)
        }
    }
    val shellScope = rememberCoroutineScope()
    val studyContext = LocalContext.current
    val exportOwner = ManualDependencyGraph.workspaceExternalExport
    com.halo.app.ui.workspace.WorkspaceExternalExportHost(exportOwner, permitted = !kidsMode)

    /*
     * RUNTIME-019: the global interaction renderer lives OUTSIDE screen
     * navigation, so a pending durable request stays resolvable from any tab
     * (spec #68). The ViewModel owns presentation state; composables never
     * read the dependency graph directly (spec #83). Dismiss only hides the
     * surface — the durable request remains pending (spec #65).
     */
    val interactionViewModel: com.halo.app.interaction.InteractionSurfaceViewModel =
        androidx.lifecycle.viewmodel.compose.viewModel(
            factory = com.halo.app.interaction.InteractionSurfaceViewModelFactory(),
        )
    val interactionState by interactionViewModel.state.collectAsStateWithLifecycle()
    interactionState.primary?.let { surface ->
        ShellInteractionSurface(
            surface = surface,
            onRespond = interactionViewModel::respond,
        )
    }

    var parentRoute by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var parentUnavailable by remember { androidx.compose.runtime.mutableStateOf(false) }
    var settingsRootRequest by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(0L) }
    var workspaceRootRequest by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(0L) }
    var requestedKidsEntry by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var requestedKidsHomeworkPhoto by remember { mutableStateOf<String?>(null) }
    fun performNavigation(requested: String) {
        val route = if (ManualDependencyGraph.kidsPreferences.enabled.value && requested == "mini_halo") "home" else requested
        if (com.halo.app.ui.screens.settings.isDeveloperDestination(route) &&
            !ManualDependencyGraph.storage.getBoolean("halo_developer_tools_enabled", false)) {
            if (navController.currentDestination?.route != "advanced_settings")
                navController.navigate("advanced_settings") { launchSingleTop = true }
            return
        }
        val activity = com.halo.app.ui.mini.miniHaloActivityOwner(studyContext)
        if (activity is com.halo.app.ui.mini.MiniHaloActivity && route != "mini_halo" && route in HaloScreenCatalog.screens) {
            activity.openFullHaloFromMini(route)
            return
        }
        if (route == "screen") {
            navController.navigateToPrimary("home", restoreSavedState = false)
            return
        }
        val currentBell = navController.currentDestination?.route
        if (route in setOf("activity", "notifications") &&
            (currentBell?.startsWith("activity") == true || currentBell == "notifications")) {
            if (currentBell.substringBefore("?") != route) navController.navigate(route) {
                popUpTo(navController.currentDestination!!.id) { inclusive = true; saveState = true }
                launchSingleTop = true
                restoreState = true
            }
            return
        }
        // Explicit root requests reset presentation even when the route itself has not changed.
        // Back/deep-link restoration does not issue this signal or clear domain state.
        if (route == "settings") settingsRootRequest++
        if (route == "notebook") workspaceRootRequest++
        if (navController.currentDestination?.route != route) {
            if (route == "guided_setup") { navController.navigateToGuidedSetup(); return }
            if (route == Screen.Home.route && !ManualDependencyGraph.kidsPreferences.enabled.value)
                navController.navigateToPrimary(route, restoreSavedState = false)
            else if (bottomNavItems.any { it.route == route } || HaloHomeTab.at(route) != null || route.substringBefore('?') == "search")
                navController.navigateToPrimary(route, restoreSavedState = route == "home/tools" || route == "home/reads" || route == "search")
            else navController.navigateToInstrument(route)
        }
    }
    val parentGate = com.halo.app.ui.screens.kids.rememberKidsGrownUpGate(
        onVerified = { parentRoute?.let(::performNavigation); parentRoute = null },
        onUnavailable = { parentRoute = null; parentUnavailable = true })
    DisposableEffect(navController) {
        var previous=navController.currentBackStackEntry?.id
        val observer=androidx.navigation.NavController.OnDestinationChangedListener {controller,_,_ ->
            val current=controller.currentBackStackEntry?.id
            if(previous!=null && current!=previous) ManualDependencyGraph.uiNavigationRevision.value+=1
            previous=current
        }
        navController.addOnDestinationChangedListener(observer)
        onDispose {navController.removeOnDestinationChangedListener(observer)}
    }
    fun navigateSafely(requestedRoute: String) {
        val external = requestedRoute.startsWith(HaloDeepLinks.PREFIX)
        val target = requestedRoute.removePrefix(HaloDeepLinks.PREFIX)
        if (external) {
            if (!HaloDeepLinks.acceptsRequest(requestedRoute)) return
            val child = ManualDependencyGraph.kidsPreferences.enabled.value
            if (target.startsWith("kids/")) {
                if (child) {
                    requestedKidsHomeworkPhoto = null
                    requestedKidsEntry = target.substringAfter('/').takeUnless { it == "home" }
                    performNavigation("home")
                }
                return
            }
            if (child && target != "home") return
            HaloDeepLinks.setupStage(target)?.let { stage ->
                if (ManualDependencyGraph.kidsPreferences.loadedState.value) {
                    setupStore.open(stage)
                    performNavigation("guided_setup")
                }
                return
            }
            if (target.startsWith("merchant/checkout/")) {
                performNavigation("merchant_checkout?requestId=${android.net.Uri.encode(target.substringAfterLast('/'))}")
                return
            }
            if (target == "library/glasses") {
                performNavigation("notebook")
                navController.currentBackStackEntry?.savedStateHandle?.set("openGlassesLibrary", true)
                return
            }
            if (target.startsWith("study/collection/")) {
                performNavigation("study")
                val entry = navController.currentBackStackEntry
                val path = target.split('/')
                val collectionId = path.getOrNull(2) ?: return
                val index = path.getOrNull(3)?.toIntOrNull()?.minus(1) ?: return
                shellScope.launch {
                    try {
                        val family = ManualDependencyGraph.kidsPreferences
                        val lease = family.adultActionRevision()
                        val lesson = com.halo.app.ui.screens.study.observeStudyCollections().first()
                            .firstOrNull { it.id == collectionId }?.lessons?.getOrNull(index) ?: return@launch
                        family.requireAdultAction(lease)
                        if (navController.currentBackStackEntry == entry)
                            performNavigation("notebook/study/${android.net.Uri.encode(lesson.id)}")
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { /* Study remains available if a saved lesson has moved. */ }
                }
                return
            }
            if (target.startsWith("library/item/")) {
                performNavigation("notebook")
                val entry = navController.currentBackStackEntry
                val id = target.substringAfterLast('/')
                shellScope.launch {
                    val destination = com.halo.app.ui.screens.notebook.resolveHaloLibraryItemRoute(id)
                    if (destination != null && navController.currentBackStackEntry == entry &&
                        !ManualDependencyGraph.kidsPreferences.enabled.value) performNavigation(destination)
                }
                return
            }
            when {
                target.startsWith("device/") || target == "discovery" -> performNavigation("devices")
                target.startsWith("settings/") || target == "family" -> performNavigation("settings")
                target.startsWith(EverydayRoutes.SOURCE + "?") -> performNavigation("home/reads")
                target == "study?photoCoach=true" -> performNavigation("study")
                target.substringBefore('?') == "maps/offline" -> performNavigation("maps")
            }
            if (target.startsWith("library/collection/")) {
                performNavigation("notebook")
                val entry = navController.currentBackStackEntry
                val id = target.substringAfterLast('/')
                shellScope.launch {
                    val family = ManualDependencyGraph.kidsPreferences
                    val lease = runCatching { family.adultActionRevision() }.getOrNull() ?: return@launch
                    try {
                        if (navController.currentBackStackEntry == entry)
                            ManualDependencyGraph.notebookViewModel.openLibraryCollection(id) {
                                family.requireAdultAction(lease)
                                check(navController.currentBackStackEntry == entry)
                            }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { /* The link no longer owns the visible Library. */ }
                }
                return
            }
        }
        if (target == "halo/ask") {
            if (!ManualDependencyGraph.kidsPreferences.enabled.value) {
                performNavigation("home")
                homeViewModel.composerFocus.value += 1
            }
            return
        }
        val route = when (target) {
            "planner" -> EverydayRoutes.ORGANIZER
            "routines" -> "automation"
            Screen.Home.route -> Screen.Home.route
            else -> target
        }
        if (route in setOf("kids_scan", "kids_day") && !ManualDependencyGraph.kidsPreferences.enabled.value) return
        val childSurface = route in setOf("home", "mini_halo", "study", "workspace_handoff", "kids_scan", "kids_day") ||
            route.substringBefore("?") in setOf(EverydayRoutes.BRIEF, EverydayRoutes.CLOCKS, EverydayRoutes.ORGANIZER, EverydayRoutes.SOURCE) ||
            route.startsWith("notebook/note/") || route.startsWith("notebook/canvas/") || route.startsWith("notebook/study/")
        if (ManualDependencyGraph.kidsPreferences.enabled.value && !childSurface) { parentRoute = route; parentGate() }
        else performNavigation(route)
    }
    // Return only to the library which launched this switch, never an editor or an import handoff.
    fun switchStudioLibrary(entry: androidx.navigation.NavBackStackEntry, route: String) {
        if (entry != navController.currentBackStackEntry) return
        val origin = entry.savedStateHandle.get<String>("studioLibraryOrigin")
        if (origin != null && origin == navController.previousBackStackEntry?.id &&
            !ManualDependencyGraph.kidsPreferences.enabled.value) {
            navController.popBackStack()
            return
        }
        navigateSafely(route)
        val target = navController.currentBackStackEntry
        if (target != null && target != entry && target.destination.route?.substringBefore('?') == route) {
            target.savedStateHandle["studioLibraryOrigin"] = entry.id
        }
    }
    fun navigateDock(route: String) {
        val family = ManualDependencyGraph.kidsPreferences
        if (!family.loadedState.value || family.enabled.value ||
            com.halo.app.ui.mini.miniHaloActivityOwner(studyContext) is com.halo.app.ui.mini.MiniHaloActivity ||
            route !in setOf("home", todayRoute, "notebook", "devices")) {
            navigateSafely(route)
            return
        }
        navController.navigateToPrimary(route, restoreSavedState = route != "home")
    }
    suspend fun openWorkspaceFile(id: String) {
        val route = try {
            val item = ManualDependencyGraph.workspaceContinuity.describe(id)
            ManualDependencyGraph.workspaceContinuity.route(id, item.version, com.halo.app.data.workspace.WorkspaceDestination.OPEN)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { "notebook/file/${android.net.Uri.encode(id)}" }
        navigateSafely(route)
    }
    // The existing NavBackStackEntry keeps the editor, cursor and selection alive during speech.
    val requestVoiceModeFromSurface: () -> Unit = {
        if (!ManualDependencyGraph.kidsPreferences.enabled.value) homeViewModel.requestVoiceModeStart()
    }
    if (parentUnavailable) androidx.compose.material3.AlertDialog(onDismissRequest = { parentUnavailable = false },
        title = { Text(uiText("Grown-up space")) },
        text = { Text(uiText("Ask a grown-up to set a device PIN or password in Android settings first.")) },
        confirmButton = { TextButton(onClick = { parentUnavailable = false }) { Text(uiText("OK")) } })
    val ownerLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val navigateRequestedScreen by rememberUpdatedState(newValue = ::navigateSafely)
    LaunchedEffect(ownerLifecycle) {
        HaloScreenRequests.collectResumed(ownerLifecycle, ManualDependencyGraph.requestedHaloScreen,
            navigate = { navigateRequestedScreen(it) }, awaitReady = navController::awaitNavigationReady)
    }
    var startupCarModeChecked by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf(false)
    }
    LaunchedEffect(Unit) {
        navController.awaitNavigationReady()
        val screen = ManualDependencyGraph.assistantPreferences.get().startScreen
        val kids = ManualDependencyGraph.kidsPreferences.getEnabled()
        fun startingOnHome() = !ManualDependencyGraph.kidsPreferences.enabled.value &&
            !ManualDependencyGraph.explicitHaloScreenRequested && ManualDependencyGraph.requestedHaloScreen.value == null &&
            navController.currentDestination?.route == Screen.Home.route
        if (!kids && startingOnHome()) {
            if (screen != "home") navigateSafely(screen)
            else if (!startupCarModeChecked && !setupSession && shellActivity is com.halo.app.MainActivity) {
                startupCarModeChecked = true
                val autoOpen = com.halo.app.ui.toolkit.HaloCarMode.autoOpen(studyContext)
                if (autoOpen && startingOnHome() && com.halo.app.ui.toolkit.HaloCarMode.active(studyContext)) {
                    navigateSafely("on_move")
                }
            }
        }
    }

    LaunchedEffect(homeViewModel) {
        homeViewModel.navigationEvents.collectLatest(::navigateSafely)
    }
    LaunchedEffect(Unit) {
        val graph = ManualDependencyGraph
        graph.interactionContext.navigation.collectLatest { target ->
            try { when(target) {
                is com.halo.runtime.cognition.context.ContextualNextActionTarget.FollowUp -> {
                    if(graph.conversationStore.activeConversationId() == target.conversationId) {
                        check(target.turnId == null || graph.conversationStore.turnsForConversation(target.conversationId).any { it.id == target.turnId }) { "Reply unavailable" }
                        navigateSafely("home"); homeViewModel.composerFocus.value += 1
                    }
                }
                is com.halo.runtime.cognition.context.ContextualNextActionTarget.OpenStudy -> {
                    check(graph.workspaceContext.versionFor(target.sourceId) != null) { "Source unavailable" }
                    navigateSafely("study?captureSource=${android.net.Uri.encode(target.sourceId)}")
                }
                is com.halo.runtime.cognition.context.ContextualNextActionTarget.OpenSource -> {
                    val source = graph.workspaceContinuity.describe(target.objectId)
                    navigateSafely(graph.workspaceContinuity.route(source.objectId, source.version, com.halo.app.data.workspace.WorkspaceDestination.OPEN))
                }
                is com.halo.runtime.cognition.context.ContextualNextActionTarget.ContinueStudy -> {
                    check(graph.studyUseCases.getSession(target.sessionId)?.lifecycle == com.halo.sdk.runtime.study.StudySessionLifecycle.ACTIVE) { "Study session unavailable" }
                    navigateSafely("notebook/study/${android.net.Uri.encode(target.sessionId)}")
                }
                is com.halo.runtime.cognition.context.ContextualNextActionTarget.ReviewMemory -> {
                    check(graph.workspaceContext.versionFor(target.sourceId) != null) { "Source unavailable" }
                    navigateSafely("notebook/memory?section=Memories")
                }
                is com.halo.runtime.cognition.context.ContextualNextActionTarget.ReviewRun -> navigateSafely("activity")
                is com.halo.runtime.cognition.context.ContextualNextActionTarget.ReattachSource -> { navigateSafely("home"); homeViewModel.captureMessage.value = "Select the source again using Add context." }
                is com.halo.runtime.cognition.context.ContextualNextActionTarget.ReviewSaveResult -> Unit // Home owns the reviewed exact-result dialog.
            } } catch(cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch(error: Exception) { graph.interactionContext.message.value = error.message ?: "Source unavailable" }
        }
    }
    LaunchedEffect(Unit) {
        ManualDependencyGraph.scopedSpeechMediaControls
        ManualDependencyGraph.accessoryActionOwners.navigationEvents.collectLatest(::navigateSafely)
    }

    LaunchedEffect(Unit) {
        ManualDependencyGraph.contextualCapture.navigation.collectLatest { event ->
            when(event) {
                com.halo.app.capture.ContextualCaptureNavigation.Ask -> navigateSafely("home")
                is com.halo.app.capture.ContextualCaptureNavigation.Scan -> {
                    if (!ManualDependencyGraph.isHaloPaused() && runCatching {
                            ManualDependencyGraph.kidsPreferences.requireAdultAction(event.family)
                        }.isSuccess) {
                        navController.navigate("scan")
                        navController.currentBackStackEntry?.savedStateHandle?.set("scan.original",
                            arrayOf(event.objectId, event.digest, event.family.toString()))
                    }
                }
                is com.halo.app.capture.ContextualCaptureNavigation.Study -> navigateSafely("study?captureSource=${android.net.Uri.encode(event.objectId)}")
                is com.halo.app.capture.ContextualCaptureNavigation.PhotoCoach -> if (!ManualDependencyGraph.kidsPreferences.enabled.value)
                    navigateSafely("study?photoCoach=true&photoCoachTicket=${android.net.Uri.encode(event.ticket)}") else Unit
                is com.halo.app.capture.ContextualCaptureNavigation.KidsHomeworkPhoto -> {
                    if (ManualDependencyGraph.kidsPreferences.enabled.value && !ManualDependencyGraph.isHaloPaused()) {
                        requestedKidsHomeworkPhoto = event.ticket
                        requestedKidsEntry = "homework"
                        navigateSafely("home")
                    }
                }
                is com.halo.app.capture.ContextualCaptureNavigation.OpenNote -> navigateSafely("notebook/note/${android.net.Uri.encode(event.objectId)}")
                com.halo.app.capture.ContextualCaptureNavigation.Memory -> navigateSafely("notebook/memory?section=Memories")
            }
        }
    }
    com.halo.app.capture.ContextualCaptureSheet(ManualDependencyGraph.contextualCapture,
        onVisionSetup = { navigateSafely("settings/intelligence/roles") })
    com.halo.app.study.ExtractionReviewSheet(ManualDependencyGraph.extractionReview)
    LaunchedEffect(Unit) {
        ManualDependencyGraph.extractionReview.navigation.collectLatest { destination ->
            try { when(destination.kind) {
                "study" -> navigateSafely("study?captureSource=${android.net.Uri.encode(destination.noteId)}")
                "ask" -> {
                    ManualDependencyGraph.visualAttachments.remove()
                    ManualDependencyGraph.interactionContext.selectWorkspace(destination.noteId)
                    ManualDependencyGraph.homeViewModel.selectedMode.value = com.halo.runtime.cognition.context.CognitiveOperatingMode.ASK
                    navigateSafely("home")
                }
                else -> navigateSafely("notebook/note/${android.net.Uri.encode(destination.noteId)}")
            } } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { ManualDependencyGraph.extractionReview.navigationFailed(error.message ?: "Could not open the reviewed note; it remains saved") }
        }
    }

    BoxWithConstraints {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val homeTab = HaloHomeTab.at(currentRoute)
    var lastWorkingRoot by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("home") }
    val bellOpen = currentRoute?.startsWith("activity") == true || currentRoute?.startsWith("notifications") == true
    LaunchedEffect(currentRoute) {
        if (!bellOpen) primaryNavigationRoute(currentRoute)?.takeIf { candidate -> bottomNavItems.any { it.route == candidate } }
            ?.let { lastWorkingRoot = it }
    }

    val developerRouteBlocked = currentRoute?.let {
        com.halo.app.ui.screens.settings.isDeveloperDestination(it)
    } == true && !ManualDependencyGraph.storage.getBoolean("halo_developer_tools_enabled", false)
    LaunchedEffect(currentRoute, developerRouteBlocked) {
        if (developerRouteBlocked) {
            navController.popBackStack()
            performNavigation("advanced_settings")
        }
    }
    val mini = backStackEntry?.destination?.route == "mini_halo"
    LaunchedEffect(mini) { onCompactChanged(mini) }
    val editingWorkspace = backStackEntry?.destination?.route?.let {
        it.startsWith("notebook/note/") || it.startsWith("notebook/canvas/") || it.startsWith("notebook/study/") || it.startsWith("studio") || it.startsWith("file_tools")
    } == true
    val welcomeRoute = com.halo.app.ui.onboarding.v13.HALO13_WELCOME_ROUTE
    val shellOrbVisible = !mini && currentRoute !in setOf("guided_setup", welcomeRoute)
    var hintDismissed by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf(ManualDependencyGraph.storage.getBoolean("interface4_orb_hint_seen", false))
    }
    val zone5GuideSession = androidx.compose.runtime.saveable.rememberSaveable(
        saver = com.halo.app.ui.zone5.Zone5GuideSession.saver(ManualDependencyGraph.storage)) {
        com.halo.app.ui.zone5.Zone5GuideSession(ManualDependencyGraph.storage)
    }
    fun dismissOrbHint() {
        hintDismissed = true
        ManualDependencyGraph.storage.putBoolean("interface4_orb_hint_seen", true)
    }
    val contextualRoute = currentRoute
    val pageContextBinding = remember { com.halo.app.context.CurrentPageContextBinding(
        ManualDependencyGraph.interactionContext, ManualDependencyGraph.workspaceContext::versionFor) }
    val contextObjectId = com.halo.app.context.CurrentPageContextBinding.objectArgument(currentRoute)
        ?.let { backStackEntry?.arguments?.getString(it) }
    var contextNotice by remember(backStackEntry) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var contextJob by remember { androidx.compose.runtime.mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var showTypedMessage by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(backStackEntry, contextObjectId) {
        onDispose { contextJob?.cancel(); contextJob = null }
    }
    val pageActions = remember { androidx.compose.runtime.mutableStateOf<com.halo.app.ui.presence.ShellPageProjection?>(null) }
    val organizerSelection by remember(backStackEntry?.id) { backStackEntry?.savedStateHandle?.getStateFlow<String?>("organizer.selected",backStackEntry?.arguments?.getString("recordId"))
        ?: kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }.collectAsStateWithLifecycle()
    val pageObjectId = if(contextualRoute?.substringBefore("?")==EverydayRoutes.ORGANIZER) organizerSelection else contextObjectId ?: backStackEntry?.arguments?.getString("sessionId") ?: backStackEntry?.arguments?.getString("projectId")
        ?: backStackEntry?.arguments?.getString("sourceId")
    val pageOwnerFilter: (com.halo.app.ui.presence.ShellPageOwner) -> Boolean = remember(kidsMode, contextualRoute, pageObjectId, backStackEntry?.id) { { owner ->
        ShellOrbCatalog.allowsPageProjection(owner, kidsMode) && owner.navigationEntryId == backStackEntry?.id &&
            ShellOrbCatalog.pageOwnerMatches(owner, contextualRoute, pageObjectId)
    }
    }
    val utilityBand = remember { androidx.compose.runtime.mutableStateOf<com.halo.app.ui.presence.ShellUtilityProjection?>(null) }
    val livePageActions = pageActions.value?.takeIf { pageOwnerFilter(it.owner) }
    val privateShell = contextualRoute == "private_chat"
    val paused by ManualDependencyGraph.haloPause.state.collectAsStateWithLifecycle()
    BindCurrentScreenContext(ManualDependencyGraph.currentScreenContext, backStackEntry?.id, contextualRoute,
        livePageActions, ownerLifecycle, shellOrbVisible && !kidsMode && !privateShell)
    val currentContextObjectId = if (contextualRoute?.substringBefore("?") == "file_tools") livePageActions?.owner?.objectId else contextObjectId
    androidx.compose.runtime.DisposableEffect(livePageActions?.owner) {
        onDispose { contextJob?.cancel(); contextJob = null }
    }

    val orbDestinations = remember(kidsMode) { ShellOrbCatalog.globalDestinations(kidsMode) }
    val orbContext = remember(contextualRoute, kidsMode, currentContextObjectId, livePageActions, privateShell, paused.paused) {
        val page = if (!kidsMode && !privateShell && !paused.paused && currentContextObjectId != null)
            listOf(com.halo.app.ui.presence.HaloOrbContextAction("page-context", "Use this page as context", HaloGlyph.NOTE)) else emptyList()
        val actions = livePageActions?.actions?.map { com.halo.app.ui.presence.HaloOrbContextAction("page:${it.id}", it.title, it.glyph,
            enabled = it.enabled, disabledReason = if (it.enabled) null else livePageActions.owner.disabledReasonFor(it.id), pageLease = livePageActions) }
            ?: if (kidsMode && contextualRoute != "home") ShellOrbCatalog.context(contextualRoute, true) else emptyList()
        actions.filterNot { it.id.endsWith(".back") || it.title == "Back" && it.glyph == HaloGlyph.PREVIOUS } + page +
            if (!kidsMode && !privateShell && !paused.paused && contextualRoute != "home") listOf(com.halo.app.ui.presence.HaloOrbContextAction("type-message", "Type a message", HaloGlyph.NOTE)) else emptyList()
    }
    val orbOverride = remember { androidx.compose.runtime.mutableStateOf<com.halo.app.ui.presence.ShellOrbOverride?>(null) }
                val liveHome by homeViewModel.uiState.collectAsStateWithLifecycle()
                val guideStarting by homeViewModel.listeningRequested.collectAsStateWithLifecycle()
                val guideSubmission by homeViewModel.textSubmission.collectAsStateWithLifecycle()
                val voiceFields by com.halo.app.ui.components.VoiceFieldCancellation.activeFields.collectAsStateWithLifecycle()
    val wallpaperActivity = when {
        paused.paused -> com.halo.app.wallpaper.HaloAmbient.IDLE
        kidsMode -> com.halo.app.wallpaper.HaloAmbient.IDLE
        liveHome.runtimeWaitingState == com.halo.runtime.cognition.agent.AgentRunState.WAITING_FOR_APPROVAL ->
            com.halo.app.wallpaper.HaloAmbient.NEEDS_YOU
        voiceFields.isNotEmpty() || liveHome.inputStatus.capturing ||
            liveHome.runtimeState == com.halo.app.ui.glass.material.HaloRuntimeState.Listening ->
            com.halo.app.wallpaper.HaloAmbient.LISTENING
        guideSubmission.busy || liveHome.runtimeState in setOf(
            com.halo.app.ui.glass.material.HaloRuntimeState.Reasoning,
            com.halo.app.ui.glass.material.HaloRuntimeState.Executing,
            com.halo.app.ui.glass.material.HaloRuntimeState.Planning) -> com.halo.app.wallpaper.HaloAmbient.WORKING
        else -> com.halo.app.wallpaper.HaloAmbient.IDLE
    }
    LaunchedEffect(wallpaperActivity, shellLifecycle) {
        shellLifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            com.halo.app.wallpaper.HaloWallpaperActivity.show(wallpaperActivity)
            try { kotlinx.coroutines.awaitCancellation() }
            finally { com.halo.app.wallpaper.HaloWallpaperActivity.show(com.halo.app.wallpaper.HaloAmbient.IDLE) }
        }
    }
    val shellGuideIdle = voiceFields.isEmpty() && (!kidsMode || orbOverride.value?.interaction?.canStop != true) && !guideStarting && !guideSubmission.busy && !guideSubmission.needsRecovery && !liveHome.inputStatus.capturing &&
                        !liveHome.speechActive && !liveHome.speechProcessing &&
                        liveHome.runtimeState == com.halo.app.ui.glass.material.HaloRuntimeState.Idle &&
                        (liveHome.sessionState == com.halo.sdk.provider.CognitiveSessionState.Idle ||
                            liveHome.sessionState is com.halo.sdk.provider.CognitiveSessionState.Completed ||
                            liveHome.sessionState is com.halo.sdk.provider.CognitiveSessionState.Failed)
    val zone6Sheets = remember(backStackEntry?.id) { com.halo.app.ui.zone6.Zone6SheetHost() }
    val pageGuidance = remember(backStackEntry?.id, kidsMode) {
        com.halo.app.ui.zone6.HaloPageGuidance(ManualDependencyGraph.storage)
    }
    fun openNotebookSearch() {
        navigateSafely(Screen.Notebook.route)
        navController.currentBackStackEntry?.takeIf { it.destination.route == Screen.Notebook.route }
            ?.savedStateHandle?.set("openLocalSearch", true)
    }
    androidx.compose.runtime.CompositionLocalProvider(
        com.halo.app.ui.screens.settings.LocalOpenDownloadSettings provides
            if (kidsMode) null else ({ navigateSafely("settings/intelligence/context") }),
        com.halo.app.ui.zone6.LocalZone6SheetHost provides if (shellOrbVisible) zone6Sheets else null,
        com.halo.app.ui.zone6.LocalHaloPageGuidance provides pageGuidance.takeIf { shellOrbVisible && !kidsMode },
        com.halo.app.ui.theme.LocalHaloDecorationPaused provides (!shellGuideIdle || zone5GuideSession.presentationActive ||
            livePageActions?.owner?.guidanceBlocked == true || showTypedMessage ||
            WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0),
        com.halo.app.ui.zone5.LocalZone5HelpReadAloud provides { text ->
            com.halo.app.ui.components.HaloVoiceTextActions(text, onText = {}, allowDictation = false, readText = text,
                readCategory = com.halo.sdk.provider.RemoteDataCategory.TEXT)
        },
        com.halo.app.ui.workspace.LocalWorkspaceExport provides if (kidsMode) null else exportOwner::request,
        com.halo.app.ui.presence.LocalShellHaloOrb provides shellOrbVisible,
        com.halo.app.ui.presence.LocalShellOrbOverride provides orbOverride,
        com.halo.app.ui.presence.LocalShellPageActions provides pageActions,
        com.halo.app.ui.zone5.LocalZone5GuideSession provides zone5GuideSession,
        com.halo.app.ui.presence.LocalShellUtilityBand provides utilityBand,
        com.halo.app.ui.presence.LocalShellPageOwnerFilter provides pageOwnerFilter) {
    ShellTypedMessageSheet(homeViewModel, showTypedMessage && shellOrbVisible && !kidsMode && !privateShell && !paused.paused) { showTypedMessage = false }
    if (!kidsMode) com.halo.app.ui.screens.devices.HeyCyanWifiPeerDialog()
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (shellOrbVisible) ShellFooterViewport(
                Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
                val dispatchContext: (com.halo.app.ui.presence.HaloOrbContextAction) -> Unit = { action ->
                        if (!action.enabled) Unit
                        else if (action.id.startsWith("page:")) {
                            action.invokePageAction(pageActions.value, pageOwnerFilter)
                        }
                        else if (kidsMode && action.id == "study") ShellOrbCatalog.directContextRoute(action, kidsMode)?.let(::navigateSafely)
                        else if (action.id == "type-message") showTypedMessage = true
                        else if (action.id == "page-context") {
                            val id = currentContextObjectId
                            val route = currentRoute
                            if (id != null && route != null && contextJob?.isActive != true) {
                                contextJob = shellScope.launch {
                                    try {
                                        val expected = if (contextualRoute?.substringBefore("?") == "file_tools") livePageActions?.owner?.canonicalSourceVersion else null
                                        pageContextBinding.bind(route, id, expected)
                                        contextNotice = "Page added as context"
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                    catch (_: Exception) { contextNotice = "Page changed or unavailable. Select it again." }
                                }
                            }
                        } else if (action.id == "new-note") homeViewModel.createNote()
                        else action.catalog?.let { homeViewModel.requestOrbCatalog(it); navigateSafely("home") }
                    }
                val inbox by ManualDependencyGraph.notificationInboxSource.state.collectAsStateWithLifecycle()
                val activity by ManualDependencyGraph.activityViewModel.uiState.collectAsStateWithLifecycle()
                val buddy = ManualDependencyGraph.buddyBotHost
                val buddyTelemetry by buddy.telemetry.collectAsStateWithLifecycle()
                val deviceRevision by ManualDependencyGraph.deviceSessionManager.stateRevision.collectAsStateWithLifecycle()
                val buddyReady = remember(deviceRevision, buddy) {
                    ManualDependencyGraph.deviceSessionManager.getSession(buddy.deviceId)?.state?.value ==
                        com.halo.sdk.runtime.embodiment.SessionState.READY
                }
                HaloZone(contextualRoute, (this@BoxWithConstraints.maxHeight -
                    WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() -
                    WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()).coerceAtLeast(0.dp),
                    compact = this@BoxWithConstraints.maxHeight < 480.dp || WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0,
                    actions = orbContext, onAction = dispatchContext, onNavigate = ::navigateDock,
                    attentionCount = if (kidsMode) 0 else inbox.items.count { it.active } + activity.events.filter { it.status == com.halo.app.ui.screens.activity.ActivityStatus.PENDING }.mapNotNull { it.reviewRunId }.distinct().size,
                    devicesNeedAttention = !kidsMode && buddyReady && buddyTelemetry.needsAttention,
                    utility = {
                        if (!privateShell && (contextualRoute != "home" || kidsMode)) {
                            com.halo.app.ui.components.HaloReadAloudBar(allowVoiceSettings = !kidsMode,
                                onVoiceSettings = { navigateSafely("settings/voice/output") })
                            contextNotice?.let { Text(uiText(it), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall) }
                        }
                        if (currentRoute?.startsWith("activity") == true || currentRoute == "notifications")
                            BellSubviewControls(currentRoute, ::navigateSafely, { navController.popBackStack() })
                        utilityBand.value?.takeIf { pageOwnerFilter(it.owner) }?.let { com.halo.app.ui.presence.RenderShellUtilityBand(it) }
                    }, orb = { zoneOrbSize ->
                val scopedOrb = orbOverride.value.takeIf { kidsMode && currentRoute == "home" }
                if (scopedOrb != null) com.halo.app.ui.presence.HaloOrbLauncher(
                    scopedOrb.signal, scopedOrb.interaction, emptySet(), {}, scopedOrb.onPrimary, scopedOrb.onStop,
                    onTools = {}, showToolCatalog = false, destinations = orbDestinations, onNavigate = ::navigateDock,
                    contextActions = orbContext, onContextAction = dispatchContext, size = zoneOrbSize)
                else com.halo.app.ui.presence.HomeOrbControl(homeViewModel, onRequestPermissions, ::navigateSafely,
                    size = zoneOrbSize, destinations = orbDestinations, onNavigate = ::navigateDock,
                    onTalk = if (!kidsMode && !privateShell && !paused.paused) requestVoiceModeFromSurface else null,
                    contextActions = orbContext, onContextAction = dispatchContext, hint = null, onDismissHint = ::dismissOrbHint)
                }, destinations = orbDestinations,
                    entryId = backStackEntry?.id,
                    nextStep = livePageActions?.owner?.nextStep,
                    kids = kidsMode,
                    profile = { if (!kidsMode) com.halo.app.ui.components.PrivacyModeControl(detail = true) },
                    guideIdle = shellGuideIdle,
                    composer = contextualRoute == "home" && !kidsMode,
                    profileStatus = { com.halo.app.ui.components.PrivacyModeStatus() })
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Row(Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)
            .semantics { testTagsAsResourceId = true }.testTag("halo-working-area")) {
        Column(Modifier.weight(1f).fillMaxSize()) {
        if (shellOrbVisible && contextualRoute == "home" && !kidsMode) {
            com.halo.app.ui.components.HaloReadAloudBar(onVoiceSettings = { navigateSafely("settings/voice/output") })
            contextNotice?.let { Text(uiText(it), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall) }
        }
        if (shellOrbVisible && !kidsMode && !privateShell && !paused.paused) {
            HaloWorkspaceHeader(contextualRoute, orbDestinations, livePageActions, ::navigateSafely)
            com.halo.app.ui.screens.home.ShellVoiceSession(homeViewModel, onRequestPermissions, ::navigateSafely)
        }
        kidsLoadError?.let { Text(uiText(it), Modifier.padding(16.dp)) }
        if (setupSession && backStackEntry?.destination?.route != "guided_setup") TextButton(onClick = { navigateSafely("guided_setup") }) { Text(uiText("Return to guided setup")) }
        Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            com.halo.app.wallpaper.HaloWallpaperBackdrop(Modifier.matchParentSize(), kidsMode,
                home = homeTab != null || currentRoute == Screen.Home.route)
            SharedTransitionLayout {
            com.halo.app.ui.design.HaloLabBoundary(
                enabled = currentRoute?.let { com.halo.app.ui.screens.settings.isDeveloperDestination(it) } == true,
            ) {
            if (!developerRouteBlocked) NavHost(
                navController = navController,
                startDestination = if (initialSetupNeeded && !kidsMode) welcomeRoute else Screen.Home.route,
                modifier = Modifier.widthIn(max = 1040.dp).fillMaxSize(),
                enterTransition = { if (reducedMotion) androidx.compose.animation.EnterTransition.None else fadeIn(tween(com.halo.app.ui.design.HaloMotion.pageEnterMs)) },
                exitTransition = { if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut(tween(com.halo.app.ui.design.HaloMotion.pageExitMs)) },
                popEnterTransition = { if (reducedMotion) androidx.compose.animation.EnterTransition.None else fadeIn(tween(com.halo.app.ui.design.HaloMotion.pageEnterMs)) },
                popExitTransition = { if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut(tween(com.halo.app.ui.design.HaloMotion.pageExitMs)) },
            ) {
                composable("mini_halo") {
                    val activity = com.halo.app.ui.mini.miniHaloActivityOwner(androidx.compose.ui.platform.LocalContext.current)
                    androidx.activity.compose.BackHandler(enabled = activity is com.halo.app.ui.mini.MiniHaloActivity) {
                        homeViewModel.cancelVoiceInput()
                        activity?.finish()
                    }
                    com.halo.app.ui.mini.MiniHaloScreen(homeViewModel, onRequestPermissions,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                        allowSharedOrb = com.halo.app.ui.presence.canShareHaloOrb(
                            activity !is com.halo.app.ui.mini.MiniHaloActivity, reducedMotion),
                        onOpen = { screen ->
                        if (activity is com.halo.app.ui.mini.MiniHaloActivity) {
                            activity.openFullHaloFromMini(screen)
                        } else navigateSafely(screen)
                    },
                        onClose = {
                            homeViewModel.cancelVoiceInput()
                            if (activity is com.halo.app.ui.mini.MiniHaloActivity) {
                                activity.finish()
                            } else if (!navController.popBackStack()) {
                                // In-app Mini is a destination, not a new window:
                                // closing it returns to Home instead of hiding Halo.
                                navController.navigateToPrimary(Screen.Home.route)
                            }
                        })
                }
                composable(welcomeRoute) {
                    if (!kidsMode) com.halo.app.ui.onboarding.v13.Halo13Welcome(
                        onBackup = { navigateSafely("storage_backup") },
                        onFinish = { completed ->
                            setupStore.finishWelcome13(completed)
                            navController.navigate(Screen.Home.route) {
                                popUpTo(welcomeRoute) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                    )
                }
                composable("guided_setup") {
                    LaunchedEffect(Unit) { setupSession = true }
                    com.halo.app.ui.onboarding.HaloSetupScreen(setupStore, onOpen = ::navigateSafely, onExit = {
                        setupStore.dismissAutomaticLaunch()
                        setupSession = false
                        navController.navigate(Screen.Home.route) {
                            popUpTo("guided_setup") { inclusive = true }
                            launchSingleTop = true
                        }
                    })
                }
                composable(todayRoute) {
                    if (kidsReady && !kidsMode) com.halo.app.ui.screens.home.HaloTodayScreen(::navigateSafely)
                }
                composable("home/pages") {
                    if (kidsReady && !kidsMode) com.halo.app.ui.screens.home.HaloTodayScreen(::navigateSafely,
                        savedPages = true, onBack = { navController.popBackStack() })
                }
                composable(com.halo.app.data.workspace.AdaptiveWidgetDraftEntry.PATTERN) { entry ->
                    if (kidsReady && !kidsMode) {
                        val draft = com.halo.app.data.workspace.AdaptiveWidgetDraftEntry.fromArguments(
                            entry.arguments?.getString("sections"), entry.arguments?.getString("familyRevision"))
                        if (draft != null) com.halo.app.ui.adaptive.AdaptiveWidgetDraftScreen(draft, ::navigateSafely) {
                            navController.popBackStack()
                        }
                    }
                }
                composable("settings/widgets/pages") {
                    if (kidsReady && !kidsMode) com.halo.app.ui.screens.home.HaloTodayScreen(::navigateSafely,
                        savedPages = true, onBack = { navController.popBackStack() })
                }
                composable("settings/widgets") {
                    if (kidsReady && !kidsMode) com.halo.app.ui.screens.settings.WidgetSettingsScreen(
                        onBack = { navController.popBackStack() }, onManage = { navigateSafely("settings/widgets/pages") })
                }
                composable(com.halo.app.data.workspace.AdaptivePageEntry.PATTERN) { entry ->
                    if (kidsReady && !kidsMode) {
                        val args = entry.arguments
                        val route = com.halo.app.data.workspace.AdaptivePageEntry.arguments.joinToString("/") { args?.getString(it).orEmpty() }
                        val request = com.halo.app.data.workspace.AdaptivePageEntry.parse(
                            "${com.halo.app.data.workspace.AdaptivePageEntry.ROOT}/$route")
                        if (request != null) com.halo.app.ui.adaptive.AdaptivePageEntryScreen(request, ::navigateSafely) {
                            navController.popBackStack()
                        }
                    }
                }
                composable("home/tools") {
                    if (kidsReady && !kidsMode) HaloHomeTools(::navigateSafely)
                }
                composable("merchant_checkout?requestId={requestId}", arguments = listOf(
                    navArgument("requestId") { type = NavType.StringType; nullable = true; defaultValue = null },
                )) { entry ->
                    if (!kidsMode) com.halo.app.ui.toolkit.HaloMerchantCheckoutScreen(entry.arguments?.getString("requestId")) {
                        if (!navController.popBackStack()) navigateSafely("home/tools")
                    }
                }
                composable("home/reads") { entry ->
                    if (kidsReady && !kidsMode) {
                        val model: SourcesViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
                            key = "reads:${entry.id}", factory = EverydayViewModelFactory {
                                SourcesViewModel(studyContext.applicationContext as com.halo.app.HaloApplication, entry.savedStateHandle)
                            })
                        SourcesScreen(model, sourceId = null, itemId = null,
                            onBack = { if (!navController.popBackStack()) navigateSafely("home") },
                            onSource = { source, article -> navigateSafely(EverydayRoutes.source(source, article)) },
                            onOrganizer = { id -> navigateSafely(EverydayRoutes.organizer(id)) },
                            onLocal = { model.openLocal(it, ::navigateSafely) }, readsOnly = true, onOpenReadBlock = ::navigateSafely)
                    }
                }
                composable("search?q={q}", arguments = listOf(
                    navArgument("q") { type = NavType.StringType; nullable = true; defaultValue = null },
                )) { entry ->
                    if (kidsReady && !kidsMode) {
                        val entryScope = rememberCoroutineScope()
                        HaloLibrarySearch(entry.arguments?.getString("q").orEmpty(), ::searchEveryLibraryKind,
                            onOpenHit = { hit ->
                                if (hit.type == com.halo.app.data.notebook.WorkspaceObjectType.CANVAS) {
                                    val node = hit.nodeId?.let { "?nodeId=${android.net.Uri.encode(it)}" }.orEmpty()
                                    navigateSafely("notebook/canvas/${android.net.Uri.encode(hit.objectId.value)}$node")
                                } else entryScope.launch { openWorkspaceFile(hit.objectId.value) }
                            }, onOpenRoute = ::navigateSafely)
                    }
                }
                composable("calc") {
                    if (kidsReady && !kidsMode) com.halo.app.ui.toolkit.HaloCalcScreen(
                        onBack = { if (!navController.popBackStack()) navigateSafely("home") },
                        onOpen = ::navigateSafely,
                        onCoach = { navigateSafely("study?photoCoach=true") })
                }
                composable("measure") {
                    if (kidsReady && !kidsMode) com.halo.app.ui.toolkit.HaloMeasureScreen(
                        onCanvas = { id, node ->
                            navigateSafely("notebook/canvas/${android.net.Uri.encode(id)}?nodeId=${android.net.Uri.encode(node)}")
                        },
                        onBack = { if (!navController.popBackStack()) navigateSafely("home") })
                }
                composable("maps?placeId={placeId}&eventId={eventId}&occurrenceStart={occurrenceStart}&pane={pane}", arguments = listOf(
                    navArgument("pane") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("placeId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("eventId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("occurrenceStart") { type = NavType.StringType; nullable = true; defaultValue = null },
                )) { entry ->
                    if (kidsReady && !kidsMode) {
                        val original = entry.arguments?.getString("occurrenceStart")?.let {
                            runCatching { java.time.Instant.parse(it) }.getOrNull()
                        }
                        com.halo.app.ui.toolkit.HaloMapsScreen(
                            onBack = { if (!navController.popBackStack()) navigateSafely("home") },
                            placeId = entry.arguments?.getString("placeId"), eventId = entry.arguments?.getString("eventId"),
                            occurrenceStart = original, startInPhotos = entry.arguments?.getString("pane") == "photos",
                            accessToken = entry.arguments?.getString("pane")?.takeIf { it.startsWith("access-") }?.removePrefix("access-"),
                            onGuidance = { place, profile, display ->
                                val target = place?.let { "&placeId=${android.net.Uri.encode(it)}" }.orEmpty()
                                navigateSafely("maps/offline?downloads=false$target&profile=${profile.name}&display=$display")
                            },
                            onOffline = { place, downloads, query ->
                                val target = place?.let { "&placeId=${android.net.Uri.encode(it)}" }.orEmpty()
                                val search = query?.let { "&q=${android.net.Uri.encode(it)}" }.orEmpty()
                                navigateSafely("maps/offline?downloads=$downloads$target$search")
                            })
                    }
                }
                composable("maps/offline?downloads={downloads}&placeId={placeId}&q={q}&profile={profile}&display={display}", arguments = listOf(
                    navArgument("profile") { type = NavType.StringType; defaultValue = "WALK" },
                    navArgument("display") { type = NavType.BoolType; defaultValue = false },
                    navArgument("downloads") { type = NavType.BoolType; defaultValue = false },
                    navArgument("placeId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("q") { type = NavType.StringType; nullable = true; defaultValue = null },
                )) { entry ->
                    if (kidsReady && !kidsMode) com.halo.app.ui.toolkit.HaloOfflineMapScreen(
                        { if (!navController.popBackStack()) navigateSafely("maps") },
                        placeId = entry.arguments?.getString("placeId"), downloadsFirst = entry.arguments?.getBoolean("downloads") == true,
                        initialQuery = entry.arguments?.getString("q").orEmpty(),
                        initialProfile = com.halo.app.ui.toolkit.OrganicMapsTravelMode.entries.firstOrNull {
                            it.name == entry.arguments?.getString("profile")
                        } ?: com.halo.app.ui.toolkit.OrganicMapsTravelMode.WALK,
                        displayGuide = entry.arguments?.getBoolean("display") == true)
                }
                composable(Screen.Home.route) { homeEntry ->
                    androidx.activity.compose.BackHandler(enabled = kidsMode) { }
                    val homeEntryScope = rememberCoroutineScope()
                    var makingNote by remember { androidx.compose.runtime.mutableStateOf(false) }
                    if (kidsMode) com.halo.app.ui.screens.kids.KidsModeScreen(homeViewModel, onRequestPermissions,
                        onOpenCanvas = { id -> navigateSafely("notebook/canvas/${android.net.Uri.encode(id)}") }, onOpenTool = ::navigateSafely,
                        requestedEntry = requestedKidsEntry, homeworkPhotoTicket = requestedKidsHomeworkPhoto,
                        onRequestedEntryConsumed = { requestedKidsEntry = null; requestedKidsHomeworkPhoto = null })
                    else if (kidsReady) Column(Modifier.fillMaxSize()) {
                        HomeScreen(
                        onOpenCapture = { id -> navigateSafely("notebook/note/${android.net.Uri.encode(id)}") },
                        onDailyAction = { action -> navigateSafely(dailyOwnerRoute(action)) },
                        viewModel = homeViewModel,
                        onConfigureVision = { navigateSafely("settings/intelligence/roles") },
                        onOpenNotificationInbox = { navigateSafely("notifications") },
                        onOpenActivity = { navigateSafely(Screen.Activity.route) },
                        onContextPrivacy = { navigateSafely("settings/intelligence/context") },
                        onAssistantSetup = { navigateSafely("android_assistant") },
                        onOpenProvider = { navigateSafely(if (it == com.halo.providers.litert.LiteRtLocalProvider.ProviderIds.LITERT)
                            "settings/intelligence/on-device" else "settings/intelligence/providers/${android.net.Uri.encode(it)}") },
                        onChatModels = { navigateSafely("settings/intelligence/models?providerId=${android.net.Uri.encode(it)}&role=CHAT") },
                        onRequestMicrophonePermission = onRequestPermissions,
                        onOpenZone6HomeDestination = ::navigateSafely,
                        onChartCell = if (kidsMode || privateShell) null else { route, version, column, row ->
                            navigateSafely(route)
                            val target = navController.currentBackStackEntry
                            if (target?.destination?.route?.substringBefore('?') == "sheets" &&
                                target.arguments?.getString("objectId") == android.net.Uri.parse(route).getQueryParameter("objectId")) {
                                target.savedStateHandle["report.cells"] = longArrayOf(version, column.toLong(), row.toLong(), row.toLong())
                            }
                        },
                        onStartNote = if (makingNote) null else ({
                            makingNote = true
                            homeEntryScope.launch {
                                try {
                                    val note = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        ManualDependencyGraph.notebookRepository.createNote()
                                    }
                                    if (navController.currentBackStackEntry?.id == homeEntry.id)
                                        navigateSafely("notebook/note/" + android.net.Uri.encode(note.id))
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    contextNotice = "Could not start a note. Try again."
                                } finally { makingNote = false }
                            }
                        }),
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = this@composable,
                        allowSharedOrb = com.halo.app.ui.presence.canShareHaloOrb(true, reducedMotion)
                    )
                    }
                }
                composable("sheets?objectId={objectId}&sourceVersion={sourceVersion}", arguments = listOf(
                    navArgument("objectId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("sourceVersion") { type = NavType.StringType; nullable = true; defaultValue = null },
                )) { entry ->
                    com.halo.app.ui.toolkit.HaloSheetsRoute(entry.savedStateHandle, entry.arguments?.getString("objectId"),
                        entry.arguments?.getString("sourceVersion"), ::navigateSafely) { navController.popBackStack() }
                }
                composable("scan?identify={identify}&translate={translate}&from={from}&to={to}", arguments = listOf(
                    navArgument("identify") { type = NavType.BoolType; defaultValue = false },
                    navArgument("translate") { type = NavType.BoolType; defaultValue = false },
                    navArgument("from") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("to") { type = NavType.StringType; nullable = true; defaultValue = null },
                )) { entry ->
                    val mode = when {
                        entry.arguments?.getBoolean("identify") == true -> com.halo.app.ui.toolkit.HaloScanMode.IDENTIFY
                        entry.arguments?.getBoolean("translate") == true -> com.halo.app.ui.toolkit.HaloScanMode.TRANSLATE
                        else -> com.halo.app.ui.toolkit.HaloScanMode.READ
                    }
                    val original = entry.savedStateHandle.get<Array<String>>("scan.original")
                    if (original != null) {
                        if (kidsReady && !kidsMode && !paused.paused) com.halo.app.ui.toolkit.ScanOriginalReview(
                            original, { navController.popBackStack() }, ::navigateSafely)
                    } else com.halo.app.ui.toolkit.HaloScanScreen({ navController.popBackStack() }, ::navigateSafely, initialMode = mode,
                        initialFrom = entry.arguments?.getString("from"), initialTo = entry.arguments?.getString("to"))
                }
                composable("translate") {
                    if (kidsReady && !kidsMode) com.halo.app.ui.toolkit.HaloTranslateScreen(
                        { if (!navController.popBackStack()) navigateSafely("home") }, ::navigateSafely)
                }
                composable("magnifier") {
                    com.halo.app.ui.toolkit.HaloScanScreen({ navController.popBackStack() }, ::navigateSafely, magnifier = true)
                }
                composable("record") {
                    com.halo.app.ui.toolkit.HaloRecordScreen({ navController.popBackStack() }, ::navigateSafely)
                }
                composable("album") {
                    com.halo.app.ui.toolkit.HaloAlbumScreen({ navController.popBackStack() }, ::navigateSafely)
                }
                composable("bedside") {
                    com.halo.app.nativeactions.HaloBedsideScreen({ navController.popBackStack() }, requestVoiceModeFromSurface)
                }
                composable("kids_scan") {
                    if (kidsMode) com.halo.app.ui.toolkit.HaloKidsScanScreen({ navController.popBackStack() }, ::navigateSafely)
                    else LaunchedEffect(Unit) { navigateSafely("home") }
                }
                composable("kids_day") {
                    if (kidsMode) com.halo.app.ui.toolkit.HaloKidsDayScreen { navController.popBackStack() }
                    else LaunchedEffect(Unit) { navigateSafely("home") }
                }
                composable("vault") {
                    com.halo.app.nativeactions.HaloVaultScreen { navController.popBackStack() }
                }
                composable("pause") {
                    com.halo.app.privacy.HaloPauseScreen { navController.popBackStack() }
                }
                composable("follow_me") {
                    com.halo.app.ui.toolkit.HaloFollowMeScreen({ navController.popBackStack() },
                        { navigateSafely("devices") })
                }
                composable("private_chat") {
                    com.halo.app.ui.toolkit.HaloPrivateChatScreen { navController.popBackStack() }
                }
                composable("at_a_glance") {
                    com.halo.app.ui.toolkit.HaloAtAGlance({ navController.popBackStack() }, ::navigateSafely)
                }
                composable("family") {
                    com.halo.app.ui.toolkit.HaloFamilyScreen { navController.popBackStack() }
                }
                composable("checkin") {
                    com.halo.app.ui.toolkit.HaloMorningCheckIn { navController.popBackStack() }
                }
                composable("emergency") {
                    com.halo.app.ui.toolkit.HaloEmergencyEditor { navController.popBackStack() }
                }
                composable("on_move") {
                    com.halo.app.ui.toolkit.HaloOnMoveScreen({ navController.popBackStack() }, ::navigateSafely)
                }
                composable("winddown") {
                    com.halo.app.ui.toolkit.HaloWindDownScreen({ navController.popBackStack() }, ::navigateSafely)
                }
                composable("focus") {
                    com.halo.app.ui.toolkit.HaloFocusScreen({ navController.popBackStack() }, ::navigateSafely)
                }
                composable("quick_note") { entry ->
                    LaunchedEffect(entry) {
                        navController.popBackStack()
                        performNavigation("notebook")
                        ManualDependencyGraph.notebookViewModel.createNote()
                    }
                }
                composable("screen/organizer?recordId={recordId}&createKind={createKind}&occurrenceStart={occurrenceStart}", arguments = listOf(navArgument("recordId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("createKind") { type = NavType.StringType; nullable = true; defaultValue = null },navArgument("occurrenceStart") { type=NavType.StringType;nullable=true;defaultValue=null })) { entry ->
                    val model: OrganizerViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "organizer:${entry.id}", factory = EverydayViewModelFactory {
                        OrganizerViewModel(studyContext.applicationContext as com.halo.app.HaloApplication, entry.savedStateHandle, entry.arguments?.getString("recordId"),
                            entry.arguments?.getString("createKind")?.let { value -> runCatching { com.halo.app.everyday.organizer.OrganizerKind.valueOf(value) }.getOrNull() },
                            entry.arguments?.getString("occurrenceStart")?.let { value -> runCatching { java.time.Instant.parse(value) }.getOrNull() })
                    })
                    OrganizerScreen(model, onBack = { if (!navController.popBackStack()) navigateSafely("home") },
                        onClocks = { navigateSafely(EverydayRoutes.CLOCKS) }, onBrief = { navigateSafely(EverydayRoutes.BRIEF) },
                        onOpenRelated = { navigateSafely(it) })
                }
                composable("screen/clocks?zoneId={zoneId}&cityLabel={cityLabel}",arguments=listOf(navArgument("zoneId") { type=NavType.StringType;nullable=true;defaultValue=null },
                    navArgument("cityLabel") { type=NavType.StringType;nullable=true;defaultValue=null })) { entry ->
                    val model: WorldClockViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "clocks:${entry.id}", factory = EverydayViewModelFactory { WorldClockViewModel(entry.savedStateHandle) })
                    WorldClockScreen(model, onBack = { if (!navController.popBackStack()) navigateSafely("home") },initialZone=entry.arguments?.getString("zoneId"),initialLabel=entry.arguments?.getString("cityLabel"))
                }
                composable("screen/brief?briefId={briefId}&legacy={legacy}", arguments = listOf(
                    navArgument("briefId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("legacy") { type = NavType.BoolType; defaultValue = false })) { entry ->
                    val briefId = entry.arguments?.getString("briefId")
                    val back = { if (!navController.popBackStack()) navigateSafely("home") }
                    if (briefId == null && entry.arguments?.getBoolean("legacy") != true && !kidsMode) {
                        DayReportScreen(onBack = back, onBriefs = { navigateSafely(EverydayRoutes.savedBriefs()) }, onOpen = ::navigateSafely)
                    } else {
                        val model: EverydayBriefViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "brief:${entry.id}", factory = EverydayViewModelFactory {
                            EverydayBriefViewModel(studyContext.applicationContext as com.halo.app.HaloApplication, briefId, entry.savedStateHandle)
                        })
                        EverydayBriefScreen(model, onBack = back,
                            onSources = { navigateSafely(EverydayRoutes.SOURCES) }, onOrganizer = { navigateSafely(EverydayRoutes.ORGANIZER) },
                            onOpenFact = { model.openFact(it, ::navigateSafely) })
                    }
                }
                composable(EverydayRoutes.SOURCES) { entry ->
                    val model: SourcesViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "sources:${entry.id}", factory = EverydayViewModelFactory {
                        SourcesViewModel(studyContext.applicationContext as com.halo.app.HaloApplication, entry.savedStateHandle)
                    })
                    SourcesScreen(model, null, null, onBack = { if (!navController.popBackStack()) navigateSafely("home") },
                        onSource = { id, item -> navigateSafely(EverydayRoutes.source(id, item)) },
                        onOrganizer = { navigateSafely(EverydayRoutes.organizer(it)) }, onLocal = { model.openLocal(it, ::navigateSafely) },
                        onWidgetsDestination = ::navigateSafely)
                }
                composable("screen/source?sourceId={sourceId}&itemId={itemId}", arguments = listOf(
                    navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
                    navArgument("itemId") { type = NavType.StringType; nullable = true; defaultValue = null })) { entry ->
                    val model: SourcesViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "source:${entry.id}", factory = EverydayViewModelFactory {
                        SourcesViewModel(studyContext.applicationContext as com.halo.app.HaloApplication, entry.savedStateHandle)
                    })
                    SourcesScreen(model, entry.arguments?.getString("sourceId"), entry.arguments?.getString("itemId"),
                        onBack = { if (!navController.popBackStack()) navigateSafely("home") },
                        onSource = { id, item -> navigateSafely(EverydayRoutes.source(id, item)) },
                        onOrganizer = { navigateSafely(EverydayRoutes.organizer(it)) }, onLocal = { model.openLocal(it, ::navigateSafely) },
                        onWidgetsDestination = ::navigateSafely)
                }
                composable("study?captureSource={captureSource}&goal={goal}&sourceVersion={sourceVersion}&sourceReference={sourceReference}&photoCoach={photoCoach}&photoCoachTicket={photoCoachTicket}", arguments = listOf(
                    navArgument("captureSource") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("goal") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("sourceVersion") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("sourceReference") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("photoCoach") { type = NavType.BoolType; defaultValue = false },
                    navArgument("photoCoachTicket") { type = NavType.StringType; nullable = true; defaultValue = null },
                )) { entry ->
                    val model: com.halo.app.ui.screens.study.StudyHomeViewModel = viewModel(
                        factory = com.halo.app.ui.screens.study.StudyHomeViewModel.Factory(ManualDependencyGraph.studyUseCases, ManualDependencyGraph.workspaceRepository, ManualDependencyGraph.workspaceFileRepository, ManualDependencyGraph.studySourceResolver, ManualDependencyGraph.studyLessonStore, executionStorage = ManualDependencyGraph.storage,
                            versionReader = ManualDependencyGraph.workspaceContext::versionFor, courseAuthority = ::captureStudyCourseAuthority))
                    LaunchedEffect(model, entry.arguments?.getString("captureSource"), entry.arguments?.getString("sourceVersion"), entry.arguments?.getString("sourceReference")) {
                        entry.arguments?.getString("captureSource")?.let { id ->
                            val encoded = entry.arguments?.getString("sourceReference")
                            // A malformed exact reference must never become a whole-note fallback.
                            model.selectInitialSource(id, entry.arguments?.getString("sourceVersion"),
                                sourceReference = encoded?.let { payload -> runCatching {
                                    com.halo.app.data.study.StudyJson.decodeSources(payload, emptyList(), null).singleOrNull()
                                }.getOrNull() }, exactReferenceRequired = encoded != null)
                        }
                    }
                    com.halo.app.ui.screens.study.StudyHomeScreen(model,
                        onResume = { id -> navigateSafely("notebook/study/${android.net.Uri.encode(id)}") },
                        onReview = { id -> navigateSafely("notebook/study/${android.net.Uri.encode(id)}?review=true") },
                        onNotebook = {
                            ManualDependencyGraph.notebookViewModel.setFilter(com.halo.app.ui.screens.notebook.NotebookFilter.NOTES)
                            navigateSafely("notebook")
                        },
                        onStartVoiceMode = requestVoiceModeFromSurface,
                        initialSourceId = entry.arguments?.getString("captureSource"),
                        initialGoal = entry.arguments?.getString("goal"), allowCourseOutline = kidsReady && !kidsMode,
                        openPhotoCoach = kidsReady && !kidsMode && entry.arguments?.getBoolean("photoCoach") == true,
                        initialPhotoCoachTicket = entry.arguments?.getString("photoCoachTicket"),
                        onCoachToStudy = { id -> navigateSafely("study?captureSource=${android.net.Uri.encode(id)}") },
                        onExamPlanSaved = { id, start -> navigateSafely(EverydayRoutes.organizer(id, start)) })
                }
                composable("activity?runId={runId}&objectId={objectId}&eventId={eventId}", arguments = listOf(navArgument("runId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("objectId") { type=NavType.StringType;nullable=true;defaultValue=null },navArgument("eventId") {type=NavType.StringType;nullable=true;defaultValue=null})) { entry ->
                    ActivityScreen(ManualDependencyGraph.activityViewModel, focusRunId = entry.arguments?.getString("runId"),
                        focusObjectId=entry.arguments?.getString("objectId"),focusEventId=entry.arguments?.getString("eventId"),onShowAll={navigateSafely("activity")},
                        onHome = { navController.navigateToPrimary("home") },
                        onReviewRun = interactionViewModel::reviewRun, onOpenObject = { id ->
                        shellScope.launch {
                            if(id.startsWith("organizer:")) {
                                val recordId=id.removePrefix("organizer:")
                                if(ManualDependencyGraph.organizerRepository.get(recordId)?.deletedAt==null) navigateSafely(EverydayRoutes.organizer(recordId))
                                else navigateSafely(EverydayRoutes.ORGANIZER)
                                return@launch
                            }
                            val item = ManualDependencyGraph.workspaceUseCases.getObject(id)
                            val route = when (item?.type) {
                                com.halo.app.data.notebook.WorkspaceObjectType.NOTE -> if (item.contentRef == "file-tools:$id") "file_tools?objectId=${android.net.Uri.encode(id)}" else "notebook/note/$id"
                                com.halo.app.data.notebook.WorkspaceObjectType.CONVERSATION -> "notebook/conversation/$id"
                                com.halo.app.data.notebook.WorkspaceObjectType.MEMORY -> "notebook/memory/$id"
                                WorkspaceObjectType.CANVAS -> "notebook/canvas/$id"
                                com.halo.app.data.notebook.WorkspaceObjectType.FILE,
                                com.halo.app.data.notebook.WorkspaceObjectType.MEDIA -> "notebook/file/$id"
                                com.halo.app.data.notebook.WorkspaceObjectType.ARTIFACT -> if (item.contentRef.startsWith("studio:")) "studio?projectId=${android.net.Uri.encode(id)}" else if (item.contentRef.startsWith("canvas:")) "notebook/canvas/$id" else "notebook/file/$id"
                                null -> Screen.Notebook.route
                            }
                            navigateSafely(route)
                        }
                    })
                }

                composable(Screen.Notebook.route) { notebookEntry ->
                    val requestLocalSearch by notebookEntry.savedStateHandle.getStateFlow("openLocalSearch", false).collectAsStateWithLifecycle()
                    val notebookViewModel = ManualDependencyGraph.notebookViewModel
                    DisposableEffect(notebookViewModel, notebookEntry) {
                        notebookViewModel.bindSavedView(notebookEntry.savedStateHandle)
                        onDispose { }
                    }
                    LaunchedEffect(notebookEntry) {
                        notebookEntry.savedStateHandle.getStateFlow("openGlassesLibrary", false).collectLatest { open ->
                            if (open && !ManualDependencyGraph.kidsPreferences.enabled.value) {
                                notebookViewModel.setFilter(com.halo.app.ui.screens.notebook.NotebookFilter.GLASSES_PHOTOS)
                                notebookEntry.savedStateHandle["openGlassesLibrary"] = false
                            }
                        }
                    }
                    LaunchedEffect(notebookViewModel) {
                        notebookViewModel.navigationEvents.collectLatest { event ->
                            when (event) {
                                is NotebookNavigation.OpenMemoryHub -> navigateSafely("notebook/memory?section=${event.section}" + event.noteId?.let { "&noteId=${android.net.Uri.encode(it)}" }.orEmpty())
                                is NotebookNavigation.OpenNote -> navigateSafely("notebook/note/${event.id}")
                                is NotebookNavigation.OpenConversation -> navigateSafely("notebook/conversation/${event.id}")
                                is NotebookNavigation.OpenFile -> openWorkspaceFile(event.id)
                                is NotebookNavigation.OpenMemory -> navigateSafely("notebook/memory/${event.id}")
                                is NotebookNavigation.OpenStudio -> navigateSafely("studio?projectId=${android.net.Uri.encode(event.id)}")
                                is NotebookNavigation.OpenFileTools -> navigateSafely("file_tools?objectId=${android.net.Uri.encode(event.id)}")
                                is NotebookNavigation.OpenCanvas -> navigateSafely("notebook/canvas/${event.id}" + (event.nodeId?.let { "?nodeId=${android.net.Uri.encode(it)}" } ?: ""))
                                is NotebookNavigation.ReviewAutomation -> navigateSafely("automation_review/${android.net.Uri.encode(event.routineId)}/${android.net.Uri.encode(event.suggestionId)}")
                                NotebookNavigation.ReviewCapabilities -> navigateSafely("ai_settings")
                                is NotebookNavigation.OpenStudy -> {
                                    val card = event.cardId?.let { "&cardId=${android.net.Uri.encode(it)}" }.orEmpty()
                                    navigateSafely("notebook/study/${android.net.Uri.encode(event.sessionId)}?review=${event.review}$card")
                                }
                                is NotebookNavigation.StartStudyFromSource -> navigateSafely(
                                    "study?captureSource=${android.net.Uri.encode(event.objectId)}")
                            }
                        }
                    }
                    NotebookScreen(notebookViewModel, rootRequest = workspaceRootRequest,
                        librarySession = ManualDependencyGraph.notebookLibrarySession,
                        homeWallpaperVisible = !kidsMode && com.halo.app.wallpaper.hasHaloHomeWallpaper(),
                        requestLocalSearch = requestLocalSearch,
                        onLocalSearchOpened = { notebookEntry.savedStateHandle["openLocalSearch"] = false },
                        onOpenStudy = { navigateSafely(Screen.Study.route) },
                        onSkills = { navigateSafely("skills") },
                        onOpenModels = { navigateSafely("settings/intelligence/on-device") },
                        onOpenStudio = { navigateSafely("studio") },
                        onOpenFileTools = { navigateSafely("file_tools") },
                        onOpenCanvasLibrary = { navigateSafely("canvases") },
                        onOpenLibraryPlace = { navigateSafely("maps?placeId=${android.net.Uri.encode(it)}") },
                        onOpenEveryday = {route -> navigateSafely(route)},
                        onStartVoiceMode = requestVoiceModeFromSurface)
                }

                composable(
                    "notebook/note/{noteId}",
                    arguments = listOf(navArgument("noteId") { type = NavType.StringType })
                ) { entry ->
                    val noteId = entry.arguments?.getString("noteId")
                    if (noteId == null) {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else {
                        val editorViewModel: NoteEditorViewModel = viewModel(
                            key = "note-editor-$noteId",
                            factory = NoteEditorViewModel.Factory(
                                noteId, ManualDependencyGraph.notebookUseCases,
                                ManualDependencyGraph.notebookAssetRepository,
                                ManualDependencyGraph.notebookDocumentRepository,
                                ManualDependencyGraph.workspaceUseCases,
                                ManualDependencyGraph.aiProviderRouter,
                                { ManualDependencyGraph.storage.readRuntimeAiContextPolicy().allowCloudWorkspace },
                                imageService = ManualDependencyGraph.workspaceImageService,
                                study = ManualDependencyGraph.studyUseCases,
                                structuredResults = ManualDependencyGraph.notebookStructuredResults,
                                canvasOwner = ManualDependencyGraph.notebookCanvasRepository,
                                permitsAi = ManualDependencyGraph.workspaceMediaAiPolicy::permitsObject,
                            )
                        )
                        NoteEditorScreen(
                            viewModel = editorViewModel,
                            onBack = { navController.popBackStack() },
                            onOpenStudy = { sessionId -> navigateSafely("notebook/study/$sessionId") },
                            onOpenCanvas = { canvasId, selectionId ->
                                navigateSafely("notebook/canvas/${android.net.Uri.encode(canvasId)}?nodeId=${android.net.Uri.encode(selectionId)}")
                            },
                            onStartStudySetup = { goal, reference ->
                                val source = "study?captureSource=${android.net.Uri.encode(noteId)}&sourceReference=${android.net.Uri.encode(com.halo.app.data.study.StudyJson.encodeSources(listOf(reference)))}"
                                navigateSafely(source + (goal?.takeIf { it.isNotBlank() }?.let {
                                    "&goal=${android.net.Uri.encode(it)}"
                                } ?: ""))
                            },
                            onReviewMemory = { id -> navigateSafely("notebook/memory?noteId=${android.net.Uri.encode(id)}") },
                            onOpenStudio = { id, attachment -> navigateSafely("studio?sourceId=${android.net.Uri.encode(id)}&attachmentId=${android.net.Uri.encode(attachment)}") },
                            onSheetRoute = if (kidsMode) null else { route, revision, column, rows ->
                                navigateSafely(route)
                                val target = navController.currentBackStackEntry
                                if (rows.isNotEmpty() && target?.destination?.route?.substringBefore('?') == "sheets") {
                                    target.savedStateHandle["report.cells"] = longArrayOf(revision, column.toLong(),
                                        rows.first().toLong(), rows.last().toLong())
                                }
                            },
                            onOpenOffice = if (kidsMode) null else { id -> navigateSafely("file_tools?objectId=${android.net.Uri.encode(id)}") },
                            onExportCopy = if (kidsMode) null else { id, revision, format ->
                                check(ManualDependencyGraph.kidsPreferences.loadedState.value && !ManualDependencyGraph.kidsPreferences.enabled.value)
                                ManualDependencyGraph.workspaceTextDocuments.exportNote(id, revision, format)
                            },
                            onExportReadingCopy = if (kidsMode) null else { id, revision, language ->
                                check(ManualDependencyGraph.kidsPreferences.loadedState.value && !ManualDependencyGraph.kidsPreferences.enabled.value)
                                ManualDependencyGraph.workspaceTextDocuments.exportReadingCopy(id, revision, language)
                            },
                            onExportPaginatedNote = if (kidsMode) null else { id, revision, comments, first, last ->
                                check(ManualDependencyGraph.kidsPreferences.loadedState.value && !ManualDependencyGraph.kidsPreferences.enabled.value)
                                ManualDependencyGraph.workspaceTextDocuments.exportPaginatedNote(id, revision, comments, first, last)
                            },
                        )
                    }
                }

                composable(
                    "notebook/study/{sessionId}?review={review}&cardId={cardId}",
                    arguments = listOf(navArgument("sessionId") { type = NavType.StringType },
                        navArgument("review") { type = NavType.BoolType; defaultValue = false },
                        navArgument("cardId") { type = NavType.StringType; nullable = true; defaultValue = null })
                ) { entry ->
                    val sessionId = entry.arguments?.getString("sessionId")
                    if (sessionId == null) {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else {
                        val studyViewModel: StudyViewModel = viewModel(
                            key = "study-$sessionId",
                            factory = StudyViewModel.Factory(
                                sessionId,
                                ManualDependencyGraph.studyUseCases,
                                ManualDependencyGraph.studyTutorGateway,
                                lessons = ManualDependencyGraph.studyLessonStore,
                                workspace = ManualDependencyGraph.workspaceRepository,
                                notes = ManualDependencyGraph.notebookUseCases,
                                readerStorage = ManualDependencyGraph.storage,
                                courseAuthority = ::captureStudyCourseAuthority,
                            ),
                        )
                        LaunchedEffect(studyViewModel) {
                            launch { studyViewModel.restartedLessons.collectLatest { id -> navigateSafely("notebook/study/${android.net.Uri.encode(id)}") } }
                            studyViewModel.savedNotes.collectLatest { id -> navigateSafely("notebook/note/${android.net.Uri.encode(id)}") }
                        }
                        StudyScreen(studyViewModel, startInReview = entry.arguments?.getBoolean("review") == true, onOpenSource = { id -> shellScope.launch {
                            val item = ManualDependencyGraph.workspaceUseCases.getObject(id)
                            val kind = if (item?.type == WorkspaceObjectType.NOTE) "note" else "file"
                            navigateSafely("notebook/$kind/${android.net.Uri.encode(id)}")
                        } }, onConfigureVision = { navigateSafely("settings/intelligence/roles") },
                            presentationStorage = ManualDependencyGraph.storage,
                            onConfigureReadingVoice = { navigateSafely("settings/voice/output") },
                            onOpenCourseLesson = if (kidsReady && !kidsMode) {
                                { id -> navigateSafely("notebook/study/${android.net.Uri.encode(id)}") }
                            } else null,
                            onStartVoiceMode = requestVoiceModeFromSurface, activeTools = ManualDependencyGraph.activeStudyToolsOwner,
                            startingCardId = entry.arguments?.getString("cardId"),
                            onExamPlanSaved = { id, start -> navigateSafely(EverydayRoutes.organizer(id, start)) },
                            rehearsalFamily = ManualDependencyGraph.kidsPreferences) { navController.popBackStack() }
                    }
                }

                composable(
                    "notebook/canvas/{canvasId}?nodeId={nodeId}",
                    arguments = listOf(navArgument("canvasId") { type = NavType.StringType }, navArgument("nodeId") { type = NavType.StringType; nullable = true; defaultValue = null })
                ) { entry ->
                    val canvasId = entry.arguments?.getString("canvasId")
                    if (canvasId == null) {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else {
                        val canvasViewModel: CanvasEditorViewModel = viewModel(
                            key = "canvas-editor-$canvasId",
                            factory = CanvasEditorViewModel.Factory(
                                canvasId,
                                ManualDependencyGraph.notebookCanvasRepository,
                                workspace = ManualDependencyGraph.workspaceUseCases,
                                memoTranscriber = ManualDependencyGraph.localMemoTranscriber,
                                permitsAi = ManualDependencyGraph.workspaceMediaAiPolicy::permitsObject,
                                router = ManualDependencyGraph.aiProviderRouter,
                                allowCloudSharing = { ManualDependencyGraph.storage.readRuntimeAiContextPolicy().allowCloudWorkspace },
                                imageService = ManualDependencyGraph.workspaceImageService,
                                assets = ManualDependencyGraph.notebookAssetRepository,
                                notes = ManualDependencyGraph.notebookUseCases,
                                study = ManualDependencyGraph.studyUseCases,
                            ),
                        )
                        androidx.compose.runtime.DisposableEffect(canvasViewModel) {
                            val token = ManualDependencyGraph.currentCanvasContext.attach(canvasViewModel::currentContextProjection)
                            val workflow = ManualDependencyGraph.canvasWorkflowBridge.attach(canvasViewModel)
                            onDispose {
                                ManualDependencyGraph.currentCanvasContext.detach(token)
                                ManualDependencyGraph.canvasWorkflowBridge.detach(workflow)
                            }
                        }
                        LaunchedEffect(canvasViewModel) {
                            canvasViewModel.navigationEvents.collectLatest { event ->
                                when (event) {
                                    is com.halo.app.ui.screens.notebook.CanvasEditorNavigation.OpenNote -> navigateSafely("notebook/note/${android.net.Uri.encode(event.id)}")
                                    is com.halo.app.ui.screens.notebook.CanvasEditorNavigation.OpenStudy -> navigateSafely("notebook/study/${android.net.Uri.encode(event.sessionId)}")
                                    is com.halo.app.ui.screens.notebook.CanvasEditorNavigation.StartStudyFromSource -> navigateSafely(
                                        "study?captureSource=${android.net.Uri.encode(event.noteId)}&goal=${android.net.Uri.encode(event.goal)}")
                                    is com.halo.app.ui.screens.notebook.CanvasEditorNavigation.AskAboutSelection -> {
                                        val sourceFile = event.sourceFile
                                        val pageInk = event.pageInk
                                        val pageNumber = event.pageNumber
                                        val selection = event.selection
                                        val selectionCanvasId = event.canvasId
                                        val selectionBookmarkId = event.selectionNodeId
                                        val validateSelection: suspend () -> Unit = {
                                            ManualDependencyGraph.workspaceUseCases.requireCurrentInkSelection(
                                                selectionCanvasId, selectionBookmarkId, requireNotNull(selection))
                                        }
                                        val crop = try {
                                            validateSelection()
                                            event.crop ?: if (sourceFile != null && pageInk != null &&
                                                pageNumber != null && selection != null) {
                                                com.halo.sdk.runtime.multimodal.MediaAssetContent(
                                                    com.halo.app.ui.screens.notebook.CanvasInkSelectionCropRenderer.renderPage(
                                                        ManualDependencyGraph.applicationContext, sourceFile, pageNumber,
                                                        pageInk, selection), "image/png")
                                            } else if (sourceFile != null || pageInk != null ||
                                                pageNumber != null || selection != null) {
                                                error("Selected source page is unavailable.")
                                            } else null
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                        catch (_: Exception) {
                                            canvasViewModel.showNotice("Could not prepare the selected-region image. Try selecting again.")
                                            return@collectLatest
                                        }
                                        if (crop != null) {
                                            try {
                                                ManualDependencyGraph.visualAttachments.attachGeneratedImage(
                                                    crop.bytes, "Canvas selection", event.canvasId,
                                                    selection?.let { com.halo.app.data.notebook.InkSelectionBookmarkCodec.referenceText(it) },
                                                    validateSource = validateSelection,
                                                    commitSource = { commit ->
                                                        ManualDependencyGraph.workspaceUseCases.withCurrentInkSelection(
                                                            selectionCanvasId, selectionBookmarkId, requireNotNull(selection), commit)
                                                    })
                                            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                            catch (_: Exception) {
                                                canvasViewModel.showNotice(if (ManualDependencyGraph.visualAttachments.state.value != null)
                                                    "Remove the current image attachment before asking about an ink selection."
                                                else "Could not prepare the selected-region image. Try selecting again.")
                                                return@collectLatest
                                            }
                                        }
                                        ManualDependencyGraph.homeViewModel.selectedMode.value = com.halo.runtime.cognition.context.CognitiveOperatingMode.ASK
                                        ManualDependencyGraph.homeViewModel.requestInkSelectionAskPrompt()
                                        navigateSafely("home")
                                    }
                                    is com.halo.app.ui.screens.notebook.CanvasEditorNavigation.OpenObject -> {
                                        val item = event.objectRef
                                        val kind = when (item.type) {
                                            WorkspaceObjectType.NOTE -> if (item.contentRef == "file-tools:${item.id.value}") "file_tools" else "note"
                                            WorkspaceObjectType.CANVAS -> "canvas"
                                            WorkspaceObjectType.CONVERSATION -> "conversation"
                                            WorkspaceObjectType.MEMORY -> "memory"
                                            else -> if (item.contentRef.startsWith("studio:")) "studio" else if (item.contentRef.startsWith("canvas:")) "canvas" else "file"
                                        }
                                        navigateSafely(if (kind == "file_tools") "file_tools?objectId=${android.net.Uri.encode(item.id.value)}" else if (kind == "studio") "studio?projectId=${android.net.Uri.encode(item.id.value)}" else "notebook/$kind/${android.net.Uri.encode(item.id.value)}")
                                    }
                                }
                            }
                        }
                        CanvasEditorScreen(canvasViewModel, focusNodeId = entry.arguments?.getString("nodeId"), kidsMode = kidsMode,
                            onOpenStudio = { source, attachment -> navigateSafely("studio?sourceId=${android.net.Uri.encode(source)}&canvasId=${android.net.Uri.encode(canvasId)}" +
                                (attachment?.let { "&attachmentId=${android.net.Uri.encode(it)}" } ?: "")) }) { navController.popBackStack() }
                    }
                }

                composable("notebook/file/{objectId}",
                    arguments = listOf(navArgument("objectId") { type = NavType.StringType })) { entry ->
                    entry.arguments?.getString("objectId")?.let { id ->
                        WorkspaceObjectDetailScreen(id, "file", ManualDependencyGraph.workspaceUseCases,
                            onStudio = { sourceId -> navigateSafely("studio?sourceId=${android.net.Uri.encode(sourceId)}") },
                            onFileTools = { sourceId -> navigateSafely("file_tools?objectId=${android.net.Uri.encode(sourceId)}") }, onStudy = { sourceId ->
                            // Source preselection only; Study's own wizard owns
                            // the explicit device/cloud execution choice.
                            navigateSafely("study?captureSource=${android.net.Uri.encode(sourceId)}")
                        }) {
                            navController.popBackStack()
                        }
                    }
                }
                composable("workspace_handoff") {
                    com.halo.app.ui.workspace.WorkspaceHandoffRoute(onNavigate = { route ->
                        navController.popBackStack()
                        navigateSafely(route)
                    }, onBack = {
                        navController.popBackStack()
                        navigateSafely("notebook")
                    })
                }
                composable("file_tools?objectId={objectId}", arguments = listOf(navArgument("objectId") {
                    type = NavType.StringType; nullable = true; defaultValue = null
                })) { entry ->
                    com.halo.app.ui.workspace.WorkspaceFileToolsRoute(entry.arguments?.getString("objectId"), entry.savedStateHandle,
                        onOpenSheets = { route -> navigateSafely(route) },
                        onBack = { navController.popBackStack() },
                        onOpenNote = { id -> navigateSafely("notebook/note/${android.net.Uri.encode(id)}") },
                        onOpenFile = { id -> navigateSafely("notebook/file/${android.net.Uri.encode(id)}") },
                        onOpenStudio = { source -> navigateSafely(if (source == null) "studio" else
                            "studio?sourceId=${android.net.Uri.encode(source.objectId)}&sourceVersion=${android.net.Uri.encode(source.version)}") },
                        onStudy = { id -> navigateSafely("study?captureSource=${android.net.Uri.encode(id)}") },
                        onOpenCanvas = { id, node -> navigateSafely("notebook/canvas/${android.net.Uri.encode(id)}?nodeId=${android.net.Uri.encode(node)}") })
                }
                composable("canvases") { entry ->
                    com.halo.app.ui.workspace.StudioRoute(null, null, null, null, entry.savedStateHandle,
                        onBack = { navController.popBackStack() }, onOpenFile = {},
                        onOpenCanvas = { id, node -> navigateSafely("notebook/canvas/${android.net.Uri.encode(id)}" +
                            (node?.let { "?nodeId=${android.net.Uri.encode(it)}" } ?: "")) }, canvasLibrary = true,
                        onSwitchLibrary = { switchStudioLibrary(entry, "studio") },
                        onOpenPoster = { id -> navigateSafely("studio?projectId=${android.net.Uri.encode(id)}") })
                }
                composable("studio?projectId={projectId}&sourceId={sourceId}&attachmentId={attachmentId}&canvasId={canvasId}&sourceVersion={sourceVersion}&handoffId={handoffId}",
                    arguments = listOf("projectId", "sourceId", "attachmentId", "canvasId", "sourceVersion", "handoffId").map {
                        navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null }
                    }) { entry ->
                    com.halo.app.ui.workspace.StudioRoute(entry.arguments?.getString("projectId"),
                        entry.arguments?.getString("sourceId"), entry.arguments?.getString("attachmentId"),
                        entry.arguments?.getString("canvasId"), entry.savedStateHandle,
                        onBack = { navController.popBackStack() },
                        onOpenFile = { navigateSafely("notebook/file/${android.net.Uri.encode(it)}") },
                        onOpenCanvas = { id, node -> navigateSafely("notebook/canvas/${android.net.Uri.encode(id)}" +
                            (node?.let { "?nodeId=${android.net.Uri.encode(it)}" } ?: "")) },
                        sourceVersion = entry.arguments?.getString("sourceVersion"), handoffId = entry.arguments?.getString("handoffId"),
                        onSwitchLibrary = { switchStudioLibrary(entry, "canvases") })
                }
                composable("notebook/memory?section={section}&noteId={noteId}", arguments = listOf(
                    navArgument("section") { type = NavType.StringType; defaultValue = "Memories" },
                    navArgument("noteId") { type = NavType.StringType; nullable = true; defaultValue = null }
                )) { entry ->
                    val hub: com.halo.app.ui.screens.notebook.MemoryHubViewModel = viewModel(factory = object : androidx.lifecycle.ViewModelProvider.Factory {
                        @Suppress("UNCHECKED_CAST") override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = ManualDependencyGraph.memoryHubViewModel() as T
                    })
                    val noteId = entry.arguments?.getString("noteId")
                    val captureMemoryCandidate = remember(noteId) { ManualDependencyGraph.contextualCapture.takeMemoryCandidate() }
                    val noteReview by androidx.compose.runtime.produceState<Pair<Boolean, com.halo.app.data.memory.MemoryCandidate?>>(false to null, noteId) {
                        value = true to noteId?.let { ManualDependencyGraph.notebookRepository.getNote(it) }?.takeIf { it.lifecycle == com.halo.app.data.notebook.WorkspaceLifecycle.ACTIVE }?.let {
                            val document = ManualDependencyGraph.notebookDocumentRepository.load(it.id)
                            val text = document?.blocks?.takeIf { blocks -> blocks.isNotEmpty() }?.let(com.halo.app.data.notebook.NotebookDocumentCodec::plainText) ?: it.body
                            com.halo.app.data.memory.MemoryCandidate(text, com.halo.app.data.notebook.WorkspaceObjectId(it.id), it.revision)
                        }
                    }
                    LaunchedEffect(Unit) { ManualDependencyGraph.notebookViewModel.navigationEvents.collectLatest { event ->
                        when (event) {
                            is NotebookNavigation.ReviewAutomation -> navigateSafely("automation_review/${android.net.Uri.encode(event.routineId)}/${android.net.Uri.encode(event.suggestionId)}")
                            NotebookNavigation.ReviewCapabilities -> navigateSafely("ai_settings")
                            is NotebookNavigation.OpenMemory -> navigateSafely("notebook/memory/${event.id}")
                            is NotebookNavigation.OpenNote -> navigateSafely("notebook/note/${event.id}")
                            is NotebookNavigation.OpenFile -> openWorkspaceFile(event.id)
                            else -> Unit
                        }
                    } }
                    if (noteId == null || noteReview.second != null) com.halo.app.ui.screens.notebook.MemoryHubScreen(hub, ManualDependencyGraph.notebookViewModel,
                        onBack = { navController.popBackStack() }, onOpenMemory = { navigateSafely("notebook/memory/$it") },
                        onSettings = { navigateSafely("memory_learning") }, initialSection = entry.arguments?.getString("section") ?: "Memories", initialCandidate = noteReview.second ?: captureMemoryCandidate)
                    else if (noteReview.first) androidx.compose.material3.TextButton({ navController.popBackStack() }) { Text(uiText("Original note is unavailable · Back")) }
                }
                composable("notebook/memory/{objectId}",
                    arguments = listOf(navArgument("objectId") { type = NavType.StringType })) { entry ->
                    entry.arguments?.getString("objectId")?.let { id ->
                        WorkspaceObjectDetailScreen(id, "memory", ManualDependencyGraph.workspaceUseCases,
                            onOpenSource = { item ->
                                val route = when (item.type) {
                                    WorkspaceObjectType.NOTE -> if (item.contentRef == "file-tools:${item.id.value}") "file_tools" else "note"
                                    WorkspaceObjectType.CONVERSATION -> "conversation"
                                    WorkspaceObjectType.MEMORY -> "memory"
                                    WorkspaceObjectType.CANVAS -> "canvas"
                                    WorkspaceObjectType.ARTIFACT -> if (item.contentRef.startsWith("studio:")) "studio" else if (item.contentRef.startsWith("canvas:")) "canvas" else "file"
                                    else -> "file"
                                }
                                navigateSafely(if (route == "file_tools") "file_tools?objectId=${android.net.Uri.encode(item.id.value)}" else if (route == "studio") "studio?projectId=${android.net.Uri.encode(item.id.value)}" else "notebook/$route/${item.id.value}")
                            }) {
                            navController.popBackStack()
                        }
                    }
                }

                composable(Screen.Devices.route) {
                    val viewModel = ManualDependencyGraph.devicesViewModel
                    LaunchedEffect(viewModel) {
                        viewModel.navigationEvents.collectLatest(::navigateSafely)
                    }
                    DevicesScreen(viewModel, onTestAudio = { navigateSafely("settings/voice/output") })
                }

                composable("device/{deviceId}", arguments = listOf(navArgument("deviceId") { type = NavType.StringType })) { entry ->
                    val viewModel = ManualDependencyGraph.devicesViewModel
                    val deviceId = entry.arguments?.getString("deviceId")
                    val state by viewModel.uiState.collectAsStateWithLifecycle()
                    val deviceKind = state.devices.firstOrNull { it.id == deviceId }?.kind
                    when {
                        deviceId == null -> navController.popBackStack()
                        deviceId == viewModel.buddyBotHost?.deviceId && !kidsMode -> BuddyBotControlScreen(deviceId, viewModel) { navController.popBackStack() }
                        deviceKind == com.halo.sdk.runtime.embodiment.DeviceKind.HEYCYAN_GLASSES -> HeyCyanControlScreen(deviceId, viewModel) { navController.popBackStack() }
                        deviceKind != null && com.halo.app.wearables.NativeWearableHost.supports(deviceKind) ->
                            com.halo.app.wearables.NativeWearableControlScreen(deviceId) { navController.popBackStack() }
                        else -> navController.popBackStack()
                    }
                }

                composable("integrations") {
                    com.halo.app.ui.screens.settings.ConnectedAppsScreen(onBack = { navController.popBackStack() },
                        onActions = { navigateSafely("skills") })
                }
                composable("advanced/servers") {
                    val model: com.halo.app.ui.screens.integrations.McpServersViewModel = viewModel(
                        factory = com.halo.app.ui.screens.integrations.McpServersViewModel.Factory(ManualDependencyGraph.mcpSettingsService))
                    com.halo.app.ui.screens.integrations.IntegrationsScreen(model,
                        onBack = { navController.popBackStack() }, onServer = { navigateSafely("advanced/servers/${android.net.Uri.encode(it)}") })
                }
                composable("advanced/servers/{serverId}", arguments = listOf(navArgument("serverId") { type = NavType.StringType })) { entry ->
                    val id = entry.arguments?.getString("serverId").orEmpty()
                    val model: com.halo.app.ui.screens.integrations.McpServerViewModel = viewModel(
                        key = "mcp:$id", factory = com.halo.app.ui.screens.integrations.McpServerViewModel.Factory(id, ManualDependencyGraph.mcpSettingsService))
                    com.halo.app.ui.screens.integrations.McpServerScreen(model, onBack = { navController.popBackStack() })
                }
                listOf("skills", "advanced/skills").forEach { skillRoute ->
                composable(skillRoute) {
                    SkillsScreen(
                        procedureStore = ManualDependencyGraph.learnedProcedureStore,
                        onUseWorkflow = { request -> navigateSafely("home"); homeViewModel.submitText(request) },
                        onIntegrations = { navigateSafely("integrations") },
                        appCapabilities = ManualDependencyGraph.appFunctionCapabilityIndex,
                        refreshAppCapabilities = { ManualDependencyGraph.appFunctionConsumer.refresh() },
                        screenControlAvailable = { com.halo.host.android.accessibility.HaloAccessibilityService.isEnabled },
                        providerRoleCheck = { skill ->
                            val capabilities = skill.requirements.filterIsInstance<com.halo.sdk.runtime.skills.SkillRequirement.ProviderCapability>().map { it.capability.uppercase() }
                            val role = when {
                                "vision" in skill.id.value || "IMAGE" in capabilities -> com.halo.sdk.provider.AiModelRole.VISION
                                skill.id.value == "halo.research" || "TOOLS" in capabilities -> com.halo.sdk.provider.AiModelRole.AGENTIC
                                else -> null
                            }
                            if (role == null) null else try {
                                kotlinx.coroutines.withTimeout(10_000) {
                                    ManualDependencyGraph.aiProviderRouter.resolveExecutionTarget(
                                        com.halo.sdk.provider.AiRequest(toolUseMode = if (role == com.halo.sdk.provider.AiModelRole.AGENTIC) com.halo.sdk.provider.ToolUseMode.REQUIRED else com.halo.sdk.provider.ToolUseMode.NONE),
                                        com.halo.sdk.provider.AiWorkloadSpec(
                                            requiredCapabilities = if (role == com.halo.sdk.provider.AiModelRole.VISION) setOf(com.halo.sdk.provider.AiCapability.TEXT, com.halo.sdk.provider.AiCapability.IMAGE) else setOf(com.halo.sdk.provider.AiCapability.TEXT),
                                            tools = if (role == com.halo.sdk.provider.AiModelRole.AGENTIC) com.halo.sdk.provider.AiFeatureRequirement.REQUIRED else com.halo.sdk.provider.AiFeatureRequirement.NOT_NEEDED,
                                            preferredRole = role))
                                }
                                null
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                if (cancelled !is kotlinx.coroutines.TimeoutCancellationException) throw cancelled
                                "Needs ${role.name} model setup"
                            } catch (_: Exception) { "Needs ${role.name} model setup" }
                        },
                        executionService = ManualDependencyGraph.skillExecutionService,
                        skillRegistry = ManualDependencyGraph.skillRegistry,
                        onBack = { navController.popBackStack() },
                        toolRegistry = ManualDependencyGraph.toolRegistry,
                        availabilityResolver = ManualDependencyGraph.toolAvailabilityResolver,
                        capabilityCatalogue = ManualDependencyGraph.capabilityCatalogue,
                        onInstallCustomSkill = ManualDependencyGraph::installCustomSkillPackage,
                        instructionSource = ManualDependencyGraph.skillInstructionSource,
                        technical = skillRoute == "advanced/skills",
                        packageIssues = ManualDependencyGraph.customSkillPackages.issues,
                        onLocalModels = { navigateSafely("settings/intelligence/on-device") },
                        onModelRoles = { navigateSafely("settings/intelligence/roles") },
                        capabilityStatus = ManualDependencyGraph.capabilityStatusViewModel,
                        onRequestSkillAccess = onRequestSkillPermissions,
                    )
                }
                }

                composable("workload_diagnostics") {
                    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(20.dp)) {
                        com.halo.app.ui.design.HaloScreenHeader(uiText("Workload diagnostics"), navigation = { navController.popBackStack() })
                        com.halo.app.ui.screens.settings.WorkloadDiagnosticsPanel(ManualDependencyGraph.aiProviderRouter)
                    }
                }
                composable("advanced_settings") {
                    val viewModel = ManualDependencyGraph.settingsViewModel
                    LaunchedEffect(viewModel) { viewModel.navigationEvents.collectLatest(::navigateSafely) }
                    SettingsScreen(viewModel, initialAdvanced = true, onBack = { navController.popBackStack() },
                        onSetup = { stage -> setupStore.open(stage); setupSession = true; navigateSafely("guided_setup") })
                }

                composable("runtime_status") {
                    RuntimeScreen(
                        projection = ManualDependencyGraph.runtimeUiProjection,
                        catalogueSource = ManualDependencyGraph.capabilityCatalogue,
                        onBack = { navController.popBackStack() },
                        onOpenSystemCheck = { navigateSafely("system_check") }
                    )
                }

                listOf("system_check", "technical_report", "developer_check").forEach { checkRoute ->
                composable(checkRoute) {
                    val context = LocalContext.current
                    val viewModel = remember(context) {
                        SystemCheckViewModel(
                            appContext = context.applicationContext,
                            providerRouter = ManualDependencyGraph.aiProviderRouter,
                            modelManager = ManualDependencyGraph.modelManager,
                            inferenceLedger = ManualDependencyGraph.inferenceLedger,
                            // RUNTIME-056: the Phone abilities list reports real descriptor
                            // availability instead of hardcoded "Available" rows.
                            toolRegistry = ManualDependencyGraph.toolRegistry,
                            toolAvailabilityResolver = ManualDependencyGraph.toolAvailabilityResolver,
                            remoteProviderRegistry = ManualDependencyGraph.providerGraph.remoteProviderPresenceRegistry,
                            remoteCredentialPresent = { key ->
                                !ManualDependencyGraph.storage.getString(key, null).isNullOrBlank()
                            },
                            // MINING-P0-001 native residency vs execution lease truth.
                            runtimeSnapshotSource = ManualDependencyGraph.runtimeSnapshotManager,
                            // MINING-P2-001 passive active-surface count for the presentation section.
                            presentationProjection = ManualDependencyGraph.presentationProjection,
                            payloadStore = ManualDependencyGraph.contentPayloadStore,
                            agentRuns = ManualDependencyGraph.agentRunStore,
                            speechDiagnostics = ManualDependencyGraph.speechDiagnosticRunner,
                            voicePipelineReport = { ManualDependencyGraph.voicePipelineTraceRecorder.report() },
                            localProfileSource = ManualDependencyGraph.localInferenceProfileSource,
                            modelProfileRepository = ManualDependencyGraph.modelRuntimeProfileRepository,
                            memoryPressure = { ManualDependencyGraph.providerGraph.nativeResourceCoordinator.budget.value.pressure },
                        )
                    }
                    if (checkRoute == "system_check") com.halo.app.ui.screens.settings.CheckUpScreen(
                        viewModel = viewModel, onBack = { navController.popBackStack() },
                        onIntelligence = { navigateSafely("ai_settings") },
                        onVoice = { navigateSafely("voice_settings") },
                        onTourRoute = ::navigateSafely,
                    ) else if (checkRoute == "technical_report") com.halo.app.ui.screens.settings.TechnicalReportScreen(
                        viewModel = viewModel, onBack = { navController.popBackStack() },
                    ) else SystemCheckScreen(
                        viewModel = viewModel,
                        onOpenPhoneSandbox = { navigateSafely("phone_control_sandbox") },
                        onOpenAutomationSandbox = { navigateSafely("automation_sandbox") },
                        onOpenIntelligence = { navigateSafely("ai_settings") },
                        onOpenVoiceSettings = { navigateSafely("voice_settings") },
                        onBack = { navController.popBackStack() }
                    )
                }

                }
                composable("automation_sandbox") {
                    com.halo.app.ui.screens.settings.AutomationSandboxScreen(onBack = { navController.popBackStack() })
                }
                composable("phone_control_sandbox") {
                    com.halo.app.ui.screens.settings.PhoneControlSandboxScreen(onBack = { navController.popBackStack() })
                }

                composable("notebook/conversations") {
                    if (kidsReady && !kidsMode) ConversationsListScreen(
                        conversationStore = ManualDependencyGraph.conversationStore,
                        onOpenConversation = { id, turn ->
                            val base = "notebook/conversation/${android.net.Uri.encode(id)}"
                            navigateSafely(turn?.let { "$base?turnId=${android.net.Uri.encode(it)}" } ?: base)
                        },
                        onBack = { navController.popBackStack() },
                        captureMutationAuthority = ManualDependencyGraph::captureSavedChatMutationAuthority,
                    )
                }

                composable(
                    "notebook/conversation/{conversationId}?turnId={turnId}",
                    arguments = listOf(navArgument("conversationId") { type = NavType.StringType },
                        navArgument("turnId") { type = NavType.StringType; nullable = true; defaultValue = null })
                ) { entry ->
                    val conversationId = entry.arguments?.getString("conversationId")
                    if (conversationId == null) {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else if (kidsReady && !kidsMode) androidx.compose.runtime.key(conversationId) {
                        val store = ManualDependencyGraph.conversationStore
                        val detailResult by androidx.compose.runtime.produceState<Result<com.halo.app.data.SavedChatDetail?>?>(
                            initialValue = null, key1 = store
                        ) {
                            try {
                                store.observeSavedChatDetail(conversationId).collect { value = Result.success(it) }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                value = Result.failure(failure)
                            }
                        }
                        val result = detailResult
                        val detail = result?.getOrNull()
                        when {
                            result == null -> com.halo.app.ui.design.HaloProgressPresentation(uiText("Loading…"))
                            detail == null -> Column(
                                Modifier.fillMaxSize().padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(uiText("Chat unavailable"),
                                    style = MaterialTheme.typography.titleLarge)
                                Text(uiText(if (result.isFailure) "This chat couldn’t be loaded. Open it again from Saved chats."
                                    else "This chat may be in Trash. Restore it from Notebook to read it again."),
                                    style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { navController.popBackStack() }) {
                                    Text(uiText("Back to Notebook"))
                                }
                            }
                            else -> {
                                val continuing by homeViewModel.conversationChanging.collectAsStateWithLifecycle()
                                ConversationDetailScreen(
                                    conversationId = conversationId,
                                    savedTitle = detail.conversation.title,
                                    turns = detail.turns,
                                    matchedTurnId = entry.arguments?.getString("turnId"),
                                    continuing = continuing,
                                    renameAvailable = !paused.paused,
                                    onRename = { expectedTitle, newTitle ->
                                        val admit = checkNotNull(ManualDependencyGraph.captureSavedChatMutationAuthority())
                                        store.renameConversation(conversationId, newTitle, expectedTitle = expectedTitle) {
                                            check(admit())
                                        }
                                    },
                                    onContinue = {
                                        homeViewModel.openConversation(conversationId) {
                                            if (navController.currentBackStackEntry == entry) navController.navigateToPrimary("home")
                                        }
                                    },
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                    }
                }

                composable(Screen.Settings.route) {
                    val viewModel = ManualDependencyGraph.settingsViewModel
                    LaunchedEffect(viewModel) { viewModel.navigationEvents.collectLatest(::navigateSafely) }
                    SettingsScreen(viewModel, rootRequest = settingsRootRequest, onSetup = { stage -> setupStore.open(stage); setupSession = true; navigateSafely("guided_setup") })
                }

                composable("automation?routineId={routineId}&watchId={watchId}", arguments = listOf(
                    navArgument("routineId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("watchId") { type = NavType.StringType; nullable = true; defaultValue = null })) { entry ->
                    com.halo.app.ui.screens.settings.AutomationScreen(ManualDependencyGraph.routinesViewModel,
                        focusWatchId = entry.arguments?.getString("watchId"),
                        focusRoutineId = entry.arguments?.getString("routineId"), onBack = { navController.popBackStack() }, onNotifications = { navigateSafely("notification_settings") },
                        onActivity = { navigateSafely(Screen.Activity.route) }, onInbox = { navigateSafely("notifications") })
                }
                composable("automation_review/{routineId}/{suggestionId}") { entry ->
                    com.halo.app.ui.screens.settings.AutomationScreen(ManualDependencyGraph.routinesViewModel,
                        onBack={navController.popBackStack()},onNotifications={navigateSafely("notification_settings")},
                        onActivity={navigateSafely(Screen.Activity.route)},onInbox={navigateSafely("notifications")},
                        reviewRoutineId=entry.arguments?.getString("routineId"),
                        reviewSuggestionId=entry.arguments?.getString("suggestionId"))
                }
                composable("memory_learning") {
                    com.halo.app.ui.screens.settings.LearningSettingsScreen(onBack={navController.popBackStack()})
                }
                composable("notifications") {
                    val model: com.halo.app.ui.screens.notifications.NotificationInboxViewModel = viewModel(
                        factory = com.halo.app.ui.screens.notifications.NotificationInboxViewModel.Factory(ManualDependencyGraph.notificationInboxSource))
                    com.halo.app.ui.screens.notifications.NotificationInboxScreen(model,
                        onBack = { navController.popBackStack() }, onOpen = { navigateSafely("notifications/${android.net.Uri.encode(it)}") },
                        onReviewActivity = { navigateSafely("activity?runId=${android.net.Uri.encode(it)}") })
                }
                composable("notifications/{notificationKey}", arguments = listOf(navArgument("notificationKey") { type = NavType.StringType })) { entry ->
                    val key = entry.arguments?.getString("notificationKey").orEmpty()
                    val model: com.halo.app.ui.screens.notifications.NotificationDetailViewModel = viewModel(
                        key = "notification:$key", factory = com.halo.app.ui.screens.notifications.NotificationDetailViewModel.Factory(key,
                            ManualDependencyGraph.notificationInboxSource, ManualDependencyGraph.applicationContext, ManualDependencyGraph.notificationReplyDispatcher))
                    com.halo.app.ui.screens.notifications.NotificationDetailScreen(model,
                        onBack = { navController.popBackStack() }, onPrivacy = { navigateSafely("notification_settings") })
                }
                composable("notification_settings") {
                    com.halo.app.ui.screens.settings.NotificationSettingsScreen(ManualDependencyGraph.routinesViewModel,
                        onOpenInbox = { navigateSafely("notifications") }, onBack = { navController.popBackStack() })
                }
                composable("ai_settings") {
                    IntelligenceScreen(
                        control = ManualDependencyGraph.providerControlRepository,
                        onBack = { navController.popBackStack() },
                        onBrowseModels = { navigateSafely("settings/intelligence/models") },
                        onProviderSetup = { navigateSafely("settings/intelligence/providers") },
                        onEditProvider = { navigateSafely("settings/intelligence/providers/${android.net.Uri.encode(it)}") },
                        onRoles = { navigateSafely("settings/intelligence/roles") },
                        onDevice = { navigateSafely("settings/intelligence/on-device") },
                        onContext = { navigateSafely("settings/intelligence/context") },
                        onDiagnostics = { navigateSafely("system_check") },
                        onVisionLab = { navigateSafely("vision_lab") },
                        onAudioLab = { navigateSafely("local_audio_lab") },
                        onAdvanced = { navigateSafely("advanced_settings") },
                        onNotebookSearch = ::openNotebookSearch,
                        onUsage = { navigateSafely("settings/shared-requests") },
                    )
                }
                composable("local_audio_lab") {
                    val model: com.halo.app.ui.screens.settings.LocalAudioLabViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                    com.halo.app.ui.screens.settings.LocalAudioLabScreen(model,
                        onBack = { navController.popBackStack() },
                        onModels = { navigateSafely("settings/intelligence/on-device") })
                }
                composable("vision_lab") {
                    val model: com.halo.app.ui.screens.settings.VisionLabViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                    com.halo.app.ui.screens.settings.VisionLabScreen(model,
                        onBack = { navController.popBackStack() }, onPrivacy = { navigateSafely("settings/intelligence/context") },
                        onCamera = { navigateSafely("home") })
                }
                composable("provider_setup") {
                    com.halo.app.ui.screens.settings.ProviderCenterScreen(ManualDependencyGraph.providerControlRepository,
                        onBack = { navController.popBackStack() }, onProvider = { navigateSafely(if (it == com.halo.providers.litert.LiteRtLocalProvider.ProviderIds.LITERT) "settings/intelligence/on-device" else "settings/intelligence/providers/${android.net.Uri.encode(it)}") })
                }
                composable("settings/intelligence/providers") {
                    com.halo.app.ui.screens.settings.ProviderCenterScreen(ManualDependencyGraph.providerControlRepository,
                        onBack = { navController.popBackStack() }, onProvider = { navigateSafely(if (it == com.halo.providers.litert.LiteRtLocalProvider.ProviderIds.LITERT) "settings/intelligence/on-device" else "settings/intelligence/providers/${android.net.Uri.encode(it)}") })
                }
                composable("settings/intelligence/providers/{providerId}") { entry ->
                    com.halo.app.ui.screens.settings.ProviderDetailScreen(ManualDependencyGraph.providerControlRepository,
                        providerId = entry.arguments?.getString("providerId").orEmpty(),
                        onBack = { navController.popBackStack() },
                        onModels = { navigateSafely("settings/intelligence/models?providerId=${android.net.Uri.encode(it)}") },
                        onAssignRole = { navigateSafely("settings/intelligence/roles") },
                        onDevice = { navigateSafely("settings/intelligence/on-device") },
                        onImages = { navigateSafely("settings/intelligence/images/${android.net.Uri.encode(entry.arguments?.getString("providerId").orEmpty())}") },
                        onDiagnostics = { navigateSafely("system_check") })
                }
                composable("settings/intelligence/images/{providerId}") { entry ->
                    val provider = entry.arguments?.getString("providerId").orEmpty()
                    com.halo.app.ui.screens.settings.ImageModelsScreen(ManualDependencyGraph.workspaceImageService, provider,
                        onBack = { navController.popBackStack() }, onSetup = { navigateSafely("settings/intelligence/providers/${android.net.Uri.encode(provider)}") })
                }
                composable("model_browser") {
                    com.halo.app.ui.screens.settings.ModelBrowserScreen(ManualDependencyGraph.modelBrowserViewModel,
                        onBack = { navController.popBackStack() }, onProvider = { navigateSafely(if (it == com.halo.providers.litert.LiteRtLocalProvider.ProviderIds.LITERT) "settings/intelligence/on-device" else "settings/intelligence/providers/${android.net.Uri.encode(it)}") })
                }
                composable("settings/intelligence/models?providerId={providerId}&role={role}", arguments = listOf(
                    androidx.navigation.navArgument("providerId") { type = androidx.navigation.NavType.StringType; defaultValue = "" },
                    androidx.navigation.navArgument("role") { type = androidx.navigation.NavType.StringType; defaultValue = "" })) { entry ->
                    com.halo.app.ui.screens.settings.ModelBrowserScreen(ManualDependencyGraph.modelBrowserViewModel,
                        onBack = { navController.popBackStack() }, onProvider = { navigateSafely(if (it == com.halo.providers.litert.LiteRtLocalProvider.ProviderIds.LITERT) "settings/intelligence/on-device" else "settings/intelligence/providers/${android.net.Uri.encode(it)}") },
                        initialProvider = entry.arguments?.getString("providerId")?.takeIf { it.isNotBlank() },
                        initialRole = entry.arguments?.getString("role")?.let { raw -> com.halo.sdk.provider.AiModelRole.entries.firstOrNull { it.name == raw } })
                }
                composable("settings/shared-requests") {
                    com.halo.app.ui.screens.settings.SharedAnswerHistoryScreen(ManualDependencyGraph.sharedAnswerHistory,
                        onBack = { navController.popBackStack() })
                }
                composable("settings/intelligence/usage") {
                    com.halo.app.ui.screens.settings.IntelligenceUsageScreen(ManualDependencyGraph.inferenceLedger,
                        onBack = { navController.popBackStack() }, onDiagnostics = { navigateSafely("system_check") })
                }
                composable("settings/intelligence/roles") {
                    com.halo.app.ui.screens.settings.ModelRolesScreen(ManualDependencyGraph.providerControlRepository,
                        onBack = { navController.popBackStack() }, onPick = { navigateSafely("settings/intelligence/models?role=${it.name}") },
                        evidence = ManualDependencyGraph.localRoleEvidenceController,
                        onExplore = { ManualDependencyGraph.intelligenceViewModel.exploreLocalCandidates(it); navigateSafely("settings/intelligence/on-device") })
                }
                composable("settings/intelligence/on-device") {
                    com.halo.app.ui.screens.settings.OnDeviceModelsScreen(ManualDependencyGraph.intelligenceViewModel, onBack = { navController.popBackStack() }, onConfigureRoles = { navigateSafely("settings/intelligence/roles") }, onAudioLab = { navigateSafely("local_audio_lab") }, onVisionLab = { navigateSafely("vision_lab") }, onLocalSearch = ::openNotebookSearch)
                }
                composable("local_model_lab") {
                    com.halo.app.ui.screens.settings.OnDeviceModelsScreen(ManualDependencyGraph.intelligenceViewModel,
                        onBack = { navController.popBackStack() }, onConfigureRoles = { navigateSafely("settings/intelligence/roles") },
                        onAudioLab = { navigateSafely("local_audio_lab") }, onVisionLab = { navigateSafely("vision_lab") },
                        onLocalSearch = ::openNotebookSearch, technical = true)
                }
                composable("settings/intelligence/context") {
                    com.halo.app.ui.screens.settings.ContextPrivacyScreen(ManualDependencyGraph.contextPrivacyViewModel,
                        onBack = { navController.popBackStack() },
                        onAdvanced = { navigateSafely("settings/intelligence/policy") },
                        onPermissions = { navigateSafely("permissions") })
                }
                composable("settings/voice/input") {
                    com.halo.app.ui.screens.settings.SpeechRecognitionSettingsScreen(ManualDependencyGraph.voiceSettingsViewModel,
                        onOpenProvider = { navigateSafely("settings/intelligence/providers/openrouter") },
                        onBack = { navController.popBackStack() }, onSpeechLab = { navigateSafely("settings/voice/speech-lab") })
                }
                composable("settings/voice/speech-lab") {
                    val lab = remember { com.halo.app.ui.screens.settings.SpeechLabViewModel(ManualDependencyGraph.speechDiagnosticRunner) }
                    com.halo.app.ui.screens.settings.SpeechLabScreen(lab, onBack = { navController.popBackStack() })
                }
                listOf("settings/voice/output", "advanced/voices").forEach { voiceRoute ->
                composable(voiceRoute) {
                    com.halo.app.ui.screens.settings.SpeechOutputSettings(ManualDependencyGraph.voiceSettingsViewModel,
                        technical = voiceRoute == "advanced/voices",
                        onElevenLabs = { navigateSafely("settings/voice/elevenlabs") }, onBack = { navController.popBackStack() })
                }
                }
                composable("settings/intelligence/policy") {
                    com.halo.app.ui.screens.settings.IntelligencePolicyScreen(ManualDependencyGraph.intelligenceViewModel,
                        onBack = { navController.popBackStack() }, onBrowseModels = { navigateSafely("settings/intelligence/on-device") })
                }
                composable("settings/voice/elevenlabs") {
                    val provider = ManualDependencyGraph.speechSynthesisRegistry.providers.filterIsInstance<com.halo.providers.elevenlabs.tts.ElevenLabsTtsProvider>().first()
                    val output = ManualDependencyGraph.haloSpeechOutputCoordinator
                    val test by output.outputTest.collectAsStateWithLifecycle()
                    val mode by ManualDependencyGraph.privacyModes.mode.collectAsStateWithLifecycle()
                    com.halo.app.ui.screens.settings.ElevenLabsSettingsScreen(provider,
                        onBack = { navController.popBackStack() },
                        onTestVoice = { output.testOutput(com.halo.sdk.runtime.SpeechOutputTarget.Phone, "Phone speaker",
                            phrase = "Halo voice test.", previewProviderId = provider.metadata.id) },
                        outputTest = test,
                        onStopTest = { output.stopIfTransaction(it) },
                        powerMode = mode == com.halo.app.ai.PrivacyMode.CLOUD,
                        onUseProvider = { ManualDependencyGraph.speechSynthesisRegistry.selector.selectTts(provider.metadata.id) })
                }
                composable("assistant_diagnostics") {
                    AndroidAssistantScreen(ManualDependencyGraph.assistantRoleController,
                        audioAffinity = ManualDependencyGraph.haloSpeechOutputCoordinator.session.affinity,
                        showDiagnostics = true, onBack = { navController.popBackStack() })
                }
                composable("android_assistant") {
                    AndroidAssistantScreen(
                        ManualDependencyGraph.assistantRoleController,
                        // MINING-P0-001 interaction audio affinity: the coordinator that owns the
                        // audio leases owns this record, so it stays the single source of truth.
                        audioAffinity = ManualDependencyGraph.haloSpeechOutputCoordinator.session.affinity,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("voice_settings") {
                    val viewModel = ManualDependencyGraph.voiceSettingsViewModel
                    LaunchedEffect(viewModel) {
                        viewModel.navigationEvents.collectLatest { if (it == "back") navController.popBackStack() }
                    }
                    VoiceSettingsScreen(viewModel, onBack = { navController.popBackStack() }, onSpeechOutput = { navigateSafely("settings/voice/output") },
                        onSpeechRecognition = { navigateSafely("settings/voice/input") })
                }

                composable("permissions") {
                    PermissionsScreen(
                        guideStore = setupStore,
                        onBack = { navController.popBackStack() },
                        onRequestPermissions = onRequestPermissions,
                        storageAccessRepository = ManualDependencyGraph.storageAccessRepository,
                        onOpenStorageBackup = { navigateSafely("storage_backup") },
                    )
                }
                composable("storage_backup") {
                    StorageBackupScreen(ManualDependencyGraph.storageBackupViewModel) { navController.popBackStack() }
                }
                composable("discovery") {
                    val viewModel = ManualDependencyGraph.pairingViewModel
                    LaunchedEffect(viewModel) {
                        viewModel.navigationEvents.collectLatest { if (it == "back") navController.popBackStack() }
                    }
                    PairingScreen(
                        viewModel = viewModel,
                        onRequestBluetoothPermissions = onRequestBluetoothPermissions,
                        onRequestBluetoothEnable = onRequestBluetoothEnable
                    )
                }
            }
            } // Lab boundary
            } // SharedTransitionLayout; external Activity cannot share across windows
            val sessionActive by homeViewModel.voiceModeActive.collectAsStateWithLifecycle()
            androidx.activity.compose.BackHandler(sessionActive && !kidsMode && shellOrbVisible) {
                homeViewModel.stopVoiceMode()
            }
            if (shellOrbVisible) Zone6SheetLayer(zone6Sheets)
        }
        }
    }
    }
    } // shell presence ownership
    }
}
