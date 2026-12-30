---
name: verify
description: 改了 SoundFlow 的 App 程式、commit 或交付前使用：跑單元測試，在獨立的唯讀模擬器裝 LAB 版，用虛構歌曲實際操作播放列小工具，確認播放、換歌與播放模式正常。
---

# SoundFlow 驗收

**略過條件**：`chore(wip)`、`wip:` 開頭的快照 commit，以及只改文件的 commit，直接略過。

## 1. 測試與編譯（Git Bash，在 repo 根目錄）

- 先看剩餘記憶體，低於約 4 GB 就不要在本機編譯，改推功能分支後跑 `gh workflow run "Build APK" --ref <分支>`（不會更新 latest）。
- `JAVA_HOME=C:/Users/hoonsor/.jdks/jbr-21.0.11 ./gradlew :app:assembleLabDebug :app:testLabDebugUnitTest --no-daemon --max-workers=4 -q`
- 成功：沒有錯誤輸出，`app/build/test-results/testLabDebugUnitTest/` 的失敗數是 0。

## 2. 模擬器實測（LAB 版、虛構歌曲）

1. 背景啟動：`C:/Users/hoonsor/AppData/Local/Android/Sdk/emulator/emulator.exe -avd VHTest -port 5590 -read-only -no-snapshot-save -no-window -no-audio -no-boot-anim -memory 2048 -cores 2`
2. 在 `.claude/skills/verify/` 依序執行（需要 ffmpeg；Git Bash 先 `export MSYS_NO_PATHCONV=1`）：
   - `python -X utf8 emu.py setup`：安裝 LAB 版、放入假歌曲與播放列
   - `python -X utf8 emu.py widget`：把播放列小工具放上桌面並截圖
   - `python -X utf8 emu.py rows`：單曲重播、上下首頭尾相接、三段模式切換，每項印「通過」
3. 改到別的功能，用 `emu.py` 的 `tap`、`nodes`、`shot` 照樣操作一遍，再試：連按同一顆、App 被強制關掉後再按播放、播到一半換列。截圖要自己打開看。
4. 結束：`D:/dev/scrcpy/adb.exe -s emulator-5590 emu kill`。其他模擬器與手機屬於別的工作，不要動。

## 3. 回報

寫出跑了什麼、看到什麼。模擬器驗不到、要倬在手機確認的：ColorOS 背景限制、Nova Launcher 的版面與手勢、藍牙、語音總控實際呼叫。
