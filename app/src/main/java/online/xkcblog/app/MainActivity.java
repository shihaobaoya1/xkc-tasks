package online.xkcblog.app;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Dialog;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.view.ContextThemeWrapper;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Outline;
import android.view.ViewOutlineProvider;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.provider.Settings;

import androidx.core.content.FileProvider;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CalendarView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ProgressBar;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.TimeZone;

/**
 * Tasks - open source, offline-first todo app. Single Activity, pure Java, no AndroidX.
 * Data lives only on the phone (SharedPreferences). AI keys, if the user adds any,
 * also live only on the phone and are never written into source code.
 */
public class MainActivity extends Activity {

    // ---------- model ----------
    static class Task {
        String title;
        int cat;      // 0 personal 1 work 2 shopping 3 study 4 other
        int pri;      // 0 low 1 medium 2 high
        long due;     // millis, 0 = none
        boolean done;
        int repeat;   // 0 none 1 daily 2 weekly 3 monthly
        Task(String title, int cat, int pri, long due, boolean done, int repeat) {
            this.title = title; this.cat = cat; this.pri = pri; this.due = due;
            this.done = done; this.repeat = repeat;
        }
    }

    private final ArrayList<Task> tasks = new ArrayList<>();
    private boolean dark = false;
    private int selectedTab = 0;
    private int prevTab = 0; // tab we came from, for the sliding pill
    private boolean navShownOnce = false;
    private boolean lensSettle = false; // squash-settle after a drag
    private float lensFromX = -1f; // drag release position, for settle
    private int lang = 1; // 0 zh-TW 1 zh-CN (first-use default) 2 yue-HK 3 en 4 ja 5 ko 6 es
    private int themeIdx = 1; // theme style, see THEME_ACCENTS
    private String filter = "all"; // all today overdue done cat0..cat4
    private String query = "";
    private long pickedDue = 0;
    private LinearLayout listBox;
    private TextView statsLine;
    private FrameLayout rootFrame;
    private boolean animateSettingsEntry = false; // fade Settings in only on tab switch
    private boolean animateHomeEntry = true; // stagger home sections on entry
    private int crossfadeGen = 0; // guards stale crossfade end actions
    private File pendingUpdateApk; // downloaded APK waiting for install permission
    private static final int REQ_EXPORT_BACKUP = 4101;
    private static final int REQ_IMPORT_BACKUP = 4102;

    private static final String[] LANG_NAMES =
            {"繁體中文", "简体中文", "粵語", "English", "日本語", "한국어", "Español"};
    private static final String[] LANG_FLAGS =
            {"🇹🇼", "🇨🇳", "🇭🇰", "🇬🇧", "🇯🇵", "🇰🇷", "🇪🇸"};
    private static final Locale[] LANG_LOCALES = {
            Locale.TAIWAN, Locale.SIMPLIFIED_CHINESE, new Locale("yue", "HK"),
            Locale.UK, Locale.JAPAN, Locale.KOREA, new Locale("es", "ES")};
    // Display order in language lists: Simplified Chinese first, then
    // Traditional, Cantonese, English, Japanese, Korean, Spanish.
    // Internal indices (and saved langIdx) are unchanged, so existing
    // users keep their chosen language.
    private static final int[] LANG_ORDER = {1, 0, 2, 3, 4, 5, 6};

