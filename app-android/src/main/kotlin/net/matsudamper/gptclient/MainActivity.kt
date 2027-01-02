package net.matsudamper.gptclient

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import net.matsudamper.gptclient.entity.VoiceInput
import net.matsudamper.gptclient.localmodel.EXTRA_OPEN_LOCAL_MODEL_SETTINGS
import net.matsudamper.gptclient.navigation.Navigator
import net.matsudamper.gptclient.room.entity.BuiltinProjectId
import net.matsudamper.gptclient.room.entity.ChatRoomId
import net.matsudamper.gptclient.room.entity.ProjectId
import org.koin.android.ext.android.getKoin
import org.koin.dsl.module

class MainActivity : ComponentActivity() {
    private val mediaRequest = AndroidMediaRequest(this)
    private val microphonePermissionRequest = AndroidMicrophonePermissionRequest(this)

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _: Boolean ->
    }
    private val launchNavigationRequestState = mutableStateOf(LaunchNavigationRequest.none())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        getKoin().loadModules(
            listOf(
                module {
                    factory<MediaRequest> { mediaRequest }
                    factory<MicrophonePermissionRequest> { microphonePermissionRequest }
                },
            ),
        )

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        requestLaunchNavigation(intent)

        setContent {
            App(
                launchNavigationRequest = launchNavigationRequestState.value,
                providePlatformRequest = { getKoin().get() },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestLaunchNavigation(intent)
    }

    /** 画面の回転などで Activity が再生成されると、同じ Intent がもう一度渡されるため、処理済みの印を付ける */
    private fun requestLaunchNavigation(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_LAUNCH_NAVIGATION_HANDLED, false)) return
        launchNavigationRequestState.value = createLaunchNavigationRequest(intent)
        intent.putExtra(EXTRA_LAUNCH_NAVIGATION_HANDLED, true)
    }

    private fun createLaunchNavigationRequest(intent: Intent): LaunchNavigationRequest {
        val navigator = when {
            intent.getBooleanExtra(EXTRA_OPEN_LOCAL_MODEL_SETTINGS, false) -> Navigator.Settings
            intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE -> getShareNavigatorFromIntent(intent)
            else -> getProjectNavigatorFromIntent(intent)
                ?: getChatRoomIdFromIntent(intent)?.let { chatRoomId ->
                    Navigator.Chat(
                        openContext = Navigator.Chat.ChatOpenContext.OpenChat(chatRoomId),
                    )
                }
        }
        return LaunchNavigationRequest(
            id = System.nanoTime(),
            navigator = navigator,
        )
    }

    private fun getShareNavigatorFromIntent(intent: Intent): Navigator.Share {
        val imageUris = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        }
        return Navigator.Share(
            requestId = System.nanoTime(),
            text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() },
            imageUris = imageUris.map { uri -> uri.toString() },
            destinationKey = intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID),
        )
    }

    private fun getProjectNavigatorFromIntent(intent: Intent): Navigator? {
        val title = intent.getStringExtra(EXTRA_SHORTCUT_PROJECT_TITLE) ?: return null
        val builtinProjectId = intent.getStringExtra(EXTRA_SHORTCUT_BUILTIN_PROJECT_ID)
        if (builtinProjectId == BuiltinProjectId.VoiceInput.id) {
            return Navigator.VoiceInput.create(voiceInputId = null)
        }
        if (builtinProjectId != null) {
            return Navigator.Project(
                title = title,
                type = Navigator.Project.ProjectType.Builtin(BuiltinProjectId(builtinProjectId)),
            )
        }
        val projectId = intent.getLongExtra(EXTRA_SHORTCUT_PROJECT_ID, -1L)
        if (projectId >= 0L) {
            return Navigator.Project(
                title = title,
                type = Navigator.Project.ProjectType.Project(ProjectId(projectId)),
            )
        }
        return null
    }

    private fun getChatRoomIdFromIntent(intent: Intent): ChatRoomId? {
        val chatRoomIdString = intent.getStringExtra(EXTRA_CHATROOM_ID) ?: return null
        val chatRoomIdLong = chatRoomIdString.toLongOrNull() ?: return null
        return ChatRoomId(chatRoomIdLong)
    }

    private companion object {
        private const val EXTRA_LAUNCH_NAVIGATION_HANDLED = "launchNavigationHandled"
    }
}
