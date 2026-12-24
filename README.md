# Tasks

免費、開源、無伺服器的離線待辦 App，由 **XIAO KE CHEN** 開發。

A free, open-source, offline-first todo app with no server, by **XIAO KE CHEN**.

**最新版本：v2.5.0（2026-12-24）**
全 App 液態玻璃、底欄可按住拖動選分頁、深色模式一樣看得清、修復了一些已知問題。

Latest: v2.5.0.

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
- 備份匯出／匯入 JSON，不含 API Key 與 AI 歷史記錄
- 分類（個人／工作／購物／學習／其他）、優先級、到期日期與提醒通知
- 篩選（全部／今天／已逾期／各分類／已完成）、搜尋、統計
- 重複任務（每天／每週／每月），完成時自動產生下一件
- 加入本機／系統日曆優先並提前 10 分鐘提醒，不再預設加入 Google 帳戶日曆
- AI 提問聊天頁：支援 DeepSeek／OpenAI／Gemini（Key 只存手機本地）；未填 Key 時使用公共 AI API；保留歷史記錄，可清空；跟 AI 說「明天9點開會」可解析日期建立任務並加入本機日曆
- 七大語言加國旗：简体中文🇨🇳（第一列，首次預設簡體）、繁體中文🇹🇼、粵語🇭🇰、English🇬🇧、日本語🇯🇵、한국어🇰🇷、Español🇪🇸；切換語言平滑過渡，不閃屏
- 六種主題風格可切換：奶油黃、藍色、綠色、紫色、粉色、青色；開屏嚮導可選主題色
- 全 App 液態玻璃效果，浮動膠囊底欄可按住拖動選分頁
- 設定裡可添加桌面小組件
- morphicons 線條圖標：所有選項都有圖標，中等大小，底部菜單切換帶彈簧變形動畫
- 分類／優先級／重複選擇改圓角主題彈窗，每行帶圖標，選中打勾
- 設定底部菜單分頁；檢查更新與重新看新手教學在設定 → 關於 Tasks 裡
- 開屏教學、深色模式、關於頁面（版本、作者、更新日誌、隱私權政策、用戶協議、聯絡作者官方圖標，含 GitHub 連結）
- 最低支援 Android 7.0（API 24）

## 聯絡作者 / Contact

- X：https://x.com/shihaobaoya
- Discord 服務器：https://discord.gg/HXvrd55UXW
- Telegram 交流群：https://t.me/kechen_chat_home
- BUG 提交：[GitHub Issues](https://github.com/shihaobaoya1/xkc-tasks/issues)

## 隱私 / Privacy

任務資料與 API Key 全部只存在手機本地，不上傳任何伺服器，沒有帳號、廣告與追蹤。
使用 AI 提問時，問題會傳送到你所選的 AI 服務（或公共 AI API）。

All tasks and API keys stay on your phone. No account, no ads, no tracking.
AI questions are sent to the AI service you selected (or a public AI API).

## 從原始碼打包 / Build from source

需要 JDK 17、Android SDK（platform 35、build-tools 35.0.0）、Gradle 8.9。

```bash
cd xkc-app
gradle assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

`local.properties` 請自行建立，內容指向你自己的 Android SDK 路徑，不要提交到 Git。

## 授權 / License

GNU General Public License v3.0，見 [LICENSE](LICENSE)。再發布請保留原作者署名 XIAO KE CHEN，並以相同協議開源。

## 版本 / Version

v2.5.0（2026-12-24）