    // ---------- i18n: every visible string, 7 languages ----------
    // STR arrays are {zh-TW, zh-CN, en, ja, ko, es}; Cantonese (index 2)
    // lives in the YUE map below and t() routes to it.
    private static final Map<String, String[]> STR = new HashMap<>();
    private static void put(String k, String tw, String cn, String en, String ja, String ko, String es) {
        STR.put(k, new String[]{tw, cn, en, ja, ko, es});
    }
    static {
        put("mytasks", "我的任務", "我的任务", "My Tasks", "マイタスク", "내 작업", "Mis tareas");
        put("search", "搜尋任務", "搜索任务", "Search tasks", "タスク検索", "작업 검색", "Buscar tareas");
        put("calview", "日曆檢視（點日期看當天任務）", "日历视图（点日期看当天任务）",
                "Calendar view (tap a date)", "カレンダー表示", "캘린더 보기", "Vista de calendario");
        put("all", "全部", "全部", "All", "すべて", "전체", "Todo");
        put("today", "今天", "今天", "Today", "今日", "오늘", "Hoy");
        put("overdue", "已逾期", "已逾期", "Overdue", "期限切れ", "기한 지남", "Vencido");
        put("donefilter", "已完成", "已完成", "Completed", "完了", "완료", "Completado");
        put("addhint", "新增任務…", "新增任务…",
                "Add a task…", "タスク追加…",
                "작업 추가…", "Añadir tarea…");
        put("add", "新增工作", "新增工作", "Add task", "タスク追加", "작업 추가", "Añadir tarea");
        put("pickdate", "選日期", "选日期", "Pick date", "日付選択", "날짜 선택", "Elegir fecha");
        put("tasks", "任務", "任务", "Tasks", "タスク", "작업", "Tareas");
        put("calendar", "日曆", "日历", "Calendar", "カレンダー", "캘린더", "Calendario");
        put("settings", "設定", "设置", "Settings", "設定", "설정", "Ajustes");
        put("cat0", "個人", "个人", "Personal", "個人", "개인", "Personal");
        put("cat1", "工作", "工作", "Work", "仕事", "업무", "Trabajo");
        put("cat2", "購物", "购物", "Shopping", "買い物", "쇼핑", "Compras");
        put("cat3", "學習", "学习", "Study", "勉強", "학습", "Estudio");
        put("cat4", "其他", "其他", "Other", "その他", "기타", "Otro");
        put("pri0", "低", "低", "Low", "低", "낮음", "Baja");
        put("pri1", "中", "中", "Medium", "中", "보통", "Media");
        put("pri2", "高", "高", "High", "高", "높음", "Alta");
        put("category", "分類", "分类", "Category", "カテゴリ", "분류", "Categoría");
        put("repeat", "重複", "重复", "Repeat", "繰り返し", "반복", "Repetir");
        put("priority", "優先級", "优先级", "Priority", "優先度", "우선순위", "Prioridad");
        put("rep0", "不重複", "不重复", "No repeat", "繰り返しなし", "반복 없음", "Sin repetir");
        put("rep1", "每天", "每天", "Daily", "毎日", "매일", "Diario");
        put("rep2", "每週", "每周", "Weekly", "毎週", "매주", "Semanal");
        put("rep3", "每月", "每月", "Monthly", "毎月", "매월", "Mensual");
        put("empty", "這裡還沒有任務，新增一件吧", "这里还没有任务，新增一件吧",
                "No tasks here yet. Add one!", "タスクはまだありません", "작업이 없습니다", "No hay tareas todavía");
        put("statsfmt", "共 %d 件，已完成 %d 件", "共 %d 件，已完成 %d 件",
                "%d tasks, %d completed", "全 %d 件、完了 %d 件", "총 %d개, 완료 %d개", "%d tareas, %d completadas");
        put("duefmt", "今天到期 %d 件 · 已逾期 %d 件", "今天到期 %d 件 · 已逾期 %d 件",
                "Due today %d · Overdue %d", "今日期限 %d 件 · 期限切れ %d 件",
                "오늘 마감 %d개 · 기한 지남 %d개", "Vencen hoy %d · Vencidas %d");
        put("edit", "編輯任務", "编辑任务", "Edit task", "タスク編集", "작업 편집", "Editar tarea");
        put("save", "儲存", "保存", "Save", "保存", "저장", "Guardar");
        put("cancel", "取消", "取消", "Cancel", "キャンセル", "취소", "Cancelar");
        put("delete", "刪除", "删除", "Delete", "削除", "삭제", "Eliminar");
        put("deleteask", "確定刪除這件任務？", "确定删除这件任务？", "Delete this task?",
                "このタスクを削除しますか？", "이 작업을 삭제할까요?", "¿Eliminar esta tarea?");
        put("addedcal", "已加入「%s」日曆，提前10分鐘通知", "已加入「%s」日历，提前10分钟通知",
                "Added to calendar \"%s\", reminder 10 min before", "カレンダー「%s」に追加、10分前に通知",
                "캘린더 \"%s\"에 추가, 10분 전 알림", "Añadido al calendario \"%s\", aviso 10 min antes");
        put("nocal", "找不到可寫入的日曆，請檢查日曆權限", "找不到可写入的日历，请检查日历权限",
                "No writable calendar found. Check calendar permission.",
                "書き込み可能なカレンダーがありません", "쓸 수 있는 캘린더가 없습니다",
                "No hay calendario editable. Revisa el permiso.");
        put("calfail", "加入日曆失敗", "加入日历失败", "Failed to add to calendar",
                "カレンダー追加に失敗", "캘린더 추가 실패", "Error al añadir al calendario");
        put("aiask", "AI 提問", "AI 提问", "AI Ask", "AI 質問", "AI 질문", "Preguntar a la IA");
        put("stats", "統計", "统计", "Statistics", "統計", "통계", "Estadísticas");
        put("langopt", "語言 Language", "语言 Language",
                "Language", "言語 Language", "언어 Language", "Idioma Language");
        put("darkopt", "深色模式切換", "深色模式切换", "Switch to dark mode",
                "ダークモードに切替", "다크 모드로 전환", "Cambiar a modo oscuro");
        put("lightopt", "淺色模式切換", "浅色模式切换", "Switch to light mode",
                "ライトモードに切替", "라이트 모드로 전환", "Cambiar a modo claro");
        put("darkcur", "現在：深色", "现在：深色", "Now: Dark",
                "現在：ダーク", "현재: 다크", "Ahora: oscuro");
        put("lightcur", "現在：淺色", "现在：浅色", "Now: Light",
                "現在：ライト", "현재: 라이트", "Ahora: claro");
        put("keyopt", "AI API Key 設定", "AI API Key 设置", "AI API Key settings",
                "AI API Key 設定", "AI API Key 설정", "Ajustes de API Key");
        put("tutorial", "重新看新手教學", "重新看新手教学", "Replay tutorial",
                "チュートリアルを再表示", "튜토리얼 다시 보기", "Ver tutorial");
        put("about", "關於 Tasks", "关于 Tasks", "About Tasks", "Tasks について", "Tasks 정보", "Acerca de Tasks");
        put("settingsub", "AI、統計、語言、主題風格、深色模式都在這裡", "AI、统计、语言、主题风格、深色模式都在这里",
                "AI, statistics, language, theme and dark mode live here",
                "AI・統計・言語・ダークモードはこちら",
                "AI, 통계, 언어, 다크 모드가 여기에 있어요",
                "IA, estadísticas, idioma y modo oscuro están aquí");
        put("darkon", "已開啟", "已开启", "On", "オン", "켜짐", "Activado");
        put("darkoff", "已關閉", "已关闭", "Off", "オフ", "꺼짐", "Desactivado");
        put("aboutbody", "開源離線待辦 App\n資料存手機本地\n支援日曆提醒與 AI 提問",
                "开源离线待办 App\n数据存手机本地\n支持日历提醒与 AI 提问",
                "Open-source offline todo app.\nData stays on your phone.\nCalendar reminders and AI chat included.",
                "オープンソースのオフラインTodoアプリ\nデータは端末内のみ",
                "오픈소스 오프라인 할 일 앱\n데이터는 휴대폰에만 저장",
                "App de tareas sin conexión y de código abierto.\nLos datos quedan en tu teléfono.");
        put("version", "版本 v2.5.0", "版本 v2.5.0", "Version v2.5.0", "バージョン v2.5.0", "버전 v2.5.0", "Versión v2.5.0");
        put("previewbadge", "預覽版", "预览版", "Preview",
                "プレビュー版", "미리보기", "Vista previa");
        put("author", "作者：XIAO KE CHEN", "作者：XIAO KE CHEN", "Author: XIAO KE CHEN",
                "作者：XIAO KE CHEN", "제작자: XIAO KE CHEN", "Autor: XIAO KE CHEN");
        put("contact", "聯絡作者", "联系作者", "Contact", "連絡先", "연락처", "Contacto");
        put("discordserver", "Discord 服務器", "Discord 服务器", "Discord server", "Discord サーバー", "Discord 서버", "Servidor de Discord");
        put("telegramgroup", "Telegram 交流群", "Telegram 交流群", "Telegram group", "Telegram グループ", "Telegram 그룹", "Grupo de Telegram");
        put("privacy", "隱私權政策", "隐私政策", "Privacy Policy", "プライバシーポリシー", "개인정보 처리방침", "Política de privacidad");
        put("terms", "用戶協議", "用户协议", "Terms of Use", "利用規約", "이용 약관", "Términos de uso");
        put("close", "關閉", "关闭", "Close", "閉じる", "닫기", "Cerrar");
        put("agreehint", "點「開始使用」即表示你同意用戶協議與隱私權政策。",
                "点「开始使用」即表示你同意用户协议与隐私政策。",
                "By tapping \"Get started\" you agree to the Terms of Use and Privacy Policy.",
                "「はじめる」をタップすると利用規約とプライバシーポリシーに同意したことになります。",
                "\"시작하기\"를 누르면 이용 약관과 개인정보 처리방침에 동의한 것으로 봅니다.",
                "Al tocar «Empezar» aceptas los Términos de uso y la Política de privacidad.");
        put("privacybody",
                "隱私權政策\n\n最後更新：2026 年 12 月 17 日\n\n1. 資料儲存\nTasks 是離線優先的待辦 App。你建立的任務、分類、日期與設定，全部只儲存在你的手機本地（SharedPreferences），不會上傳到作者或任何伺服器。\n\n2. 不收集個人資料\n本 App 不要求註冊帳號，不收集姓名、電話、電子郵件、位置或裝置識別碼，也沒有廣告與第三方追蹤分析。\n\n3. API Key\n你在設定中填寫的 DeepSeek／OpenAI／Gemini API Key 只儲存在你的手機本地，不會傳送給作者，也不會寫入程式碼或公開儲存庫。請自行妥善保管你的 Key。\n\n4. AI 提問\n使用 AI 提問功能時，你輸入的問題會傳送到你所選的 AI 服務（DeepSeek、OpenAI 或 Gemini）；未填 Key 時，問題會傳送到公共 AI API。這些服務如何處理資料，依其各自的隱私政策為準。請勿在問題中輸入密碼等敏感資訊。不使用 AI 提問時，本 App 不會傳送任何任務資料。\n\n5. 日曆與通知權限\n日曆權限只用於在你點選時把任務加入你的系統日曆並設定提醒；通知權限只用於任務到期提醒。權限不會用於其他用途，你可隨時在系統設定中撤銷。\n\n6. 開源\nTasks 為開源軟體，你可以檢視原始碼，確認上述資料處理方式。\n\n7. 政策變更\n本政策如有更新，會隨 App 新版本公布，並更新上方日期。\n\n如有疑問，請聯絡作者XIAO KE CHEN。",
                "隐私政策\n\n最后更新：2026 年 12 月 17 日\n\n1. 数据存储：任务与设置全部只存手机本地，不上传任何服务器。\n2. 不收集个人资料：无需注册，没有广告与第三方追踪。\n3. API Key 只存手机本地，不会传给作者，请自行保管。\n4. AI 提问时，你的问题会发送到所选 AI 服务（DeepSeek／OpenAI／Gemini，未填 Key 时为公共 AI API），其数据处理依各服务隐私政策为准；请勿输入密码等敏感信息。\n5. 日历与通知权限仅用于加入日历与到期提醒，可随时在系统设置撤销。\n6. 本 App 为开源软件，可检视原始码确认数据处理方式。\n7. 政策更新会随新版本公布。\n\n如有疑问，请联系作者XIAO KE CHEN。",
                "Privacy Policy\n\nLast updated: December 17, 2026\n\n1. Data storage\nTasks is an offline-first todo app. Your tasks, categories, dates and settings are stored only on your phone (SharedPreferences) and are never uploaded to the author or any server.\n\n2. No personal data collection\nNo account is required. The app does not collect your name, phone, email, location or device identifiers, and contains no ads or third-party tracking.\n\n3. API keys\nAny DeepSeek / OpenAI / Gemini API key you enter is stored only on your phone. It is never sent to the author or included in the source code. Keep your key safe.\n\n4. AI Ask\nWhen you use AI Ask, your question is sent to the AI service you selected (DeepSeek, OpenAI or Gemini), or to a public AI API if no key is set. How those services handle data is governed by their own privacy policies. Do not enter passwords or other sensitive information. If you do not use AI Ask, no task data is sent anywhere.\n\n5. Calendar and notification permissions\nCalendar permission is used only to add a task to your system calendar with a reminder when you tap it; notification permission is used only for due reminders. You may revoke them anytime in system settings.\n\n6. Open source\nTasks is open source; you can inspect the code to verify the above.\n\n7. Changes\nUpdates to this policy will be published with new app versions.\n\nQuestions: contact the author, XIAO KE CHEN.",
                "プライバシーポリシー\n\nタスクと設定は端末内にのみ保存され、サーバーへ送信されません。アカウント登録は不要で、個人情報の収集、広告、追跡はありません。APIキーは端末内にのみ保存されます。AI質問を使う場合、質問文は選択したAIサービス（キー未設定時は公共API）へ送信されます。パスワード等の機密情報は入力しないでください。カレンダーと通知の権限は、タスクの追加と期限通知にのみ使われます。本アプリはオープンソースです。",
                "개인정보 처리방침\n\n작업과 설정은 휴대폰에만 저장되며 서버로 전송되지 않습니다. 계정 등록이 필요 없고 개인정보 수집, 광고, 추적이 없습니다. API 키는 휴대폰에만 저장됩니다. AI 질문을 사용하면 질문이 선택한 AI 서비스(키가 없으면 공공 API)로 전송됩니다. 비밀번호 같은 민감한 정보는 입력하지 마세요. 캘린더와 알림 권한은 일정 추가와 마감 알림에만 사용됩니다. 이 앱은 오픈소스입니다.",
                "Política de privacidad\n\nTus tareas y ajustes se guardan solo en tu teléfono y nunca se suben a ningún servidor. No se requiere cuenta ni se recopilan datos personales; no hay anuncios ni rastreo. Tu clave API se guarda solo en el teléfono. Al usar Preguntar a la IA, tu pregunta se envía al servicio de IA elegido (o a una API pública si no hay clave). No introduzcas contraseñas. Los permisos de calendario y notificaciones solo sirven para añadir tareas y avisos. La app es de código abierto.");
        put("termsbody",
                "用戶協議\n\n最後更新：2026 年 12 月 17 日\n\n1. 服務內容\nTasks 是由XIAO KE CHEN 開發的免費開源待辦 App，提供離線任務管理、日曆提醒與 AI 提問功能。\n\n2. 開源授權\n本 App 為開源軟體，你可以依其開源授權自由使用、研究與分享原始碼；再發布時請保留原作者署名。\n\n3. 按現狀提供\n本 App 按「現狀」提供，不附任何明示或默示保證。作者不保證功能永遠可用、不中斷或完全無錯誤。因使用本 App 造成的資料遺失或其他損失，作者不承擔責任，重要資料請自行備份。\n\n4. API Key 與費用\nAI 提問可使用你自己的 DeepSeek／OpenAI／Gemini API Key，相關費用與額度由你與該服務商之間的協議決定，須由你自行負責。未填 Key 時使用的公共 AI API 為第三方免費服務，其可用性與回覆品質不作保證。\n\n5. 用戶責任\n你應合法使用本 App，不得利用 AI 提問功能產生違法或侵害他人權利的內容；AI 回覆僅供參考，不構成專業建議，請自行判斷。\n\n6. 第三方服務\nAI 服務與系統日曆為第三方服務，其條款與政策適用於你對該等服務的使用。\n\n7. 協議變更\n本協議如有更新，會隨 App 新版本公布；繼續使用即視為同意更新後的協議。\n\n點「開始使用」即表示你已閱讀並同意本協議與隱私權政策。",
                "用户协议\n\n最后更新：2026 年 12 月 17 日\n\n1. Tasks 是XIAO KE CHEN 开发的免费开源待办 App。\n2. 你可依开源授权使用与分享原始码，再发布请保留作者署名。\n3. 本 App 按「现状」提供，不附任何保证；数据遗失等损失作者不承担责任，重要数据请自行备份。\n4. 使用自己的 API Key 产生的费用与额度由你自行负责；公共 AI API 为第三方免费服务，不保证可用性。\n5. 请合法使用，AI 回复仅供参考，不构成专业建议。\n6. 第三方 AI 与日历服务适用其各自条款。\n7. 协议更新会随新版本公布，继续使用即视为同意。\n\n点「开始使用」即表示同意本协议与隐私政策。",
                "Terms of Use\n\nLast updated: December 17, 2026\n\n1. Service\nTasks is a free, open-source todo app by XIAO KE CHEN, with offline task management, calendar reminders and AI Ask.\n\n2. Open-source licence\nYou may use, study and share the source code under its open-source licence; keep the author attribution when redistributing.\n\n3. Provided as is\nThe app is provided \"as is\" without warranties of any kind. The author does not guarantee uninterrupted or error-free operation and is not liable for data loss or other damages. Back up important data yourself.\n\n4. API keys and costs\nIf you use your own DeepSeek / OpenAI / Gemini API key, all fees and quotas are your responsibility under your agreement with that provider. The public AI API used when no key is set is a free third-party service with no availability guarantee.\n\n5. Your responsibilities\nUse the app lawfully. Do not use AI Ask to generate unlawful or infringing content. AI answers are for reference only and are not professional advice.\n\n6. Third-party services\nAI services and the system calendar are third-party services governed by their own terms.\n\n7. Changes\nUpdates will be published with new versions; continued use means acceptance.\n\nBy tapping \"Get started\" you agree to these terms and the Privacy Policy.",
                "利用規約\n\nTasks はXIAO KE CHEN による無料のオープンソースTodoアプリです。本アプリは「現状のまま」提供され、保証はありません。データ損失等について作者は責任を負いません。自分のAPIキー使用時の料金は利用者の負担です。AIの回答は参考用で専門的助言ではありません。法令を守ってご利用ください。「はじめる」をタップすると本規約とプライバシーポリシーに同意したことになります。",
                "이용 약관\n\nTasks는 XIAO KE CHEN이 만든 무료 오픈소스 할 일 앱입니다. 앱은 \"있는 그대로\" 제공되며 보증이 없습니다. 데이터 손실 등에 대해 제작자는 책임지지 않습니다. 본인 API 키 사용 요금은 사용자가 부담합니다. AI 답변은 참고용이며 전문 조언이 아닙니다. 법을 지켜 사용하세요. \"시작하기\"를 누르면 본 약관과 개인정보 처리방침에 동의한 것으로 봅니다.",
                "Términos de uso\n\nTasks es una app gratuita y de código abierto de XIAO KE CHEN. Se ofrece «tal cual», sin garantías; el autor no responde por pérdida de datos. Los costes de tu propia clave API corren por tu cuenta. Las respuestas de la IA son solo orientativas. Úsala conforme a la ley. Al tocar «Empezar» aceptas estos términos y la Política de privacidad.");
        put("setlang", "設定您的語言", "设置您的语言", "Set your language",
                "言語を設定", "언어 설정", "Configura tu idioma");
        put("current", "（當前）", "（当前）", " (current)", "（現在）", " (현재)", " (actual)");
        put("ok", "好", "好", "OK", "OK", "확인", "Vale");
        put("prev", "上一頁", "上一页", "Back", "戻る", "이전", "Atrás");
        put("next", "下一步", "下一步", "Next", "次へ", "다음", "Siguiente");
        put("start", "開始使用", "开始使用", "Get started", "はじめる", "시작하기", "Empezar");
        put("ob0t", "設定您的語言", "设置您的语言", "Set your language", "言語を設定", "언어 설정", "Configura tu idioma");
        put("ob0b", "選擇介面語言，之後隨時可在設定裡切換。",
                "选择界面语言，之后随时可在设置里切换。",
                "Choose the interface language. You can change it anytime in Settings.",
                "表示言語を選んでください。設定でいつでも変更できます。",
                "인터페이스 언어를 선택하세요. 설정에서 언제든 바꿀 수 있습니다.",
                "Elige el idioma. Puedes cambiarlo en Ajustes.");
        put("obthemet", "選擇主題風格", "选择主题风格", "Choose a theme style",
                "テーマスタイルを選択", "테마 스타일 선택", "Elige un estilo de tema");
        put("obthemeb", "選一個喜歡的顏色，藍色、綠色都可以，之後隨時可在設定裡切換。",
                "选一个喜欢的颜色，蓝色、绿色都可以，之后随时可在设置里切换。",
                "Pick a colour you like, blue, green or another. You can change it anytime in Settings.",
                "好きな色を選んでください。設定でいつでも変更できます。",
                "좋아하는 색상을 선택하세요. 설정에서 언제든 바꿀 수 있습니다.",
                "Elige un color que te guste. Puedes cambiarlo en Ajustes.");
        put("ob1t", "第一步：新增任務", "第一步：新增任务", "Step 1: Add a task",
                "ステップ1：タスク追加", "1단계: 작업 추가", "Paso 1: Añade una tarea");
        put("ob1b", "點右下角 + 新增任務，輸入標題，再選分類、優先級、重複和日期。點任務可以編輯。",
                "点右下角 + 新增任务，输入标题，再选分类、优先级、重复和日期。点任务可以编辑。",
                "Tap the + button to add a task: type a title, then pick category, priority, repeat and date. Tap a task to edit it.",
                "右下の + でタスク追加：タイトルを入力し、カテゴリ・優先度・繰り返し・日付を選択。タスクをタップで編集できます。",
                "오른쪽 아래 + 를 눌러 작업 추가: 제목 입력 후 분류·우선순위·반복·날짜 선택. 작업을 눌러 편집하세요.",
                "Toca + para añadir una tarea: escribe el título y elige categoría, prioridad, repetición y fecha. Toca una tarea para editarla.");
        put("ob2t", "第二步：功能區", "第二步：功能区", "Step 2: The bottom bar",
                "ステップ2：下部バー", "2단계: 하단 바", "Paso 2: La barra inferior");
        put("ob2b", "底部功能區：任務看清單、日曆看當天、設定裡集中了 AI 提問、統計、語言和深色模式。",
                "底部功能区：任务看清单、日历看当天、设置里集中了 AI 提问、统计、语言和深色模式。",
                "Bottom bar: Tasks for your list, Calendar for the day, and Settings holds AI Ask, statistics, language and dark mode.",
                "下部バー：タスク一覧、カレンダー、設定（AI質問・統計・言語・ダークモード）。",
                "하단 바: 작업 목록, 캘린더, 설정(AI 질문·통계·언어·다크 모드).",
                "Barra inferior: Tareas, Calendario y Ajustes (IA, estadísticas, idioma y modo oscuro).");
        put("ob3t", "完成！", "完成！", "All set!", "完了！", "완료!", "¡Listo!");
        put("ob3b", "你學會了。任務存手機本地，點任務旁的日曆圖標可加入系統日曆並提前通知。開始使用吧！",
                "你学会了。任务存手机本地，点任务旁的日历图标可加入系统日历并提前通知。开始使用吧！",
                "You are ready. Tasks stay on your phone; tap the calendar icon on a task to add it to your system calendar with a reminder.",
                "準備完了。タスクは端末に保存され、カレンダーアイコンでシステムカレンダーに追加できます。",
                "준비 완료. 작업은 휴대폰에 저장되고 달력 아이콘을 누르면 시스템 캘린더에 추가됩니다.",
                "Listo. Las tareas quedan en tu teléfono; toca el icono de calendario para añadirlas al calendario con aviso.");
        put("statstitle", "統計", "统计", "Statistics", "統計", "통계", "Estadísticas");
        put("statsbody", "總任務 %d 件\n已完成 %d 件（%d%%）\n今天到期 %d 件\n已逾期 %d 件",
                "总任务 %d 件\n已完成 %d 件（%d%%）\n今天到期 %d 件\n已逾期 %d 件",
                "Total %d\nCompleted %d (%d%%)\nDue today %d\nOverdue %d",
                "全 %d 件\n完了 %d 件（%d%%）\n今日期限 %d 件\n期限切れ %d 件",
                "총 %d개\n완료 %d개 (%d%%)\n오늘 마감 %d개\n기한 지남 %d개",
                "Total %d\nCompletadas %d (%d%%)\nVencen hoy %d\nVencidas %d");
        put("aihint", "問 AI，或說「明天9點開會」…",
                "问 AI，或说「明天9点开会」…",
                "Ask AI, or say \u201ctomorrow 9am meeting\u201d…",
                "AIに質問、または「明日9時に会議」…", "AI에게 묻거나 \u201c내일 9시 회의\u201d…",
                "Pregunta a la IA o di \u00abma\u00f1ana 9am reuni\u00f3n\u00bb…");
        put("send", "送出", "发送", "Send", "送信", "보내기", "Enviar");
        put("thinking", "思考中…", "思考中…", "Thinking…", "考え中…", "생각 중…", "Pensando…");
        put("aifail", "AI 連不上，請檢查網路或 Key 設定。", "AI 连不上，请检查网络或 Key 设置。",
                "Could not reach AI. Check network or key settings.",
                "AIに接続できません。ネットワークかキーを確認してください。",
                "AI에 연결할 수 없습니다. 네트워크나 키를 확인하세요.",
                "No se pudo conectar con la IA. Revisa la red o la clave.");
        put("clearhistory", "清空歷史記錄", "清空历史记录", "Clear history", "履歴を消去", "기록 지우기", "Borrar historial");
        put("clearhistoryask", "確定清除全部 AI 提問歷史記錄？清除後無法復原。",
                "确定清除全部 AI 提问历史记录？清除后无法恢复。",
                "Clear all AI Ask history? This cannot be undone.",
                "AI質問の履歴をすべて消去しますか？元に戻せません。",
                "AI 질문 기록을 모두 지울까요? 되돌릴 수 없습니다.",
                "¿Borrar todo el historial de Preguntar a la IA? No se puede deshacer.");
        put("historycleared", "歷史記錄已清除", "历史记录已清除", "History cleared",
                "履歴を消去しました", "기록을 지웠습니다", "Historial borrado");
        put("keytitle", "AI API Key（只存手機）", "AI API Key（只存手机）",
                "AI API Key (stored on phone only)", "AI API Key（端末内のみ）",
                "AI API Key (휴대폰에만 저장)", "API Key (solo en el teléfono)");
        put("keyhint", "貼上 Key，留空用公共 API", "粘贴 Key，留空用公共 API",
                "Paste key, empty = public API", "キーを貼り付け、空欄で公共API",
                "키 붙여넣기, 비우면 공공 API", "Pega la clave, vacío = API pública");
        put("keysaved", "Key 已儲存（只存手機）", "Key 已保存（只存手机）",
                "Key saved on this phone only", "キーを保存しました", "키가 저장되었습니다",
                "Clave guardada en el teléfono");
        put("aicalcreated", "已建立任務「%s」，到期 %s，已加入本機日曆「%s」，會提醒你。",
                "已创建任务「%s」，到期 %s，已加入本机日历「%s」，会提醒你。",
                "Task created: \u201c%s\u201d, due %s. Added to local calendar \u201c%s\u201d with a reminder.",
                "タスク「%s」を作成しました。期限 %s、ローカルカレンダー「%s」に追加し、通知します。",
                "작업 \u201c%s\u201d을(를) 만들었습니다. 마감 %s, 로컬 캘린더 \u201c%s\u201d에 추가했고 알려드립니다.",
                "Tarea creada: \u00ab%s\u00bb, vence %s. A\u00f1adida al calendario local \u00ab%s\u00bb con aviso.");
        put("aicalcreatednocal", "已建立任務「%s」，到期 %s，會提醒你。日曆還沒加入，可點任務旁的日曆圖標加入本機日曆。",
                "已创建任务「%s」，到期 %s，会提醒你。日历还没加入，可点任务旁的日历图标加入本机日历。",
                "Task created: \u201c%s\u201d, due %s, with a reminder. Calendar was not added; tap the calendar icon on the task to add it locally.",
                "タスク「%s」を作成しました。期限 %s、通知します。カレンダー未追加です。タスク横のアイコンで追加できます。",
                "작업 \u201c%s\u201d을(를) 만들었습니다. 마감 %s, 알려드립니다. 캘린더는 아직 추가되지 않았습니다.",
                "Tarea creada: \u00ab%s\u00bb, vence %s, con aviso. El calendario no se a\u00f1adi\u00f3; toca el icono del calendario en la tarea.");
        put("aicalexists", "已經有這件任務了：「%s」，到期 %s，沒有重複建立。",
                "已经有这件任务了：「%s」，到期 %s，没有重复创建。",
                "That task already exists: \u201c%s\u201d, due %s. Nothing was duplicated.",
                "そのタスクは既にあります：「%s」、期限 %s。重複作成していません。",
                "이미 있는 작업입니다: \u201c%s\u201d, 마감 %s. 중복으로 만들지 않았습니다.",
                "Esa tarea ya existe: \u00ab%s\u00bb, vence %s. No se duplic\u00f3.");
        put("aicalneedtitle", "日期我看懂了，但要做什麼呢？例如說「明天9點開會」。",
                "日期我看懂了，但要做什么呢？例如说「明天9点开会」。",
                "I understood the date, but what is the task? Try \u201ctomorrow 9am meeting\u201d.",
                "日付は分かりました。何をするタスクですか？例：「明日9時に会議」。",
                "날짜는 이해했습니다. 어떤 작업인가요? 예: \u201c내일 9시 회의\u201d.",
                "Entend\u00ed la fecha, pero \u00bfcu\u00e1l es la tarea? Prueba \u00abma\u00f1ana 9am reuni\u00f3n\u00bb.");
        put("created", "已建立任務：%s", "已创建任务：%s", "Task created: %s",
                "タスクを作成：%s", "작업 생성: %s", "Tarea creada: %s");
        put("none", "沒有", "没有", "None", "なし", "없음", "Ninguna");
        put("duelabel", "到期", "到期", "Due", "期限", "마감", "Vence");
        put("updateopt", "檢查更新", "检查更新", "Check for updates",
                "更新を確認", "업데이트 확인", "Buscar actualizaciones");
        put("checking", "正在檢查更新…", "正在检查更新…", "Checking for updates…",
                "更新を確認中…", "업데이트 확인 중…", "Buscando actualizaciones…");
        put("uptodate", "已是最新版本（%s）", "已是最新版本（%s）",
                "You are up to date (%s)", "最新バージョンです（%s）",
                "최신 버전입니다 (%s)", "Ya tienes la última versión (%s)");
        put("updateavail", "有新版本 %s", "有新版本 %s", "Update available: %s",
                "新しいバージョン %s", "새 버전 %s", "Nueva versión %s");
        put("updatebody", "目前版本 %s，可更新到 %s。下載後會跳出系統安裝畫面，請點安裝。",
                "目前版本 %s，可更新到 %s。下载后会跳出系统安装画面，请点安装。",
                "Current version %s, update to %s. After downloading, the system installer will open; tap Install.",
                "現在 %s、%s に更新できます。ダウンロード後、システムのインストーラーが開きます。",
                "현재 %s, %s로 업데이트할 수 있습니다. 다운로드 후 시스템 설치 화면이 열립니다.",
                "Versión actual %s, actualiza a %s. Tras descargar se abrirá el instalador del sistema.");
        put("downloadinstall", "下載並安裝", "下载并安装", "Download & install",
                "ダウンロードしてインストール", "다운로드 및 설치", "Descargar e instalar");
        put("downloading", "正在下載更新…", "正在下载更新…", "Downloading update…",
                "更新をダウンロード中…", "업데이트 다운로드 중…", "Descargando actualización…");
        put("updatefail", "檢查更新失敗，請檢查網路後再試。", "检查更新失败，请检查网络后再试。",
                "Update check failed. Check your connection and try again.",
                "更新の確認に失敗しました。接続を確認してください。",
                "업데이트 확인에 실패했습니다. 연결을 확인하세요.",
                "No se pudo buscar actualizaciones. Revisa tu conexión.");
        put("noapk", "最新版本沒有可下載的 APK。", "最新版本没有可下载的 APK。",
                "The latest release has no APK to download.",
                "最新リリースにAPKがありません。",
                "최신 릴리스에 APK가 없습니다.",
                "La última versión no tiene APK para descargar.");
        put("installperm", "需要允許 Tasks 安裝應用程式，才能安裝更新。點「好」前往設定開啟，開啟後回來會自動繼續安裝。",
                "需要允许 Tasks 安装应用程序，才能安装更新。点「好」前往设置开启，开启后回来会自动继续安装。",
                "Tasks needs permission to install apps to apply the update. Tap OK to open Settings; installation continues when you return.",
                "更新にはアプリのインストール許可が必要です。「OK」で設定を開き、戻るとインストールが続きます。",
                "업데이트하려면 앱 설치 권한이 필요합니다. 확인을 눌러 설정에서 허용하면 돌아올 때 설치가 계속됩니다.",
                "Tasks necesita permiso para instalar aplicaciones. Toca Vale para abrir Ajustes; al volver continuará la instalación.");
        put("downloadprogress", "正在下載更新… %d%%", "正在下载更新… %d%%",
                "Downloading update… %d%%", "更新をダウンロード中… %d%%",
                "업데이트 다운로드 중… %d%%", "Descargando actualización… %d%%");
        put("downloadfail", "下載更新失敗：%s", "下载更新失败：%s",
                "Download failed: %s", "ダウンロードに失敗しました: %s",
                "다운로드 실패: %s", "Descarga fallida: %s");
        put("installfail", "無法開啟安裝畫面：%s", "无法打开安装画面：%s",
                "Could not open the installer: %s", "インストーラーを開けませんでした: %s",
                "설치 화면을 열 수 없습니다: %s", "No se pudo abrir el instalador: %s");
        put("changelog", "更新日誌", "更新日志", "Changelog", "更新履歴",
                "변경 기록", "Registro de cambios");
        put("changelogbody",
                "v2.5.0\n• 全 App 液態玻璃：更透的玻璃面、邊緣折射高光與浮動膠囊底欄，深色模式一樣可讀\n\nv2.4.0\n• 修復了一些已知問題\n\nv2.3.0\n• 開屏嚮導新增主題風格選擇（奶油黃／藍／綠／紫／粉／青），選完即時套用\n• 設定新增「添加桌面小工具」：先彈說明再一鍵加到桌面，桌面沒跳出系統確認時有手動添加步驟\n• 「檢查更新」與「重新看新手教學」移入關於頁（設定 → 關於 Tasks），在關於頁內直接檢查，不閃跳\n• 全 App 毛玻璃效果：半透明卡片、漸層背景與柔光色塊，深色模式一樣可讀\n• AI 提問可解析日期：跟 AI 說「明天9點開會」「下週三期末考」「1/14選課」，會建立任務、提醒並加入本機日曆（+ 按鈕不解析，不影響手動新增）\n• 發布改用 release 打包（非除錯版），簽名沿用同一把鑰匙，可直接覆蓋升級\n• 取消子任務功能\n\nv2.2.0\n• 全新 App 圖示：藍色清單勾勾，關於頁 logo 同步換新\n• 任務可以左右滑：右滑完成／取消完成，左滑刪除\n• 新增桌面小工具，顯示今日任務\n• 設定可以匯出／匯入 JSON 備份（唔包 API Key）\n• 任務可左右滑動：右滑完成／取消完成，左滑刪除\n• 新增桌面小工具，顯示今日任務\n• 設定可匯出／匯入 JSON 備份（不含 API Key）\n• 設定頁頂部揮動 logo 動畫改為靜態新 logo；關於頁新增 GitHub 連結\n• AI 提問歷史記錄本地保存，重開還在，可清空\n• 切換語言平滑淡入淡出，不再閃屏\n• 加入日曆優先本機／系統日曆，不再預設 Google 帳戶日曆\n\nv2.1.0\n• 首頁刪除新增待辦區，改右下角 + 按鈕彈窗新增，任務直接顯示\n• 時鐘縮小；語言/主題改圓角主題彈窗\n• 所有彈窗統一圓角主題 UI（刪除/統計/更新/下載進度/API Key/日期時間選擇）\n• 修復深色模式編輯彈窗變白、日曆檢視文字看不清\n• 刪除本地自然語言日期解析，新增任務改用選日期與膠囊選擇；保留 AI 提問\n\nv2.0.0 正式版\n• 正式版發布，預覽時代結束\n• 新增粵語，七大語言，語言選項加國旗\n• 新增主題風格（奶油黃／藍／綠／紫／粉／青），設定裡切換\n• 首頁大字顯示星期、日期與時間，隨語言與主題\n• 關於頁 logo 放大；移除設定裡重複的 API Key 列\n• 修復語言按鈕文字對齊；修復 Android 15+/17 貼頂部太近（NeKo 回報）\n\nv1.1.4 (build)\n• 預覽版（最新預覽版），正式版之後陸續發布\n• 關於頁最下面新增 X、Discord、Telegram 聯絡連結\n• 圖標調大為中等尺寸\n\nv1.1.3\n• 所有圖標換成 morphicons 線條圖標，每個選項都有圖標\n• 底部菜單切換圖標彈簧變形動畫\n\nv1.1.2\n• 修復點「下載並安裝」閃退、後台沒下載\n• 下載顯示進度，失敗會顯示原因\n\nv1.1.1\n• 設定改底部菜單分頁，揮動 SVG\n• 新增 App 內檢查更新與更新日誌\n• 修復關於頁大空白\n\nv1.0.0\n• 首版發布",
                "v2.5.0\n• 全 App 液态玻璃：更透的玻璃面、边缘折射高光与浮动胶囊底栏，深色模式一样可读\n\nv2.4.0\n• 修复了一些已知问题\n\nv2.3.0\n• 开屏向导新增主题风格选择（奶油黄／蓝／绿／紫／粉／青），选完即时套用\n• 设置新增「添加桌面小组件」：先弹说明再一键加到桌面，桌面没跳出系统确认时有手动添加步骤\n• 「检查更新」和「重新看新手教学」移至关于页（设置 → 关于 Tasks）\n• 全 App 毛玻璃效果：半透明卡片、渐层背景与柔光色块，深色模式一样可读\n• AI 提问可解析日期：跟 AI 说「明天9点开会」「下周三期末考」「1/14选课」，会创建任务、提醒并加入本机日历（+ 按钮不解析，不影响手动新增）\n• 发布改用 release 打包（非调试版），签名沿用同一把钥匙，可直接覆盖升级\n• 取消子任务功能\n\nv2.2.0\n• 全新 App 图标：蓝色清单勾勾，关于页 logo 同步换新\n• 任务可左右滑动：右滑完成／取消完成，左滑删除\n• 新增桌面小工具，显示今日任务\n• 设置可导出／导入 JSON 备份（不含 API Key）\n• 设置页顶部挥动 logo 动画改为静态新 logo；关于页新增 GitHub 链接\n• AI 提问历史记录本地保存，重开还在，可清空\n• 切换语言平滑淡入淡出，不再闪屏\n• 加入日历优先本机／系统日历，不再默认 Google 账户日历\n\nv2.1.0\n• 首页删除新增待办区，改右下角 + 按钮弹窗新增，任务直接显示\n• 时钟缩小；语言/主题改圆角主题弹窗\n• 所有弹窗统一圆角主题 UI（删除/统计/更新/下载进度/API Key/日期时间选择）\n• 修复深色模式编辑弹窗变白、日历视图文字看不清\n• 删除本地自然语言日期解析，新增任务改用选日期与胶囊选择；保留 AI 提问\n\nv2.0.0 正式版\n• 正式版发布，预览时代结束\n• 新增粤语，七大语言，语言选项加国旗\n• 新增主题风格（奶油黄／蓝／绿／紫／粉／青），设置里切换\n• 首页大字显示星期、日期与时间，随语言与主题\n• 关于页 logo 放大；移除设置里重复的 API Key 列\n• 修复语言按钮文字对齐；修复 Android 15+/17 贴顶部太近（NeKo 回报）\n\nv1.1.4 (build)\n• 预览版（最新预览版），正式版之后陆续发布\n• 关于页最下面新增 X、Discord、Telegram 联系链接\n• 图标调大为中等尺寸\n\nv1.1.3\n• 所有图标换成 morphicons 线条图标，每个选项都有图标\n• 底部菜单切换图标弹簧变形动画\n\nv1.1.2\n• 修复点「下载并安装」闪退、后台没下载\n• 下载显示进度，失败会显示原因\n\nv1.1.1\n• 设置改底部菜单分页，挥动 SVG\n• 新增 App 内检查更新与更新日志\n• 修复关于页大空白\n\nv1.0.0\n• 首版发布",
                "v2.5.0\n• Liquid glass across the app: clearer glass surfaces, refractive edge highlights and a floating capsule bottom bar, readable in dark mode\n\nv2.4.0\n• Fixed some known issues\n\nv2.3.0\n• Onboarding now asks for a theme style (cream / blue / green / purple / pink / teal), applied instantly\n• Settings now has \u201cAdd home-screen widget\u201d: explains first, then pins today's-tasks widget in one tap (manual steps if the launcher shows no system confirmation)\n• “Check for updates” and “Replay tutorial” moved into About (Settings → About Tasks); checking happens inside About with no flashing\n• Frosted-glass look across the app: translucent cards, gradient background and soft colour blobs, readable in dark mode\n• AI Ask parses dates: say \u201ctomorrow 9am meeting\u201d and it creates the task, sets a reminder and adds it to the local calendar (the + button does not parse)\n• Releases are now release builds (not debuggable), signed with the same key so upgrades install over the old version\n• Subtasks removed\n\nv2.2.0\n• New app icon: blue checklist with checkmarks; About logo updated to match\n• Swipe tasks: right to complete/undo, left to delete\n• Home-screen widget showing tasks due today\n• Export/import JSON backup in Settings (API keys excluded)\n• Waving logo at the top of Settings replaced with the static new logo; GitHub link added to About\n• AI Ask history saved on this phone, kept on reopen, can be cleared\n• Language switching crossfades smoothly, no screen flash\n• Add to calendar prefers the local/system calendar, not a Google account calendar\n\nv2.1.0\n• Home add-form removed: floating + button opens add dialog, tasks shown first\n• Smaller clock; rounded themed language/theme pickers\n• All dialogs unified in rounded themed UI (delete / stats / update / download progress / API key / date & time picker)\n• Fixed white edit dialog and unreadable calendar text in dark theme\n• Removed local natural-language date parsing; pick date/category in the add dialog. AI Ask kept\n\nv2.0.0\n• First stable release; the preview era ends\n• Cantonese added: 7 languages, flags on language options\n• Theme styles (cream / blue / green / purple / pink / teal) in Settings\n• Big weekday, date and time on the home screen, following language and theme\n• Bigger About logo; removed duplicate API Key row in Settings\n• Fixed language button alignment and edge-to-edge top spacing (reported by NeKo)\n\nv1.1.4 (build)\n• Preview (latest preview); stable releases will follow\n• X, Discord and Telegram contact links at the bottom of the About page\n• Icons enlarged to medium size\n\nv1.1.3\n• All icons replaced with morphicons-style line icons, every option has an icon\n• Bottom menu icon spring morph animation\n\nv1.1.2\n• Fixed crash / no download when tapping Download & install\n• Download progress; errors are shown\n\nv1.1.1\n• Settings bottom-menu tab, waving SVG\n• In-app update check and changelog\n• Fixed About page blank area\n\nv1.0.0\n• First release",
                "v2.5.0\n• アプリ全体にリキッドグラス：より透明なガラス面、縁の屈折ハイライト、浮遊カプセル型ボトムバー。ダークモードでも読みやすく\n\nv2.4.0\n• 既知の問題をいくつか修正しました\n\nv2.3.0\n• Onboarding theme style picker, applied instantly\n• Settings: add the home-screen widget in one tap (manual steps if the launcher does not support pinning)\n• Check for updates and Replay tutorial moved into About (Settings → About Tasks), no flashing\n• Frosted-glass look across the app, readable in dark mode\n• AI Ask parses dates and creates tasks with reminders and local-calendar events\n• Release builds (not debuggable), same signing key for upgrades\n• Subtasks removed\n\nv2.2.0\n• New app icon (blue checklist); About logo updated\n• Swipe tasks: right to complete/undo, left to delete\n• Home-screen widget showing tasks due today\n• Export/import JSON backup in Settings (API keys excluded)\n• Static new logo at the top of Settings; GitHub link added to About\n• AI Ask history saved on this phone, kept on reopen, can be cleared\n• Language switching crossfades smoothly, no flash\n• Add to calendar prefers the local/system calendar, not a Google account calendar\n\nv2.1.0\n• Floating + add button, smaller clock, dark dialog/calendar fix\n• All dialogs use rounded themed UI\n\nv2.0.0\n• 正式版リリース\n• 広東語追加、7言語、国旗付き\n• テーマスタイル追加\n• ホームに曜日・日付・時刻を大きく表示\n• 概要ロゴ拡大、設定の重複APIキー行を削除\n• 言語ボタン整列と上部余白を修正\n\nv1.1.4 (build)\n• プレビュー版（最新プレビュー）。正式版は順次公開予定\n• 概要ページ最下部に X・Discord・Telegram リンク追加\n• アイコンを中サイズに拡大\n\nv1.1.3\n• 全アイコンを morphicons 風ラインアイコンに、全項目にアイコン\n• 下部メニューのスプリング変形アニメーション\n\nv1.1.2\n• ダウンロード時のクラッシュを修正\n• 進捗表示とエラー表示\n\nv1.1.1\n• 設定タブ、SVGアニメーション\n• アプリ内更新確認\n\nv1.0.0\n• 初版",
                "v2.5.0\n• 앱 전체 리퀴드 글래스: 더 투명한 유리 표면, 가장자리 굴절 하이라이트와 떠 있는 캡슐형 하단 바, 다크 모드에서도 읽기 쉽게\n\nv2.4.0\n• 알려진 문제 몇 가지를 수정했습니다\n\nv2.3.0\n• Onboarding theme style picker, applied instantly\n• Settings: add the home-screen widget in one tap (manual steps if the launcher does not support pinning)\n• Check for updates and Replay tutorial moved into About (Settings → About Tasks), no flashing\n• Frosted-glass look across the app, readable in dark mode\n• AI Ask parses dates and creates tasks with reminders and local-calendar events\n• Release builds (not debuggable), same signing key for upgrades\n• Subtasks removed\n\nv2.2.0\n• New app icon (blue checklist); About logo updated\n• Swipe tasks: right to complete/undo, left to delete\n• Home-screen widget showing tasks due today\n• Export/import JSON backup in Settings (API keys excluded)\n• Static new logo at the top of Settings; GitHub link added to About\n• AI Ask history saved on this phone, kept on reopen, can be cleared\n• Language switching crossfades smoothly, no flash\n• Add to calendar prefers the local/system calendar, not a Google account calendar\n\nv2.1.0\n• Floating + add button, smaller clock, dark dialog/calendar fix\n• All dialogs use rounded themed UI\n\nv2.0.0\n• 정식 버전 출시\n• 광둥어 추가, 7개 언어, 국기 표시\n• 테마 스타일 추가\n• 홈에 요일·날짜·시간 크게 표시\n• 정보 로고 확대, 설정의 중복 API 키 행 제거\n• 언어 버튼 정렬과 상단 여백 수정\n\nv1.1.4 (build)\n• 미리보기(최신 미리보기), 정식 버전은 이후 순차 출시\n• 정보 페이지 맨 아래 X·Discord·Telegram 링크 추가\n• 아이콘을 중간 크기로 확대\n\nv1.1.3\n• 모든 아이콘 morphicons 스타일, 모든 항목에 아이콘\n• 하단 메뉴 스프링 변형 애니메이션\n\nv1.1.2\n• 다운로드 시 충돌 수정\n• 진행률 및 오류 표시\n\nv1.1.1\n• 설정 탭, SVG 애니메이션\n• 앱 내 업데이트 확인\n\nv1.0.0\n• 첫 출시",
                "v2.5.0\n• Cristal líquido en toda la app: superficies más transparentes, brillos de refracción en los bordes y barra inferior flotante en cápsula, legible en modo oscuro\n\nv2.4.0\n• Corregidos algunos problemas conocidos\n\nv2.3.0\n• Onboarding theme style picker, applied instantly\n• Settings: add the home-screen widget in one tap (manual steps if the launcher does not support pinning)\n• Check for updates and Replay tutorial moved into About (Settings → About Tasks), no flashing\n• Frosted-glass look across the app, readable in dark mode\n• AI Ask parses dates and creates tasks with reminders and local-calendar events\n• Release builds (not debuggable), same signing key for upgrades\n• Subtasks removed\n\nv2.2.0\n• New app icon (blue checklist); About logo updated\n• Swipe tasks: right to complete/undo, left to delete\n• Home-screen widget showing tasks due today\n• Export/import JSON backup in Settings (API keys excluded)\n• Static new logo at the top of Settings; GitHub link added to About\n• AI Ask history saved on this phone, kept on reopen, can be cleared\n• Language switching crossfades smoothly, no flash\n• Add to calendar prefers the local/system calendar, not a Google account calendar\n\nv2.1.0\n• Floating + add button, smaller clock, dark dialog/calendar fix\n• All dialogs use rounded themed UI\n\nv2.0.0\n• Primera versión estable\n• Cantonés añadido: 7 idiomas con banderas\n• Estilos de tema en Ajustes\n• Día, fecha y hora en grande en el inicio\n• Logo de Acerca de más grande; fila API Key duplicada eliminada\n• Alineación de idioma y margen superior corregidos\n\nv1.1.4 (build)\n• Vista previa (última vista previa); las versiones estables llegarán después\n• Enlaces de X, Discord y Telegram al final de Acerca de\n• Iconos ampliados a tamaño mediano\n\nv1.1.3\n• Todos los iconos estilo morphicons, cada opción con icono\n• Animación elástica en el menú inferior\n\nv1.1.2\n• Corregido el cierre al descargar\n• Progreso y errores visibles\n\nv1.1.1\n• Pestaña de ajustes, SVG animado\n• Actualización en la app\n\nv1.0.0\n• Primera versión");
        put("themeopt", "主題風格", "主题风格", "Theme style", "テーマ", "테마 스타일", "Estilo de tema");
        put("theme0", "奶油黃", "奶油黄", "Cream yellow", "クリームイエロー", "크림 옐로", "Amarillo crema");
        put("theme1", "藍色", "蓝色", "Blue", "ブルー", "블루", "Azul");
        put("theme2", "綠色", "绿色", "Green", "グリーン", "그린", "Verde");
        put("theme3", "紫色", "紫色", "Purple", "パープル", "퍼플", "Morado");
        put("theme4", "粉色", "粉色", "Pink", "ピンク", "핑크", "Rosa");
        put("theme5", "青色", "青色", "Teal", "ティール", "틸", "Verde azulado");
        put("swipecomplete", "完成", "完成", "Done", "完了", "완료", "Hecho");
        put("swipeuncomplete", "取消完成", "取消完成", "Undo done", "未完了に戻す", "완료 취소", "Deshacer");
        put("taskdeleted", "已刪除任務", "已删除任务", "Task deleted", "タスクを削除しました", "작업이 삭제되었습니다", "Tarea eliminada");
        put("exportbackup", "匯出備份", "导出备份", "Export backup", "バックアップを書き出す", "백업 내보내기", "Exportar copia");
        put("importbackup", "匯入備份", "导入备份", "Import backup", "バックアップを読み込む", "백업 가져오기", "Importar copia");
        put("backupdetail", "JSON", "JSON", "JSON", "JSON", "JSON", "JSON");
        put("exportdone", "備份已匯出", "备份已导出", "Backup exported", "バックアップを書き出しました", "백업을 내보냈습니다", "Copia exportada");
        put("importask", "將匯入 %d 件任務，並取代目前的 %d 件任務。確定要還原這份備份嗎？",
                "将导入 %d 件任务，并取代目前的 %d 件任务。确定要还原这份备份吗？",
                "Import %d tasks and replace your current %d tasks? Restore this backup?",
                "%d 件のタスクを読み込み、現在の %d 件と置き換えます。復元しますか？",
                "작업 %d개를 가져와 현재 작업 %d개를 교체합니다. 이 백업을 복원할까요?",
                "¿Importar %d tareas y reemplazar tus %d tareas actuales? ¿Restaurar esta copia?");
        put("importdone", "已匯入 %d 件任務", "已导入 %d 件任务", "Imported %d tasks",
                "%d 件のタスクを読み込みました", "작업 %d개를 가져왔습니다", "Se importaron %d tareas");
        put("backupfail", "備份處理失敗，請再試一次", "备份处理失败，请再试一次",
                "Backup failed. Please try again.", "バックアップに失敗しました。もう一度お試しください。",
                "백업에 실패했습니다. 다시 시도하세요.", "La copia falló. Inténtalo de nuevo.");
        put("importinvalid", "不是有效的 Tasks 備份檔案", "不是有效的 Tasks 备份文件",
                "This is not a valid Tasks backup file.", "有効な Tasks バックアップファイルではありません。",
                "유효한 Tasks 백업 파일이 아닙니다.", "Este no es un archivo de copia válido de Tasks.");
        put("addwidget", "添加桌面小工具", "添加桌面小组件", "Add home-screen widget",
                "ホーム画面ウィジェットを追加", "홈 화면 위젯 추가", "Añadir widget a inicio");
        put("widgetmanual",
                "你的桌面啟動器不支援一鍵添加。請回到桌面，長按空白處，點「小工具」，找到 Tasks 後拖到桌面上。",
                "你的桌面启动器不支持一键添加。请回到桌面，长按空白处，点「小组件」，找到 Tasks 后拖到桌面上。",
                "Your launcher does not support one-tap pinning. Go to the home screen, long-press an empty area, tap Widgets, then find Tasks and drag it onto the home screen.",
                "お使いのランチャーはワンタップ追加に対応していません。ホーム画面の空きスペースを長押しし、「ウィジェット」から Tasks を選んで配置してください。",
                "사용 중인 런처는 원탭 추가를 지원하지 않습니다. 홈 화면의 빈 곳을 길게 누르고 위젯에서 Tasks를 찾아 홈 화면에 끌어다 놓으세요.",
                "Tu lanzador no admite añadir con un toque. Ve a la pantalla de inicio, mantén pulsado un espacio vacío, toca Widgets, busca Tasks y arrástralo a la pantalla de inicio.");
        put("widgetask",
                "點「添加」後，桌面會跳出系統確認畫面，確認後今日任務小工具就會加到桌面。\n\n如果點了之後沒有跳出系統畫面（部分手機的桌面會直接忽略這個請求，或需要先在系統設定允許 Tasks 創建桌面快捷方式），請手動添加：回到桌面，長按空白處，點「小工具」，找到 Tasks 後拖到桌面上。",
                "点「添加」后，桌面会跳出系统确认画面，确认后今日任务小组件就会加到桌面。\n\n如果点了之后没有跳出系统画面（部分手机的桌面会直接忽略这个请求，或需要先在系统设置允许 Tasks 创建桌面快捷方式），请手动添加：回到桌面，长按空白处，点「小组件」，找到 Tasks 后拖到桌面上。",
                "Tap Add and your launcher should show a system confirmation; confirm to put the today's-tasks widget on your home screen.\n\nIf no system screen appears (some launchers silently ignore this request, or need Tasks allowed to create home-screen shortcuts in system settings), add it manually: go to the home screen, long-press an empty area, tap Widgets, then find Tasks and drag it out.",
                "「追加」をタップすると、ランチャーの確認画面が表示されます。確認すると今日のタスクウィジェットがホーム画面に追加されます。\n\nシステム画面が出ない場合（一部のランチャーはこの要求を無視します。システム設定で Tasks のショートカット作成許可が必要な場合もあります）は、手動で追加してください：ホーム画面の空きスペースを長押しし、「ウィジェット」から Tasks を選んで配置します。",
                "추가를 누르면 런처의 시스템 확인 화면이 나타납니다. 확인하면 오늘 작업 위젯이 홈 화면에 추가됩니다.\n\n시스템 화면이 나타나지 않으면(일부 런처는 이 요청을 무시하거나, 시스템 설정에서 Tasks의 홈 화면 바로가기 생성을 허용해야 합니다) 수동으로 추가하세요: 홈 화면의 빈 곳을 길게 누르고 위젯에서 Tasks를 찾아 끌어다 놓으세요.",
                "Toca Añadir y tu lanzador debería mostrar una confirmación del sistema; confirma para poner el widget de tareas de hoy en tu pantalla de inicio.\n\nSi no aparece ninguna pantalla del sistema (algunos lanzadores ignoran esta solicitud, o necesitan que permitas a Tasks crear accesos directos en los ajustes del sistema), añádelo manualmente: ve a la pantalla de inicio, mantén pulsado un espacio vacío, toca Widgets, busca Tasks y arrástralo.");
        put("widgetadd", "添加", "添加", "Add", "追加", "추가", "Añadir");
        put("widgetrequested",
                "已向桌面發送添加請求；如果沒有跳出系統確認畫面，請長按桌面手動添加。",
                "已向桌面发送添加请求；如果没有跳出系统确认画面，请长按桌面手动添加。",
                "Add request sent to your launcher. If no system confirmation appears, long-press the home screen to add it manually.",
                "ランチャーに追加を要求しました。確認画面が出ない場合は、ホーム画面を長押しして手動で追加してください。",
                "런처에 추가 요청을 보냈습니다. 시스템 확인 화면이 나타나지 않으면 홈 화면을 길게 눌러 수동으로 추가하세요.",
                "Solicitud enviada a tu lanzador. Si no aparece la confirmación del sistema, mantén pulsada la pantalla de inicio para añadirlo manualmente.");
    }
    private String t(String key) {
        if (lang == 2) {
            String y = YUE.get(key);
            if (y != null) return y;
        }
        String[] v = STR.get(key);
        if (v == null) return key;
        int idx = lang < 2 ? lang : lang - 1; // STR has no Cantonese slot
        return v[idx];
    }
    private String[] cats() { return new String[]{t("cat0"), t("cat1"), t("cat2"), t("cat3"), t("cat4")}; }
    private String[] pris() { return new String[]{t("pri0"), t("pri1"), t("pri2")}; }
    private String[] reps() { return new String[]{t("rep0"), t("rep1"), t("rep2"), t("rep3")}; }

