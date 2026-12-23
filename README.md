# My Note App

[MyNote](https://github.com/ChrisTorng/MyNote) 的原生 Android 客戶端，使用 Java、SQLite 與 Android Keystore，不使用 WebView 或背景常駐服務。

<img src="docs/images/android-archive.webp" alt="Android 筆記清單" width="340">

## 使用

1. 從 [Releases](https://github.com/ChrisTorng/My-Note-App/releases) 下載簽章 APK。
2. 輸入自己的 MyNote HTTPS 網址與存取碼。新安裝不預設伺服器；裝置 ID 可用於恢復既有資料。
3. 長按 App 圖示或選單中的「建立桌面新增捷徑」。可直接開啟編輯器並離線儲存。
4. 分類、搜尋、封存、還原、複製、刪除及跨裝置同步。所有已登入的裝置可編輯；衝突以行級三方合併處理。

伺服器須支援 `/api/note-v2`。資料在本機及伺服器為明文，登入 session 使用 Keystore 保護；不提供端對端加密。清除資料或卸載前，請確認離線佇列已同步。簽章版本可直接覆蓋安裝。

## 開發

Android Studio、JDK 17、Gradle 8.13、SDK 35（最低 Android API 26）。`./gradlew assembleDebug` 產生測試 APK；正式版本使用永久簽章的 Actions 流程。保留原簽章及遞增版本碼，勿提交私鑰或憑證。

## 授權

The original software and documentation authored for this repository are licensed under the [MIT License](LICENSE). Third-party code, dependencies, models, datasets, taxonomic data, images, media, tutorial materials, and other content retain their own licenses and are not relicensed by this notice. User content, private records, credentials and personal data are not included in this license grant.
