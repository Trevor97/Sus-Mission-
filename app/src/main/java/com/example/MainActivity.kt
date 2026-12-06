package com.example

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.game.AppRoute
import com.example.game.HapticCue
import com.example.game.SusMissionController
import com.example.model.AppearanceMode
import com.example.model.RoomPhase
import com.example.ui.components.CreamToastOverlay
import com.example.ui.components.SusPhoneFrame
import com.example.ui.screens.GameRoomScreen
import com.example.ui.screens.GuestWaitScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.HostLobbyScreen
import com.example.ui.screens.HostSetupScreen
import com.example.ui.screens.JoinScanScreen
import com.example.ui.screens.PlayerDashboardScreen
import com.example.ui.screens.RevealScreen
import com.example.ui.theme.SusMissionTheme

class SusMissionViewModel(appContext: android.content.Context) : ViewModel() {
    val controller = SusMissionController(appContext.applicationContext, viewModelScope)

    override fun onCleared() {
        controller.cleanupSession()
        super.onCleared()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val vm: SusMissionViewModel = viewModel(
                factory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        return SusMissionViewModel(applicationContext) as T
                    }
                }
            )
            SusMissionApp(vm = vm, activity = this)
        }
    }
}

@Composable
fun SusMissionApp(
    vm: SusMissionViewModel,
    activity: ComponentActivity? = null
) {
    val controller = vm.controller
    val state by controller.state.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var hostSetupDemoDefault by remember { mutableStateOf(false) }

    // Keep screen awake during active lobbies, game sessions, and reveal
    val keepAwake = state.route != AppRoute.HOME && state.phase != RoomPhase.ENDED
    DisposableEffect(keepAwake, activity) {
        if (keepAwake) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(Unit) {
        controller.haptics.collect { cue ->
            val type = when (cue) {
                HapticCue.SUCCESS, HapticCue.CLAIM -> HapticFeedbackType.LongPress
                else -> HapticFeedbackType.TextHandleMove
            }
            haptics.performHapticFeedback(type)
        }
    }

    val cycleAppearance = {
        val next = when (state.appearanceMode) {
            AppearanceMode.SYSTEM -> AppearanceMode.CREAM
            AppearanceMode.CREAM -> AppearanceMode.DARK
            AppearanceMode.DARK -> AppearanceMode.SYSTEM
        }
        controller.setAppearanceMode(next)
    }

    BackHandler(enabled = state.route != AppRoute.HOME) {
        when (state.route) {
            AppRoute.HOST_SETUP, AppRoute.JOIN_SCAN -> controller.navigateTo(AppRoute.HOME)
            AppRoute.HOST_LOBBY, AppRoute.GUEST_WAIT, AppRoute.REVEAL -> controller.exitToHome()
            AppRoute.GAME_ROOM -> controller.leaveGameRoomToMissions()
            AppRoute.DASHBOARD -> if (state.isDemoMode) controller.exitToHome()
            AppRoute.HOME -> Unit
        }
    }

    SusMissionTheme(
        themeId = state.themeId,
        appearanceMode = state.appearanceMode
    ) {
        SusPhoneFrame {
            Box(modifier = Modifier.fillMaxSize()) {
                when (state.route) {
                    AppRoute.HOME -> HomeScreen(
                        state = state,
                        onHostClick = {
                            hostSetupDemoDefault = false
                            controller.navigateTo(AppRoute.HOST_SETUP)
                        },
                        onJoinClick = { controller.startScanningForRooms() },
                        onDemoHostClick = {
                            hostSetupDemoDefault = true
                            controller.navigateTo(AppRoute.HOST_SETUP)
                        },
                        onDemoGuestClick = {
                            controller.startGuestDemo("You")
                        },
                        onCycleAppearance = cycleAppearance,
                        onSelectAppearance = { controller.setAppearanceMode(it) }
                    )

                    AppRoute.HOST_SETUP -> HostSetupScreen(
                        state = state,
                        defaultDemoMode = hostSetupDemoDefault,
                        onBack = { controller.navigateTo(AppRoute.HOME) },
                        onUpdateConfig = { theme, timer, confirm ->
                            controller.updateSetupConfig(theme, timer, confirm)
                        },
                        onLaunchHost = { name, demo ->
                            controller.startHostingRoom(name, demoMode = demo)
                        }
                    )

                    AppRoute.HOST_LOBBY -> HostLobbyScreen(
                        state = state,
                        onApprove = { controller.approveJoinRequest(it) },
                        onDecline = { controller.declineJoinRequest(it) },
                        onToggleShowList = { controller.toggleMissionListPreview() },
                        onStartGame = { controller.startGame() },
                        onLeave = { controller.exitToHome() }
                    )

                    AppRoute.JOIN_SCAN -> JoinScanScreen(
                        state = state,
                        onBack = { controller.navigateTo(AppRoute.HOME) },
                        onScanBle = { code -> controller.startScanningForRooms(code) },
                        onQrDetected = { raw, name -> controller.joinByQrRaw(raw, name) },
                        onJoinRoom = { room, name -> controller.joinRoom(room, name) },
                        onStartDemoGuest = { name -> controller.startGuestDemo(name) }
                    )

                    AppRoute.GUEST_WAIT -> GuestWaitScreen(
                        state = state,
                        onLeave = { controller.exitToHome() }
                    )

                    AppRoute.DASHBOARD -> PlayerDashboardScreen(
                        state = state,
                        onCompleteMission = { controller.completeActiveMission() },
                        onFailMission = { controller.failActiveMission(isTimeout = false) },
                        onShuffleMissions = { controller.shuffleRemainingMissions() },
                        onAnswerClaim = { claim, allow -> controller.answerIncomingClaim(claim, allow) },
                        onAnswerAccessRequest = { allow -> controller.answerAccessRequest(allow) },
                        onRequestOpenGameRoom = { controller.requestOpenGameRoom() },
                        onToggleDemoDenyAccess = { controller.toggleDemoDenyNextAccess() },
                        onToggleDemoOutOfRange = { controller.toggleDemoSimulateOutOfRange() },
                        onDemoEndGame = { controller.triggerDemoHostEnd() },
                        onCycleAppearance = cycleAppearance
                    )

                    AppRoute.GAME_ROOM -> GameRoomScreen(
                        state = state,
                        onToggleShowList = { controller.toggleMissionListPreview() },
                        onEndGame = { controller.endGame() },
                        onBackToMyMissions = { controller.leaveGameRoomToMissions() }
                    )

                    AppRoute.REVEAL -> RevealScreen(
                        state = state,
                        onRevealNext = { controller.revealNextPlayer() },
                        onBackHome = { controller.exitToHome() }
                    )
                }

                // Floating Cream Toast Overlay with Emoji Reactions
                val toast = state.activeToast
                CreamToastOverlay(
                    toast = toast,
                    onReact = { emoji ->
                        val evId = toast?.eventId
                        val actorId = toast?.actorId
                        if (evId != null && actorId != null) {
                            controller.sendReaction(evId, actorId, emoji)
                        }
                    },
                    onDismiss = { controller.dismissToast() },
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        }
    }
}