    // Cantonese (yue-HK), language index 2
    private static final Map<String, String> YUE = new HashMap<>();
    static {
        YUE.put("mytasks", "我嘅任務");
        YUE.put("search", "搜尋任務");
        YUE.put("calview", "日曆檢視（撳日期睇嗰日任務）");
        YUE.put("all", "全部");
        YUE.put("today", "今日");
        YUE.put("overdue", "已逾期");
        YUE.put("donefilter", "已完成");
        YUE.put("addhint", "新增任務…");
        YUE.put("add", "新增任務");
        YUE.put("pickdate", "揀日期");
        YUE.put("tasks", "任務");
        YUE.put("calendar", "日曆");
        YUE.put("settings", "設定");
        YUE.put("cat0", "個人");
        YUE.put("cat1", "工作");
        YUE.put("cat2", "購物");
        YUE.put("cat3", "學習");
        YUE.put("cat4", "其他");
        YUE.put("pri0", "低");
        YUE.put("pri1", "中");
        YUE.put("pri2", "高");
        YUE.put("category", "分類");
        YUE.put("repeat", "重複");
        YUE.put("priority", "優先級");
        YUE.put("rep0", "唔重複");
        YUE.put("rep1", "每日");
        YUE.put("rep2", "每週");
        YUE.put("rep3", "每月");
        YUE.put("empty", "呢度仲未有任務，加一件啦");
        YUE.put("statsfmt", "共 %d 件，已完成 %d 件");
        YUE.put("duefmt", "今日到期 %d 件 · 已逾期 %d 件");
        YUE.put("edit", "編輯任務");
        YUE.put("save", "儲存");
        YUE.put("cancel", "取消");
        YUE.put("delete", "刪除");
        YUE.put("deleteask", "確定刪除呢件任務？");
        YUE.put("addedcal", "已加入「%s」日曆，提早10分鐘通知");
        YUE.put("nocal", "搵唔到可以寫入嘅日曆，請檢查日曆權限");
        YUE.put("calfail", "加入日曆失敗");
        YUE.put("aiask", "AI 提問");
        YUE.put("stats", "統計");
        YUE.put("langopt", "語言 Language");
        YUE.put("darkopt", "深色模式切換");
        YUE.put("lightopt", "淺色模式切換");
        YUE.put("darkcur", "而家：深色");
        YUE.put("lightcur", "而家：淺色");
        YUE.put("keyopt", "AI API Key 設定");
        YUE.put("tutorial", "重新睇新手教學");
        YUE.put("about", "關於 Tasks");
        YUE.put("settingsub", "AI、統計、語言、主題風格、深色模式都喺呢度");
        YUE.put("darkon", "已開啟");
        YUE.put("darkoff", "已關閉");
        YUE.put("aboutbody", "開源離線待辦 App\n資料存手機本地\n支援日曆提醒同 AI 提問");
        YUE.put("version", "版本 v2.5.0");
        YUE.put("previewbadge", "預覽版");
        YUE.put("author", "作者：XIAO KE CHEN");
        YUE.put("contact", "聯絡作者");
        YUE.put("discordserver", "Discord 服務器");
        YUE.put("telegramgroup", "Telegram 交流群");
        YUE.put("privacy", "私隱政策");
        YUE.put("terms", "用戶協議");
        YUE.put("close", "關閉");
        YUE.put("agreehint", "撳「開始使用」即表示你同意用戶協議同私隱政策。");
        YUE.put("privacybody", "私隱政策\n\n最後更新：2026 年 12 月 17 日\n\n1. 資料儲存：任務同設定全部只存手機本地，唔會上傳去任何伺服器。\n2. 唔收集個人資料：唔使註冊，冇廣告同第三方追蹤。\n3. API Key 只存手機本地，唔會傳畀作者，請自己保管。\n4. 用 AI 提問嗰陣，你嘅問題會傳送去你揀嘅 AI 服務（DeepSeek／OpenAI／Gemini，冇填 Key 就用公共 API），點處理資料跟返嗰啲服務嘅私隱政策；唔好輸入密碼等敏感資料。\n5. 日曆同通知權限只用嚟加入日曆同到期提醒，可以隨時喺系統設定撤銷。\n6. 呢個 App 係開源軟件，可以睇原始碼確認資料點處理。\n7. 政策更新會跟新版本公布。\n\n有疑問請聯絡作者 XIAO KE CHEN。");
        YUE.put("termsbody", "用戶協議\n\n最後更新：2026 年 12 月 17 日\n\n1. Tasks 係 XIAO KE CHEN 開發嘅免費開源待辦 App。\n2. 你可以跟開源授權使用同分享原始碼，再發布請保留作者署名。\n3. 本 App 按「現狀」提供，唔附任何保證；資料遺失等損失作者唔承擔責任，重要資料請自己備份。\n4. 用自己 API Key 產生嘅費用同額度由你自己負責；公共 AI API 係第三方免費服務，唔保證可用性。\n5. 請合法使用，AI 回覆只供參考，唔構成專業建議。\n6. 第三方 AI 同日曆服務跟返佢哋自己嘅條款。\n7. 協議更新會跟新版本公布，繼續使用即視為同意。\n\n撳「開始使用」即表示同意本協議同私隱政策。");
        YUE.put("setlang", "設定你嘅語言");
        YUE.put("current", "（而家）");
        YUE.put("ok", "好");
        YUE.put("prev", "上一頁");
        YUE.put("next", "下一步");
        YUE.put("start", "開始使用");
        YUE.put("ob0t", "設定你嘅語言");
        YUE.put("ob0b", "揀介面語言，之後隨時可以喺設定入面切換。");
        YUE.put("obthemet", "揀主題風格");
        YUE.put("obthemeb", "揀一個鍾意嘅顏色，藍色、綠色都得，之後隨時可以喺設定入面切換。");
        YUE.put("ob1t", "第一步：新增任務");
        YUE.put("ob1b", "撳右下角 + 新增任務，輸入標題，再揀分類、優先級、重複同日期。撳任務可以編輯。");
        YUE.put("ob2t", "第二步：功能區");
        YUE.put("ob2b", "底部功能區：任務睇清單、日曆睇嗰日、設定入面有 AI 提問、統計、語言、主題風格同深色模式。");
        YUE.put("ob3t", "完成！");
        YUE.put("ob3b", "你學識喇。任務存手機本地，撳任務隔籬嘅日曆圖標可以加入系統日曆並提早通知。開始使用啦！");
        YUE.put("statstitle", "統計");
        YUE.put("statsbody", "總任務 %d 件\n已完成 %d 件（%d%%）\n今日到期 %d 件\n已逾期 %d 件");
        YUE.put("aihint", "問 AI，或者講「聽日9點開會」…");
        YUE.put("aicalcreated", "已經建立任務「%s」，到期 %s，已經加入本機日曆「%s」，會提醒你。");
        YUE.put("aicalcreatednocal", "已經建立任務「%s」，到期 %s，會提醒你。日曆仲未加入，可以撳任務隔籬嘅日曆圖標加入本機日曆。");
        YUE.put("aicalexists", "已經有呢件任務喇：「%s」，到期 %s，冇重複建立。");
        YUE.put("aicalneedtitle", "日期我明喇，但要做乜呢？例如講「聽日9點開會」。");
        YUE.put("send", "送出");
        YUE.put("thinking", "諗緊…");
        YUE.put("aifail", "AI 連唔上，請檢查網絡或 Key 設定。");
        YUE.put("clearhistory", "清空歷史記錄");
        YUE.put("clearhistoryask", "確定清除全部 AI 提問歷史記錄？清除咗冇得復原。");
        YUE.put("historycleared", "歷史記錄已清除");
        YUE.put("keytitle", "AI API Key（只存手機）");
        YUE.put("keyhint", "貼上 Key，留空用公共 API");
        YUE.put("keysaved", "Key 已儲存（只存手機）");
        YUE.put("created", "已建立任務：%s");
        YUE.put("none", "冇");
        YUE.put("duelabel", "到期");
        YUE.put("updateopt", "檢查更新");
        YUE.put("checking", "檢查緊更新…");
        YUE.put("uptodate", "已經係最新版本（%s）");
        YUE.put("updateavail", "有新版本 %s");
        YUE.put("updatebody", "而家版本 %s，可以更新到 %s。下載之後會跳出系統安裝畫面，請撳安裝。");
        YUE.put("downloadinstall", "下載並安裝");
        YUE.put("downloading", "下載緊更新…");
        YUE.put("updatefail", "檢查更新失敗，請檢查網絡再試。");
        YUE.put("noapk", "最新版本冇可以下載嘅 APK。");
        YUE.put("installperm", "需要允許 Tasks 安裝應用程式，先可以安裝更新。撳「好」去設定開啟，開咗返嚟會自動繼續安裝。");
        YUE.put("downloadprogress", "下載緊更新… %d%%");
        YUE.put("downloadfail", "下載更新失敗：%s");
        YUE.put("installfail", "開唔到安裝畫面：%s");
        YUE.put("changelog", "更新日誌");
        YUE.put("changelogbody", "v2.5.0\n• 全 App 液態玻璃：更透嘅玻璃面、邊緣折射高光同浮動膠囊底欄，深色模式一樣睇得清\n\nv2.4.0\n• 修復咗一啲已知問題\n\nv2.3.0\n• 開屏嚮導新增主題風格選擇，揀完即時套用\n• 設定新增「加桌面小工具」：先彈說明再一撳加到桌面，桌面冇跳出系統確認時有手動步驟\n• 「檢查更新」同「重新睇新手教學」搬入關於頁（設定 → 關於 Tasks），喺關於頁入面直接檢查，唔閃跳\n• 全 App 毛玻璃效果，深色模式一樣睇得清\n• AI 提問識解析日期：講「聽日9點開會」就會建立任務、提醒同加入本機日曆\n• 發布改用 release 打包，簽名沿用同一把鑰匙，可以直接覆蓋升級\n• 取消子任務功能\n\nv2.2.0\n• 全新 App 圖示：藍色清單勾勾，關於頁 logo 同步換新\n• 設定頁頂部改靜態新 logo；關於頁新增 GitHub 連結\n• AI 提問歷史記錄本地保存，重開還在，可清空\n• 揀語言平滑淡入淡出，唔再閃屏\n• 加入日曆優先本機／系統日曆，唔再預設 Google 帳戶日曆\n\nv2.1.0\n• 首頁刪除新增待辦區，改右下角 + 按鈕彈窗新增\n• 時鐘縮小；修復深色模式編輯彈窗變白、日曆檢視文字睇唔清\n• 所有彈窗統一圓角主題 UI\n• 刪除本地自然語言日期解析，新增任務改用揀日期同膠囊選擇；保留 AI 提問\n\nv2.0.0 正式版\n• 正式版發布，預覽時代結束\n• 新增粵語，七大語言，語言選項加國旗\n• 新增主題風格（奶油黃／藍／綠／紫／粉／青），設定入面切換\n• 首頁大字顯示星期、日期同時間，跟語言同主題\n• 關於頁 logo 放大；移除設定入面重複嘅 API Key 列\n• 修復語言按鈕文字對齊；修復貼頂部太近（NeKo 回報）\n\nv1.1.4 (build)\n• 最後一次預覽版\n• 關於頁新增 X、Discord、Telegram 聯絡連結\n• 圖標調大為中等尺寸\n\nv1.1.3\n• 所有圖標換成 morphicons 線條圖標\n\nv1.1.2\n• 修復下載閃退\n\nv1.1.1\n• 設定改底部菜單分頁，新增檢查更新\n\nv1.0.0\n• 首版發布");
        YUE.put("themeopt", "主題風格");
        YUE.put("theme0", "奶油黃");
        YUE.put("theme1", "藍色");
        YUE.put("theme2", "綠色");
        YUE.put("theme3", "紫色");
        YUE.put("theme4", "粉色");
        YUE.put("theme5", "青色");
        YUE.put("swipecomplete", "完成");
        YUE.put("swipeuncomplete", "取消完成");
        YUE.put("taskdeleted", "已刪除任務");
        YUE.put("exportbackup", "匯出備份");
        YUE.put("importbackup", "匯入備份");
        YUE.put("backupdetail", "JSON");
        YUE.put("exportdone", "備份已匯出");
        YUE.put("importask", "將會匯入 %d 件任務，並取代而家嘅 %d 件任務。確定要還原呢份備份嗎？");
        YUE.put("importdone", "已匯入 %d 件任務");
        YUE.put("backupfail", "備份處理失敗，請再試一次");
        YUE.put("importinvalid", "唔係有效嘅 Tasks 備份檔案");
        YUE.put("addwidget", "加桌面小工具");
        YUE.put("widgetmanual", "你嘅桌面啟動器唔支援一撳添加。返去桌面，長撳空白處，撳「小工具」，搵到 Tasks 之後拖去桌面。");
        YUE.put("widgetask", "撳「添加」之後，桌面會跳出系統確認畫面，確認之後今日任務小工具就會加到桌面。\n\n如果撳咗之後冇跳出系統畫面（有啲手機嘅桌面會直接忽略呢個請求，或者要先喺系統設定允許 Tasks 創建桌面捷徑），請手動添加：返去桌面，長撳空白處，撳「小工具」，搵到 Tasks 之後拖去桌面。");
        YUE.put("widgetadd", "添加");
        YUE.put("widgetrequested", "已經向桌面發送添加請求；如果冇跳出系統確認畫面，請長撳桌面手動添加。");
    }
    // ---------- theme ----------
    private int textC() { return dark ? 0xFFE8EAED : 0xFF202124; }
    private int mutedC() { return dark ? 0xFFB4BAC0 : 0xFF5F6368; }
    private int cardC() { return dark ? 0xFF2D2E30 : 0xFFFFFFFF; }
    // Theme styles: cream yellow / blue / green / purple / pink / teal.
    private static final int[] THEME_ACCENTS =
            {0xFFB7791F, 0xFF1A73E8, 0xFF188038, 0xFF7B1FA2, 0xFFC2185B, 0xFF00838F};
    private static final int[] THEME_SOFT_LIGHT =
            {0xFFFFF3C4, 0xFFD3E3FD, 0xFFCEEAD6, 0xFFE9D5FF, 0xFFFCE4EC, 0xFFCCECEF};
    private static final int[] THEME_SOFT_DARK =
            {0xFF4A3A12, 0xFF2C3E5A, 0xFF1E3A28, 0xFF3A2450, 0xFF4A1F33, 0xFF173F45};
    private static final int[] THEME_BG_LIGHT =
            {0xFFFFFBEB, 0xFFF8F9FA, 0xFFF4FAF5, 0xFFFAF5FF, 0xFFFFF5F8, 0xFFF2FAFB};
    private static final String[] THEME_DOTS = {"🟡", "🔵", "🟢", "🟣", "🩷", "🩵"};
    private int accent() { return THEME_ACCENTS[themeIdx]; }
    /** Accent for text/icons sitting on glass: in dark mode the raw
     *  accent is too dark against the grey bubble (selected tab label
     *  was nearly invisible), so lift it toward white. */
    private int accentOnGlass() {
        return dark ? mixColor(accent(), Color.WHITE, 0.55f) : accent();
    }
    private int accentSoft() { return dark ? THEME_SOFT_DARK[themeIdx] : THEME_SOFT_LIGHT[themeIdx]; }
    private int chipC() {
        return dark ? 0xFF3C4043 : mixColor(accentSoft(), Color.WHITE, 0.55f);
    }
    private int bgC() { return dark ? 0xFF202124 : THEME_BG_LIGHT[themeIdx]; }

