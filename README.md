# My Note App（Android 原生版）

獨立的 Android Studio / Gradle 專案，連線至使用者自行部署的 MyNote Cloudflare Worker。**不修改原有網站、資料庫或 API**；不會取代 Todo。

## Android screenshot

<img src="docs/images/android-archive.webp" alt="MyNote for Android showing an archived example note, with search and restore controls." width="340">

## 設計

- **低記憶體與快速開啟**：原生 Java + Android SDK，沒有 WebView、Compose、AndroidX、第三方執行階段程式庫、背景常駐服務或喚醒鎖。`ListView` 會重用列項，避免為每筆筆記配置完整畫面。
- **獨立 App**：安裝名稱「My Note App」，與瀏覽器及 PWA 是不同的應用程式。
- **真正的新增捷徑**：長按 App 圖示的「新增筆記」快捷動作，或從 App 右上角選單選「建立桌面新增捷徑」。快捷動作直接進入原生新增畫面、游標位於編輯框並嘗試顯示鍵盤，不先載入列表。
- **離線優先**：SQLite 本機保存；輸入後 550ms 自動儲存，切換 App 或離開編輯器時立即落盤；建立／修改／封存／刪除佇列在恢復連線後同步。
- **原資料互通**：登入畫面可設定自己的 HTTPS Worker 網址（儲存在裝置；新安裝不預設任何伺服器），沿用 `/api/login`、`/api/state`、`/api/note-v2`、`/api/archive`、`/api/category`、`/api/device`。所有已登入的裝置都可編輯既有筆記。
- **登入**：重用既有存取碼、180 天滑動工作階段。Cookie Session 使用 Android Keystore AES-GCM 加密後保存在 SharedPreferences。

## 第一版功能

原生登入、快速新增、一般新增、編輯、複製整筆、搜尋內文／裝置／日期、分類的新增／更名／刪除、Current／Archive、封存／還原／刪除、清單連結點擊、裝置更名、工作階段重新登入；原本的資料不用移轉。

本版未實作網頁版的桌面三欄寬度調整、WebSocket 推播、完整 PWA 安裝行為與逐項 UI 版面對照。筆記修改由本機排程同步，App 開啟期間每 60 秒拉取一次更新；背景不常駐。

## 私人實例與公開原始碼

本 Repo 不包含筆記內容、存取碼或部署憑證。首次登入時輸入自己的 Cloudflare Worker HTTPS 網址與存取碼。GitHub 公開的開發版 APK 不預設連到任何人的服務。

**從舊版升級：** 舊版 APK 曾包含固定的維護者 Worker 網址；新版移除該預設，首次開啟必須重新輸入 Worker 網址與存取碼。SQLite 本機筆記不會被刪除。切換到其他後端前請確認資料隔離，避免把既有離線筆記同步到錯誤的服務。

**v0.3.4 網域遷移：** 已儲存的 `https://mynote.christorng.workers.dev` 或 `https://mynote-api.christorng.idv.tw` 自動更新為 `https://mynote.christorng.idv.tw`（原生客戶端自行附加 `/api`），保留原裝置 ID、加密 session、SQLite 資料及離線佇列。其他自訂伺服器不受影響；新安裝仍無預設網址。請直接覆蓋安裝，不要清除資料或解除安裝。

## 取得 APK

**方法 A — GitHub Actions**

將此專案的所有檔案放到一個新 GitHub Repo 的 `main` 分支（例如 `ChrisTorng/My-Note-App`）。推送後，進入 **Actions → Android APK → 最新成功的 Run → Artifacts → My-Note-App-debug**，下載壓縮檔，解壓後取得 `app-debug.apk`，安裝到 Android。也可以在 Actions 手動執行 `workflow_dispatch`。

**方法 B — Android Studio**

在 Windows 開啟 Android Studio → **Open** → 選擇此專案目錄 → 等待 Gradle 同步 → **Build → Build App Bundle(s) / APK(s) → Build APK(s)**。輸出的測試版位於 `app/build/outputs/apk/debug/app-debug.apk`。

- JDK 17
- Android Gradle Plugin 8.9.2、Gradle 8.13
- compileSdk 35、targetSdk 35、minSdk 26
- 請使用自己部署的 Worker API HTTPS 網址

## 使用

1. 安裝 APK，使用**原 MyNote 存取碼**登入，指定此 App 的裝置名稱。
2. 建立桌面捷徑：App 選單 → **建立桌面新增捷徑**，同意系統新增；或長按 App 圖示並將「新增筆記」拖到桌面。
3. 點桌面捷徑，直接輸入；關閉畫面也會保存本機變更，回到線上後自動同步。

## 限制與注意事項

- **目前尚未在 Android 實機或 Android SDK 環境編譯測試**；此專案屬第一版原始碼，不能視為已完成的實機驗收版。
- 每個裝置保留獨立裝置 ID 與建立來源，但所有裝置都可以編輯。伺服器使用共同基準做行級三方合併；真正衝突時保留較新內容，僅將無法合併的差異放進 `[Merge Conflict]` 筆記。舊版離線待同步項目會採保守合併。請先確認伺服器支援 `/api/note-v2`，再升級 App。
- SQLite 內的離線筆記是本機明文資料（由 Android 裝置儲存空間加密保護）；停用 App 備份以降低個人資料外流風險。**卸載或清除 App 資料前，務必確認所有筆記已同步**。
- 工作階段使用 Android Keystore 保護；伺服器仍依原站設計保存明文筆記，本 App 不新增端對端加密。
- 遇到伺服器拒絕更新、版本衝突或離線時，未同步的本機變更不會因為拉取遠端資料而直接覆蓋；應先處理同步錯誤，勿清除 App 資料。
- 效能與記憶體必須以實機 `adb shell dumpsys meminfo tw.idv.christorng.mynoteapp` 比對 PSS / RSS / 啟動時間；**尚無測得的 MB 數據**。


## Permanent signing (v0.3.0+)
Run `scripts/Initialize-Signing.ps1` once in Windows PowerShell 5.1 with authenticated GitHub CLI. The native Windows PKI cmdlets generate and export the RSA certificate; no local Java or Android SDK is required. CI resolves the PKCS12 private-key alias and checks the pinned certificate. It creates a private PKCS12 key under `%LOCALAPPDATA%\MyNoteSigning`, stores encrypted GitHub Actions secrets, pins the public certificate SHA-256, and dispatches a signed build. Back up the keystore and password separately. Never regenerate or publish the private key. CI rejects missing signing credentials, certificate mismatches and non-increasing release versionCode. Signed releases are immutable by this workflow. The older ephemeral debug APKs cannot be updated in-place without their original private keys. Before uninstalling, sync notes and optionally recover the old device ID with `adb shell run-as tw.idv.christorng.mynoteapp cat shared_prefs/account.xml` (debug builds only; do not share the full output). Enter only the `deviceId` into the new login's optional recovery field to retain ownership of synced notes. The old Android Keystore session cannot survive uninstall. New signed versions keep data on normal in-place updates.

## License

The original software and documentation authored for this repository are licensed under the [MIT License](LICENSE). Third-party code, dependencies, models, datasets, taxonomic data, images, media, tutorial materials, and other content retain their own licenses and are not relicensed by this notice. User content, private records, credentials and personal data are not included in this license grant.
