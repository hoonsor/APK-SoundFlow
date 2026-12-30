# 交接紀錄封存 — SoundFlow

由 `PROJECT_STATUS.md` 移來，新到舊。

### 2026-12-05／電腦 A（feat/logkit-backup worktree：D:\dev\wt\APK-SoundFlow-logkit）
- 完成 v0.9.0：android-auto-backup 升 1.1.0（專案版只差在 lambda，直接換成模組庫版本）、安裝 android-logkit 1.0.0；`App.onCreate` 先 `HLog.init` 再設 `AutoBackup.logger`；Manifest 加 `HLogProvider`；設定頁新增「問題排查紀錄」區塊（`ui/LogRows.kt`），「備份與還原」加「選擇備份資料夾／改回預設資料夾」
- 記錄點清單見 AGENTS.md「問題排查紀錄（HLog）規則」
- **決定＋原因**
  - 音訊焦點用 Player.Listener 的原因代碼記（`onPlayWhenReadyChanged`、`onPlaybackSuppressionReasonChanged`），不另外註冊 AudioFocus listener：焦點由 ExoPlayer（handleAudioFocus=true）管理，自己再要求焦點會互搶
  - 原因代碼的中文放純邏輯 `PlayerLogText`，測試用 Media3 的常數核對，升級 Media3 時常數變了會被抓到
  - Supabase 錯誤集中在 `SupabaseClient.execute` 記一次（動作名＋路徑＋HTTP 狀態碼），不記查詢字串與權杖；各 Repository 只補「讀哪個分頁失敗」
  - 選資料夾、匯出結果顯示在區塊內，不用 Toast（沿用 AGENTS.md 的 ColorOS 規則）
- **放棄＋原因**：每次進度存檔（5 秒一次）都記一筆——太多，Log 很快被覆蓋；只記開始、暫停、換歌與原因
- 驗證：`testProdDebugUnitTest` 92 項全過（新增 PlayerLogTextTest 2 項、HLogTest）；`assembleProdDebug` 成功；**沒用模擬器、沒實機**
- 未完成：合併、push、tag 由主線做；待實機驗證見上方 v0.9.0 四項
- 下一步：主線用模擬器驗 Log 分享面板與記錄點，倬實機驗選資料夾與存成檔案
- 環境注意：無新環境變數；建置仍用 JDK 21

### 2026-12-04／電腦 A
- 倬要求：點小工具開的控制面板（`WidgetPanelActivity`）要有可拖曳的播放條
- 完成 v0.8.1：播放鍵上方新增 Slider＋已播／剩餘時間；拖曳中只更新畫面，放開才 `seekTo`（與 App 播放頁同寫法）；位置由 `rememberPlayerUi` 每 0.5 秒更新
- **版本更正**：v0.7.8（播放模式，commit 5024f23）提交時 main 已是 v0.8.0（備份功能，87eb7e1，另一個對話合併），sed 改版號沒對上，所以播放模式是隨 v0.8.0 的 APK 發出；這次直接接 v0.8.1
- 驗證：單元測試與正式版／LAB 版編譯通過；**未實機測試**（沒有模擬器，面板只能在手機確認）

### 2026-11-14／電腦 A
- 倬要求：點小工具開的控制面板（`WidgetPanelActivity`）要能調播放模式
- 完成 v0.7.8：面板在播放鍵下方新增「播放模式」三顆（`PlayMode.entries`，目前模式反白）；`PlayerConnection.setMode` 直接指定模式
- **決定**：用三選一而不是輪流切換鈕，面板空間夠，點一下就到位；放在倍速前面，因為比倍速常用
- 驗證：單元測試與正式版／LAB 版編譯通過；**未實機測試**；v0.7.7 的 +10 倬尚未回報

