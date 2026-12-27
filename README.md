# Tasks

免費、開源、無伺服器的離線待辦 App，由 **XIAO KE CHEN** 開發。

A free, open-source, offline-first todo app with no server, by **XIAO KE CHEN**.

**最新版本：v3.0.2（2026-12-27）**
- 全新 ColorOS 風格激活動畫新手教學
- 新增垃圾桶，刪除先進垃圾桶，30 天自動清理
- 新增任務清單項目，可打勾
- 共同創作：熙然、小可辰
- 關於頁新增主題歌鏈接
- 版本號連按 7 次有煙花彩蛋
- 修復了一些已知問題

Latest: v3.0.2 — ColorOS-style activation onboarding; trash bin with 30-day auto-clean; checklist items inside tasks; co-creators; theme song link in About; tap version 7 times for fireworks; bug fixes.


## 下載 / Download

<p>
  <a href="https://github.com/shihaobaoya1/xkc-tasks/releases"><img src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/main/get-it-on-github.png" alt="Get it on GitHub" height="60"></a>
  <a href="https://shihaobaoya1.github.io/xkc-fdroid/repo"><img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="60"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22online.xkcblog.app%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fshihaobaoya1%2Fxkc-tasks%22%2C%22author%22%3A%22shihaobaoya1%22%2C%22name%22%3A%22Tasks%22%7D"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="60"></a>
  <a href="https://github-store.org/app?repo=shihaobaoya1/xkc-tasks"><img src="https://raw.githubusercontent.com/shihaobaoya1/xkc-tasks/main/assets/badge_komi.svg" alt="Get it on Komi Store" height="60"></a>
  <a href="https://zapstore.dev/apps/online.xkcblog.app"><img src="https://raw.githubusercontent.com/shihaobaoya1/xkc-tasks/main/assets/badge_zapstore.svg" alt="Get it on Zapstore" height="60"></a>
</p>

## 功能 / Features

- 首頁大字時鐘：年月日星期幾，時分秒即時跳動
- 離線待辦：新增、勾選完成、刪除確認、點任務編輯
- 任務左右滑動：右滑完成／取消完成，左滑刪除
- 桌面小工具：顯示今日到期未完成任務，點一下打開 App
- 備份匯出／匯入 JSON
- 分類（個人／工作／購物／學習／其他／自定義）、優先級、地點、到期日期與提醒通知
- 每件任務可逐件開啟同步日曆／同步鬧鐘，未完成任務通知 24 小時常駐通知欄
- 篩選（全部／今天／已逾期／各分類／已完成）、搜尋、統計
- 重複任務（每天／每週／每月），完成時自動產生下一件
- 加入本機／系統日曆優先並提前 10 分鐘提醒，不再預設加入 Google 帳戶日曆
- 七大語言加國旗：跟隨系統語言（第一列、預設）、简体中文🇨🇳、繁體中文🇹🇼、粵語🇭🇰、English🇬🇧、日本語🇯🇵、한국어🇰🇷、Español🇪🇸；切換語言平滑過渡，不閃屏，小工具同步換語言
- 八種主題風格可切換：跟隨系統配色（第一列）、奶油黃、藍色、綠色、紫色、粉色、青色、夜霧藍；開屏嚮導可選主題色
- 深淺模式：跟隨系統（第一列、預設）／淺色／深色，未經用戶允許不擅自切換
- Material 3 Expressive 介面＋細膩液態玻璃質感，浮動膠囊底欄可按住拖動選分頁
- 桌面小工具實時更新：切主題、深淺、語言或改任務，立刻同步
- 設定裡可添加桌面小組件
- 垃圾桶：左滑刪除先進垃圾桶，可還原或永久刪除，30 天自動清理
- 任務清單項目：每件任務可加清單並打勾
- ColorOS 風格激活動畫新手教學，Font Awesome 圖標
- 分類／優先級／重複選擇改圓角主題彈窗，每行帶圖標，選中打勾
- 設定底部菜單分頁；檢查更新在設定 → 關於 Tasks → 檢查更新
- 開屏教學、深色模式、關於頁面（版本、作者、更新日誌、隱私權政策、用戶協議、聯絡主要小可辰開發工程師、主題歌鏈接、共同創作熙然與小可辰；版本號連按 7 次煙花彩蛋）
- 最低支援 Android 7.0（API 24）

## 聯絡作者 / Contact

- X：https://x.com/shihaobaoya
- Discord 服務器：https://discord.gg/HXvrd55UXW
- Telegram 交流群：https://t.me/kechen_chat_home
- Mastodon：https://mastodon.social/@xkchen
- Delta Chat：見 App 內「關於 Tasks → 聯繫作者」
- BUG 提交：[GitHub Issues](https://github.com/shihaobaoya1/xkc-tasks/issues)

## 隱私 / Privacy

任務資料全部只存在手機本地，不上傳任何伺服器，沒有帳號、廣告與追蹤。

All tasks stay on your phone. No account, no ads, no tracking.

## 從原始碼打包 / Build from source

需要 JDK 17、Android SDK（platform android-37.0、build-tools 36.0.0），使用專案自帶的 Gradle Wrapper 9.3.1。

```bash
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

`local.properties` 請自行建立，內容指向你自己的 Android SDK 路徑，不要提交到 Git。

## 授權 / License

GNU General Public License v3.0，見 [LICENSE](LICENSE)。再發布請保留原作者署名 XIAO KE CHEN，並以相同協議開源。

## 版本 / Version

v3.0.2（2026-12-27）
