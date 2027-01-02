package net.matsudamper.gptclient

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import net.matsudamper.gptclient.MediaRequest
import net.matsudamper.gptclient.datastore.SettingDataStore
import net.matsudamper.gptclient.datastore.ThemeMode
import net.matsudamper.gptclient.navigation.Navigator
import net.matsudamper.gptclient.room.AppDatabase
import net.matsudamper.gptclient.ui.ChatListUiState
import net.matsudamper.gptclient.ui.NewChatUiState
import net.matsudamper.gptclient.ui.ProjectUiState
import net.matsudamper.gptclient.ui.SettingsScreenUiState
import net.matsudamper.gptclient.ui.ShareUiState
import net.matsudamper.gptclient.ui.VoiceInputUiState
import net.matsudamper.gptclient.ui.theme.AppTheme
import net.matsudamper.gptclient.usecase.DeleteChatRoomUseCase
import net.matsudamper.gptclient.usecase.DeleteVoiceInputUseCase
import net.matsudamper.gptclient.viewmodel.AddRequestUseCase
import net.matsudamper.gptclient.viewmodel.AppNavigationViewModel
import net.matsudamper.gptclient.viewmodel.ChatViewModel
import net.matsudamper.gptclient.viewmodel.MainScreenViewModel
import net.matsudamper.gptclient.viewmodel.NewChatViewModel
import net.matsudamper.gptclient.viewmodel.ProjectViewModel
import net.matsudamper.gptclient.viewmodel.SettingViewModel
import net.matsudamper.gptclient.viewmodel.ShareViewModel
import net.matsudamper.gptclient.viewmodel.VoiceInputViewModel
import org.koin.java.KoinJavaComponent.getKoin

