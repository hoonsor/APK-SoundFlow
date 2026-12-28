package tw.hoonsor.soundflow

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import tw.hoonsor.backup.AutoBackup
import tw.hoonsor.log.HLog
import tw.hoonsor.soundflow.data.AuthRepository
import tw.hoonsor.soundflow.data.AuthState
import tw.hoonsor.soundflow.data.CoverSearchRepository
import tw.hoonsor.soundflow.data.CoverStore
import tw.hoonsor.soundflow.data.JobRepository
import tw.hoonsor.soundflow.data.LibraryRepository
import tw.hoonsor.soundflow.data.LocalRepository
import tw.hoonsor.soundflow.data.ProgressRepository
import tw.hoonsor.soundflow.data.SettingsRepository
import tw.hoonsor.soundflow.data.TrackRepository
import tw.hoonsor.soundflow.data.supabase.SupabaseClient
import tw.hoonsor.soundflow.player.PlayRowRepository
import tw.hoonsor.soundflow.player.PlayerConnection

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // 問題排查紀錄（hoonsor-kit android-logkit）：最先初始化，之後的例外與備份結果才記得到
        HLog.init(this, if (packageName.endsWith(".lab")) "SoundFlow-LAB" else "SoundFlow")
        AutoBackup.logger = AutoBackup.Logger { msg -> HLog.i("Backup", msg) }
        Graph.init(this)
        // 每日自動備份（hoonsor-kit android-auto-backup）：開著才排，已排好不會重排
        runCatching { AutoBackup.ensureScheduled(this) }.onFailure { HLog.e("Backup", "排程每日備份失敗", it) }
    }
}

/** 手動依賴注入：整個 App（含 AgentProvider）共用同一組 Repository */
object Graph {
    lateinit var settings: SettingsRepository
        private set
    lateinit var auth: AuthRepository
        private set
    lateinit var tracks: TrackRepository
        private set
    lateinit var progress: ProgressRepository
        private set
    lateinit var jobs: JobRepository
        private set
    lateinit var library: LibraryRepository
        private set
    lateinit var player: PlayerConnection
        private set
    lateinit var rows: PlayRowRepository
        private set
    lateinit var covers: CoverStore
        private set
    lateinit var local: LocalRepository
        private set
    lateinit var coverSearch: CoverSearchRepository
        private set

    /** 跟 App 同壽命的背景工作（讀登入狀態等） */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun init(app: Application) {
        if (::settings.isInitialized) return
        val supabase = SupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY)
        settings = SettingsRepository(app)
        auth = AuthRepository(app, supabase)
        covers = CoverStore(app)
        tracks = TrackRepository(app, supabase, auth, onRefreshed = { list -> appScope.launch { covers.prefetch(list) } })
        local = LocalRepository(app, tracks, covers, appScope)
        coverSearch = CoverSearchRepository(app, covers, local, appScope)
        progress = ProgressRepository(app)
        jobs = JobRepository(app, supabase, auth)
        library = LibraryRepository(app, supabase, auth)
        rows = PlayRowRepository(app)
        player = PlayerConnection(app, progress, appScope)
        appScope.launch {
            auth.load()
            // 沒網路時存下的 YouTube 分享，登入狀態確定後補送
            if (auth.state.value is AuthState.SignedIn) {
                runCatching { jobs.flushPending() }.onFailure { HLog.e("Jobs", "補送離線分享失敗", it) }
            }
        }
        appScope.launch { progress.load() }
    }
}
