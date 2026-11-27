package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.VoiceChat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.ai.StudioAiService
import com.example.data.repository.StudioFirestoreRepository
import com.example.media.AudioPlayerHelper
import com.example.media.AudioRecorderHelper
import com.example.ui.auth.AuthScreen
import com.example.ui.chat.ChatScreen
import com.example.ui.chat.ChatViewModel
import com.example.ui.music.MusicScreen
import com.example.ui.music.MusicViewModel
import com.example.ui.settings.ProfileBottomSheet
import com.example.ui.settings.StudioProfileViewModel
import com.example.ui.theme.SonoraCoral
import com.example.ui.transcribe.TranscribeScreen
import com.example.ui.transcribe.TranscribeViewModel
import com.example.ui.voice.LiveVoiceScreen
import com.example.ui.voice.LiveVoiceViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

const val ROUTE_VOICE = "voice"
const val ROUTE_CHAT = "chat"
const val ROUTE_TRANSCRIBE = "transcribe"
const val ROUTE_MUSIC = "music"

private data class StudioTab(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
    val testTag: String
)

private val studioTabs = listOf(
    StudioTab(ROUTE_VOICE, R.string.nav_voice, Icons.Rounded.RecordVoiceOver, "tab_voice"),
    StudioTab(ROUTE_CHAT, R.string.nav_chat, Icons.Rounded.VoiceChat, "tab_chat"),
    StudioTab(ROUTE_TRANSCRIBE, R.string.nav_transcribe, Icons.Rounded.GraphicEq, "tab_transcribe"),
    StudioTab(ROUTE_MUSIC, R.string.nav_music, Icons.Rounded.MusicNote, "tab_music")
)

@Composable
fun AppRoot() {
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            StudioShell(user = user)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioShell(user: FirebaseUser) {
    val uid = user.uid
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_CHAT

    val aiService = remember(uid) { StudioAiService() }

    val profileViewModel: StudioProfileViewModel = viewModel(
        key = "profile_$uid",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                StudioProfileViewModel(StudioFirestoreRepository(db), uid)
            }
        }
    )

    val voiceViewModel: LiveVoiceViewModel = viewModel(
        key = "voice_$uid",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                LiveVoiceViewModel(StudioFirestoreRepository(db), aiService, uid)
            }
        }
    )

    val chatViewModel: ChatViewModel = viewModel(
        key = "chat_$uid",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                ChatViewModel(StudioFirestoreRepository(db), aiService, uid)
            }
        }
    )

    val transcribeViewModel: TranscribeViewModel = viewModel(
        key = "transcribe_$uid",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                TranscribeViewModel(
                    repository = StudioFirestoreRepository(db),
                    aiService = aiService,
                    recorderHelper = AudioRecorderHelper(app),
                    playerHelper = AudioPlayerHelper(),
                    currentUserId = uid
                )
            }
        }
    )

    val musicViewModel: MusicViewModel = viewModel(
        key = "music_$uid",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                MusicViewModel(
                    repository = StudioFirestoreRepository(db),
                    aiService = aiService,
                    playerHelper = AudioPlayerHelper(),
                    cacheDir = app.cacheDir,
                    currentUserId = uid
                )
            }
        }
    )

    LaunchedEffect(uid) {
        profileViewModel.syncUserProfile(user)
    }

    var showProfileSheet by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    actions = {
                        IconButton(
                            onClick = { showProfileSheet = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("profile_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = "Account and studio settings",
                                tint = SonoraCoral
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        studioTabs.forEach { tab ->
                            val label = stringResource(tab.labelRes)
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = label) },
                                label = { Text(label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(modifier = Modifier.weight(0.1f))
                        studioTabs.forEach { tab ->
                            val label = stringResource(tab.labelRes)
                            NavigationRailItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = label) },
                                label = { Text(label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_CHAT,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 820.dp)
                    ) {
                        composable(ROUTE_VOICE) {
                            LiveVoiceScreen(viewModel = voiceViewModel)
                        }
                        composable(ROUTE_CHAT) {
                            ChatScreen(viewModel = chatViewModel)
                        }
                        composable(ROUTE_TRANSCRIBE) {
                            TranscribeScreen(viewModel = transcribeViewModel)
                        }
                        composable(ROUTE_MUSIC) {
                            MusicScreen(viewModel = musicViewModel)
                        }
                    }
                }
            }
        }
    }

    if (showProfileSheet) {
        ProfileBottomSheet(
            user = user,
            viewModel = profileViewModel,
            onDismiss = { showProfileSheet = false },
            onSignOut = {
                showProfileSheet = false
                signOut(
                    credentialManager = credentialManager,
                    scope = scope,
                    onBeforeSignOut = {
                        voiceViewModel.stopLiveConversation(saveToCloud = false)
                    }
                )
            }
        )
    }
}