### 2026-11-10／電腦 A（feat/auto-backup worktree：D:\dev\APK-SoundFlow-backup）
- 完成 v0.8.0：套用 hoonsor-kit 共用模組 android-auto-backup（兩個 Java 檔原樣複製，未改模組庫）；Manifest 登記 SOURCE＝`tw.hoonsor.soundflow.backup.SoundFlowBackupSource`、BackupJobService、RECEIVE_BOOT_COMPLETED；`App.onCreate` 呼叫 `AutoBackup.ensureScheduled`
- 備份 zip 內容：manifest.json、settings.json、progress.json、last_queue.json、pending_shares.json（有才放）、covers/*.found.jpg
- **決定＋原因**
  - 設定用 DataStore 讀出轉 JSON（每個值記型別），不直接複製 settings.preferences_pb：DataStore 在記憶體有快取，還原時直接蓋檔案不會生效、可能弄壞檔案；JSON 也能看得懂、跨版本相容
  - 備份 `covers/*.found.jpg`：這是倬幫本機音檔手動挑的封面（網路搜尋、手機選圖、貼上），雲端沒有，不能重抓；`covers/<id>.jpg`（YouTube 縮圖、音檔內嵌封面）可重抓或重掃，不放
  - 不放 local_library.json：資料夾授權（takePersistableUriPermission）重裝或換機就失效，還原了也讀不到；重新匯入資料夾即可，本機音檔 id＝SHA-1(檔案網址)，同一個資料夾會得到同樣的 id，進度與封面接得上
  - 不放 auth DataStore、SecureBox（Keystore 換機解不開，也不該離開手機）、library.json／tracks_*.json（Supabase 快取）、widget_state.json（播放服務會重推）、cover_pending（找封面途中的暫存）
  - zip 項目時間固定、manifest 不寫備份時間：內容沒變時位元組完全相同，AutoBackup 的 SHA-256 才能「沒變不另存」
  - 還原：設定整份取代；收聽進度同一集取 updatedAt 較新的（`BackupLogic.mergeProgress`），避免舊備份蓋掉之後的新進度；待送出分享合併；封面與 last_queue.json 直接寫回；只接受白名單內的檔名（擋 ../ 與 auth）
  - 還原後不重開畫面：佈景主題、檢視方式、進度都是 Flow 會自己更新；播放模式在播放服務下次啟動時套用
  - 結果顯示在設定頁區塊內，不用 Toast（AGENTS.md：ColorOS 有時不顯示 Toast）
- **放棄＋原因**：直接複製 preferences_pb（理由同上）；用 Activity.recreate()（Flow 已會更新，recreate 反而會把結果訊息清掉）
- 驗證：JVM 單元測試（AutoBackupTest 3 項＋BackupTest 10 項，全部 82 項）與 prodDebug／labDebug 編譯通過；**未實機驗證**（照指示沒用 adb／模擬器）
- 未完成：合併到 main、push、打 tag 都還沒做；PROJECT_STATUS 的實機驗證項目待倬測
- 下一步：倬確認後把 feat/auto-backup 合併進 main（合併前打 `pre-merge-v0.8.0`），push 讓 CI 出 latest 版實機測

### 2026-11-09（第 2 段）／電腦 A
- 倬實測 v0.7.6：四個尺寸與預覽圖都正常；5×1 的 +10 仍沒出現
- **真正原因**：Glance 的 Row／Column 最多 10 個子元件，超過的直接丟掉、不報錯。5×1 下排從 v0.7.5 起就有 11 個（Spacer 也算），寬度推算是誤判
- 完成 v0.7.7：5×1 下排拆成左組（換清單、模式、倍速，吃剩下寬度）與右組（±10、上下首、播放）兩個 Row
- **教訓**：Glance 版面加元件前先數子元件數（含 Spacer）；按鈕「不見」先懷疑子元件上限，再懷疑寬度
- 下一步：倬實機確認 +10；通過後打 v0.7.7 tag

### 2026-11-09／電腦 A
- 倬實測 v0.7.5：5×1 最右邊的 +10 被切掉；小工具清單只有一項 4×2，預覽是空白格子
- 依截圖推算：倬的 Nova 5 欄 5×1 寬約 348dp（不是先前推估的 380dp）
- 完成 v0.7.6：5×1 換清單鈕改用 `defaultWeight` 吃剩下的寬度（歌單名稱截短），模式 34、倍速 42、±10 各 32、上下首 30、播放 40，固定部分加內距約 270dp；新增 `SoundFlowBarReceiver`／`SoundFlowSquareReceiver`／`SoundFlowMiniReceiver`，各自的 widget info 有預設格數與 `previewImage`（`drawable/widget_preview_*.xml` 向量示意圖）
- **決定**：四個項目共用同一個 `SoundFlowWidget`，`push()` 用類別找 id（Glance 1.1.1 的 `providerNameToReceivers` 是 List，已用 javap 確認）；原本的 `SoundFlowWidgetReceiver` 名稱不改，避免桌面上的舊小工具失效
- **放棄**：`previewLayout`（Nova 支援度不確定，向量圖每個桌面程式都能顯示）；Glance 1.2 的自動產生預覽（要升級 Glance 且只支援 Android 15）
- 驗證：單元測試與正式版／LAB 版編譯通過；**版面與清單未實機確認**
- 下一步：倬實機測試；通過後打 v0.7.6 tag

### 2026-11-08／電腦 A
- 倬實測 v0.7.4 失敗：Nova 的全域手勢「點桌面兩下開 Chrome」也作用在小工具上，點兩下會開 Chrome。倬不想改全域手勢
- 完成 v0.7.5：拿掉 `TapGate`，上一首／下一首恢復點一下立刻換歌；新增 `Back10Action`／`Fwd10Action`（`SeekBy` 保留），圖示改名 `ic_w_back`／`ic_w_fwd`
- **決定**（倬同意的配置）：4×2 的 15／30 秒改成 ±10 秒；5×1 下排右側加 ±10（寬度加總約 370dp，清單鈕 92→76、模式 38→36、倍速 52→48、上下首 40→34）；2×2 中排五格平分；2×1 太窄不放；App 播放頁的 15／30 秒不動
- **放棄**：點兩下（被 Nova 攔走）；長按（Nova 用來移動小工具）；滑動（小工具收不到）；切換模式鍵（多一步、容易忘記目前模式）
- 驗證：69 個單元測試與正式版／LAB 版編譯通過；**版面未實機確認**（Glance 無法在電腦上預覽，寬度是推算的）
- 下一步：倬實機測試；5×1 被切到就縮清單鈕，2×2 太擠就只留 4×2 與 5×1

### 2026-11-07／電腦 A
- 倬要小工具的上一首／下一首點兩下改成後退／前進 10 秒；說明代價（點一下要等 0.4 秒）後倬同意
- 完成 v0.7.4：`player/PlaybackLogic.kt` 的 `TapGate`（每顆按鈕分開判斷，第一下先等，時限內再點就算點兩下）與 `SeekBy`；`widget/SoundFlowWidget.kt` 的 `NextAction`／`PrevAction` 改走 `TapGate`
- **決定**：等待時間 400 毫秒（`DOUBLE_TAP_MS`），點擊要經過 Nova 轉送，太短容易誤判；`tap` 等動作做完才返回，小工具的廣播不會提早結束；App 播放頁的 15／30 秒按鈕不動
- **放棄**：長按快轉（Nova 拿長按來移動小工具）；點一下先換歌再用第二下快轉（會快轉到新的那首）
- 驗證：72 個單元測試與正式版／LAB 版編譯通過；**未實機測試**
- 下一步：倬實機測試 v0.7.2～v0.7.4

### 2026-10-31（第 6 段）／電腦 A
- 倬問鎖定畫面卡片能否變成沉浸版面：版面由 ColorOS 決定，App 只能提供封面、歌名、歌手；倬決定先修資訊
- 完成 v0.7.2（貼上圖片）與 v0.7.3：`PlaybackService.syncArtwork` 在封面變動後更新佇列；`LocalLogic.artistTitle` 從檔名拆歌手
- **決定**：封面同步放在播放服務，App 畫面關掉也有效；`artworkUri` 加 `?v=修改時間`，否則同一首再換封面時網址相同，系統沿用舊圖；檔名在 `toTrack` 才拆，舊索引不必重掃；前段只有數字或有多段分隔符號就不拆；拆出來的歌手不算標籤，批次找封面仍不處理這些檔案
- **查證**（javap 看 Media3 1.5.1）：音檔網址相同時 `replaceMediaItem` 走 `updateMediaSourcesWithMediaItems`，不重新準備；`MediaMetadata.Builder.populate` 有 artworkUri 就連內嵌圖一起蓋掉，所以不需要自訂 BitmapLoader；`FileDataSource` 用 `uri.getPath()`，查詢字串不影響讀檔
- **放棄**：把封面設成手機鎖定桌布（每首都要改，會蓋掉倬的桌布）；自製鎖定畫面播放器（倬未決定；要額外權限，ColorOS 上穩定性未驗證，要做先放 LAB 版）
- 驗證：單元測試與正式版／LAB 版編譯通過；**未實機測試**（手機沒接電腦）
- 下一步：倬實機測試 v0.7.2 與 v0.7.3

### 2026-10-31（第 5 段）／電腦 A
- 倬確認：匯入與小工具修正成功；找封面要更多選擇（F57）；本機音檔保留資料夾架構並以資料夾當清單（F58），兩者同一版做
- 完成 v0.7.1：`LocalEntry.dir`／`Track.localDir` 記相對路徑（舊索引重新掃描時補上，不重讀標籤）；本機分頁逐層瀏覽；小工具換清單逐層選；找封面加 Google、手機選圖、Apple 日本與美國區、MusicBrainz
- **決定**：只匯入一個資料夾時直接進到裡面；批次仍只查一次 Apple，避免超過每分鐘 20 次；MusicBrainz 回得慢，所以查到再補在結果後面；分享圖片只收 content://，一定要看過預覽按確認才套用；「全選」與「找封面（N）」只算目前這一層
- **放棄**：App 內嵌 Google 網頁（可能被擋、改版就失效）；抓取 Google 結果（不穩定且可能違反規範）；付費搜尋 API（偶爾才用，不划算）
- 驗證：64 個單元測試與正式版／LAB 版編譯通過，Cover Art Archive 網址實測可用；**未實機測試**（手機沒接電腦）
- 下一步：倬實機測試，尤其是瀏覽器長按圖片有沒有「分享圖片」

### 2026-10-31（第 4 段）／電腦 A
- 倬實機回報 v0.7.0：匯入資料夾後一直停在「掃描中（2 首）」；2×2 底排三顆按鈕被切到
- 掃描卡住的原因：匯入工作綁在 `LocalEmpty` 的畫面 scope，資料夾一加進去畫面就換版、工作被取消；`rescan` 沒有 finally，`scanning` 永遠是 true，之後的掃描全部直接返回
- 修正：`rescan()` 改成跑在 `Graph.appScope` 的一般函式並加 try/finally；匯入、移除資料夾也改走 appScope；匯入後先存檔；掃描中再匯入會排下一輪；每 3 秒把已掃到的音檔放進清單；讀標籤限時 8 秒，逾時只列檔名；掃描途中移除的資料夾不會跑回來
- 2×2：底排改三格平分寬度（按鈕 32dp）、播放鍵 40dp、歌名 14sp；舊寫法 40＋40＋46＝126dp 超過內容寬度。4×2 上排清單膠囊由 92 縮到 80dp，避免同樣問題
- **決定**：版號維持 v0.7.0（尚未打 tag）
- 驗證：57 個單元測試與正式版／LAB 版編譯通過；**未實機測試**
- 下一步：倬重新實機測試。舊版卡住後若關過 App，資料夾沒有存到，要重新匯入一次

### 2026-10-31（第 3 段）／電腦 A
- 倬確認第 7 列設計，並要求本機音檔能找封面、問封面該放哪裡
- 完成：v0.7.0 全部實作，56 個單元測試與正式版／LAB 版編譯通過；**未實機測試**（手機沒接電腦）
- 決定＋原因：封面存 App（`filesDir/covers`，找到的存 `<id>.found.jpg`，優先顯示，刪掉就回原狀），不寫回音檔：寫入要改授權成讀寫、各格式標籤寫法不同，失敗可能弄壞音檔，且與「可回滾」原則衝突；批次只處理標籤完整的音檔且歌名歌手都對得上：會議錄音這類檔名可能含公務資訊，不能送外部服務，加錯也比沒加糟；播放模式拿掉「不循環」，倬定案只要三種；App 自製封面快取，不引入 Coil，少一個相依套件；小工具背景圖走 Bitmap（480 寬 RGB_565），同一張圖在多個尺寸間系統會共用
- 放棄＋原因：小工具用 FileProvider URI（要授權給桌面程式，Nova 行為難保證）；MusicBrainz（要逐步查 release 再查封面，較慢，iTunes 對中文已夠準）；本機音檔進雲端清單（換手機對不上）
- 查證：iTunes Search API 查繁體中文歌名準確；Deezer 查同一首中文歌沒結果，只當英文歌備援；格式已用真實回應確認
- 環境注意：小工具舊的 4×3 版面已移除；Repeat.OFF 只留給舊資料相容

### 2026-10-31（第 2 段）／電腦 A
- 倬回報：按「換清單」有跳出來，其他按鈕沒反應。換清單走 `actionStartActivity`，不經過 MediaController，符合上一段的主執行緒推測（仍待修完實機確認）
- 倬選定全幅沉浸方向，並提出 F53（Nova 7 列 × 5 欄的 5×1、2×1、2×2、4×2）、F54（本機音檔，整個資料夾匯入）、F55（YouTube 封面）。這一段**沒有改程式**
- 完成：畫布第 7 列新增「Nova 7×5 全幅沉浸四尺寸」與「音檔頁籤」，兩張都可操作
- 決定＋原因：播放模式集中成一顆循環切換鈕（循環→單曲→隨機），一格放得下；倍速鈕點一下換常用倍速，要細調就點歌名開控制面板；本機放在音檔頁第三個分段，分頁一直在，沒匯入就顯示空狀態與匯入按鈕；本機資料夾用 `ACTION_OPEN_DOCUMENT_TREE` 持久授權，不要求 `MANAGE_EXTERNAL_STORAGE`，權限最小
- 查證：`sf_track` 的 3 筆 YouTube 都已有 `thumbnail_url`（i.ytimg.com 的 webp），舊資料不用回填；App 目前沒有取這個欄位（`SfJson.TRACK_FIELDS`、`Track` 要補）；5 筆 Podcast 沒有封面，維持波形圖案
- 實作提醒：RemoteViews 傳 bitmap 有大小上限，小工具封面要縮到約 480px 寬，或用 FileProvider 的 URI 給 Glance；Glance 圖示只能用 drawable，15／30 的數字要做成向量路徑；進度只在狀態改變時更新，不會每秒走
- 未完成：倬確認設計；實機格子尺寸未量，畫布以每格約 76×104 dp 估算，靠 `SizeMode.Responsive` 吸收誤差

### 2026-10-31／電腦 A
- 倬實機回報 v0.6.0：小工具按了沒反應（已關電池最佳化）、介面不好看；要求先出設計，確認後才改程式。這一段**沒有改程式**
- 完成：設計畫布新增第 6 列：小工具 1 封面卡、2 全幅沉浸、3 極簡膠囊、手勢控制面板（可操作）
- 決定＋原因：Android 桌面小工具（RemoteViews／Glance）只支援點一下，不支援滑動、長按拖曳與滑桿，長按也由桌面程式接管（用來移動小工具）；所以手勢放進「點歌名跳出的控制面板」（透明 Activity，手勢與滑桿都能做）
- 放棄＋原因：在小工具上直接滑動（系統不提供）；StackView（可滑但 App 收不到換頁事件，無法切歌）；懸浮視窗（可做全手勢，但要「顯示在其他 App 上層」權限、會蓋在所有畫面上、ColorOS 容易殺掉）
- 未完成：倬選方案；修小工具無反應
- 按鈕無反應的推測（未驗證，手機沒接電腦、沒有 logcat）：Glance 的 ActionCallback 不在主執行緒，`PlayerConnection.exec`／`togglePlayNow` 直接操作 MediaController 會被 Media3 以「wrong thread」擋下；修法是包進 `withContext(Dispatchers.Main)`。要確認倬按「換清單」有沒有反應（它走另一條路，能幫忙判斷）

### 2026-10-26（第 5 段）／電腦 A
- 完成：v0.5.0 實機通過並打 tag。v0.6.0 桌面小工具（見任務清單）。JVM 測試 43 項通過（新增 WidgetLogicTest 4 項：倍速循環、版面判斷、狀態與快照 JSON）
- 決定＋原因：一個可調整大小的小工具＋Responsive 版面，而不是三個小工具（使用者拉大拉小就好，維護一份）；小工具狀態由播放服務推送到 Glance 的 PreferencesGlanceStateDefinition，同時存 widget_state.json 給新放上的小工具用；按鈕走 PlayerConnection（ActionCallback 在 App process 執行），播放器空的時從 last_queue.json 接續（F26）；同一份快照也給 MediaSession.onPlaybackResumption；進度條只在事件與播放中每 30 秒刷新（小工具更新很耗電）
- 放棄＋原因：每秒更新進度條（耗電、Glance 也不建議）；三個分開的小工具（重複維護）；小工具透明度設定（F27 的一部分，先固定 95%）
- 未完成：實機驗證；小工具在挑選清單裡的預覽圖（目前用 Glance 預設的載入畫面）
- 環境注意：Glance 小工具的圖示是 res/drawable 的 ic_w_*.xml（Glance 不能直接用 Compose 的 ImageVector），改 SfIcons 時記得一起改

### 2026-10-26（第 4 段）／電腦 A
- 完成：倬實測 YouTube 轉檔成功；v0.5.0 清單管理（見任務清單）。新增 `data/Library.kt`（Label、Playlist、ViewMode、SortSpec、ListFilter、LibraryLogic）、`data/LibraryRepository.kt`、`ui/LibraryUi.kt`（標籤、清單、刪除、改名、單集選單）、`ui/PlaylistsScreen.kt`、`ui/ManageScreens.kt`（垃圾桶、標籤管理）；TracksScreen 重寫；SfColors 加 `SfLabelColors`（8 色）。JVM 測試 39 項、worker 測試 7 項通過；語音動作 track_delete 說明改 7 天、加選填參數 delete_source（相容檢查通過），語音總控說明書同步
- 決定＋原因（倬選）：Podcast 刪除時讓倬選是否連新知雷達音檔一起刪；垃圾桶 7 天；標籤與清單雲端同步；檢視模式只做精簡列表、兩欄網格、依標籤分組（不做大卡片）
- 決定＋原因（我）：永久刪除由 N100（service role）做，App 不開放刪 Storage 的權限；永久刪除後保留 sf_track 列（hidden＋purged_at），否則 nlm_job 觸發器會把 Podcast 加回來；清單排序用上移／下移，不做拖曳（Compose 原生沒有穩定的拖曳排序，第三方套件要另外評估）；標籤顏色存代號、顏色值只在 SfColors（符合 DESIGN 的單一色票）
- 放棄＋原因：大卡片模式（倬沒選）；在 App 直接刪 Storage 檔（要給用戶端刪檔權限，風險大）
- 未完成：實機驗證；搜尋（F30 的搜尋部分）；待播佇列（F18）
- 環境注意：N100 worker 已更新到 0.5.0（`~/apps/soundflow-worker`）；連新知雷達音檔一起刪時，網站上該卡片的 Podcast 播放器會失效（27 號網站沒有改）

### 2026-10-26（第 3 段）／電腦 A
- 完成：v0.4.2。倬用 `hoonsorasus@gmail.com` 登入（Auth 使用者有，但不在 sf_member）→ 讀不到 N100 心跳（顯示「還沒上線過」）、貼網址被 RLS 擋下卻顯示「請重新登入」、分享的 Toast 在 ColorOS 上沒出現。新增 migration `soundflow_whoami`（`public.sf_whoami()`，只回自己的信箱與是否成員；未登入呼叫 401）；App 登入後確認白名單、顯示開通狀態；錯誤訊息修正；ShareActivity 改 Compose 底部卡片。JVM 測試 30 項通過
- 白名單：倬同日明確同意後，`hoonsorasus@gmail.com` 已加進 sf_member（目前 2 位成員）；第一次嘗試時被自動權限檢查擋下，因為授予存取權需要倬明確同意

### 2026-10-26（第 2 段）／電腦 A
- 完成：v0.4.1。倬回報驗證碼是 8 碼、App 只能輸入 6 碼 → 改成接受 6～10 碼；LAB 版分享名稱改成「SoundFlow LAB 轉成音檔」（`share_label` 改由 flavor 的 resValue 提供，原 strings.xml 移到 `_trash/`）
- 原因：驗證碼長度是 Supabase 專案層級設定，AI_News 被 43 號記帳網站設成 8 碼；v0.2.0 實機測試時沒踩到（推測當時長度還是 6，或倬沿用已登入狀態，原因待確認）
- 未決定：驗證碼信件範本目前是記帳網站的文字，是三個服務共用；要改成中性文字（例如「倬的服務登入驗證碼」）需要在 Supabase 後台修改，且會影響記帳網站，等倬決定

### 2026-10-26／電腦 A
- 完成：倬回報 YouTube 分享選單沒有 SoundFlow（原排 v0.5.0，尚未實作），要求提前 → v0.4.0。Supabase 套用 migration `soundflow_youtube_jobs`；App 新增 `share/ShareActivity.kt`、`data/YouTube.kt`（網址解析、工作 JSON、N100 狀態文字）、`data/JobRepository.kt`、`ui/JobsPanel.kt`，PlaybackService 改用 ResolvingDataSource 對私人 bucket 帶權杖；`worker/` N100 服務程式。JVM 測試 29 項、worker 測試 5 項通過；release 編譯通過；未登入時新增 yt_job 401、私人 bucket 讀不到（400）
- 決定＋原因：YouTube 音檔放**私人** bucket（只給白名單成員、不公開散布，比照 YouTube 條款風險最小化）；App 播放時每個請求才向 AuthRepository 取權杖（長時間播放權杖過期也能續）；N100 每 15 秒輪詢而非 Realtime（標準庫就能寫、斷線不必重連邏輯，最多慢 15 秒）；yt-dlp 用 N100 既有的 Node 22 當 JS 執行環境（2025.11 起 YouTube 需要，不必另裝 Deno）、`pip install "yt-dlp[default]"` 帶 yt-dlp-ejs；位元率依長度 64／48／32 kbps、超過 3 小時拒絕（免費方案單檔 50 MB）；暫時性錯誤自動重試一次
- 決定（倬同日確認）：N100 金鑰不用 dotenvx，改放 `~/.config/soundflow/worker.env`（600），原因：N100 沒裝 dotenvx，裝了就要把所有專案共用的私鑰放到 N100。同日 N100 安裝並啟動，心跳正常
- 放棄＋原因：公開 bucket（任何拿到網址的人都能下載 YouTube 音檔）；Supabase Realtime（要處理 websocket 斷線）；Deno（N100 已有 Node）
- 未完成：實機驗證 v0.3.0／v0.4.0（N100 端尚未實際轉過一支影片）；tag
- 環境注意：N100 要有 service role key（倬執行 `install.sh set-key` 自己輸入）；`.gitattributes` 讓 .sh／.service／.py 一律 LF，否則複製到 N100 會出錯

### 2026-10-25（第 2 段）／電腦 A
- 完成：倬實機確認 v0.2.0 → 打 tag，正式 Release 有 SoundFlow／SoundFlow-LAB v0.2.0 兩個 APK。v0.3.0：Media3 1.5.1（`player/PlaybackService.kt`、`player/PlayerConnection.kt`）、迷你播放列與全螢幕播放（`ui/PlayerViews.kt`）、`data/ProgressRepository.kt`（progress.json）、SettingsRepository 加依分頁倍速、卡片顯示進度與已聽完。JVM 測試 23 項通過（新增 PlaybackLogicTest 9 項），prod／lab release 編譯通過
- 決定＋原因：播放服務與 App 同 process，直接用 Graph 的 Repository（不必跨 process 傳資料）；睡眠計時與跳過靜音做成 MediaSession 自訂指令（關掉 App 畫面也照常運作，之後小工具與語音動作也能用）；倍速「播放時改了就成為該分頁的預設」（F12 不必另做設定頁就能用）；進度先只存手機（同步到 Supabase 要新增 sf_progress 資料表，動 AI_News 前要先問倬）；續播往回 3 秒、播到 95% 或剩 30 秒算聽完、重聽超過 5 秒改回聽到一半
- 放棄＋原因：自己用 MediaPlayer 刻播放器（音訊焦點、通知、藍牙都要自己處理，容易出錯）；波形進度條（沒有真實波形資料，畫假的會誤導，改用一般進度條）
- 未完成：實機驗證；v0.3.0 tag；進度雲端同步、手動標記已聽、搖一搖延長睡眠、倒轉快轉秒數設定
- 環境注意：無新增環境變數；Media3 的通知圖示目前用 Media3 預設圖示

### 2026-10-25／電腦 A
- 完成：v0.2.0。Supabase（AI_News）套用 migration `soundflow_init`：私有 schema `soundflow_private`（is_member、觸發器函式、nlm_job 快照 `nlm_job_backup_20261025`）、`sf_member`（白名單，已加入倬的信箱，信箱不寫進 repo）、`sf_track`（RLS：白名單成員可讀與更新）、nlm_job 的 AFTER 觸發器、補入 5 集。App：信箱驗證碼登入、Podcast 兩欄網格、下拉重新整理、離線 JSON 快取、設定頁帳號（測試連線、登出）。JVM 測試 14 項通過，prod／lab release 編譯通過
- 驗證：未登入以 publishable key 讀 sf_track 回 `[]`（RLS 有效）；nlm 公開音檔可 Range 讀取（206）；觸發器在交易內實測（新增同步、使用者改名在原標題更新時保留）後回滾，無殘留；Supabase 安全檢查只剩 sf_member「有 RLS 無 policy」（刻意：用戶端讀不到白名單）
- 決定＋原因：登入用信箱驗證碼（倬選；與 43 號同一套，之後 Edge Function 可直接驗 JWT）；App 只讀 sf_track、不讀 nlm_job（不必改 27 號的 RLS，網站完全不受影響）；直接打 Supabase REST（OkHttp）不用官方 SDK（依賴少、錯誤訊息好控制）；publishable key 寫在 build.gradle.kts（本來就是公開金鑰，資料靠 RLS＋登入保護）；本機快取先用 JSON 檔，之後換 Room
- 放棄＋原因：同步密語登入（不會過期、外洩要兩邊一起換）；在 nlm_job 加 SoundFlow 的 RLS policy（會動到 27 號的權限設定）；把 nlm_job 備份成本機 JSON（內容多為單字卡約 30 KB，改在資料庫私有 schema 建快照，還原一行 SQL）
- 未完成：實機驗證；v0.2.0 tag（共用簽章已於同日完成：腳本清單原本漏了 APK-SoundFlow，補上後倬重跑，CI 重編並核對指紋一致）
- 環境注意：新增白名單成員要在 Supabase SQL Editor 執行 `insert into public.sf_member (email) values ('<小寫信箱>')`，而且該信箱必須已是 Supabase Auth 使用者（App 寄驗證碼時 create_user=false）

### 2026-10-23（第 5 段）／電腦 A
- 完成：倬確認設計；本機骨架 v0.1.0。`gradlew testProdDebugUnitTest assembleRelease` 通過（ThemeTest 4 項含 3 主題 WCAG 對比度、AgentManifestTest 3 項），產出 prod／lab 兩個 release APK（debug 簽章）
- 決定＋原因：沿用語音總控的 Gradle 設定（libs.versions.toml、prod／lab flavor、appVersion 推導 versionCode），各 APP 一致好維護；describe 讀 assets 裡的 manifest，不在 Kotlin 重寫 21 個動作（唯一來源、不會不一致）；字型先用系統字型（打包 IBM Plex 要下載檔案，先問倬）；hoonsor-kit 沒有適用 Android 的模組，未使用
- 放棄＋原因：Google 可下載字型（需要 GMS 憑證陣列資源，憑證內容不能自己編）；複製語音總控的 test_agent_compat_check.py（那是語音總控專用的測試，已移到 `_trash/`）
- 未完成：共用簽章、APP-REGISTRY、字型（GitHub repo 已建立並 push，CI 通過）
- 環境注意：本機要用 JDK 21（`C:/Users/hoonsor/.jdks/jbr-21.0.11`）；`local.properties` 是本機檔（不進 Git），B 電腦要自己建（`sdk.dir=C:/Users/<使用者>/AppData/Local/Android/Sdk`）

### 2026-10-23（第 4 段）／電腦 A
- 完成：倬選 C 訊號格；新增 F50 佈景主題（3 種配色只換色票）；畫布 C 主畫面改成可切換配色（theme 參數），新增設定（佈景主題可點即時切換）、單集動作與重新命名、播放清單、空狀態與離線、健康檢查、夜航／琥珀配色對照共 7 張；寫 DESIGN.md 草案（色票 12 個代號 × 3 主題＋共用語意色）
- 決定＋原因：主題只換色票不換字體與版面（倬要的是色調；換字體會讓版面行高跑掉、要測三倍）；小工具讀同一份主題設定（DataStore），避免 App 與小工具顏色不一致；反白 toast 的連結另設 `link` 色，不挪用 `onAccent`（共用色票被挪用是我做空狀態時差點犯的錯）
- 放棄＋原因：淺色主題（倬目前只要求深色 3 種，列為之後再評估）；B 的明體標題（屬於字體，不在主題範圍）
- 未完成：倬確認；第 4 步骨架
- 環境注意：無

### 2026-10-23（第 3 段）／電腦 A
- 完成：倬確認語音 API；Claude Design 畫布建立 3 個方向共 9 張（每方向：主畫面可點 Podcast／YouTube 分頁、全螢幕播放、桌面小工具 4×1／4×2 等），資料 22 集 Podcast＋14 支 YouTube
- 決定＋原因：先只比較 3 個關鍵畫面，選定方向後才補多選／設定／空狀態，避免 3 個方向各做 6 張的浪費；C 方向主畫面另示範長按多選（「選取」→已選 N＋全選＋批次動作），因為兩欄網格與多選是倬的 UX 預設
- 放棄＋原因：B 播放頁的「筆記」分頁（FEATURES 沒有這個功能，避免默默擴大範圍）
- 未完成：倬選方向；其餘畫面；DESIGN.md
- 環境注意：畫布檔案在 Claude 的暫存資料夾，正本以畫布網址為準

### 2026-10-23（第 2 段）／電腦 A
- 完成：倬確認 FEATURES 整份；寫 AGENT_API.md、agent-manifest.json（規劃版，21 個動作）；複製 tools/agent_compat_check.py；語音總控 MANUAL.md 新增 SoundFlow 一章並 push（APK-VoiceHub）
- 決定＋原因：刪除 Podcast＝只從 SoundFlow 隱藏（新知網站照常可播）；封存 30 天；轉檔失敗只在 App 顯示（倬決定）。「哪一集」統一用 track_id → now_playing → query 的順序解析，減少每個動作各寫一套；track_delete 雖是軟刪除仍標 destructive（協定規定刪資料一律 destructive）
- 放棄＋原因：track_search 獨立動作（併入 track_list 的 query，避免 AI 選錯）；playback_repeat／shuffle 分兩個動作（合成 playback_mode_set）；youtube_add 讀剪貼簿（Android 10+ 背景讀不到剪貼簿，改成必須給網址）
- 未完成：倬確認語音 API；版面設計
- 環境注意：語音總控收錄檢查要用 `python tools/manual_coverage_check.py --local D:/dev`（反斜線在 Git Bash 會被吃掉只比對到 1 份）；檢查另發現「倬的鬧鐘」（D:\dev\HoonsorAlarm）缺 11 節，非本專案範圍

### 2026-10-23／電腦 A（推測，路徑為 D:\01-Project）
- 完成：讀 27 號新知雷達的 NotebookLM 流程（`nlm_job` 表、Supabase `nlm` bucket、一集約 10 MB、免費 1 GB）；訪談倬；寫 FEATURES.md、ARCHITECTURE.md
- 決定＋原因：封存用 Google Drive（倬選）；兩層儲存 Supabase＋Drive（網站播放器不用改）；YouTube 轉檔在 N100（24 小時開機）；參考 Spotify、YouTube Music 的操作
- 放棄＋原因：pCloud（直連網址限制未驗證）、只用 Supabase（約 100 集就滿）、電腦 A 轉檔（關機會卡）、GitHub Actions 轉檔（YouTube 封鎖資料中心 IP）
- 未完成：上述任務清單
- 環境注意：程式碼放 `D:\dev\APK-SoundFlow`（Gradle 不支援中文路徑）；尚未建立 GitHub remote