@Composable
fun App(
    launchNavigationRequest: LaunchNavigationRequest = LaunchNavigationRequest.none(),
    providePlatformRequest: () -> PlatformRequest,
) {
    val settingDataStore: SettingDataStore = remember { getKoin().get() }
    val themeMode = settingDataStore.getThemeModeFlow()
        .collectAsState(initial = ThemeMode.SYSTEM).value
    val isSystemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    SyncSystemBarsAppearance(isDark = isDark)

    AppTheme(isDark = isDark) {
        val viewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current) {
            "No ViewModelStoreOwner was provided via LocalViewModelStoreOwner"
        }
        val appNavigationViewModel = viewModel(viewModelStoreOwner) {
            AppNavigationViewModel()
        }
        val backStack = appNavigationViewModel.backStack
        val appNavigator = appNavigationViewModel.appNavigator
        val sharedDraftStore = appNavigationViewModel.sharedDraftStore

        LaunchedEffect(launchNavigationRequest.id) {
            launchNavigationRequest.navigator?.let { navigator ->
                appNavigator.navigateClearToStart(navigator)
            }
        }

        MainScreen(
            modifier = Modifier.fillMaxSize(),
            backStack = backStack,
            uiStateProvider = remember(appNavigator) {
                object : UiStateProvider {
                    @Composable
                    override fun provideNewChatUiState(): NewChatUiState {
                        val viewModel = viewModel {
                            val koin = getKoin()
                            NewChatViewModel(
                                appNavigator = appNavigator,
                                appDatabase = koin.get(),
                                settingDataStore = koin.get(),
                                localModelRepository = koin.get(),
                                sharedDraftStore = sharedDraftStore,
                            )
                        }
                        LaunchedEffect(viewModel, providePlatformRequest) {
                            viewModel.eventHandler.collect(
                                object : NewChatViewModel.Event {
                                    override fun providePlatformRequest(): PlatformRequest = providePlatformRequest()
                                    override fun provideMediaRequest(): MediaRequest = getKoin().get()
                                },
                            )
                        }
                        return viewModel.uiState.collectAsState().value
                    }

                    @Composable
                    override fun provideChatUiState(
                        navigator: Navigator.Chat,
                    ): ChatListUiState {
                        val viewModel = viewModel {
                            val koin = getKoin()
                            ChatViewModel(
                                openContext = navigator.openContext,
                                insertDataAndAddRequestUseCase = createInsertDataAndAddRequestUseCase(),
                                appDatabase = koin.get(),
                                localModelRepository = koin.get(),
                                platformRequest = koin.get(),
                            )
                        }
                        LaunchedEffect(viewModel, providePlatformRequest) {
                            viewModel.eventHandler.collect(
                                object : ChatViewModel.Event {
                                    override fun providePlatformRequest(): PlatformRequest = providePlatformRequest()
                                    override fun provideMediaRequest(): MediaRequest = getKoin().get()
                                },
                            )
                        }
                        return viewModel.uiStateFlow.collectAsState().value
                    }

                    @Composable
                    override fun provideSettingUiState(): SettingsScreenUiState {
                        val viewModel = viewModel {
                            val koin = getKoin()
                            SettingViewModel(
                                settingDataStore = koin.get(),
                                localModelRepository = koin.get(),
                            )
                        }
                        LaunchedEffect(viewModel, providePlatformRequest) {
                            viewModel.eventHandler.collect(
                                object : SettingViewModel.Event {
                                    override fun providePlatformRequest(): PlatformRequest = providePlatformRequest()
                                },
                            )
                        }
                        val uiState = viewModel.uiStateFlow.collectAsState().value
                        LifecycleEventEffect(Lifecycle.Event.ON_START) {
                            if (uiState is SettingsScreenUiState.Loaded) {
                                (uiState.listener as? SettingViewModel.LifecycleListener)?.onStart()
                            }
                        }
                        return uiState
                    }

                    @Composable
                    override fun provideMainScreenUiState(): MainScreenUiState {
                        val viewModel = viewModel(viewModelStoreOwner) {
                            MainScreenViewModel(
                                appNavigator = appNavigator,
                                appDatabase = getKoin().get(),
                                deleteChatRoomUseCase = DeleteChatRoomUseCase(
                                    appDatabase = getKoin().get(),
                                ),
                                deleteVoiceInputUseCase = createDeleteVoiceInputUseCase(),
                            )
                        }
                        LaunchedEffect(viewModel, providePlatformRequest) {
                            viewModel.eventHandler.collect(
                                object : MainScreenViewModel.Event {
                                    override fun providePlatformRequest(): PlatformRequest = providePlatformRequest()
                                },
                            )
                        }

                        return viewModel.uiStateFlow.collectAsState().value
                    }

                    @Composable
                    override fun provideProjectUiState(
                        navigator: Navigator.Project,
                    ): ProjectUiState {
                        val viewModel = viewModel(
                            viewModelStoreOwner = viewModelStoreOwner,
                            key = navigator.type.toString(),
                        ) {
                            val koin = getKoin()
                            ProjectViewModel(
                                appNavigator = appNavigator,
                                navigator = navigator,
                                appDatabase = koin.get(),
                                settingDataStore = koin.get(),
                                localModelRepository = koin.get(),
                                sharedDraftStore = sharedDraftStore,
                            )
                        }
                        LaunchedEffect(viewModel, providePlatformRequest) {
                            viewModel.eventHandler.collect(
                                object : ProjectViewModel.Event {
                                    override fun providePlatformRequest(): PlatformRequest = providePlatformRequest()
                                    override fun provideMediaRequest(): MediaRequest = getKoin().get()
                                },
                            )
                        }

                        return viewModel.uiStateFlow.collectAsState().value
                    }

                    @Composable
                    override fun provideShareUiState(
                        navigator: Navigator.Share,
                    ): ShareUiState {
                        val viewModel = viewModel {
                            val koin = getKoin()
                            ShareViewModel(
                                navigator = navigator,
                                appNavigator = appNavigator,
                                sharedDraftStore = sharedDraftStore,
                                projectDao = koin.get<AppDatabase>().projectDao(),
                                settingDataStore = koin.get(),
                                platformRequest = koin.get(),
                            )
                        }
                        return viewModel.uiStateFlow.collectAsState().value
                    }

                    @Composable
                    override fun provideVoiceInputUiState(
                        navigator: Navigator.VoiceInput,
                    ): VoiceInputUiState {
                        // 他の画面へ移動しても録音や認識を続けるため、画面ではなくアプリ全体の ViewModelStore に置く
                        val viewModel = viewModel(viewModelStoreOwner) {
                            val koin = getKoin()
                            VoiceInputViewModel(
                                voiceInputDao = koin.get<AppDatabase>().voiceInputDao(),
                                voiceInputUsageDao = koin.get<AppDatabase>().voiceInputUsageDao(),
                                deleteVoiceInputUseCase = createDeleteVoiceInputUseCase(),
                                settingDataStore = koin.get(),
                                audioStorage = koin.get(),
                                audioRecorder = koin.get(),
                                shareTextSupported = koin.get<PlatformRequest>().isShareTextSupported,
                            )
                        }
                        LaunchedEffect(viewModel, navigator) {
                            viewModel.open(navigator)
                        }
                        LaunchedEffect(viewModel, providePlatformRequest) {
                            viewModel.eventHandler.collect(
                                object : VoiceInputViewModel.Event {
                                    override fun providePlatformRequest(): PlatformRequest = providePlatformRequest()
                                    override fun provideMicrophonePermissionRequest(): MicrophonePermissionRequest = getKoin().get()
                                },
                            )
                        }

                        return viewModel.uiStateFlow.collectAsState().value
                    }

                    private fun createDeleteVoiceInputUseCase(): DeleteVoiceInputUseCase {
                        val koin = getKoin()
                        return DeleteVoiceInputUseCase(
                            voiceInputDao = koin.get<AppDatabase>().voiceInputDao(),
                            audioStorage = koin.get(),
                        )
                    }

                    private fun createInsertDataAndAddRequestUseCase(): AddRequestUseCase {
                        val koin = getKoin()
                        return AddRequestUseCase(
                            appDatabase = koin.get(),
                            workManagerScheduler = koin.get(),
                        )
                    }
                }
            },
        )
    }
}
