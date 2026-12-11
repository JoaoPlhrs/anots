package app.anots.android

import android.content.Context
import android.os.Build
import androidx.room.Room
import app.anots.android.data.AnotsDatabase
import app.anots.android.data.AttachmentFiles
import app.anots.android.data.RoomLocalStore
import app.anots.android.session.AppSession
import app.anots.android.session.Prefs
import app.anots.android.sync.SyncManager
import app.anots.core.api.ApiClient
import app.anots.core.api.DeviceInfo
import app.anots.core.api.SessionTokenProvider
import app.anots.core.auth.AccountService
import app.anots.core.vault.VaultService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Manual dependency container (no reflection-based DI, keeps the app small and auditable). */
class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs = Prefs(context)
    val db: AnotsDatabase = Room.databaseBuilder(context, AnotsDatabase::class.java, "anots.db").build()
    val files = AttachmentFiles(context)
    val store = RoomLocalStore(db, files)
    val attachments by lazy { app.anots.android.data.Attachments(this) }

    @Volatile var token: String? = null

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    val api = ApiClient(
        BuildConfig.API_BASE_URL,
        object : SessionTokenProvider {
            override fun token() = token
            override fun onSessionInvalid() = session.onSessionInvalid()
        },
        http,
    )
    val accounts = AccountService(api)
    val vaultService = VaultService(api)
    val session: AppSession by lazy { AppSession(this) }
    val sync: SyncManager by lazy { SyncManager(this) }

    fun deviceInfo(name: String? = null) = DeviceInfo(
        id = "",
        name = (name ?: defaultDeviceName()).take(64),
        platform = "android",
    )

    fun defaultDeviceName(): String {
        val m = Build.MODEL ?: "Android"
        val brand = Build.MANUFACTURER?.replaceFirstChar { it.uppercase() } ?: ""
        return if (m.startsWith(brand, ignoreCase = true)) m else "$brand $m".trim()
    }
}
