# Tasks

免費、開源、無伺服器的離線待辦 App，由 **XIAO KE CHEN** 開發。

A free, open-source, offline-first todo app with no server, by **XIAO KE CHEN**.

**最新版本：v1.1.4 (build) 終極預覽版（2026-12-18）**
預覽版到此結束，之後將正式發布正式版本，正式版會有更大的更新。

Latest: v1.1.4 (build) final preview. The preview series ends here; a bigger official release is coming next.

## 下載 / Download

- GitHub Releases：https://github.com/shihaobaoya1/xkc-tasks/releases
- F-Droid：上架申請審核中（RFP #5042），通過後可在 F-Droid 商店自動更新。

## 功能 / Features

- 離線待辦：新增、勾選完成、刪除確認、點任務編輯、子任務
- 分類（個人／工作／購物／學習／其他）、優先級、到期日期與提醒通知
- 篩選（全部／今天／已逾期／各分類／已完成）、搜尋、統計
- 重複任務（每天／每週／每月），完成時自動產生下一件
- 自然語言快速新增：「明天9點開會」「買牛奶」「每天讀英文」「緊急交報告」
- 加入系統日曆並提前 10 分鐘提醒
- AI 提問聊天頁：支援 DeepSeek／OpenAI／Gemini（Key 只存手機本地）；未填 Key 時使用公共 AI API
- 六大語言：繁體中文、简体中文、English、日本語、한국어、Español
- morphicons 線條圖標：所有選項都有圖標，中等大小，底部菜單切換帶彈簧變形動畫
- 設定改為底部菜單分頁，直接切換顯示，頂部奶油橢圓勾勾揮動
- App 內檢查更新與更新日誌：有新版顯示更新內容，下載有進度條
- 開屏教學、深色模式、關於頁面（版本、作者、更新日誌、隱私權政策、用戶協議）

## 聯絡作者 / Contact

- X：https://x.com/shihaobaoya
- Discord 服務器：https://discord.gg/HXvrd55UXW
- Telegram 交流群：https://t.me/kechen_chat_home

## 隱私 / Privacy

任務資料與 API Key 全部只存在手機本地，不上傳任何伺服器，沒有帳號、廣告與追蹤。
使用 AI 提問時，問題會傳送到你所選的 AI 服務（或公共 AI API）。

All tasks and API keys stay on your phone. No account, no ads, no tracking.
AI questions are sent to the AI service you selected (or a public AI API).

## 從原始碼打包 / Build from source

需要 JDK 17、Android SDK（platform 35、build-tools 35.0.0）、Gradle 8.9。

```bash
cd xkc-app
gradle assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`local.properties` 請自行建立，內容指向你自己的 Android SDK 路徑，不要提交到 Git。

## 授權 / License

MIT License，見 [LICENSE](LICENSE)。再發布請保留原作者署名 XIAO KE CHEN。

## 版本 / Version

v1.1.4 (build) 終極預覽版（2026-12-18）