    private GradientDrawable bg(int color, float radius) {
        // Liquid-glass accent surface: bright top-left sheen falling
        // into the colour, with a light rim, instead of a flat fill.
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{mixColor(color, Color.WHITE, 0.34f), color,
                        mixColor(color, Color.BLACK, 0.10f)});
        g.setCornerRadius(radius);
        g.setStroke(2, withAlpha(Color.WHITE, 0x59));
        return g;
    }

    // ---------- liquid glass ----------
    // Clearer translucent surfaces over a tinted gradient background
    // with soft colour blobs. Each surface is layered like real liquid
    // glass: a tinted body, a specular sheen across the top, a faint
    // accent refraction along the bottom edge, and a bright rim. This
    // is a layered-drawable fallback rather than real-time blur: it
    // cannot crash or lag on unknown phones, and text stays on
    // high-alpha surfaces for contrast in both light and dark mode.
    private int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }
    private int mixColor(int a, int b, float ratio) {
        float r = Math.max(0f, Math.min(1f, ratio));
        int red = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * r);
        int green = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * r);
        int blue = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * r);
        return Color.rgb(red, green, blue);
    }
    private Drawable glassBg(int base, float radius) {
        // Clearer than the old frosted glass, but still high alpha:
        // an earlier build used 0xCC/0xB8 (light) and text behind the
        // surface (swipe backgrounds, the page under a dialog) showed
        // straight through and overlapped the text on top. Stay
        // near-opaque so nothing behind is readable.
        return glassBg(base, radius, dark ? 0xEA : 0xE8, dark ? 0xDE : 0xDC);
    }
    private Drawable glassBg(int base, float radius,
                             int alphaTop, int alphaBottom) {
        int alphaMid = (alphaTop + alphaBottom) / 2;
        GradientDrawable body = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{
                        withAlpha(mixColor(base, Color.WHITE, dark ? 0.18f : 0.52f),
                                alphaTop),
                        withAlpha(mixColor(base, accentSoft(), 0.18f), alphaMid),
                        withAlpha(mixColor(base, accent(), 0.22f),
                                alphaBottom)});
        body.setCornerRadius(radius);
        // Bright rim: the edge highlight that sells the glass thickness.
        body.setStroke(5, withAlpha(
                dark ? Color.WHITE : mixColor(accent(), Color.WHITE, 0.45f),
                dark ? 0xB3 : 0xCC));
        return body;
    }
    private Drawable glassCard(float radius) { return glassBg(cardC(), radius); }
    private Drawable glassChip(float radius) { return glassBg(chipC(), radius); }
    /** Near-opaque glass for surfaces that sit over other text:
     *  dialogs, task rows (over the swipe backgrounds) and the
     *  bottom nav (over scrolling content). */
    private Drawable solidGlassCard(float radius) {
        return glassBg(cardC(), radius, 0xFF, 0xFF);
    }
    private GradientDrawable pageBgDrawable() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xFF1B1C1F,
                                mixColor(0xFF202124, accent(), 0.30f),
                                mixColor(0xFF202124, accent(), 0.12f)}
                     : new int[]{bgC(),
                                mixColor(bgC(), accentSoft(), 0.45f),
                                mixColor(bgC(), accent(), 0.08f)});
    }
    /** Soft accent blobs behind the main screen so glass surfaces have
     *  something to refract visually. Pure decoration, never clickable. */
    private void addGlassBlobs(FrameLayout parent) {
        int[][] specs = {
                // sizeDp, gravity, marginRightDp, marginTopDp, alpha
                {260, Gravity.TOP | Gravity.END, -90, -90, dark ? 0x59 : 0x47},
                {220, Gravity.BOTTOM | Gravity.START, -80, -60, dark ? 0x4D : 0x3D},
                {160, Gravity.CENTER_VERTICAL | Gravity.END, -70, 0, dark ? 0x42 : 0x33},
                {100, Gravity.BOTTOM | Gravity.END, -40, -30, dark ? 0x26 : 0x1A}};
        for (int[] spec : specs) {
            View blob = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            g.setColors(new int[]{withAlpha(accent(), spec[4]), withAlpha(accent(), 0)});
            g.setGradientRadius(dp(spec[0]) / 2f);
            blob.setBackground(g);
            blob.setClickable(false);
            blob.setFocusable(false);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    dp(spec[0]), dp(spec[0]));
            lp.gravity = spec[1];
            if ((spec[1] & Gravity.END) != 0) lp.rightMargin = dp(spec[2]);
            if ((spec[1] & Gravity.START) != 0) lp.leftMargin = dp(spec[2]);
            if ((spec[1] & Gravity.TOP) != 0) lp.topMargin = dp(spec[3]);
            if ((spec[1] & Gravity.BOTTOM) != 0) lp.bottomMargin = dp(spec[3]);
            parent.addView(blob, lp);
        }
    }
    private TextView tv(String s, float size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    /** Lucide/morphicons-style line icon, tinted. */
    private ImageView icon(int res, int size, int color) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        v.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        v.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return v;
    }
    private void compoundIcon(TextView v, int res, int color) {
        Drawable d = getDrawable(res);
        if (d == null) return;
        d = d.mutate();
        d.setTint(color);
        d.setBounds(0, 0, 68, 68);
        v.setCompoundDrawables(d, null, null, null);
        v.setCompoundDrawablePadding(24);
        if (v instanceof Button) {
            // Keep the icon off the edge and centre icon+text as one group.
            v.setGravity(Gravity.CENTER);
            if (v.getPaddingLeft() < 48) {
                v.setPadding(48, v.getPaddingTop(), 48, v.getPaddingBottom());
            }
            v.post(() -> {
                if (v.getWidth() <= 0) return;
                float textW = v.getPaint().measureText(
                        v.getText() == null ? "" : v.getText().toString());
                int groupW = 68 + 24 + (int) Math.ceil(textW);
                int pad = Math.max(48, (v.getWidth() - groupW) / 2);
                v.setPadding(pad, v.getPaddingTop(), pad, v.getPaddingBottom());
            });
        }
    }
    /** Morph-style spring pop for tab icons. */
    private void morphPop(View v) {
        v.setScaleX(0.6f); v.setScaleY(0.6f); v.setRotation(-18f);
        v.animate().scaleX(1.15f).scaleY(1.15f).rotation(6f).setDuration(180)
                .setInterpolator(new OvershootInterpolator(2.2f))
                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).rotation(0f)
                        .setDuration(160).setInterpolator(new OvershootInterpolator(1.6f)).start())
                .start();
    }
    /** Stronger entry: rise + fade + slight scale, spring settle. */
    private void animateIn(View v, long delay) {
        final boolean wasClickable = v.isClickable();
        v.setClickable(false);
        v.postDelayed(() -> v.setClickable(wasClickable), delay + 300);
        v.setAlpha(0.85f);
        v.setTranslationY(18f);
        v.setScaleX(0.99f);
        v.setScaleY(0.99f);
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(delay).setDuration(300)
                .setInterpolator(new OvershootInterpolator(1.15f)).start();
    }
    /** Press squash with spring release; does not consume the touch. */
    private void pressable(View v) {
        v.setOnTouchListener((view, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.95f).scaleY(0.95f)
                        .setDuration(110).start();
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                    || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(280)
                        .setInterpolator(new OvershootInterpolator(2f)).start();
            }
            return false;
        });
    }
    private LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }
    private LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, int l, int top, int r, int b) {
        p.setMargins(l, top, r, b);
        return p;
    }

    // ---------- unified rounded themed dialogs ----------
    // Every popup in the app (confirm / info / progress / pickers / date-time)
    // goes through these helpers so it matches showTaskDialog/showPickDialog:
    // rounded cardC() card, chipC() secondary buttons, accent() primary
    // button, textC()/mutedC() text. No white square system dialogs, and
    // dark mode never flashbangs.
    private interface DialogAction { void run(); }

    private LinearLayout dialogCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(solidGlassCard(56));
        card.setPadding(48, 44, 48, 40);
        return card;
    }

    private Dialog createStyledDialog(View content, float widthFraction,
                                      boolean cancelable) {
        Dialog dlg = new Dialog(this, dark
                ? R.style.TasksDialogDark : R.style.TasksDialogLight);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.addView(content);
        dlg.setContentView(sv);
        dlg.setCancelable(cancelable);
        dlg.setOnShowListener(d -> {
            content.setAlpha(0.4f);
            content.setTranslationY(40f);
            content.setScaleX(0.96f);
            content.setScaleY(0.96f);
            content.animate().alpha(1f).translationY(0f)
                    .scaleX(1f).scaleY(1f).setDuration(420)
                    .setInterpolator(new OvershootInterpolator(1.25f)).start();
        });
        dlg.setCanceledOnTouchOutside(cancelable);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setWindowAnimations(R.style.TasksDialogAnim);
            dlg.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            dlg.getWindow().setDimAmount(0.55f);
            int w = (int) (getResources().getDisplayMetrics().widthPixels
                    * widthFraction);
            dlg.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dlg;
    }


    /** Full-screen pages (About / changelog / legal / onboarding / AI):
     *  same dark/light split instead of always-light theme. */
    private Dialog fullPageDialog() {
        Dialog dlg = new Dialog(this, dark
                ? R.style.TasksFullPageDark : R.style.TasksFullPageLight);
        if (dlg.getWindow() != null) {
            // No enter/exit animation and background set before show(),
            // so the page never flashes the window default first.
            dlg.getWindow().setWindowAnimations(R.style.TasksPageAnim);
            dlg.getWindow().setBackgroundDrawable(pageBgDrawable());
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        return dlg;
    }

    private Button dialogButton(String text, boolean primary) {
        return dialogButton(text, primary, false);
    }

    private Button dialogButton(String text, boolean primary, boolean danger) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.WHITE : textC());
        b.setBackground(primary ? bg(danger ? 0xFFD93025 : accent(), 40) : glassChip(40));
        b.setPadding(40, 26, 40, 26);
        b.setMinimumHeight(112);
        pressable(b);
        return b;
    }

    /** Cancel (left, chip) + primary (right, accent/red) button row.
     *  Either text may be null. The dialog dismisses before the action. */
    private LinearLayout dialogButtonRow(final Dialog dlg, String negText,
                                         final DialogAction neg, String posText,
                                         final DialogAction pos, boolean danger) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        if (negText != null) {
            Button b = dialogButton(negText, false);
            b.setOnClickListener(v -> {
                dlg.dismiss();
                if (neg != null) neg.run();
            });
            row.addView(b, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1),
                    0, 0, posText != null ? 10 : 0, 0));
        }
        if (posText != null) {
            Button b = dialogButton(posText, true, danger);
            b.setOnClickListener(v -> {
                dlg.dismiss();
                if (pos != null) pos.run();
            });
            row.addView(b, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1),
                    negText != null ? 10 : 0, 0, 0, 0));
        }
        return row;
    }

    private TextView dialogTitle(String text) {
        TextView title = tv(text, 20, textC(), true);
        title.setGravity(Gravity.CENTER);
        return title;
    }

    /** Rounded themed replacement for system message/confirm boxes. */
    private void showMessageDialog(String title, String message, String posText,
                                   DialogAction pos, String negText,
                                   DialogAction neg, boolean danger) {
        LinearLayout card = dialogCard();
        if (title != null && !title.isEmpty()) {
            card.addView(dialogTitle(title), margins(
                    lp(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 24));
        }
        TextView body = tv(message == null ? "" : message, 16, textC(), false);
        body.setLineSpacing(0, 1.35f);
        card.addView(body);
        Dialog dlg = createStyledDialog(card, 0.88f, true);
        card.addView(dialogButtonRow(dlg, negText, neg, posText, pos, danger),
                margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 32, 0, 0));
        dlg.show();
    }

    private void showInfoDialog(String title, String message) {
        showMessageDialog(title, message, t("ok"), null, null, null, false);
    }

    private SharedPreferences prefs() { return getSharedPreferences("tasks", MODE_PRIVATE); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dark = prefs().getBoolean("dark", false);
        themeIdx = prefs().getInt("themeIdx", 1);
        if (themeIdx < 0 || themeIdx >= THEME_ACCENTS.length) themeIdx = 1;
        lang = prefs().getInt("langIdx", 1); // first use defaults to Simplified Chinese
        // v2.0.0 inserted Cantonese at index 2; shift older saved choices.
        if (!prefs().getBoolean("langV2", false)) {
            if (lang >= 2) lang++;
            prefs().edit().putInt("langIdx", lang).putBoolean("langV2", true).apply();
        }
        if (lang < 0 || lang > 6) lang = 1;
        load();
        build();
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{
                    "android.permission.POST_NOTIFICATIONS",
                    "android.permission.READ_CALENDAR",
                    "android.permission.WRITE_CALENDAR"}, 1);
        } else {
            requestPermissions(new String[]{
                    "android.permission.READ_CALENDAR",
                    "android.permission.WRITE_CALENDAR"}, 1);
        }
        if (!prefs().getBoolean("onboarded", false)) onboarding();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Back from the "install unknown apps" settings screen: continue installing.
        if (pendingUpdateApk != null && pendingUpdateApk.exists()
                && (Build.VERSION.SDK_INT < 26
                || getPackageManager().canRequestPackageInstalls())) {
            File apk = pendingUpdateApk;
            pendingUpdateApk = null;
            try { installApk(apk); } catch (Exception ignored) { }
        }
        TodayTasksWidget.updateAll(this);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_BACKUP) exportBackupTo(uri);
        else if (requestCode == REQ_IMPORT_BACKUP) importBackupFrom(uri);
    }

    // Edge-to-edge (Android 15+/17, targetSdk 35): keep content clear of the
    // status bar, navigation bar and display cutout. Feedback from NeKo
    // (Realme GT8 Pro, Android 17): UI sat too close to the top.
    private void applySystemInsets(View v) { applySystemInsets(v, 0, 0, 0, 0); }
    private void applySystemInsets(View v, int bl, int bt, int br, int bb) {
        v.setOnApplyWindowInsetsListener((view, insets) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                l = bars.left; t = bars.top; r = bars.right; b = bars.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft(); t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight(); b = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(bl + l, bt + t, br + r, bb + b);
            return insets;
        });
        v.requestApplyInsets();
    }

    // ---------- main UI (Google Tasks style) ----------
    private void build() {
        setContentView(buildRoot());
    }

    /** Silky tab switch: old page drifts out, new page glides in. */
    private void buildSilky(int dir) {
        final FrameLayout old = rootFrame;
        if (old == null || old.getParent() == null) { build(); return; }
        final FrameLayout next = buildRoot();
        final FrameLayout container = new FrameLayout(this);
        container.setBackground(pageBgDrawable());
        setContentView(container);
        container.addView(next, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (old.getParent() instanceof ViewGroup) {
            ((ViewGroup) old.getParent()).removeView(old);
        }
        container.addView(old, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        next.setAlpha(0.55f);
        next.setTranslationX(dir * 90f);
        next.animate().alpha(1f).translationX(0f).setDuration(420)
                .setInterpolator(new OvershootInterpolator(0.9f)).start();
        old.animate().alpha(0f).translationX(-dir * 70f).setDuration(340)
                .withEndAction(() -> {
                    if (old.getParent() instanceof ViewGroup) {
                        ((ViewGroup) old.getParent()).removeView(old);
                    }
                }).start();
    }

    /**
     * Smooth rebuild for language / theme / dark-mode switches: the old
     * screen stays opaque on top and fades out over the already-built new
     * screen, so the window background never shows through. (Previously
     * setLanguage rebuilt, then set the new screen alpha 0 and faded it
     * in over the light-theme window background: a white flash in dark
     * mode, a blink in light mode.)
     */
    private void rebuildWithCrossfade() {
        final FrameLayout old = rootFrame;
        if (old == null || old.getParent() == null) { build(); return; }
        final int gen = ++crossfadeGen;
        // Keep the scroll position so the fade does not jump to the top.
        int scrollY = 0;
        if (old.getChildCount() > 0 && old.getChildAt(0) instanceof ScrollView) {
            scrollY = ((ScrollView) old.getChildAt(0)).getScrollY();
        }
        old.animate().cancel();
        old.setAlpha(1f);
        final FrameLayout next = buildRoot(); // rootFrame now points to next
        next.setAlpha(1f);
        if (scrollY > 0 && next.getChildCount() > 0
                && next.getChildAt(0) instanceof ScrollView) {
            final ScrollView nextScroll = (ScrollView) next.getChildAt(0);
            final int y = scrollY;
            nextScroll.post(() -> nextScroll.scrollTo(0, y));
        }
        final FrameLayout container = new FrameLayout(this);
        container.setBackground(pageBgDrawable());
        // All synchronous on the UI thread: no frame is drawn between
        // detaching the old screen and re-adding it on top of the new one.
        setContentView(container);
        container.addView(next, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // After a previous crossfade, old is still a child of that
        // crossfade's container; addView would throw IllegalStateException
        // ("child already has a parent") and crash on the second switch.
        if (old.getParent() instanceof ViewGroup) {
            ((ViewGroup) old.getParent()).removeView(old);
        }
        container.addView(old, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // Transparent blocker on top: old-screen buttons must not take
        // taps (e.g. a double-tap reopening the picker) while fading.
        final View blocker = new View(this);
        blocker.setClickable(true);
        container.addView(blocker, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        old.animate().alpha(0f).setDuration(220)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (gen != crossfadeGen) return;
                    container.removeView(blocker);
                    container.removeView(old);
                    old.setAlpha(1f);
                }).start();
    }

    private FrameLayout buildRoot() {
        if (getWindow() != null) {
            getWindow().setBackgroundDrawable(
                    pageBgDrawable());
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            // Dark status-bar icons on the light glass (they were white
            // on near-white and unreadable); light icons in dark mode.
            getWindow().getDecorView().setSystemUiVisibility(dark ? 0
                    : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        rootFrame = new FrameLayout(this);
        rootFrame.setBackground(pageBgDrawable());
        addGlassBlobs(rootFrame);
        applySystemInsets(rootFrame);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(72, 40, 72, 280);
        scroll.addView(root);
        rootFrame.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (selectedTab == 1) {
            root.setPadding(72, 40, 72, 280);
            addSettingsContent(root);
            addBottomNav();
            return rootFrame;
        }

        // header
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv(t("mytasks"), 26, textC(), false);
        head.addView(title, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ImageView themeBtn = icon(dark ? R.drawable.ic_sun : R.drawable.ic_moon, 72, textC());
        themeBtn.setPadding(18, 18, 18, 18);
        themeBtn.setBackground(glassChip(999));
        themeBtn.setOnClickListener(v -> {
            dark = !dark;
            prefs().edit().putBoolean("dark", dark).apply();
            rebuildWithCrossfade();
        });
        pressable(themeBtn);
        head.addView(themeBtn);
        root.addView(head);

        // big clock: weekday + date + time, follows language and theme
        LinearLayout clockCard = new LinearLayout(this);
        clockCard.setOrientation(LinearLayout.VERTICAL);
        clockCard.setGravity(Gravity.CENTER_HORIZONTAL);
        clockCard.setBackground(glassCard(44));
        clockCard.setPadding(20, 18, 20, 18);
        final TextView clockDate = tv("", 15, mutedC(), true);
        clockDate.setGravity(Gravity.CENTER);
        final TextView clockTime = tv("", 36, accentOnGlass(), true);
        clockTime.setGravity(Gravity.CENTER);
        clockTime.setSingleLine(true);
        clockCard.addView(clockDate);
        clockCard.addView(clockTime);
        root.addView(clockCard, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 20, 0, 8));
        final Runnable tick = new Runnable() {
            @Override public void run() {
                if (!clockTime.isAttachedToWindow()) return;
                Date now = new Date();
                Locale loc = LANG_LOCALES[lang];
                String datePat = (lang == 3 || lang == 6)
                        ? "EEEE, d MMMM yyyy"
                        : (lang == 5 ? "yyyy년 M월 d일 EEEE" : "yyyy年M月d日 EEEE");
                clockDate.setText(new SimpleDateFormat(datePat, loc).format(now));
                clockTime.setText(new SimpleDateFormat("HH:mm:ss", loc).format(now));
                clockTime.postDelayed(this, 200);
            }
        };
        clockTime.post(tick);

        statsLine = tv("", 14, mutedC(), false);
        statsLine.setPadding(0, 12, 0, 4);
        root.addView(statsLine);

        // search
        EditText search = new EditText(this);
        search.setHint(t("search"));
        search.setTextColor(textC());
        search.setHintTextColor(mutedC());
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(112, 24, 32, 24);
        search.setText(query);
        search.setSelection(query.length());
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                refreshList();
            }
        });
        FrameLayout searchRow = new FrameLayout(this);
        searchRow.setBackground(glassChip(36));
        ImageView searchIcon = icon(R.drawable.ic_search, 60, mutedC());
        FrameLayout.LayoutParams searchIconLp =
                new FrameLayout.LayoutParams(60, 60);
        searchIconLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        searchIconLp.leftMargin = 32;
        searchRow.addView(searchIcon, searchIconLp);
        searchRow.addView(search, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(searchRow, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 16, 0, 8));

        // calendar view toggle
        TextView calBtn = tv(t("calview"), 15, textC(), true);
        calBtn.setBackground(glassChip( 40));
        calBtn.setPadding(36, 24, 36, 24);
        compoundIcon(calBtn, R.drawable.ic_calendar, textC());
        pressable(calBtn);
        root.addView(calBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 8, 0, 8));
        // CalendarView colours come from the theme (always light here), so
        // wrap it in a dark/light theme using textC()/mutedC() colours;
        // otherwise month/weekday/date text is unreadable in dark mode.
        CalendarView cal = new CalendarView(new ContextThemeWrapper(this,
                dark ? R.style.TasksCalendarDark : R.style.TasksCalendarLight));
        cal.setBackgroundColor(Color.TRANSPARENT);
        cal.setVisibility(View.GONE);
        cal.setOnDateChangeListener((view, year, month, day) -> {
            Calendar c = Calendar.getInstance();
            c.set(year, month, day, 0, 0, 0);
            long start = c.getTimeInMillis();
            long end = start + 86400000L;
            StringBuilder sb = new StringBuilder();
            for (Task task : tasks) {
                if (task.due >= start && task.due < end) {
                    sb.append(task.done ? "✓ " : "• ").append(task.title).append("\n");
                }
            }
            showInfoDialog(year + "/" + (month + 1) + "/" + day,
                    sb.length() == 0 ? t("empty") : sb.toString().trim());
        });
        root.addView(cal);
        calBtn.setOnClickListener(v ->
                cal.setVisibility(cal.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));

        // filter chips
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] filters = {{"all", t("all")}, {"today", t("today")},
                {"overdue", t("overdue")}, {"done", t("donefilter")},
                {"cat0", t("cat0")}, {"cat1", t("cat1")}, {"cat2", t("cat2")},
                {"cat3", t("cat3")}, {"cat4", t("cat4")}};
        for (String[] f : filters) {
            final String key = f[0];
            TextView chip = tv(f[1], 14, filter.equals(key) ? accentOnGlass() : textC(),
                    filter.equals(key));
            int chipIcon = "all".equals(key) ? R.drawable.ic_list
                    : "today".equals(key) ? R.drawable.ic_calendar
                    : "overdue".equals(key) ? R.drawable.ic_star
                    : "done".equals(key) ? R.drawable.ic_check : R.drawable.ic_grid;
            compoundIcon(chip, chipIcon, filter.equals(key) ? accentOnGlass() : textC());
            chip.setBackground(filter.equals(key)
                    ? glassBg(dark ? 0xFF55565A : Color.WHITE, 40, 0xE8, 0xD8)
                    : glassChip(40));
            chip.setPadding(36, 18, 36, 18);
            pressable(chip);
            chip.setOnClickListener(v -> { filter = key; build(); });
            chipRow.addView(chip, margins(lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 8, 16, 8));
        }
        hsv.addView(chipRow);
        root.addView(hsv);

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(listBox);

        if (animateHomeEntry) {
            animateHomeEntry = false;
            for (int i = 0; i < root.getChildCount(); i++) {
                animateIn(root.getChildAt(i), i * 30L);
            }
        }
        addBottomNav();
        addFab();

        refreshList();
        return rootFrame;
    }


    /** Floating + button (bottom-right, above the nav bar): opens add-task dialog. */
    private void addFab() {
        ImageView fab = icon(R.drawable.ic_plus, 84, accentOnGlass());
        fab.setBackground(glassBg(cardC(), 999, 0xFF, 0xFF));
        fab.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        fab.setPadding(42, 42, 42, 42);
        fab.setElevation(12f);
        fab.setClickable(true);
        fab.setFocusable(true);
        fab.setContentDescription(t("add"));
        pressable(fab);
        fab.setOnClickListener(v -> showTaskDialog(null));
        if (prevTab == 1 && selectedTab == 0) {
            fab.setScaleX(0.5f); fab.setScaleY(0.5f); fab.setAlpha(0f);
            fab.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setStartDelay(140).setDuration(380)
                    .setInterpolator(new OvershootInterpolator(1.8f)).start();
        }
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(168, 168);
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.setMargins(0, 0, 56, 272);
        rootFrame.addView(fab, fabLp);
    }

    private void editTask(final Task task) { showTaskDialog(task); }

    /**
     * Add (task == null) / edit task in a rounded themed card dialog, so the
     * background follows dark mode and theme instead of the white system
     * dialog (flashbang in dark theme).
     */
    private void showTaskDialog(final Task task) {
        final boolean isNew = task == null;
        LinearLayout box = dialogCard();

        TextView title = dialogTitle(isNew ? t("add") : t("edit"));
        box.addView(title, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 24));

        EditText titleIn = new EditText(this);
        if (isNew) titleIn.setHint(t("addhint"));
        else titleIn.setText(task.title);
        titleIn.setTextColor(textC());
        titleIn.setHintTextColor(mutedC());
        titleIn.setBackground(glassChip( 24));
        titleIn.setPadding(32, 28, 32, 28);
        box.addView(titleIn);

        Chooser catSp = catChooser(isNew ? 0 : task.cat);
        Chooser priSp = priChooser(isNew ? 1 : task.pri);
        Chooser repSp = repChooser(isNew ? 0 : task.repeat);
        box.addView(catSp.view, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 16, 0, 12));
        box.addView(priSp.view, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 12));
        box.addView(repSp.view, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 12));

        final long[] dueHolder = {isNew ? 0 : task.due};
        TextView dateBtn = tv(dueHolder[0] > 0 ? "" + fmt(dueHolder[0]) : t("pickdate"),
                15, textC(), false);
        dateBtn.setBackground(glassChip( 28));
        dateBtn.setPadding(36, 0, 36, 0);
        dateBtn.setMinimumHeight(112);
        dateBtn.setGravity(Gravity.CENTER_VERTICAL);
        compoundIcon(dateBtn, R.drawable.ic_calendar, textC());
        dateBtn.setOnClickListener(v -> pickDateTime(dueHolder[0], ms -> {
            dueHolder[0] = ms;
            dateBtn.setText("" + fmt(ms));
        }));
        box.addView(dateBtn);

        final Dialog dlg = createStyledDialog(box, 0.9f, true);
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel = dialogButton(t("cancel"), false);
        cancel.setOnClickListener(v -> dlg.dismiss());
        btnRow.addView(cancel, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 0, 0, 10, 0));
        Button ok = dialogButton(isNew ? t("add") : t("save"), true);
        if (isNew) compoundIcon(ok, R.drawable.ic_plus, Color.WHITE);
        ok.setOnClickListener(v -> {
            String text = titleIn.getText().toString().trim();
            if (text.isEmpty()) return;
            if (isNew) {
                // no natural-language parsing here (+ button): title as typed,
                // category/priority/repeat from choosers, date from picker
                Task nt = new Task(text, catSp.selected, priSp.selected,
                        dueHolder[0], false, repSp.selected);
                tasks.add(0, nt);
                save();
                scheduleReminder(nt);
            } else {
                task.title = text;
                task.cat = catSp.selected;
                task.pri = priSp.selected;
                task.repeat = repSp.selected;
                task.due = dueHolder[0];
                save();
                scheduleReminder(task);
            }
            dlg.dismiss();
            refreshList();
        });
        btnRow.addView(ok, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 10, 0, 0, 0));
        box.addView(btnRow, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 28, 0, 0));
        dlg.show();
    }

    private void addBottomNav() {
        // Floating liquid-glass capsule bar. The selected tab is a
        // liquid accent pill that slides across with a spring when the
        // tab changes; the icon morph-pops, the label pops, and a press
        // squashes the cell. The bar itself slides up once on entry.
        FrameLayout nav = new FrameLayout(this);
        nav.setBackground(glassBg(cardC(), 64,
                0xFF, 0xFF));
        nav.setPadding(14, 12, 14, 14);
        nav.setElevation(16f);
        nav.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(),
                        view.getHeight(), 64f);
            }
        });

        View indicator = new View(this);
        // Brighter inner bubble/lens over the selected tab, as in the
        // reference video; unselected tabs sit straight on the glass.
        indicator.setBackground(glassBg(
                dark ? 0xFF55565A : Color.WHITE, 999,
                0xFF, 0xFF));
        // No elevation here: elevation would lift the bubble above the
        // tab row and wash out the selected icon/label under it.
        indicator.setAlpha(0f);
        nav.addView(indicator, new FrameLayout.LayoutParams(0, 0));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        int[] tabIcons = {R.drawable.ic_check, R.drawable.ic_settings};
        String[] tabs = {t("tasks"), t("settings")};
        final ImageView[] tabIconViews = new ImageView[tabs.length];
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(8, 8, 8, 8);
            cell.setContentDescription(tabs[i]);
            cell.setFocusable(true);
            ImageView icon = icon(tabIcons[i], 60,
                    idx == selectedTab ? accentOnGlass() : textC());
            LinearLayout.LayoutParams iconLp = lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0);
            iconLp.gravity = Gravity.CENTER_HORIZONTAL;
            TextView label = tv(tabs[i], 12,
                    idx == selectedTab ? accentOnGlass() : textC(), true);
            label.setGravity(Gravity.CENTER);
            tabIconViews[i] = icon;
            cell.addView(icon, iconLp);
            cell.addView(label, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0));
            if (idx == selectedTab && prevTab != selectedTab) {
                icon.post(() -> morphPop(icon));
                label.setScaleX(0.8f); label.setScaleY(0.8f);
                label.animate().scaleX(1f).scaleY(1f).setDuration(340)
                        .setInterpolator(new OvershootInterpolator(2f))
                        .start();
            }
            row.addView(cell, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        final float[] downRawX = {0f};
        final boolean[] dragged = {false};
        nav.setOnTouchListener((v, e) -> {
            int cellW = (nav.getWidth() - 28) / 2;
            if (cellW <= 0) return true;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downRawX[0] = e.getRawX();
                dragged[0] = false;
                indicator.animate().scaleX(1.03f).scaleY(1.18f)
                        .setDuration(200)
                        .setInterpolator(new OvershootInterpolator(1.6f))
                        .start();
            } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (Math.abs(e.getRawX() - downRawX[0]) > 16) {
                    dragged[0] = true;
                    float target = Math.max(cellW * 0.14f, Math.min(cellW * 1.14f,
                            e.getX() - 14 - cellW * 0.36f));
                    // Direct follow: any chasing animation feels laggy.
                    indicator.animate().cancel();
                    indicator.setTranslationX(target);
                    indicator.setScaleX(1.03f);
                    indicator.setScaleY(1.18f);
                }
            } else if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                indicator.animate().scaleX(1f).scaleY(1f)
                        .translationX(selectedTab * cellW + cellW * 0.14f)
                        .setDuration(220).start();
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                indicator.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220)
                        .setInterpolator(new OvershootInterpolator(1.6f))
                        .start();
                int target;
                if (dragged[0]) {
                    target = indicator.getTranslationX() > cellW * 0.64f ? 1 : 0;
                } else {
                    target = e.getX() < v.getWidth() / 2f ? 0 : 1;
                    if (e.getY() < -60 || e.getY() > v.getHeight() + 60) {
                        target = selectedTab; // slid off the bar: cancel
                    }
                }
                if (target == selectedTab) {
                    if (tabIconViews[selectedTab] != null) {
                        morphPop(tabIconViews[selectedTab]);
                    }
                    indicator.animate().translationX(selectedTab * cellW + cellW * 0.14f)
                            .setDuration(320)
                            .setInterpolator(new OvershootInterpolator(1.35f))
                            .start();
                } else {
                    if (dragged[0]) {
                        prevTab = target; // lens already there
                        lensSettle = true;
                        lensFromX = indicator.getTranslationX();
                    } else {
                        prevTab = selectedTab; // slide across
                    }
                    if (target == 1) animateSettingsEntry = true;
                    if (target == 0) animateHomeEntry = true;
                    selectedTab = target;
                    if (target == 0) filter = "all";
                    // Rebuild after this touch finishes dispatching:
                    // replacing the hierarchy mid-touch on a tap
                    // flashed/crashed, while drags survived it.
                    indicator.animate().cancel();
                    final int dir = target == 1 ? 1 : -1;
                    v.post(() -> buildSilky(dir));
                }
            }
            return true;
        });
        nav.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        row.bringToFront();

        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        navLp.gravity = Gravity.BOTTOM;
        navLp.setMargins(64, 0, 64, 48);
        rootFrame.addView(nav, navLp);

        if (!navShownOnce) {
            navShownOnce = true;
            nav.setTranslationY(90f);
            nav.setAlpha(0f);
            nav.animate().translationY(0f).alpha(1f).setDuration(460)
                    .setInterpolator(new OvershootInterpolator(1.1f))
                    .start();
        }
        nav.post(() -> {
            int cellW = (nav.getWidth() - 28) / 2;
            if (cellW <= 0) {
                lensSettle = false;
                lensFromX = -1f;
                prevTab = selectedTab;
                return;
            }
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                    Math.max(0, (int) (cellW * 0.72f)), Math.max(0, nav.getHeight() - 40));
            ilp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            indicator.setLayoutParams(ilp);
            float from = prevTab * cellW + cellW * 0.14f;
            float to = selectedTab * cellW + cellW * 0.14f;
            indicator.setTranslationX(from);
            indicator.setAlpha(1f);
            if (lensSettle) {
                lensSettle = false;
                indicator.setTranslationX(lensFromX >= 0 ? lensFromX : to);
                lensFromX = -1f;
                indicator.setScaleX(1.04f);
                indicator.setScaleY(1.22f);
                indicator.animate().translationX(to).scaleX(1f).scaleY(1f)
                        .setDuration(380)
                        .setInterpolator(new OvershootInterpolator(1.5f))
                        .start();
            } else if (from != to) {
                indicator.setTranslationX(from);
                // Liquid slide: spring overshoot, slight vertical squash
                // mid-flight so the pill feels like it stretches.
                indicator.setScaleY(0.92f);
                indicator.animate().translationX(to).scaleY(1f)
                        .setDuration(480)
                        .setInterpolator(new OvershootInterpolator(1.35f))
                        .start();
            }
            prevTab = selectedTab;
        });
    }

    /** Custom pill chooser: tap opens a rounded themed card, no system spinner popup. */
    private class Chooser {
        final LinearLayout view;
        final TextView label;
        final ImageView leadIcon;
        final String title;
        final String[] items;
        final int[] icons;
        int selected;
        Runnable onSelected;
        boolean brandIcons = false; // official logos: never tint

        Chooser(String title, String[] items, int[] icons, int initial) {
            this.title = title;
            this.items = items;
            this.icons = icons;
            this.selected = Math.max(0, Math.min(initial, items.length - 1));
            view = new LinearLayout(MainActivity.this);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setGravity(Gravity.CENTER);
            view.setBackground(glassChip( 28));
            view.setPadding(18, 0, 18, 0);
            view.setMinimumHeight(112);
            view.setClickable(true);
            view.setFocusable(true);
            leadIcon = icon(icons[selected], 48, accentOnGlass());
            label = tv(items[selected], 14, textC(), true);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            ImageView chev = icon(R.drawable.ic_chevron_down, 40, mutedC());
            LinearLayout.LayoutParams iconLp = lp(48, 48, 0);
            iconLp.gravity = Gravity.CENTER_VERTICAL;
            view.addView(leadIcon, iconLp);
            LinearLayout.LayoutParams labelLp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            labelLp.gravity = Gravity.CENTER_VERTICAL;
            view.addView(label, margins(labelLp, 8, 0, 8, 0));
            LinearLayout.LayoutParams chevLp = lp(40, 40, 0);
            chevLp.gravity = Gravity.CENTER_VERTICAL;
            view.addView(chev, chevLp);
            view.setOnClickListener(v -> showChooser(this));
        }

        void setSelected(int idx) {
            selected = idx;
            label.setText(items[idx]);
            leadIcon.setImageResource(icons[idx]);
            if (brandIcons) leadIcon.clearColorFilter();
            else leadIcon.setColorFilter(accentOnGlass(), PorterDuff.Mode.SRC_IN);
            morphPop(leadIcon);
            if (onSelected != null) onSelected.run();
        }
    }

    private Chooser chooser(String title, String[] items, int[] icons, int initial) {
        return new Chooser(title, items, icons, initial);
    }

    private Chooser catChooser(int initial) {
        return chooser(t("category"), cats(), new int[]{R.drawable.ic_user,
                R.drawable.ic_briefcase, R.drawable.ic_cart, R.drawable.ic_book,
                R.drawable.ic_tag}, initial);
    }

    private Chooser priChooser(int initial) {
        return chooser(t("priority"), pris(), new int[]{R.drawable.ic_flag, R.drawable.ic_star, R.drawable.ic_sparkle}, initial);
    }

    private Chooser repChooser(int initial) {
        return chooser(t("repeat"), reps(), new int[]{R.drawable.ic_ban,
                R.drawable.ic_repeat, R.drawable.ic_calendar, R.drawable.ic_calendar_plus}, initial);
    }

    private void showChooser(final Chooser ch) {
        LinearLayout card = dialogCard();
        card.setPadding(40, 40, 40, 32);
        final Dialog dlg = createStyledDialog(card, 0.86f, true);
        TextView title = dialogTitle(ch.title);
        title.setTextSize(19);
        card.addView(title, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 24));
        for (int i = 0; i < ch.items.length; i++) {
            final int idx = i;
            boolean sel = idx == ch.selected;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(sel ? glassBg(accentSoft(), 32) : glassChip(32));
            row.setPadding(28, 24, 28, 24);
            row.setClickable(true);
            row.setFocusable(true);
            // icon in a soft themed circle
            FrameLayout badge = new FrameLayout(this);
            badge.setBackground(ch.brandIcons ? glassBg(Color.WHITE, 999, 0xFF, 0xFF)
                    : sel ? bg(accent(), 999) : glassChip(999));
            ImageView ic = icon(ch.icons[idx], 56, sel ? Color.WHITE : accentOnGlass());
            if (ch.brandIcons) ic.clearColorFilter();
            FrameLayout.LayoutParams icLp = new FrameLayout.LayoutParams(56, 56);
            icLp.gravity = Gravity.CENTER;
            badge.addView(ic, icLp);
            row.addView(badge, lp(88, 88, 0));
            TextView name = tv(ch.items[idx], 16, sel ? accentOnGlass() : textC(), sel);
            row.addView(name, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 24, 0, 0, 0));
            if (sel) row.addView(icon(R.drawable.ic_check, 60, accentOnGlass()));
            animateIn(row, idx * 60L);
            row.setOnClickListener(v -> {
                ch.setSelected(idx);
                dlg.dismiss();
            });
            card.addView(row, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 14));
        }
        dlg.show();
    }

    private String fmt(long ms) {
        return new SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(new Date(ms));
    }

    private interface DateCallback { void onPicked(long ms); }

    /**
     * Rounded themed date + time picker in the app UI style (custom month
     * grid with accent selection circle + time steppers), replacing the
     * system date/time pickers. initialMs <= 0 starts at
     * today 09:00, matching the old default.
     */
    private void pickDateTime(long initialMs, final DateCallback cb) {
        final Calendar sel = Calendar.getInstance();
        if (initialMs > 0) sel.setTimeInMillis(initialMs);
        else {
            sel.set(Calendar.HOUR_OF_DAY, 9);
            sel.set(Calendar.MINUTE, 0);
        }
        sel.set(Calendar.SECOND, 0);
        sel.set(Calendar.MILLISECOND, 0);
        final Calendar visible = (Calendar) sel.clone();
        visible.set(Calendar.DAY_OF_MONTH, 1);
        final int[] hour = {sel.get(Calendar.HOUR_OF_DAY)};
        final int[] minute = {sel.get(Calendar.MINUTE)};

        LinearLayout card = dialogCard();
        card.setPadding(40, 40, 40, 32);
        card.addView(dialogTitle(t("pickdate")), margins(
                lp(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 20));

        // month header: prev / label / next
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView prevBtn = icon(R.drawable.ic_chevron_left, 56, textC());
        prevBtn.setBackground(glassChip( 999));
        prevBtn.setPadding(16, 16, 16, 16);
        prevBtn.setClickable(true);
        prevBtn.setFocusable(true);
        final TextView monthLabel = tv("", 18, textC(), true);
        monthLabel.setGravity(Gravity.CENTER);
        ImageView nextBtn = icon(R.drawable.ic_chevron_right, 56, textC());
        nextBtn.setBackground(glassChip( 999));
        nextBtn.setPadding(16, 16, 16, 16);
        nextBtn.setClickable(true);
        nextBtn.setFocusable(true);
        head.addView(prevBtn, lp(88, 88, 0));
        head.addView(monthLabel, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(nextBtn, lp(88, 88, 0));
        card.addView(head, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 12));

        final LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        card.addView(grid);

        final String[][] weekdays = {
                {"日", "一", "二", "三", "四", "五", "六"},
                {"日", "一", "二", "三", "四", "五", "六"},
                {"日", "一", "二", "三", "四", "五", "六"},
                {"Su", "Mo", "Tu", "We", "Th", "Fr", "Sa"},
                {"日", "月", "火", "水", "木", "金", "土"},
                {"일", "월", "화", "수", "목", "금", "토"},
                {"Do", "Lu", "Ma", "Mi", "Ju", "Vi", "Sá"}};
        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            String pat = (lang == 3 || lang == 6) ? "MMMM yyyy"
                    : (lang == 5 ? "yyyy년 M월" : "yyyy年M月");
            monthLabel.setText(new SimpleDateFormat(pat, LANG_LOCALES[lang])
                    .format(visible.getTime()));
            grid.removeAllViews();
            LinearLayout weekRow = new LinearLayout(this);
            weekRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < 7; i++) {
                TextView wd = tv(weekdays[lang][i], 13, mutedC(), true);
                wd.setGravity(Gravity.CENTER);
                wd.setPadding(0, 8, 0, 8);
                weekRow.addView(wd, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
            grid.addView(weekRow);
            Calendar today = Calendar.getInstance();
            int blanks = visible.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY;
            int days = visible.getActualMaximum(Calendar.DAY_OF_MONTH);
            int cells = ((blanks + days + 6) / 7) * 7;
            for (int r = 0; r < cells / 7; r++) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int col = 0; col < 7; col++) {
                    int day = r * 7 + col - blanks + 1;
                    TextView cell = tv("", 16, textC(), false);
                    cell.setGravity(Gravity.CENTER);
                    if (day >= 1 && day <= days) {
                        cell.setText(String.valueOf(day));
                        boolean isSel = sel.get(Calendar.YEAR) == visible.get(Calendar.YEAR)
                                && sel.get(Calendar.MONTH) == visible.get(Calendar.MONTH)
                                && sel.get(Calendar.DAY_OF_MONTH) == day;
                        boolean isToday = today.get(Calendar.YEAR) == visible.get(Calendar.YEAR)
                                && today.get(Calendar.MONTH) == visible.get(Calendar.MONTH)
                                && today.get(Calendar.DAY_OF_MONTH) == day;
                        if (isSel) {
                            cell.setBackground(bg(accent(), 999));
                            cell.setTextColor(Color.WHITE);
                            cell.setTypeface(Typeface.DEFAULT_BOLD);
                        } else if (isToday) {
                            cell.setBackground(glassBg(accentSoft(), 999));
                            cell.setTextColor(accentOnGlass());
                            cell.setTypeface(Typeface.DEFAULT_BOLD);
                        }
                        final int pickedDay = day;
                        cell.setClickable(true);
                        cell.setFocusable(true);
                        cell.setOnClickListener(v -> {
                            sel.set(visible.get(Calendar.YEAR),
                                    visible.get(Calendar.MONTH), pickedDay);
                            renderRef[0].run();
                        });
                    }
                    row.addView(cell, lp(0, 92, 1));
                }
                grid.addView(row);
            }
        };
        prevBtn.setOnClickListener(v -> {
            visible.add(Calendar.MONTH, -1);
            renderRef[0].run();
        });
        nextBtn.setOnClickListener(v -> {
            visible.add(Calendar.MONTH, 1);
            renderRef[0].run();
        });
        renderRef[0].run();

        // time steppers: [-] HH [+] : [-] mm [+]
        final TextView timeLabel = tv("", 28, accentOnGlass(), true);
        timeLabel.setGravity(Gravity.CENTER);
        final Runnable updateTime = () -> timeLabel.setText(
                String.format(Locale.ROOT, "%02d:%02d", hour[0], minute[0]));
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        Button hourMinus = dialogButton("−", false);
        Button hourPlus = dialogButton("+", false);
        Button minMinus = dialogButton("−", false);
        Button minPlus = dialogButton("+", false);
        for (Button b : new Button[]{hourMinus, hourPlus, minMinus, minPlus}) {
            b.setPadding(0, 12, 0, 12);
            b.setMinimumHeight(88);
            b.setTextSize(18);
        }
        hourMinus.setOnClickListener(v -> {
            hour[0] = (hour[0] + 23) % 24; updateTime.run();
        });
        hourPlus.setOnClickListener(v -> {
            hour[0] = (hour[0] + 1) % 24; updateTime.run();
        });
        minMinus.setOnClickListener(v -> {
            minute[0] = (minute[0] + 55) % 60; updateTime.run();
        });
        minPlus.setOnClickListener(v -> {
            minute[0] = (minute[0] + 5) % 60; updateTime.run();
        });
        timeRow.addView(hourMinus, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        timeRow.addView(hourPlus, margins(
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 10, 0, 10, 0));
        timeRow.addView(timeLabel, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2));
        timeRow.addView(minMinus, margins(
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 10, 0, 10, 0));
        timeRow.addView(minPlus, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(timeRow, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 20, 0, 0));
        updateTime.run();

        // quick time chips
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setGravity(Gravity.CENTER);
        for (final int qh : new int[]{9, 12, 18, 21}) {
            TextView chip = tv(String.format(Locale.ROOT, "%02d:00", qh),
                    14, textC(), true);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(glassChip( 999));
            chip.setPadding(28, 16, 28, 16);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> {
                hour[0] = qh; minute[0] = 0; updateTime.run();
            });
            chipRow.addView(chip, margins(
                    lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 0), 6, 0, 6, 0));
        }
        card.addView(chipRow, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 18, 0, 0));

        Dialog dlg = createStyledDialog(card, 0.92f, true);
        card.addView(dialogButtonRow(dlg, t("cancel"), null, t("save"), () -> {
            Calendar c = (Calendar) sel.clone();
            c.set(Calendar.HOUR_OF_DAY, hour[0]);
            c.set(Calendar.MINUTE, minute[0]);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            cb.onPicked(c.getTimeInMillis());
        }, false), margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 28, 0, 0));
        dlg.show();
    }

    private void refreshList() {
        if (listBox == null) return;
        listBox.removeAllViews();
        long todayStart = startOfToday();
        int done = 0, dueToday = 0, overdue = 0;
        for (Task task : tasks) {
            if (task.done) done++;
            else if (task.due >= todayStart && task.due < todayStart + 86400000L) dueToday++;
            else if (task.due > 0 && task.due < todayStart) overdue++;
        }
        if (statsLine != null) {
            statsLine.setText(String.format(t("statsfmt"), tasks.size(), done)
                    + "\n" + String.format(t("duefmt"), dueToday, overdue));
        }
        boolean any = false;
        for (Task task : tasks) {
            if (!matches(task, todayStart)) continue;
            any = true;
            listBox.addView(taskRow(task));
        }
        if (!any) {
            TextView empty = tv(t("empty"), 15, mutedC(), false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, 64, 0, 64);
            listBox.addView(empty);
        }
    }

    private long startOfToday() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private boolean matches(Task task, long todayStart) {
        if (!query.isEmpty()
                && !task.title.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))) {
            return false;
        }
        switch (filter) {
            case "today":
                return !task.done && task.due >= todayStart && task.due < todayStart + 86400000L;
            case "overdue":
                return !task.done && task.due > 0 && task.due < todayStart;
            case "done":
                return task.done;
            case "cat0": case "cat1": case "cat2": case "cat3": case "cat4":
                return task.cat == Integer.parseInt(filter.substring(3));
            default:
                return true;
        }
    }

    private View taskRow(final Task task) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setBackground(solidGlassCard(32));
        item.setPadding(32, 28, 32, 28);

        CheckBox cb = new CheckBox(this);
        cb.setButtonTintList(ColorStateList.valueOf(
                dark ? 0xFFE8EAED : accent()));
        cb.setChecked(task.done);
        cb.setOnCheckedChangeListener((button, checked) -> setTaskDone(task, checked));
        item.addView(cb);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        TextView title = tv(task.title, 17, textC(), false);
        if (task.done) {
            title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            title.setTextColor(mutedC());
        }
        mid.addView(title);
        String meta = (task.pri == 2 ? "" : "") + cats()[task.cat]
                + " · " + t("priority") + pris()[task.pri]
                + (task.repeat > 0 ? " · " + reps()[task.repeat] : "")
                + (task.due > 0 ? " · " + t("duelabel") + " " + fmt(task.due) : "");
        mid.addView(tv(meta, 13, mutedC(), false));
        mid.setOnClickListener(v -> editTask(task));
        item.addView(mid, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        ImageView calBtn = icon(R.drawable.ic_calendar_plus, 76, textC());
        calBtn.setPadding(16, 16, 16, 16);
        calBtn.setOnClickListener(v -> addToCalendar(task));
        item.addView(calBtn);

        ImageView delBtn = icon(R.drawable.ic_trash, 72, mutedC());
        delBtn.setPadding(16, 16, 16, 16);
        delBtn.setOnClickListener(v -> showMessageDialog(t("delete"),
                t("deleteask") + "\n" + task.title, t("delete"), () -> {
                    tasks.remove(task);
                    save();
                    refreshList();
                }, t("cancel"), null, true));
        item.addView(delBtn);

        return wrapSwipeRow(task, item);
    }

    /** Shared complete/uncomplete logic for the checkbox and right-swipe. */
    private void setTaskDone(Task task, boolean checked) {
        if (task.done == checked) { refreshList(); return; }
        task.done = checked;
        if (checked && task.repeat > 0 && task.due > 0) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(task.due);
            if (task.repeat == 1) c.add(Calendar.DAY_OF_YEAR, 1);
            else if (task.repeat == 2) c.add(Calendar.WEEK_OF_YEAR, 1);
            else c.add(Calendar.MONTH, 1);
            Task next = new Task(task.title, task.cat, task.pri,
                    c.getTimeInMillis(), false, task.repeat);
            tasks.add(0, next);
            scheduleReminder(next);
        }
        save();
        refreshList();
    }

    /**
     * Swipe actions: right = complete / undo complete (green revealed on
     * the left), left = delete (red revealed on the right). The row only
     * intercepts clearly horizontal drags, so vertical scrolling, the
     * checkbox, edit tap and icon buttons keep working as before.
     */
    private View wrapSwipeRow(final Task task, View item) {
        final SwipeRow row = new SwipeRow(task);
        TextView doneBg = tv((task.done ? "↩ " : "✓ ")
                        + t(task.done ? "swipeuncomplete" : "swipecomplete"),
                16, Color.WHITE, true);
        doneBg.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        doneBg.setPadding(48, 0, 48, 0);
        doneBg.setBackground(bg(0xFF188038, 32));
        // Hidden until a right-swipe actually reveals it: with a
        // translucent row the "Done" label showed through the card
        // and overlapped the task title/checkbox at rest.
        doneBg.setVisibility(View.GONE);
        row.addView(doneBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        TextView deleteBg = tv(t("delete") + "  🗑", 16, Color.WHITE, true);
        deleteBg.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        deleteBg.setPadding(48, 0, 48, 0);
        deleteBg.setBackground(bg(0xFFD93025, 32));
        row.addView(deleteBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        deleteBg.setVisibility(View.GONE);
        row.doneBg = doneBg;
        row.deleteBg = deleteBg;
        row.addView(item, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        row.foreground = item;
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0);
        p.setMargins(0, 0, 0, 16);
        row.setLayoutParams(p);
        return row;
    }

    private class SwipeRow extends FrameLayout {
        final Task task;
        View foreground, doneBg, deleteBg;
        float downX, downY;
        boolean swiping, decided;
        final int touchSlop;

        SwipeRow(Task task) {
            super(MainActivity.this);
            this.task = task;
            touchSlop = ViewConfiguration.get(MainActivity.this)
                    .getScaledTouchSlop();
            setClickable(true); // receive drags starting on card padding
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    swiping = false;
                    decided = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!decided) {
                        float dx = e.getX() - downX;
                        float dy = e.getY() - downY;
                        if (Math.abs(dx) > touchSlop
                                && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                            swiping = true;
                            decided = true;
                            if (getParent() != null) {
                                getParent().requestDisallowInterceptTouchEvent(true);
                            }
                            return true;
                        } else if (Math.abs(dy) > touchSlop
                                && Math.abs(dy) >= Math.abs(dx)) {
                            decided = true; // vertical: let the page scroll
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    swiping = false;
                    decided = false;
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!swiping || foreground == null) return super.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getX() - downX;
                    // Slight resistance past the trigger point.
                    float limit = getWidth() * 0.85f;
                    if (dx > limit) dx = limit + (dx - limit) * 0.25f;
                    if (dx < -limit) dx = -limit + (dx + limit) * 0.25f;
                    if (doneBg != null) {
                        doneBg.setVisibility(dx > 0 ? View.VISIBLE : View.GONE);
                    }
                    if (deleteBg != null) {
                        deleteBg.setVisibility(dx < 0 ? View.VISIBLE : View.GONE);
                    }
                    foreground.setTranslationX(dx);
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    float dx = e.getX() - downX;
                    float threshold = Math.max(220f, getWidth() * 0.32f);
                    swiping = false;
                    decided = false;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    if (dx >= threshold) {
                        foreground.animate().translationX(getWidth())
                                .setDuration(160)
                                .withEndAction(() -> setTaskDone(task, !task.done))
                                .start();
                    } else if (dx <= -threshold) {
                        foreground.animate().translationX(-getWidth())
                                .setDuration(160)
                                .withEndAction(() -> {
                                    tasks.remove(task);
                                    save();
                                    refreshList();
                                    Toast.makeText(MainActivity.this,
                                            t("taskdeleted"),
                                            Toast.LENGTH_SHORT).show();
                                })
                                .start();
                    } else {
                        foreground.animate().translationX(0f)
                                .setDuration(160)
                                .withEndAction(() -> {
                                    if (doneBg != null) doneBg.setVisibility(View.GONE);
                                    if (deleteBg != null) deleteBg.setVisibility(View.GONE);
                                }).start();
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    swiping = false;
                    decided = false;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    foreground.animate().translationX(0f)
                            .setDuration(160)
                            .withEndAction(() -> {
                                if (doneBg != null) doneBg.setVisibility(View.GONE);
                                if (deleteBg != null) deleteBg.setVisibility(View.GONE);
                            }).start();
                    return true;
            }
            return true;
        }
    }

    private boolean containsAny(String s, String... keys) {
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }


    // ---------- JSON backup export / import (Storage Access Framework) ----------
    // Backup contains tasks only: API keys and AI history are never exported.
    private void startExportBackup() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        String name = "tasks-backup-" + new SimpleDateFormat(
                "yyyyMMdd-HHmm", Locale.ROOT).format(new Date()) + ".json";
        intent.putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(intent, REQ_EXPORT_BACKUP);
        } catch (Exception e) {
            Toast.makeText(this, t("backupfail"), Toast.LENGTH_LONG).show();
        }
    }

    private void startImportBackup() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/json", "text/plain", "application/octet-stream"});
        try {
            startActivityForResult(intent, REQ_IMPORT_BACKUP);
        } catch (Exception e) {
            Toast.makeText(this, t("backupfail"), Toast.LENGTH_LONG).show();
        }
    }

    private String backupJson() throws Exception {
        org.json.JSONObject root = new org.json.JSONObject();
        root.put("app", "Tasks");
        root.put("package", "online.xkcblog.app");
        root.put("backupVersion", 1);
        root.put("appVersion", currentVersionName());
        root.put("exportedAt", System.currentTimeMillis());
        org.json.JSONArray arr = new org.json.JSONArray();
        for (Task task : tasks) {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("title", task.title);
            o.put("category", task.cat);
            o.put("priority", task.pri);
            o.put("due", task.due);
            o.put("done", task.done);
            o.put("repeat", task.repeat);
            arr.put(o);
        }
        root.put("tasks", arr);
        return root.toString(2);
    }

    private void exportBackupTo(Uri uri) {
        OutputStream out = null;
        try {
            try {
                out = getContentResolver().openOutputStream(uri, "wt");
            } catch (Exception ignored) {
                out = getContentResolver().openOutputStream(uri);
            }
            if (out == null) throw new java.io.IOException("no output stream");
            out.write(backupJson().getBytes(StandardCharsets.UTF_8));
            out.flush();
            Toast.makeText(this, t("exportdone"), Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, t("backupfail"), Toast.LENGTH_LONG).show();
        } finally {
            if (out != null) {
                try { out.close(); } catch (Exception ignored) { }
            }
        }
    }

    private void importBackupFrom(Uri uri) {
        InputStream in = null;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in == null) throw new java.io.IOException("no input stream");
            StringBuilder sb = new StringBuilder();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > 10 * 1024 * 1024) {
                    throw new IllegalArgumentException("backup too large");
                }
            }
            final ArrayList<Task> imported = parseBackupJson(sb.toString());
            if (imported == null) {
                Toast.makeText(this, t("importinvalid"), Toast.LENGTH_LONG).show();
                return;
            }
            showMessageDialog(t("importbackup"),
                    String.format(t("importask"), imported.size(), tasks.size()),
                    t("importbackup"), () -> {
                        tasks.clear();
                        tasks.addAll(imported);
                        save(); // also refreshes the widget
                        for (Task task : tasks) scheduleReminder(task);
                        build();
                        Toast.makeText(this,
                                String.format(t("importdone"), imported.size()),
                                Toast.LENGTH_LONG).show();
                    }, t("cancel"), null, false);
        } catch (Exception e) {
            Toast.makeText(this, t("importinvalid"), Toast.LENGTH_LONG).show();
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) { }
            }
        }
    }

    /** Accepts the exported object form and a bare task array. Null = invalid. */
    private ArrayList<Task> parseBackupJson(String text) {
        try {
            String trimmed = text == null ? "" : text.trim();
            org.json.JSONArray arr;
            if (trimmed.startsWith("[")) {
                arr = new org.json.JSONArray(trimmed);
            } else {
                org.json.JSONObject root = new org.json.JSONObject(trimmed);
                arr = root.optJSONArray("tasks");
                if (arr == null) return null;
            }
            ArrayList<Task> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String title = o.optString("title", "").trim();
                if (title.isEmpty()) continue;
                out.add(new Task(title,
                        clamp(o.optInt("category", o.optInt("cat", 0)), 0, 4),
                        clamp(o.optInt("priority", o.optInt("pri", 1)), 0, 2),
                        Math.max(0L, o.optLong("due", 0L)),
                        o.optBoolean("done", false),
                        clamp(o.optInt("repeat", 0), 0, 3)));
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- persistence ----------
    private void save() {
        StringBuilder sb = new StringBuilder();
        for (Task task : tasks) {
            sb.append(esc(task.title)).append('\u0001')
                    .append(task.cat).append('\u0001')
                    .append(task.pri).append('\u0001')
                    .append(task.due).append('\u0001')
                    .append(task.done ? 1 : 0).append('\u0001')
                    .append(task.repeat).append('\n');
        }
        prefs().edit().putString("data3", sb.toString()).apply();
        TodayTasksWidget.updateAll(this);
    }

    private String esc(String s) {
        return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\u0001", " ");
    }
    private String unesc(String s) {
        return s.replace("\\n", "\n").replace("\\\\", "\\");
    }

    private void load() {
        tasks.clear();
        String data = prefs().getString("data3", "");
        if (data == null || data.isEmpty()) return;
        for (String line : data.split("\n")) {
            if (line.trim().isEmpty()) continue;
            String[] p = line.split("\u0001", -1);
            if (p.length < 6) continue; // old lines had a 7th field, ignored
            try {
                tasks.add(new Task(unesc(p[0]),
                        clamp(Integer.parseInt(p[1]), 0, 4),
                        clamp(Integer.parseInt(p[2]), 0, 2),
                        Long.parseLong(p[3]),
                        "1".equals(p[4]),
                        clamp(Integer.parseInt(p[5]), 0, 3)));
            } catch (NumberFormatException ignored) {
                // skip a corrupted line instead of crashing
            }
        }
    }

    private int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    // ---------- reminder notification ----------
    private void scheduleReminder(Task task) {
        if (task.done || task.due <= System.currentTimeMillis()) return;
        Intent intent = new Intent(this, ReminderReceiver.class);
        intent.putExtra("title", task.title);
        int req = (int) (task.due / 1000) ^ task.title.hashCode();
        PendingIntent pi = PendingIntent.getBroadcast(this, req, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, task.due, pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, task.due, pi);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, task.due, pi);
        }
    }

    // ---------- system calendar ----------
    // Prefer a local / on-device system calendar. A Google account calendar
    // is only a last resort, never the default just because it is primary.
    private long[] pickLocalCalendar(String[] nameOut) {
        long bestId = -1;
        int bestScore = -1;
        String bestName = "";
        Cursor cur = getContentResolver().query(
                CalendarContract.Calendars.CONTENT_URI,
                new String[]{CalendarContract.Calendars._ID,
                        CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                        CalendarContract.Calendars.ACCOUNT_NAME,
                        CalendarContract.Calendars.ACCOUNT_TYPE,
                        CalendarContract.Calendars.IS_PRIMARY,
                        CalendarContract.Calendars.VISIBLE,
                        CalendarContract.Calendars.SYNC_EVENTS,
                        CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL},
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + ">=500",
                null, null);
        if (cur != null) {
            while (cur.moveToNext()) {
                String accountType = cur.getString(3);
                boolean isLocal = CalendarContract.ACCOUNT_TYPE_LOCAL.equals(accountType);
                boolean isGoogle = "com.google".equals(accountType);
                int score;
                if (isLocal) score = 3000;              // on-device local calendar
                else if (!isGoogle) score = 2000;       // OEM / system / other on-device
                else score = 0;                          // Google: last resort only
                if (cur.getInt(5) == 1) score += 200;    // visible in calendar app
                if (cur.getInt(4) == 1) score += 50;     // primary within its tier
                if (cur.getInt(6) == 1) score += 10;
                score += Math.min(cur.getInt(7), 800) / 100;
                if (score > bestScore) {
                    bestScore = score;
                    bestId = cur.getLong(0);
                    bestName = cur.getString(1);
                    if (bestName == null || bestName.isEmpty()) bestName = cur.getString(2);
                }
            }
            cur.close();
        }
        // No local/system calendar at all (only Google, or none): create an
        // on-device local "Tasks" calendar so events stay on the phone.
        if (bestScore < 2000) {
            long created = createLocalCalendar();
            if (created >= 0) {
                nameOut[0] = "Tasks";
                return new long[]{created};
            }
        }
        if (bestId >= 0) {
            // Make sure the chosen local/system calendar is shown.
            try {
                ContentValues vis = new ContentValues();
                vis.put(CalendarContract.Calendars.VISIBLE, 1);
                vis.put(CalendarContract.Calendars.SYNC_EVENTS, 1);
                getContentResolver().update(
                        android.content.ContentUris.withAppendedId(
                                CalendarContract.Calendars.CONTENT_URI, bestId),
                        vis, null, null);
            } catch (Exception ignored) {
            }
        }
        nameOut[0] = bestName == null ? "" : bestName;
        return new long[]{bestId};
    }

    private long createLocalCalendar() {
        try {
            Uri.Builder builder = CalendarContract.Calendars.CONTENT_URI.buildUpon();
            builder.appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true");
            builder.appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, "Tasks");
            builder.appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE,
                    CalendarContract.ACCOUNT_TYPE_LOCAL);
            ContentValues cv = new ContentValues();
            cv.put(CalendarContract.Calendars.ACCOUNT_NAME, "Tasks");
            cv.put(CalendarContract.Calendars.ACCOUNT_TYPE,
                    CalendarContract.ACCOUNT_TYPE_LOCAL);
            cv.put(CalendarContract.Calendars.NAME, "Tasks");
            cv.put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, "Tasks");
            cv.put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF1C7BDD);
            cv.put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                    CalendarContract.Calendars.CAL_ACCESS_OWNER);
            cv.put(CalendarContract.Calendars.OWNER_ACCOUNT, "Tasks");
            cv.put(CalendarContract.Calendars.VISIBLE, 1);
            cv.put(CalendarContract.Calendars.SYNC_EVENTS, 1);
            cv.put(CalendarContract.Calendars.CALENDAR_TIME_ZONE,
                    TimeZone.getDefault().getID());
            Uri uri = getContentResolver().insert(builder.build(), cv);
            if (uri != null) return Long.parseLong(uri.getLastPathSegment());
        } catch (Exception ignored) {
        }
        return -1;
    }

    /** Insert into the preferred local/system calendar without any UI.
     *  Returns 1 = added, 0 = no calendar / no permission, -1 = failed.
     *  nameOut[0] receives the calendar name when added. */
    private int addToCalendarSilent(Task task, String[] nameOut) {
        try {
            long calId = pickLocalCalendar(nameOut)[0];
            if (calId < 0) return 0;
            long begin = task.due > 0 ? task.due : System.currentTimeMillis() + 3600000L;
            ContentValues cv = new ContentValues();
            cv.put(CalendarContract.Events.CALENDAR_ID, calId);
            cv.put(CalendarContract.Events.TITLE, task.title);
            cv.put(CalendarContract.Events.DESCRIPTION, cats()[task.cat] + " \u00b7 Tasks");
            cv.put(CalendarContract.Events.DTSTART, begin);
            cv.put(CalendarContract.Events.DTEND, begin + 3600000L);
            cv.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().getID());
            cv.put(CalendarContract.Events.HAS_ALARM, 1);
            Uri uri = getContentResolver().insert(CalendarContract.Events.CONTENT_URI, cv);
            if (uri == null) return -1;
            long eventId = Long.parseLong(uri.getLastPathSegment());
            ContentValues rv = new ContentValues();
            rv.put(CalendarContract.Reminders.EVENT_ID, eventId);
            rv.put(CalendarContract.Reminders.MINUTES, 10);
            rv.put(CalendarContract.Reminders.METHOD,
                    CalendarContract.Reminders.METHOD_ALERT);
            getContentResolver().insert(CalendarContract.Reminders.CONTENT_URI, rv);
            return 1;
        } catch (SecurityException e) {
            return 0;
        } catch (Exception e) {
            return -1;
        }
    }

    private void addToCalendar(Task task) {
        String[] nameOut = {""};
        int result = addToCalendarSilent(task, nameOut);
        if (result == 1) {
            Toast.makeText(this, String.format(t("addedcal"), nameOut[0]),
                    Toast.LENGTH_LONG).show();
        } else if (result == 0) {
            Toast.makeText(this, t("nocal"), Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, t("calfail"), Toast.LENGTH_LONG).show();
        }
    }

    // ---------- settings tab: shown in the main screen via the bottom menu ----------
    // (AI / stats / language / dark / theme / widget / backup / about --
    //  replay-tutorial and check-for-updates live inside About)
    private void addSettingsContent(LinearLayout page) {
        // header: title only (bottom menu switches back to tasks)
        LinearLayout setHead = new LinearLayout(this);
        setHead.setOrientation(LinearLayout.HORIZONTAL);
        setHead.setGravity(Gravity.CENTER_VERTICAL);
        setHead.addView(icon(R.drawable.ic_settings, 84, textC()));
        TextView setTitle = tv(t("settings"), 26, textC(), true);
        setTitle.setPadding(24, 0, 0, 0);
        setHead.addView(setTitle);
        page.addView(setHead);

        // static new logo at the top of Settings (no animation)
        LinearLayout.LayoutParams settingsLogoLp = lp(dp(72), dp(72), 0);
        settingsLogoLp.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(logoView(72), margins(settingsLogoLp, 0, 28, 0, 4));

        TextView sub = tv(t("settingsub"), 15, mutedC(), false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(24, 16, 24, 36);
        page.addView(sub);

        // one card holding every settings row
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glassCard( 32));
        card.setPadding(12, 12, 12, 12);
        page.addView(card, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));

        settingRow(card, R.drawable.ic_sparkles, t("aiask"), "", v -> aiPage());
        settingRow(card, R.drawable.ic_chart, t("stats"), "", v -> statsPage());
        settingRow(card, R.drawable.ic_globe, t("langopt"), LANG_FLAGS[lang] + " " + LANG_NAMES[lang], v -> languageDialog());
        // Label names the mode you switch TO; the value names the
        // current one, so the row never reads "dark mode: on" while
        // already dark.
        settingRow(card, dark ? R.drawable.ic_sun : R.drawable.ic_moon,
                t(dark ? "lightopt" : "darkopt"),
                t(dark ? "darkcur" : "lightcur"), v -> {
            dark = !dark;
            prefs().edit().putBoolean("dark", dark).apply();
            rebuildWithCrossfade();
        });
        settingRow(card, R.drawable.ic_star, t("themeopt"), t("theme" + themeIdx), v -> themeDialog());
        settingRow(card, R.drawable.ic_grid, t("addwidget"), "", v -> addHomeWidget());
        settingRow(card, R.drawable.ic_upload, t("exportbackup"), t("backupdetail"), v -> startExportBackup());
        settingRow(card, R.drawable.ic_download, t("importbackup"), t("backupdetail"), v -> startImportBackup());
        settingRow(card, R.drawable.ic_info, t("about"), t("version"), v -> aboutPage());

        if (animateSettingsEntry) {
            animateSettingsEntry = false;
            for (int i = 0; i < card.getChildCount(); i++) {
                animateIn(card.getChildAt(i), i * 30L);
            }
        } else {
            page.setAlpha(1f);
        }
    }

    /**
     * Settings -> Add home-screen widget.
     *
     * Some launchers (notably vivo/iQOO OriginOS) report pin support
     * from isRequestPinAppWidgetSupported() and return true from
     * requestPinAppWidget(), then silently show nothing -- the tap
     * looks dead. So never fire the request bare: first show our own
     * dialog explaining the system confirmation and the manual
     * fallback, then send the pin request with a success callback,
     * and toast afterwards so the tap always has visible feedback
     * even when the launcher swallows the request.
     */
    private void addHomeWidget() {
        showMessageDialog(t("addwidget"), t("widgetask"),
                t("widgetadd"), () -> requestPinWidget(),
                t("cancel"), null, false);
    }

    private void requestPinWidget() {
        boolean requested = false;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                AppWidgetManager mgr = AppWidgetManager.getInstance(this);
                if (mgr != null && mgr.isRequestPinAppWidgetSupported()) {
                    // Callback fires only when the widget is actually
                    // pinned, so success is confirmed, not assumed.
                    Intent cb = new Intent(this, WidgetPinReceiver.class);
                    cb.setAction(WidgetPinReceiver.ACTION_PINNED);
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
                    PendingIntent callback = PendingIntent.getBroadcast(
                            this, 0, cb, flags);
                    requested = mgr.requestPinAppWidget(
                            new ComponentName(this, TodayTasksWidget.class),
                            null, callback);
                }
            }
        } catch (Exception ignored) {
            requested = false;
        }
        if (requested) {
            // The launcher may still silently drop this (see above),
            // so tell the user what to expect and the manual route.
            Toast.makeText(this, t("widgetrequested"), Toast.LENGTH_LONG).show();
        } else {
            showInfoDialog(t("addwidget"), t("widgetmanual"));
        }
    }

    /** One tappable settings row: label on the left, detail + chevron on the right. */
    private void settingRow(LinearLayout parent, int iconRes, String label, String detail,
                            View.OnClickListener action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(36, 34, 28, 34);
        row.setBackground(glassChip( 28));
        pressable(row);
        row.setOnClickListener(action);
        ImageView rowIcon = icon(iconRes, 56, accentOnGlass());
        row.addView(rowIcon);
        TextView rowLabel = tv(label, 17, textC(), false);
        rowLabel.setPadding(28, 0, 0, 0);
        row.addView(rowLabel,
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (detail != null && !detail.isEmpty()) {
            TextView d = tv(detail, 15, mutedC(), false);
            d.setPadding(16, 0, 8, 0);
            row.addView(d);
        }
        row.addView(icon(R.drawable.ic_chevron_right, 48, mutedC()));
        parent.addView(row, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 8, 0, 8));
    }



    // ---------- in-app update: GitHub Releases -> download APK -> system installer ----------
    private String currentVersionName() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "1.0.0" : v;
        } catch (Exception e) {
            return "1.0.0";
        }
    }

    /** Compare dotted versions numerically; "v1.1.3" equals "1.0".
     *  Same numbers: alpha &lt; beta/preview/build &lt; rc &lt; stable, so a later
     *  stable v1.1.4 is offered as an update over v1.1.4-build. */
    private int compareVersions(String a, String b) {
        String[] pa = a.replaceFirst("^[vV]", "").split("[^0-9]+");
        String[] pb = b.replaceFirst("^[vV]", "").split("[^0-9]+");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length && !pa[i].isEmpty() ? Integer.parseInt(pa[i]) : 0;
            int vb = i < pb.length && !pb[i].isEmpty() ? Integer.parseInt(pb[i]) : 0;
            if (va != vb) return va < vb ? -1 : 1;
        }
        int ra = prereleaseRank(a), rb = prereleaseRank(b);
        return ra == rb ? 0 : (ra < rb ? -1 : 1);
    }

    private int prereleaseRank(String v) {
        String s = v.toLowerCase(Locale.ROOT);
        if (s.contains("alpha")) return 0;
        if (s.contains("beta") || s.contains("preview") || s.contains("build")) return 1;
        if (s.contains("rc")) return 2;
        return 3;
    }

    private void checkForUpdate() {
        // Persistent checking dialog that stays until the result is in;
        // a Toast flashed away before it could be read.
        LinearLayout checkBox = dialogCard();
        TextView checkText = tv(t("checking"), 16, textC(), true);
        checkText.setGravity(Gravity.CENTER);
        checkBox.addView(checkText);
        ProgressBar checkBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        checkBar.setIndeterminate(true);
        checkBox.addView(checkBar, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 28, 0, 0));
        final Dialog checkingDlg = createStyledDialog(checkBox, 0.88f, false);
        checkingDlg.show();
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(
                        "https://api.github.com/repos/shihaobaoya1/xkc-tasks/releases/latest")
                        .openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "Tasks-Android");
                org.json.JSONObject rel = new org.json.JSONObject(readAll(conn));
                final String tag = rel.optString("tag_name", "");
                String apkUrl = "";
                org.json.JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        org.json.JSONObject asset = assets.optJSONObject(i);
                        if (asset != null && asset.optString("name", "")
                                .toLowerCase(Locale.ROOT).endsWith(".apk")) {
                            apkUrl = asset.optString("browser_download_url", "");
                            break;
                        }
                    }
                }
                final String url = apkUrl;
                final String current = currentVersionName();
                runOnUiThread(() -> {
                    if (checkingDlg.isShowing()) checkingDlg.dismiss();
                    if (isFinishing() || isDestroyed()) return;
                    if (tag.isEmpty()) {
                        showInfoDialog(t("updateopt"), t("updatefail"));
                    } else if (compareVersions(tag, current) <= 0) {
                        showInfoDialog(t("updateopt"),
                                String.format(t("uptodate"), current));
                    } else if (url.isEmpty()) {
                        showInfoDialog(t("updateopt"), t("noapk"));
                    } else {
                        showMessageDialog(String.format(t("updateavail"), tag),
                                String.format(t("updatebody"), current, tag),
                                t("downloadinstall"), () -> downloadUpdate(url, tag),
                                t("cancel"), null, false);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (checkingDlg.isShowing()) checkingDlg.dismiss();
                    if (!isFinishing() && !isDestroyed()) {
                        showInfoDialog(t("updateopt"), t("updatefail"));
                    }
                });
            }
        }).start();
    }

    private void downloadUpdate(final String url, final String tag) {
        // Progress dialog so the user can see the background download working.
        final Dialog progressDlg;
        final TextView progressText;
        final ProgressBar progressBar;
        try {
            LinearLayout box = dialogCard();
            progressText = tv(String.format(t("downloadprogress"), 0), 16, textC(), true);
            progressText.setGravity(Gravity.CENTER);
            box.addView(progressText);
            progressBar = new ProgressBar(this, null,
                    android.R.attr.progressBarStyleHorizontal);
            progressBar.setMax(100);
            progressBar.setProgress(0);
            progressBar.setProgressTintList(ColorStateList.valueOf(accent()));
            progressBar.setProgressBackgroundTintList(
                    ColorStateList.valueOf(chipC()));
            box.addView(progressBar, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 32, 0, 0));
            progressDlg = createStyledDialog(box, 0.86f, false);
            progressDlg.show();
        } catch (Exception e) {
            Toast.makeText(this, t("downloading"), Toast.LENGTH_LONG).show();
            startDownload(url, tag, null, null, null);
            return;
        }
        startDownload(url, tag, progressDlg, progressText, progressBar);
    }

    private void startDownload(final String url, final String tag,
                               final Dialog progressDlg,
                               final TextView progressText,
                               final ProgressBar progressBar) {
        new Thread(() -> {
            File apk = null;
            try {
                // filesDir (not cache): some OEM installers cannot read cache
                // files even through FileProvider, which looked like a crash.
                File dir = new File(getFilesDir(), "updates");
                if (!dir.exists() && !dir.mkdirs() && !dir.exists())
                    throw new java.io.IOException("cannot create updates folder");
                String safeTag = tag.replaceAll("[^A-Za-z0-9._-]", "");
                if (safeTag.isEmpty()) safeTag = "latest";
                apk = new File(dir, "tasks-" + safeTag + ".apk");
                File part = new File(dir, "tasks-" + safeTag + ".apk.part");
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(60000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "Tasks-Android");
                conn.setRequestProperty("Accept", "application/octet-stream");
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300)
                    throw new java.io.IOException("HTTP " + code);
                long total = conn.getContentLengthLong();
                long done = 0;
                int lastPct = -1;
                try (java.io.InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(part)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        if (total > 0 && progressDlg != null) {
                            int pct = (int) (done * 100 / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                final int p = pct;
                                runOnUiThread(() -> {
                                    try {
                                        progressBar.setProgress(p);
                                        progressText.setText(String.format(
                                                t("downloadprogress"), p));
                                    } catch (Exception ignored) { }
                                });
                            }
                        }
                    }
                    out.flush();
                }
                if (part.length() < 1024)
                    throw new java.io.IOException("downloaded file too small ("
                            + part.length() + " bytes)");
                // APK is a zip: verify the PK header before handing to installer.
                try (java.io.FileInputStream fis = new java.io.FileInputStream(part)) {
                    if (fis.read() != 'P' || fis.read() != 'K')
                        throw new java.io.IOException("downloaded file is not an APK");
                }
                if (apk.exists() && !apk.delete())
                    throw new java.io.IOException("cannot replace old update file");
                if (!part.renameTo(apk))
                    throw new java.io.IOException("cannot finish update file");
                final File ready = apk;
                runOnUiThread(() -> {
                    dismissQuietly(progressDlg);
                    installApk(ready);
                });
            } catch (Exception e) {
                final String msg = e.getClass().getSimpleName()
                        + (e.getMessage() != null ? ": " + e.getMessage() : "");
                runOnUiThread(() -> {
                    dismissQuietly(progressDlg);
                    showError(String.format(t("downloadfail"), msg));
                });
            }
        }).start();
    }

    private void dismissQuietly(Dialog dlg) {
        try { if (dlg != null && dlg.isShowing()) dlg.dismiss(); }
        catch (Exception ignored) { }
    }

    private void showError(String msg) {
        try {
            showMessageDialog(null, msg, t("ok"), null, null, null, false);
        } catch (Exception e) {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        }
    }

    private void installApk(File apk) {
        try {
            if (apk == null || !apk.exists() || apk.length() < 1024) {
                showError(String.format(t("installfail"), "APK file missing"));
                return;
            }
            if (Build.VERSION.SDK_INT >= 26
                    && !getPackageManager().canRequestPackageInstalls()) {
                pendingUpdateApk = apk;
                showMessageDialog(null, t("installperm"), t("ok"), () -> {
                            try {
                                startActivity(new Intent(
                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:" + getPackageName())));
                            } catch (Exception e) {
                                showError(String.format(t("installfail"),
                                        String.valueOf(e.getMessage())));
                            }
                        }, t("cancel"), () -> pendingUpdateApk = null, false);
                return;
            }
            Uri uri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", apk);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            // Explicitly grant read access to every possible installer.
            try {
                java.util.List<android.content.pm.ResolveInfo> targets =
                        getPackageManager().queryIntentActivities(intent, 0);
                for (android.content.pm.ResolveInfo ri : targets) {
                    grantUriPermission(ri.activityInfo.packageName, uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
            } catch (Exception ignored) { }
            try {
                startActivity(intent);
            } catch (android.content.ActivityNotFoundException e) {
                Intent fallback = new Intent(Intent.ACTION_INSTALL_PACKAGE);
                fallback.setDataAndType(uri,
                        "application/vnd.android.package-archive");
                fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(fallback);
            }
        } catch (Exception e) {
            // Never crash on install: show the real reason instead.
            showError(String.format(t("installfail"),
                    e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
    }

    // ---------- about page + privacy policy / terms ----------
    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
    private ImageView logoView() { return logoView(80); } // onboarding: 80dp
    private ImageView logoView(int sizeDp) {
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_app_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int px = dp(sizeDp);
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(px, px);
        logoParams.gravity = Gravity.CENTER_HORIZONTAL;
        logo.setLayoutParams(logoParams);
        return logo;
    }

    private Button pageButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextColor(primary ? Color.WHITE : textC());
        b.setBackground(primary ? bg(accent(), 48) : glassChip(48));
        b.setPadding(48, 28, 48, 28);
        return b;
    }

    private void aboutPage() {
        final Dialog dlg = fullPageDialog();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(72, 84, 72, 72);
        page.setBackground(pageBgDrawable());

        LinearLayout.LayoutParams logoLp = lp(dp(96), dp(96), 0);
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(logoView(96), logoLp);

        TextView name = tv("Tasks", 32, textC(), true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, 40, 0, 12);
        page.addView(name);
        TextView version = tv(t("version"), 16, mutedC(), true);
        version.setGravity(Gravity.CENTER);
        page.addView(version);
        TextView author = tv(t("author"), 16, mutedC(), false);
        author.setGravity(Gravity.CENTER);
        author.setPadding(0, 12, 0, 0);
        page.addView(author);
        TextView intro = tv(t("aboutbody"), 16, textC(), false);
        intro.setGravity(Gravity.CENTER);
        intro.setPadding(0, 48, 0, 56);
        page.addView(intro);

        Button changelogBtn = pageButton(t("changelog"), false);
        compoundIcon(changelogBtn, R.drawable.ic_list, textC());
        changelogBtn.setOnClickListener(v -> changelogPage());
        page.addView(changelogBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 20));
        // Replay tutorial + check for updates live here in About.
        // Neither dismisses About first: the tutorial / checking dialog
        // opens on top of this page, so there is no flash of Settings
        // in between and the result stays until dismissed.
        Button tutorialBtn = pageButton(t("tutorial"), false);
        compoundIcon(tutorialBtn, R.drawable.ic_book, textC());
        tutorialBtn.setOnClickListener(v -> onboarding(changed -> {
            // Only refresh About if language/theme changed in the
            // tutorial; otherwise it is already correct underneath.
            if (changed) { dlg.dismiss(); aboutPage(); }
        }));
        page.addView(tutorialBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 20));
        Button updateBtn = pageButton(t("updateopt") + "  " + currentVersionName(), false);
        compoundIcon(updateBtn, R.drawable.ic_update, textC());
        updateBtn.setOnClickListener(v -> checkForUpdate());
        page.addView(updateBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 20));
        Button privacyBtn = pageButton(t("privacy"), false);
        compoundIcon(privacyBtn, R.drawable.ic_info, textC());
        privacyBtn.setOnClickListener(v -> legalPage(true));
        page.addView(privacyBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 20));
        Button termsBtn = pageButton(t("terms"), false);
        compoundIcon(termsBtn, R.drawable.ic_book, textC());
        termsBtn.setOnClickListener(v -> legalPage(false));
        page.addView(termsBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 20));
        // contact links below Terms, above Close (low-key row)
        TextView contactTitle = tv(t("contact"), 13, mutedC(), false);
        contactTitle.setGravity(Gravity.CENTER);
        contactTitle.setPadding(0, 12, 0, 16);
        page.addView(contactTitle);
        LinearLayout contactRow = new LinearLayout(this);
        contactRow.setOrientation(LinearLayout.HORIZONTAL);
        contactRow.setGravity(Gravity.CENTER);
        contactRow.addView(contactItem(R.drawable.ic_x, "X", textC(),
                "https://x.com/shihaobaoya"));
        contactRow.addView(contactItem(R.drawable.ic_discord, "Discord", 0,
                "https://discord.gg/HXvrd55UXW"));
        contactRow.addView(contactItem(R.drawable.ic_telegram, "Telegram", 0,
                "https://t.me/kechen_chat_home"));
        contactRow.addView(contactItem(R.drawable.ic_github, "GitHub", textC(),
                "https://github.com/shihaobaoya1/xkc-tasks"));
        page.addView(contactRow, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 36));

        Button closeBtn = pageButton(t("close"), true);
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        page.addView(closeBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 0));


        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlg.setContentView(sv);
        applySystemInsets(sv);
        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setBackgroundDrawable(
                    pageBgDrawable());
        }
    }

    /** One small low-key contact item: official icon over a tiny label. */
    private LinearLayout contactItem(int res, String label, int tint, String url) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        // Equal-width columns so labels (Discord / Telegram) are never truncated
        item.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        item.setPadding(12, 16, 12, 16);
        item.setClickable(true);
        item.setFocusable(true);
        item.setContentDescription(label);
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        if (tint != 0) iv.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        iv.setLayoutParams(new LinearLayout.LayoutParams(72, 72));
        item.addView(iv);
        TextView tvLabel = tv(label, 11, mutedC(), false);
        tvLabel.setGravity(Gravity.CENTER);
        tvLabel.setSingleLine(true);
        tvLabel.setEllipsize(null);
        tvLabel.setPadding(0, 10, 0, 0);
        item.addView(tvLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        item.setOnClickListener(v -> openUrl(url));
        return item;
    }

    /** Open a contact link in the browser; never crash if no browser. */
    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show();
        }
    }

    private void changelogPage() {
        final Dialog dlg = fullPageDialog();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(72, 84, 72, 72);
        page.setBackground(pageBgDrawable());
        TextView title = tv(t("changelog"), 26, textC(), true);
        title.setPadding(0, 0, 0, 36);
        page.addView(title);
        TextView body = tv(t("changelogbody"), 16, textC(), false);
        body.setLineSpacing(0, 1.35f);
        page.addView(body);
        Button closeBtn = pageButton(t("close"), true);
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        page.addView(closeBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 56, 0, 0));
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlg.setContentView(sv);
        applySystemInsets(sv);
        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setBackgroundDrawable(
                    pageBgDrawable());
        }
    }

    private void legalPage(boolean privacy) {
        final Dialog dlg = fullPageDialog();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(72, 84, 72, 72);
        page.setBackground(pageBgDrawable());

        TextView title = tv(privacy ? t("privacy") : t("terms"), 26, textC(), true);
        title.setPadding(0, 0, 0, 36);
        page.addView(title);
        TextView body = tv(privacy ? t("privacybody") : t("termsbody"), 16, textC(), false);
        body.setLineSpacing(0, 1.35f);
        page.addView(body);
        Button closeBtn = pageButton(t("close"), true);
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        page.addView(closeBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 56, 0, 0));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlg.setContentView(sv);
        applySystemInsets(sv);
        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setBackgroundDrawable(
                    pageBgDrawable());
        }
    }

    private interface PickCallback {
        void onPick(int idx);
    }

    // Same rounded themed card as the category/priority/repeat choosers,
    // so language and theme picking does not fall back to the white
    // square system dialog.
    private void showPickDialog(String title, String[] items, int selected,
                                final PickCallback cb) {
        LinearLayout card = dialogCard();
        card.setPadding(40, 40, 40, 32);
        final Dialog dlg = createStyledDialog(card, 0.86f, true);
        TextView titleView = dialogTitle(title);
        titleView.setTextSize(19);
        card.addView(titleView, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 24));
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            boolean sel = idx == selected;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(sel ? glassBg(accentSoft(), 32) : glassChip(32));
            row.setPadding(32, 26, 32, 26);
            row.setClickable(true);
            row.setFocusable(true);
            TextView name = tv(items[idx], 16, sel ? accentOnGlass() : textC(), sel);
            row.addView(name, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (sel) row.addView(icon(R.drawable.ic_check, 60, accentOnGlass()));
            row.setOnClickListener(v -> {
                dlg.dismiss();
                cb.onPick(idx);
            });
            card.addView(row, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 14));
        }
        dlg.show();
    }

    private void themeDialog() {
        String[] items = new String[THEME_ACCENTS.length];
        for (int i = 0; i < items.length; i++) {
            items[i] = THEME_DOTS[i] + " " + t("theme" + i)
                    + (i == themeIdx ? " ✓" + t("current") : "");
        }
        showPickDialog(t("themeopt"), items, themeIdx, w -> {
            if (w == themeIdx) return;
            themeIdx = w;
            prefs().edit().putInt("themeIdx", themeIdx).apply();
            rebuildWithCrossfade();
        });
    }

    private void languageDialog() {
        String[] items = new String[LANG_NAMES.length];
        int selectedPos = 0;
        for (int pos = 0; pos < LANG_ORDER.length; pos++) {
            int i = LANG_ORDER[pos];
            if (i == lang) selectedPos = pos;
            items[pos] = LANG_FLAGS[i] + (i == lang ? " ✓ " : " ") + LANG_NAMES[i]
                    + (i == lang ? t("current") : "");
        }
        showPickDialog(t("setlang"), items, selectedPos,
                w -> setLanguage(LANG_ORDER[w]));
    }

    private void setLanguage(int idx) {
        if (idx == lang) return; // already this language: no rebuild, no flash
        lang = idx;
        prefs().edit().putInt("langIdx", lang).apply();
        rebuildWithCrossfade();
    }

    private void statsPage() {
        long todayStart = startOfToday();
        int done = 0, dueToday = 0, overdue = 0;
        for (Task task : tasks) {
            if (task.done) done++;
            else if (task.due >= todayStart && task.due < todayStart + 86400000L) dueToday++;
            else if (task.due > 0 && task.due < todayStart) overdue++;
        }
        int pct = tasks.isEmpty() ? 0 : done * 100 / tasks.size();
        showInfoDialog(t("statstitle"), String.format(t("statsbody"),
                tasks.size(), done, pct, dueToday, overdue));
    }

    // ---------- onboarding: language -> theme -> add -> bottom bar -> done ----------
    private interface OnboardingDone { void run(boolean uiChanged); }

    private void onboarding() { onboarding(null); }

    private void onboarding(final OnboardingDone onDone) {
        final Dialog dlg = fullPageDialog();
        final LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(72, 84, 72, 72);
        page.setBackground(pageBgDrawable());

        ImageView logo = logoView(); // 80dp
        LinearLayout.LayoutParams logoLp = lp(dp(80), dp(80), 0);
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(logo, logoLp);

        final ImageView icon = icon(R.drawable.ic_globe, 160, accentOnGlass());
        LinearLayout.LayoutParams obIconLp = lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0);
        obIconLp.gravity = Gravity.CENTER_HORIZONTAL;
        obIconLp.setMargins(0, 40, 0, 8);
        page.addView(icon, obIconLp);
        final TextView title = tv("", 26, textC(), true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 24, 0, 20);
        page.addView(title);
        final TextView body = tv("", 16, mutedC(), false);
        body.setGravity(Gravity.CENTER);
        page.addView(body);
        final TextView dots = tv("", 16, accentOnGlass(), false);
        dots.setGravity(Gravity.CENTER);
        dots.setPadding(0, 40, 0, 28);
        page.addView(dots);

        // language buttons (only visible on page 0)
        final LinearLayout langBox = new LinearLayout(this);
        langBox.setOrientation(LinearLayout.VERTICAL);
        final Button[] langBtns = new Button[LANG_NAMES.length];
        // theme style buttons (only visible on page 1): same six styles
        // as Settings > Theme style, applied instantly like language.
        final LinearLayout themeBox = new LinearLayout(this);
        themeBox.setOrientation(LinearLayout.VERTICAL);
        final Button[] themeBtns = new Button[THEME_ACCENTS.length];
        final int[] step = {0};
        final boolean[] uiChanged = {false};
        final int[] icons = {R.drawable.ic_globe, R.drawable.ic_star,
                R.drawable.ic_check, R.drawable.ic_grid, R.drawable.ic_sparkles};
        final Button prev = new Button(this);
        final Button next = new Button(this);
        // legal buttons + agree hint (only visible on last page)
        final LinearLayout legalBox = new LinearLayout(this);
        legalBox.setOrientation(LinearLayout.VERTICAL);
        final TextView agreeText = tv("", 14, mutedC(), false);
        agreeText.setGravity(Gravity.CENTER);
        agreeText.setPadding(0, 8, 0, 24);
        legalBox.addView(agreeText);
        final Button obPrivacyBtn = pageButton("", false);
        obPrivacyBtn.setOnClickListener(v -> legalPage(true));
        legalBox.addView(obPrivacyBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 16));
        final Button obTermsBtn = pageButton("", false);
        obTermsBtn.setOnClickListener(v -> legalPage(false));
        legalBox.addView(obTermsBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 8));

        final int[] lastStep = {-1};
        final Runnable render = new Runnable() {
            @Override public void run() {
                String[] titleKeys = {"ob0t", "obthemet", "ob1t", "ob2t", "ob3t"};
                String[] bodyKeys = {"ob0b", "obthemeb", "ob1b", "ob2b", "ob3b"};
                icon.setImageResource(icons[step[0]]);
                icon.setColorFilter(accentOnGlass(), PorterDuff.Mode.SRC_IN);
                // icon morph pop on page change only (not language/theme
                // re-render): scale + rotation, no alpha, so nothing flashes
                if (step[0] != lastStep[0]) {
                    lastStep[0] = step[0];
                    icon.animate().cancel();
                    morphPop(icon);
                }
                page.setBackground(pageBgDrawable());
                title.setTextColor(textC());
                body.setTextColor(mutedC());
                dots.setTextColor(accentOnGlass());
                title.setText(t(titleKeys[step[0]]));
                body.setText(t(bodyKeys[step[0]]));
                StringBuilder d = new StringBuilder();
                for (int i = 0; i < 5; i++) d.append(i == step[0] ? "● " : "○ ");
                dots.setText(d.toString().trim());
                langBox.setVisibility(step[0] == 0 ? View.VISIBLE : View.GONE);
                themeBox.setVisibility(step[0] == 1 ? View.VISIBLE : View.GONE);
                legalBox.setVisibility(step[0] == 4 ? View.VISIBLE : View.GONE);
                agreeText.setText(t("agreehint"));
                agreeText.setTextColor(mutedC());
                obPrivacyBtn.setText(t("privacy"));
                obPrivacyBtn.setTextColor(textC());
                obPrivacyBtn.setBackground(glassChip( 48));
                obTermsBtn.setText(t("terms"));
                obTermsBtn.setTextColor(textC());
                obTermsBtn.setBackground(glassChip( 48));
                for (int i = 0; i < LANG_NAMES.length; i++) {
                    langBtns[i].setText(LANG_FLAGS[i] + (i == lang ? " ✓ " : " ")
                            + LANG_NAMES[i] + (i == lang ? t("current") : ""));
                    langBtns[i].setBackground(i == lang ? glassChip(28) : glassCard(28));
                    langBtns[i].setTextColor(textC());
                }
                for (int i = 0; i < THEME_ACCENTS.length; i++) {
                    if (themeBtns[i] == null) continue;
                    themeBtns[i].setText(THEME_DOTS[i] + " " + t("theme" + i)
                            + (i == themeIdx ? " \u2713" + t("current") : ""));
                    themeBtns[i].setBackground(i == themeIdx
                            ? glassBg(accentSoft(), 28) : glassCard(28));
                    themeBtns[i].setTextColor(i == themeIdx ? accentOnGlass() : textC());
                }
                prev.setTextColor(textC());
                prev.setBackground(glassChip(48));
                next.setBackground(bg(accent(), 48));
                prev.setText(t("prev"));
                compoundIcon(prev, R.drawable.ic_chevron_left, textC());
                compoundIcon(next, step[0] == 4 ? R.drawable.ic_check : R.drawable.ic_chevron_right, Color.WHITE);
                compoundIcon(obPrivacyBtn, R.drawable.ic_info, textC());
                compoundIcon(obTermsBtn, R.drawable.ic_book, textC());
                prev.setVisibility(step[0] == 0 ? View.INVISIBLE : View.VISIBLE);
                next.setText(step[0] == 4 ? t("start") : t("next"));
            }
        };

        for (int pos = 0; pos < LANG_ORDER.length; pos++) {
            final int idx = LANG_ORDER[pos];
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setGravity(Gravity.CENTER);
            b.setTextSize(17);
            b.setPadding(48, 24, 48, 24);
            b.setOnClickListener(v -> {
                if (idx != lang) {
                    lang = idx;
                    prefs().edit().putInt("langIdx", lang).apply();
                    uiChanged[0] = true; // rebuild main UI on dismiss, not behind
                }
                render.run(); // in place, no alpha dip / flash
            });
            langBtns[idx] = b;
            langBox.addView(b, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 16));
        }
        for (int i = 0; i < THEME_ACCENTS.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setGravity(Gravity.CENTER);
            b.setTextSize(17);
            b.setPadding(48, 24, 48, 24);
            b.setOnClickListener(v -> {
                if (idx != themeIdx) {
                    themeIdx = idx;
                    prefs().edit().putInt("themeIdx", themeIdx).apply();
                    uiChanged[0] = true; // rebuild main UI on dismiss, not behind
                }
                render.run(); // in place, no flash; colours update at once
            });
            themeBtns[idx] = b;
            themeBox.addView(b, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 16));
        }
        page.addView(langBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        page.addView(themeBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        page.addView(legalBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));

        prev.setAllCaps(false);
        prev.setTextColor(textC());
        prev.setBackground(glassChip( 48));
        prev.setPadding(0, 24, 0, 24);
        prev.setOnClickListener(v -> {
            if (step[0] > 0) { step[0]--; render.run(); }
        });
        page.addView(prev, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 8, 0, 16));

        next.setAllCaps(false);
        next.setTextColor(Color.WHITE);
        next.setBackground(bg(accent(), 48));
        next.setPadding(0, 30, 0, 30);
        next.setOnClickListener(v -> {
            if (step[0] >= 4) {
                prefs().edit().putBoolean("onboarded", true).apply();
                dlg.dismiss();
            } else {
                step[0]++;
                render.run();
            }
        });
        page.addView(next, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));

        render.run();
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlg.setContentView(sv);
        applySystemInsets(sv);
        dlg.setOnDismissListener(d -> {
            if (uiChanged[0]) build();
            if (onDone != null) onDone.run(uiChanged[0]);
        });
        dlg.show();
    }

    // ---------- AI chat ----------
    private void keyDialog() {
        LinearLayout box = dialogCard();
        box.addView(dialogTitle(t("keytitle")), margins(
                lp(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 24));
        final String[] providers = {"deepseek", "openai", "gemini"};
        String savedProvider = prefs().getString("provider", "deepseek");
        int savedIdx = 0;
        for (int i = 0; i < providers.length; i++) {
            if (providers[i].equals(savedProvider)) savedIdx = i;
        }
        Chooser providerSp = chooser("AI", new String[]{"DeepSeek", "OpenAI", "Gemini"},
                new int[]{R.drawable.ic_deepseek, R.drawable.ic_openai,
                        R.drawable.ic_gemini}, savedIdx);
        providerSp.brandIcons = true;
        providerSp.leadIcon.clearColorFilter();
        providerSp.leadIcon.setBackground(glassBg(Color.WHITE, 999, 0xFF, 0xFF));
        providerSp.leadIcon.setPadding(6, 6, 6, 6);
        box.addView(providerSp.view, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 16));
        EditText keyIn = new EditText(this);
        keyIn.setHint(t("keyhint"));
        keyIn.setText(prefs().getString(savedProvider + "key", ""));
        keyIn.setTextColor(textC());
        keyIn.setHintTextColor(mutedC());
        keyIn.setBackground(glassChip( 24));
        keyIn.setPadding(32, 28, 32, 28);
        keyIn.setSingleLine(true);
        // Switching provider loads that provider's own saved key.
        providerSp.onSelected = () -> keyIn.setText(
                prefs().getString(providers[providerSp.selected] + "key", ""));
        box.addView(keyIn);
        Dialog dlg = createStyledDialog(box, 0.9f, true);
        box.addView(dialogButtonRow(dlg, t("cancel"), null, t("save"), () -> {
                    String provider = providers[providerSp.selected];
                    prefs().edit()
                            .putString("provider", provider)
                            .putString(provider + "key", keyIn.getText().toString().trim())
                            .apply();
                    Toast.makeText(this, t("keysaved"), Toast.LENGTH_SHORT).show();
                }, false), margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 28, 0, 0));
        dlg.show();
    }

    private void aiPage() {
        final Dialog dlg = fullPageDialog();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackground(pageBgDrawable());
        page.setPadding(56, 84, 56, 40);

        final LinearLayout chat = new LinearLayout(this);
        chat.setOrientation(LinearLayout.VERTICAL);
        chat.setPadding(8, 24, 8, 24);
        final ScrollView chatScroll = new ScrollView(this);
        chatScroll.addView(chat);
        // Bumped when history is cleared, so a late AI reply does not
        // resurrect a cleared conversation.
        final int[] historyGen = {0};

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = icon(R.drawable.ic_chevron_left, 84, textC());
        back.setPadding(12, 12, 12, 12);
        back.setOnClickListener(v -> dlg.dismiss());
        head.addView(back);
        TextView title = tv(t("aiask"), 20, textC(), true);
        head.addView(title, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView keyBtn = tv("Key", 15, accentOnGlass(), true);
        compoundIcon(keyBtn, R.drawable.ic_key, accentOnGlass());
        keyBtn.setPadding(24, 12, 12, 12);
        keyBtn.setOnClickListener(v -> keyDialog());
        head.addView(keyBtn);
        // Clear-history button to the right of the API Key button.
        TextView clearBtn = tv(t("clearhistory"), 15, 0xFFD93025, true);
        compoundIcon(clearBtn, R.drawable.ic_trash, 0xFFD93025);
        clearBtn.setPadding(12, 12, 12, 12);
        clearBtn.setOnClickListener(v -> showMessageDialog(t("clearhistory"),
                t("clearhistoryask"), t("clearhistory"), () -> {
                    historyGen[0]++;
                    clearAiHistory();
                    chat.removeAllViews();
                    Toast.makeText(this, t("historycleared"),
                            Toast.LENGTH_SHORT).show();
                }, t("cancel"), null, true));
        head.addView(clearBtn);
        page.addView(head);

        page.addView(chatScroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // Restore locally saved history so reopening AI Ask keeps it.
        org.json.JSONArray history = loadAiHistory();
        for (int i = 0; i < history.length(); i++) {
            org.json.JSONObject entry = history.optJSONObject(i);
            if (entry == null) continue;
            String text = entry.optString("text", "");
            if (text.isEmpty()) continue;
            addBubble(chat, chatScroll, text, entry.optBoolean("mine", false));
        }

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(this);
        input.setHint(t("aihint"));
        input.setTextColor(textC());
        input.setHintTextColor(mutedC());
        input.setBackground(glassChip( 28));
        input.setPadding(32, 24, 32, 24);
        inputRow.addView(input, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button send = new Button(this);
        send.setAllCaps(false);
        send.setText(t("send"));
        send.setTextColor(Color.WHITE);
        send.setBackground(bg(accent(), 40));
        send.setPadding(48, 24, 48, 24);
        compoundIcon(send, R.drawable.ic_send, Color.WHITE);
        inputRow.addView(send, margins(lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 16, 0, 0, 0));
        page.addView(inputRow);

        send.setOnClickListener(v -> {
            String q = input.getText().toString().trim();
            if (q.isEmpty()) return;
            input.setText("");
            addBubble(chat, chatScroll, q, true);
            appendAiHistory(q, true);
            String local = localAnswer(q);
            if (local != null) {
                addBubble(chat, chatScroll, local, false);
                appendAiHistory(local, false);
                return;
            }
            final TextView thinking = addBubble(chat, chatScroll, t("thinking"), false);
            final String question = q;
            final int gen = historyGen[0];
            new Thread(() -> {
                String answer;
                try {
                    answer = askAi(question);
                } catch (Exception e) {
                    answer = t("aifail");
                }
                final String finalAnswer = answer;
                runOnUiThread(() -> {
                    // Save even if the page was closed meanwhile, unless
                    // the user cleared history while waiting.
                    if (gen == historyGen[0]) appendAiHistory(finalAnswer, false);
                    thinking.setText(finalAnswer);
                    chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
                });
            }).start();
        });

        dlg.setContentView(page);
        applySystemInsets(page, 56, 84, 56, 40);
        dlg.show();
    }

    private TextView addBubble(LinearLayout chat, ScrollView scroll, String text, boolean mine) {
        TextView bubble = tv(text, 16, mine ? 0xFF333333 : textC(), false);
        bubble.setBackground(mine ? glassBg(0xFFFFD54F, 36) : glassCard(36));
        bubble.setPadding(36, 24, 36, 24);
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0);
        p.gravity = mine ? Gravity.END : Gravity.START;
        p.setMargins(mine ? 120 : 0, 0, mine ? 0 : 120, 20);
        bubble.setLayoutParams(p);
        chat.addView(bubble);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        return bubble;
    }

    // ---------- AI Ask history: stored only on this phone ----------
    private static final String AI_HISTORY_KEY = "aihistory1";
    private static final int AI_HISTORY_MAX = 100; // messages, oldest trimmed

    private org.json.JSONArray loadAiHistory() {
        String data = prefs().getString(AI_HISTORY_KEY, "");
        if (data == null || data.isEmpty()) return new org.json.JSONArray();
        try {
            return new org.json.JSONArray(data);
        } catch (Exception e) {
            return new org.json.JSONArray(); // corrupted data: start fresh
        }
    }

    private void appendAiHistory(String text, boolean mine) {
        if (text == null || text.isEmpty()) return;
        try {
            org.json.JSONArray history = loadAiHistory();
            org.json.JSONObject entry = new org.json.JSONObject();
            entry.put("mine", mine);
            entry.put("text", text);
            entry.put("ts", System.currentTimeMillis());
            history.put(entry);
            while (history.length() > AI_HISTORY_MAX) history.remove(0);
            prefs().edit().putString(AI_HISTORY_KEY, history.toString()).apply();
        } catch (Exception ignored) {
            // History is best-effort; never break asking a question.
        }
    }

    private void clearAiHistory() {
        prefs().edit().remove(AI_HISTORY_KEY).apply();
    }


    // ---------- AI Ask calendar parsing ----------
    // Only inside AI Ask: telling the AI "明天9點開會" / "下週三期末考" /
    // "1/14選課" creates the task locally, sets its reminder and adds it
    // to the local/system calendar. The + add button deliberately does
    // NOT parse, so manual adding is never surprised by a guessed date.
    // Questions ("明天有什麼安排？") are never turned into tasks.
    private int chineseNumber(String text) {
        if (text == null || text.isEmpty()) return -1;
        try { return Integer.parseInt(text); } catch (NumberFormatException ignored) { }
        String digits = "零一二三四五六七八九";
        if ("十".equals(text)) return 10;
        if (text.startsWith("十") && text.length() == 2) {
            int d = digits.indexOf(text.charAt(1));
            return d > 0 ? 10 + d : -1;
        }
        if (text.endsWith("十") && text.length() == 2) {
            int d = digits.indexOf(text.charAt(0));
            return d > 0 ? d * 10 : -1;
        }
        if (text.length() == 1) {
            if (text.charAt(0) == '兩' || text.charAt(0) == '两') return 2;
            int d = digits.indexOf(text.charAt(0));
            return d >= 0 ? d : -1;
        }
        return -1;
    }

    private String tryAiCalendarCreate(String q) {
        String s = q == null ? "" : q.trim();
        if (s.isEmpty()) return null;
        String low = s.toLowerCase(Locale.ROOT);
        boolean explicit = containsAny(s, "幫我加", "帮我加", "新增", "添加", "建立",
                "创建", "創建", "記得提醒", "记得提醒", "提醒我", "加到日曆",
                "加到日历", "加入日曆", "加入日历", "安排一下", "幫我安排", "帮我安排")
                || low.contains("remind me") || low.contains("add a task")
                || low.contains("create a task") || low.startsWith("schedule ");
        boolean question = containsAny(s, "什麼", "什么", "嗎", "吗", "天氣", "天气",
                "有什麼", "有没有", "有沒有", "查看", "查詢", "查询", "列出",
                "幾點", "几点", "怎麼", "怎么", "為什麼", "为什么")
                || s.contains("?") || s.contains("？");
        if (question && !explicit) return null;
        if (!explicit && s.length() > 60) return null; // long chat, not a task

        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        String work = s;
        boolean hasDate = false;
        boolean specificDate = false;
        int rollDaysIfPast = 0; // today -> tomorrow, bare weekday -> next week

        Matcher m = Pattern.compile("(20\\d{2})[-/](\\d{1,2})[-/](\\d{1,2})").matcher(work);
        if (m.find()) {
            cal.set(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1,
                    Integer.parseInt(m.group(3)));
            work = work.replace(m.group(), " ");
            hasDate = true; specificDate = true;
        }
        if (!hasDate) {
            m = Pattern.compile("(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*[日號号]?").matcher(work);
            if (m.find()) {
                int month = Integer.parseInt(m.group(1));
                int day = Integer.parseInt(m.group(2));
                if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                    cal.set(Calendar.MONTH, month - 1);
                    cal.set(Calendar.DAY_OF_MONTH, day);
                    work = work.replace(m.group(), " ");
                    hasDate = true; specificDate = true;
                }
            }
        }
        if (!hasDate) {
            m = Pattern.compile("(?<!\\d)(\\d{1,2})/(\\d{1,2})(?!\\d)").matcher(work);
            if (m.find()) {
                int month = Integer.parseInt(m.group(1));
                int day = Integer.parseInt(m.group(2));
                if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                    cal.set(Calendar.MONTH, month - 1);
                    cal.set(Calendar.DAY_OF_MONTH, day);
                    work = work.replace(m.group(), " ");
                    hasDate = true; specificDate = true;
                }
            }
        }
        if (!hasDate) {
            String[][] relative = {
                    {"大後天", "3"}, {"大后天", "3"}, {"後天", "2"}, {"后天", "2"},
                    {"聽日", "1"}, {"听日", "1"}, {"明天", "1"}, {"明日", "1"},
                    {"今天", "0"}, {"今日", "0"}, {"今晚", "0"}};
            for (String[] r : relative) {
                if (work.contains(r[0])) {
                    cal.add(Calendar.DAY_OF_YEAR, Integer.parseInt(r[1]));
                    work = work.replace(r[0], " ");
                    hasDate = true;
                    if ("0".equals(r[1])) rollDaysIfPast = 1;
                    break;
                }
            }
            if (!hasDate && low.contains("day after tomorrow")) {
                cal.add(Calendar.DAY_OF_YEAR, 2);
                work = work.replaceAll("(?i)day after tomorrow", " ");
                hasDate = true;
            } else if (!hasDate && low.contains("tomorrow")) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
                work = work.replaceAll("(?i)tomorrow", " ");
                hasDate = true;
            } else if (!hasDate && (low.contains("today") || low.contains("tonight"))) {
                work = work.replaceAll("(?i)today|tonight", " ");
                hasDate = true;
                rollDaysIfPast = 1;
            }
        }
        if (!hasDate) {
            m = Pattern.compile("(下下|下|本|這|这)?\\s*(?:週|周|星期|禮拜|礼拜)"
                    + "\\s*([一二三四五六日天])").matcher(work);
            if (m.find()) {
                String prefix = m.group(1) == null ? "" : m.group(1);
                String dayText = m.group(2);
                int targetMonIdx = "日天".contains(dayText) ? 7
                        : "一二三四五六".indexOf(dayText) + 1; // Mon=1..Sun=7
                int todayDow = cal.get(Calendar.DAY_OF_WEEK); // Sun=1..Sat=7
                int todayMonIdx = todayDow == Calendar.SUNDAY ? 7 : todayDow - 1;
                int diff = targetMonIdx - todayMonIdx;
                if ("下".equals(prefix)) diff += 7;       // 下週三 = next week's Wed
                else if ("下下".equals(prefix)) diff += 14;
                else if (prefix.isEmpty()) {              // bare 週三 = next Wed
                    if (diff < 0) diff += 7;
                    if (diff == 0) rollDaysIfPast = 7;
                } else if (diff < 0) {
                    diff += 7; // 本週三 already past: use next week, never past
                }
                cal.add(Calendar.DAY_OF_YEAR, diff);
                work = work.replace(m.group(), " ");
                hasDate = true;
            }
        }
        if (!hasDate) return null;

        // ---- time ----
        int hour = -1;
        int minute = 0;
        m = Pattern.compile("(?<!\\d)(\\d{1,2})[:：](\\d{2})\\s*(am|pm)?",
                Pattern.CASE_INSENSITIVE).matcher(work);
        if (m.find()) {
            hour = Integer.parseInt(m.group(1));
            minute = Integer.parseInt(m.group(2));
            String ap = m.group(3) == null ? "" : m.group(3).toLowerCase(Locale.ROOT);
            if ("pm".equals(ap) && hour < 12) hour += 12;
            if ("am".equals(ap) && hour == 12) hour = 0;
            work = work.replace(m.group(), " ");
        }
        if (hour < 0) {
            m = Pattern.compile("(上午|早上|早晨|中午|下午|晚上|今晚|夜晚)?\\s*"
                    + "(\\d{1,2}|[一二兩两三四五六七八九十]{1,3})\\s*(?:點|点|時|时)"
                    + "\\s*(半|\\d{1,2}\\s*分)?").matcher(work);
            if (m.find()) {
                int parsed = chineseNumber(m.group(2));
                if (parsed >= 0 && parsed <= 24) {
                    hour = parsed;
                    String minText = m.group(3) == null ? "" : m.group(3).trim();
                    if ("半".equals(minText)) minute = 30;
                    else if (!minText.isEmpty()) {
                        minute = Integer.parseInt(minText.replace("分", "").trim());
                    }
                    String period = m.group(1) == null ? "" : m.group(1);
                    if (containsAny(period, "下午", "晚上", "今晚", "夜晚") && hour < 12) {
                        hour += 12;
                    } else if ("中午".equals(period) && hour < 12 && hour >= 1) {
                        hour = hour == 12 ? 12 : hour + 12;
                        if (hour == 13 && parsed == 12) hour = 12;
                    } else if (containsAny(period, "上午", "早上", "早晨") && hour == 12) {
                        hour = 0;
                    }
                    work = work.replace(m.group(), " ");
                }
            }
        }
        if (hour < 0) {
            m = Pattern.compile("(?<!\\d)(\\d{1,2})\\s*(am|pm)\\b",
                    Pattern.CASE_INSENSITIVE).matcher(work);
            if (m.find()) {
                hour = Integer.parseInt(m.group(1));
                if ("pm".equalsIgnoreCase(m.group(2)) && hour < 12) hour += 12;
                if ("am".equalsIgnoreCase(m.group(2)) && hour == 12) hour = 0;
                work = work.replace(m.group(), " ");
            }
        }
        if (hour < 0) { hour = 9; minute = 0; } // date only: default 09:00
        if (hour > 23 || minute > 59) return null;
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            if (specificDate) cal.add(Calendar.YEAR, 1); // 1/14 already past -> next year
            else if (rollDaysIfPast > 0) cal.add(Calendar.DAY_OF_YEAR, rollDaysIfPast);
        }
        long due = cal.getTimeInMillis();

        // ---- repeat / category / priority from the original sentence ----
        int repeat = 0;
        if (containsAny(s, "每天", "每日") || low.contains("every day")) repeat = 1;
        else if (containsAny(s, "每週", "每周", "每星期") || low.contains("every week")) repeat = 2;
        else if (containsAny(s, "每月") || low.contains("every month")) repeat = 3;
        int cat = 0;
        if (containsAny(s, "開會", "开会", "會議", "会议", "例會", "例会", "工作", "上班", "報告", "报告")) cat = 1;
        else if (containsAny(s, "買", "买", "購物", "购物", "超市")) cat = 2;
        else if (containsAny(s, "考試", "考试", "期末", "選課", "选课", "上課", "上课", "作業", "作业", "讀書", "读书", "學習", "学习")) cat = 3;
        int pri = 1;
        if (containsAny(s, "重要", "緊急", "紧急") || low.contains("urgent")) pri = 2;
        else if (containsAny(s, "不急")) pri = 0;

        // ---- title: strip command words and leftovers ----
        String title = work;
        String[] strip = {"幫我加", "帮我加", "幫我安排", "帮我安排", "安排一下",
                "記得提醒我", "记得提醒我", "提醒我", "加到日曆", "加到日历",
                "加入日曆", "加入日历", "新增任務", "新增任务", "添加任務",
                "添加任务", "建立任務", "创建任务", "創建任務", "新增", "添加",
                "建立", "创建", "創建", "每天", "每日", "每週", "每周",
                "每星期", "每月", "每", "重要", "緊急", "紧急", "不急", "任務", "任务"};
        for (String word : strip) title = title.replace(word, " ");
        title = title.replaceAll("(?i)remind me( to)?|add a task|create a task|schedule", " ");
        title = title.replaceAll("^[\\s，。、；：:！!？?·\\-]+", "")
                .replaceAll("[\\s，。、；：:！!？?·\\-]+$", "")
                .replaceAll("\\s+", " ").trim();
        if (title.startsWith("的") || title.startsWith("在") || title.startsWith("於")
                || title.startsWith("于")) {
            title = title.substring(1).trim();
        }
        if (title.isEmpty()) return t("aicalneedtitle");
        if (!explicit && containsAny(title, "見", "见", "謝謝", "谢谢", "你好")
                && title.length() <= 3) {
            return null; // 明天見 is a greeting, not a task
        }

        for (Task existing : tasks) {
            if (!existing.done && existing.title.equals(title)
                    && Math.abs(existing.due - due) < 60000L) {
                return String.format(t("aicalexists"), title, fmt(due));
            }
        }
        Task task = new Task(title, cat, pri, due, false, repeat);
        tasks.add(0, task);
        save(); // also refreshes the widget
        scheduleReminder(task);
        refreshList();
        String[] calName = {""};
        int calResult = addToCalendarSilent(task, calName);
        if (calResult == 1) {
            return String.format(t("aicalcreated"), title, fmt(due), calName[0]);
        }
        return String.format(t("aicalcreatednocal"), title, fmt(due));
    }

    /** Offline answers for task questions; returns null to ask the AI service. */
    private String localAnswer(String q) {
        // Date parsing first, only here in AI Ask: "今天下午3點開會"
        // creates the task instead of listing today's tasks.
        String created = tryAiCalendarCreate(q);
        if (created != null) return created;
        String low = q.toLowerCase(Locale.ROOT);
        long todayStart = startOfToday();
        if (containsAny(q, "今天", "今日") || low.contains("today")) {
            return listForDay(todayStart);
        }
        if (containsAny(q, "逾期", "緊急", "紧急", "重要")
                || low.contains("overdue") || low.contains("urgent")) {
            StringBuilder sb = new StringBuilder();
            for (Task task : tasks) {
                if (!task.done && (task.pri == 2
                        || (task.due > 0 && task.due < todayStart))) {
                    sb.append("• ").append(task.title).append("\n");
                }
            }
            return sb.length() == 0 ? t("empty") : sb.toString().trim();
        }
        if (containsAny(q, "安排", "清單", "清单", "任務", "任务")
                || low.contains("list") || low.contains("plan")) {
            StringBuilder sb = new StringBuilder();
            for (Task task : tasks) {
                if (!task.done) {
                    sb.append("• ").append(task.title);
                    if (task.due > 0) sb.append(" · ").append(fmt(task.due));
                    sb.append("\n");
                }
            }
            return sb.length() == 0 ? t("empty") : sb.toString().trim();
        }
        return null;
    }

    private String listForDay(long dayStart) {
        StringBuilder sb = new StringBuilder();
        for (Task task : tasks) {
            if (!task.done && task.due >= dayStart && task.due < dayStart + 86400000L) {
                sb.append("• ").append(task.title).append(" · ").append(fmt(task.due)).append("\n");
            }
        }
        return sb.length() == 0 ? t("empty") : sb.toString().trim();
    }

    private String askAi(String question) throws Exception {
        String provider = prefs().getString("provider", "deepseek");
        String key = prefs().getString(provider + "key", "");
        if (key == null || key.trim().isEmpty()) {
            // Public API, short prompt only (long prompts / "+" spaces fail there).
            String prompt = "Answer briefly in the user's language: " + question;
            String body = "{\"prompt\":" + org.json.JSONObject.quote(prompt) + "}";
            try {
                String resp = httpPostJson("https://devtoolbox-api.devtoolbox-api.workers.dev/ai/generate", body, "");
                return new org.json.JSONObject(resp).optString("response", resp);
            } catch (Exception e1) {
                String encoded = URLEncoder.encode(prompt, "UTF-8").replace("+", "%20");
                return httpGet("https://text.pollinations.ai/" + encoded);
            }
        }
        String endpoint;
        String model;
        if ("openai".equals(provider)) {
            endpoint = "https://api.openai.com/v1/chat/completions";
            model = "gpt-4o-mini";
        } else if ("gemini".equals(provider)) {
            endpoint = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
            model = "gemini-2.5-flash";
        } else {
            endpoint = "https://api.deepseek.com/chat/completions";
            model = "deepseek-chat";
        }
        StringBuilder open = new StringBuilder();
        for (Task task : tasks) {
            if (!task.done) open.append(task.title).append("; ");
        }
        String system = "You are a helpful assistant inside a todo app. "
                + "Answer briefly in the user's language. Open tasks: " + open;
        String body = "{\"model\":\"" + model + "\",\"messages\":["
                + "{\"role\":\"system\",\"content\":\"" + jsonEsc(system) + "\"},"
                + "{\"role\":\"user\",\"content\":\"" + jsonEsc(question) + "\"}]}";
        String resp = httpPostJson(endpoint, body, key.trim());
        return extractContent(resp);
    }

    private String jsonEsc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r");
    }

    private String extractContent(String json) {
        String marker = "\"content\"";
        int i = json.indexOf(marker);
        if (i < 0) return t("aifail");
        int colon = json.indexOf(':', i + marker.length());
        int start = json.indexOf('"', colon);
        if (start < 0) return t("aifail");
        StringBuilder sb = new StringBuilder();
        boolean escaped = false;
        for (int j = start + 1; j < json.length(); j++) {
            char ch = json.charAt(j);
            if (escaped) {
                if (ch == 'u' && j + 4 < json.length()) {
                    try {
                        sb.append((char) Integer.parseInt(json.substring(j + 1, j + 5), 16));
                        j += 4;
                    } catch (NumberFormatException e) {
                        sb.append('u');
                    }
                }
                else if (ch == 'n') sb.append('\n');
                else if (ch == 't') sb.append('\t');
                else sb.append(ch);
                escaped = false;
            } else if (ch == '\\') {
                escaped = true;
            } else if (ch == '"') {
                break;
            } else {
                sb.append(ch);
            }
        }
        return sb.length() == 0 ? t("aifail") : sb.toString();
    }

    private String httpGet(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        return readAll(conn);
    }

    private String httpPostJson(String url, String body, String key) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + key);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        return readAll(conn);
    }

    private String readAll(HttpURLConnection conn) throws Exception {
        int code = conn.getResponseCode();
        java.io.InputStream in = code >= 200 && code < 300
                ? conn.getInputStream() : conn.getErrorStream();
        if (in == null) throw new java.io.IOException("HTTP " + code);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        }
        if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
        return sb.toString().trim();
    }
}
