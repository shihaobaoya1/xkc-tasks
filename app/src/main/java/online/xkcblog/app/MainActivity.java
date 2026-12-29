package online.xkcblog.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.provider.AlarmClock;
import android.app.Dialog;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.LinearGradient;
import android.graphics.RadialGradient;
import android.os.Handler;
import android.media.MediaPlayer;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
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
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.graphics.PorterDuff;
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
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.TimeZone;

/**
 * Tasks - open source, offline-first todo app. Single Activity, pure Java.
 * Data lives only on the phone (SharedPreferences); nothing is uploaded.
 * v3.0.0: Material 3 Expressive (dynamic colour, expressive shape scale,
 * emphasized type, spring motion) over granular liquid-glass surfaces.
 * Design tokens follow m3.material.io; implemented with native Views
 * (no Compose migration), so shape morphing is approximated with spring
 * squash/stretch rather than continuous RoundedPolygon morphs.
 */
public class MainActivity extends Activity {

    // ---------- model ----------
    static class Task {
        String title;
        int cat;      // 0 personal 1 work 2 shopping 3 study 4 other 5 custom
        String customCat = ""; // user-typed category name when cat == 5
        int pri;      // 0 low 1 medium 2 high
        long due;     // millis, 0 = none
        boolean done;
        int repeat;   // 0 none 1 daily 2 weekly 3 monthly
        long id;      // stable identity for alarm PendingIntent (v3.0.1)
        String location = ""; // optional place, shown + sent to calendar
        long calEventId;      // synced system-calendar event, 0 = none
        boolean syncCal = true;   // per-task: sync to system calendar
        boolean syncAlarm = true; // per-task: phone alarm notification + system clock alarm
        long clockAlarmDue;   // due millis last written to system Clock app, 0 = never
        boolean spawnedNext;  // repeating: next occurrence already created (no re-spawn)
        long trashedAt;       // >0 = in trash bin since this millis (v3.0.2)
        final ArrayList<CheckItem> checklist = new ArrayList<>(); // sub-items (v3.0.2)
        Task(String title, int cat, int pri, long due, boolean done, int repeat) {
            this.title = title; this.cat = cat; this.pri = pri; this.due = due;
            this.done = done; this.repeat = repeat;
        }
    }

    static class CheckItem {
        String text; boolean done;
        CheckItem(String text, boolean done) { this.text = text; this.done = done; }
    }

    private final ArrayList<Task> tasks = new ArrayList<>();
    private boolean dark = false;
    private WelcomeAnimView welcomeAnim;
    private int darkMode = 0; // 0 = follow system, 1 = light, 2 = dark
    private int selectedTab = 0;
    private int prevTab = 0; // tab we came from, for the sliding pill
    private boolean navShownOnce = false;
    private boolean lensSettle = false; // squash-settle after a drag
    private float lensFromX = -1f; // drag release position, for settle
    private int lang = 3; // 0 zh-TW 1 zh-CN 2 yue-HK 3 en 4 ja 5 ko 6 es
    private boolean langFollowSystem = true; // default, listed first
    private int themeIdx = 6; // theme style, see THEME_ACCENTS; 6 = dynamic colour (new installs)
    private String filter = "all";
    private boolean selectMode = false; // multi-select (long-press a task)
    private final HashSet<Task> selectedTasks = new HashSet<>(); // all today overdue done cat0..cat4 custom:<name>
    private String query = "";
    private long pickedDue = 0;
    private LinearLayout listBox;
    private TextView statsLine;
    // Live status labels (notification / background), refreshed on
    // resume so returning from system settings never shows stale text.
    private TextView notifHelpStatusView;
    private TextView notifOpenStatusView;
    private TextView bgOpenStatusView;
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
        put("customcat", "自定義", "自定义", "Custom", "カスタム", "사용자 지정", "Personalizada");
        put("customcathint", "輸入分類名稱", "输入分类名称", "Type a category name",
                "カテゴリ名を入力", "분류 이름 입력", "Escribe un nombre de categoría");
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
        put("deleteask", "把這件任務移到垃圾桶？", "把这件任务移到垃圾桶？", "Move this task to trash?",
                "このタスクをゴミ箱に移動しますか？", "이 작업을 휴지통으로 이동할까요?", "¿Mover esta tarea a la papelera?");
        put("addedcal", "已加入「%s」日曆，提前10分鐘通知", "已加入「%s」日历，提前10分钟通知",
                "Added to calendar \"%s\", reminder 10 min before", "カレンダー「%s」に追加、10分前に通知",
                "캘린더 \"%s\"에 추가, 10분 전 알림", "Añadido al calendario \"%s\", aviso 10 min antes");
        put("nocal", "找不到可寫入的日曆，請檢查日曆權限", "找不到可写入的日历，请检查日历权限",
                "No writable calendar found. Check calendar permission.",
                "書き込み可能なカレンダーがありません", "쓸 수 있는 캘린더가 없습니다",
                "No hay calendario editable. Revisa el permiso.");
        put("calfail", "加入日曆失敗", "加入日历失败", "Failed to add to calendar",
                "カレンダー追加に失敗", "캘린더 추가 실패", "Error al añadir al calendario");
        put("location", "地點", "地点", "Location", "場所", "장소", "Lugar");
        put("locationhint", "地點（可不填）", "地点（可不填）", "Location (optional)",
                "場所（任意）", "장소 (선택)", "Lugar (opcional)");
        put("synccal", "同步日曆提醒", "同步日历提醒", "Sync calendar reminder",
                "カレンダー通知を同期", "캘린더 알림 동기화", "Sincronizar aviso de calendario");
        put("syncalarm", "同步鬧鐘提醒", "同步闹钟提醒", "Sync alarm reminder",
                "アラーム通知を同期", "알람 알림 동기화", "Sincronizar aviso de alarma");
        put("synccalshort", "同步日曆", "同步日历", "Sync calendar",
                "カレンダー同期", "캘린더 동기화", "Sinc. calendario");
        put("syncalarmshort", "同步鬧鐘", "同步闹钟", "Sync alarm",
                "アラーム同期", "알람 동기화", "Sinc. alarma");
        put("pickdatefirst", "請先選擇日期，再開啟同步日曆和同步鬧鐘",
                "请先选择日期，再开启同步日历和同步闹钟",
                "Pick a date first, then turn on Sync calendar and Sync alarm",
                "先に日付を選んでから、カレンダー同期とアラーム同期をオンにしてください",
                "날짜를 먼저 선택한 뒤 캘린더 동기화와 알람 동기화를 켜세요",
                "Elige primero una fecha y luego activa Sinc. calendario y Sinc. alarma");
        put("cleardate", "清除日期", "清除日期", "Clear date",
                "日付を消去", "날짜 지우기", "Borrar fecha");
        put("notifdenied", "通知權限未開啟，鬧鐘提醒不會彈出，可在系統設定開啟",
                "通知权限未开启，闹钟提醒不会弹出，可在系统设置开启",
                "Notifications are off, so alarm reminders will not pop up. Enable them in system settings.",
                "通知がオフのためアラーム通知は表示されません。システム設定で有効にしてください",
                "알림이 꺼져 있어 알람 알림이 뜨지 않습니다. 시스템 설정에서 켜세요",
                "Las notificaciones están desactivadas; actívalas en los ajustes del sistema.");
        put("clockfail", "找不到鬧鐘 App，無法同步系統鬧鐘，通知提醒照常",
                "找不到闹钟 App，无法同步系统闹钟，通知提醒照常",
                "No clock app found, so the system alarm was not set. The notification reminder still works.",
                "時計アプリが見つからずシステムアラームを設定できませんでした。通知は通常どおり届きます",
                "시계 앱을 찾을 수 없어 시스템 알람을 설정하지 못했습니다. 알림은 그대로 동작합니다",
                "No se encontró la app de reloj; no se creó la alarma del sistema. El aviso sigue funcionando.");
        put("notifhelp", "通知不顯示？", "通知不显示？", "Notification not showing?",
                "通知が表示されない？", "알림이 안 보이나요?", "¿No se ve el aviso?");
        put("notifopen", "開啟通知", "开启通知", "Turn on notifications",
                "通知を有効にする", "알림 켜기", "Activar notificaciones");
        put("bgopen", "開啟後台運行", "开启后台运行", "Allow background running",
                "バックグラウンド実行を許可", "백그라운드 실행 허용", "Permitir segundo plano");
        put("stateon", "已開啟", "已开启", "On", "オン", "켜짐", "Activado");
        put("stateoff", "未開啟", "未开启", "Off", "オフ", "꺼짐", "Desactivado");
        put("notifgoto", "去開啟", "去开启", "Open settings",
                "設定を開く", "설정 열기", "Abrir ajustes");
        put("settingfail", "打不開系統設定，請到手機設定裡手動開啟",
                "打不开系统设置，请到手机设置里手动开启",
                "Could not open system settings. Please enable it manually in your phone settings.",
                "システム設定を開けませんでした。端末の設定で手動で有効にしてください",
                "시스템 설정을 열 수 없습니다. 휴대폰 설정에서 직접 켜세요",
                "No se pudieron abrir los ajustes del sistema. Actívalo manualmente.");

        put("selectall", "全選", "全选", "Select all", "すべて選択", "전체 선택", "Seleccionar todo");
        put("selectedcount", "已選 %d 件", "已选 %d 件", "%d selected", "%d 件選択中", "%d개 선택됨", "%d seleccionadas");
        put("batchcomplete", "完成所選", "完成所选", "Complete selected", "選択を完了", "선택 완료", "Completar");
        put("batchuncomplete", "取消完成", "取消完成", "Uncomplete", "完了を取り消す", "완료 취소", "Descompletar");
        put("batchdeleteask", "把所選的 %d 件任務移到垃圾桶？", "把所选的 %d 件任务移到垃圾桶？",
                "Move the %d selected tasks to trash?", "選択した %d 件をゴミ箱に移動しますか？",
                "선택한 %d개를 휴지통으로 이동할까요?", "¿Mover las %d tareas seleccionadas a la papelera?");
        put("batchcategory", "修改分類", "修改分类", "Change category", "カテゴリ変更", "분류 변경", "Cambiar categoría");
        put("back", "返回", "返回", "Back", "戻る", "뒤로", "Volver");
        put("notifpageintro",
                "通知不出現，通常是系統把通知或後台運行擋住了。先用上面兩個按鈕直達系統設定開啟，再照下面你手機系統的教程檢查一遍。選單名稱可能因版本不同略有差異。",
                "通知不出现，通常是系统把通知或后台运行挡住了。先用上面两个按钮直达系统设置开启，再照下面你手机系统的教程检查一遍。菜单名称可能因版本不同略有差异。",
                "Missing notifications are usually blocked by the system. Use the two buttons above to open the system pages first, then follow the guide for your phone below. Menu names may vary by version.",
                "通知が出ないのは、たいていシステムが通知やバックグラウンド実行を止めているためです。まず上のボタンで設定を開き、下のお使いの機種の手順を確認してください。メニュー名はバージョンで異なる場合があります。",
                "알림이 안 보이는 것은 보통 시스템이 알림이나 백그라운드 실행을 막아서입니다. 먼저 위 버튼으로 시스템 설정을 열고, 아래 휴대폰 기종별 안내를 확인하세요. 메뉴 이름은 버전에 따라 다를 수 있습니다.",
                "Si no se ven los avisos, el sistema suele bloquearlos. Usa primero los dos botones de arriba y luego sigue la guía de tu teléfono. Los nombres de menú pueden variar según la versión.");
        put("tutxiaomi", "小米 HyperOS / MIUI", "小米 HyperOS / MIUI", "Xiaomi HyperOS / MIUI", "Xiaomi HyperOS / MIUI", "Xiaomi HyperOS / MIUI", "Xiaomi HyperOS / MIUI");
        put("tutxiaomibody",
                "1. 設定 → 應用設定 → 應用管理 → Tasks → 通知管理：開啟允許通知和鎖屏通知。\n2. 同一頁開啟自啟動。\n3. 省電策略選「無限制」。",
                "1. 设置 → 应用设置 → 应用管理 → Tasks → 通知管理：开启允许通知和锁屏通知。\n2. 同一页开启自启动。\n3. 省电策略选「无限制」。",
                "1. Settings → Apps → Manage apps → Tasks → Notifications: allow notifications and lock-screen notifications.\n2. On the same page, turn on Autostart.\n3. Set Battery saver to No restrictions.",
                "1. 設定 → アプリ → アプリを管理 → Tasks → 通知：通知とロック画面通知を許可。\n2. 同じ画面で自動起動をオン。\n3. バッテリーセーバーを「制限なし」に。",
                "1. 설정 → 앱 → 앱 관리 → Tasks → 알림: 알림과 잠금 화면 알림 허용.\n2. 같은 화면에서 자동 시작 켜기.\n3. 배터리 절약을 제한 없음으로 설정.",
                "1. Ajustes → Aplicaciones → Administrar aplicaciones → Tasks → Notificaciones: permite avisos y en pantalla de bloqueo.\n2. En la misma pantalla activa Inicio automático.\n3. Ahorro de batería: Sin restricciones.");
        put("tutvivo", "vivo / iQOO OriginOS", "vivo / iQOO OriginOS", "vivo / iQOO OriginOS", "vivo / iQOO OriginOS", "vivo / iQOO OriginOS", "vivo / iQOO OriginOS");
        put("tutvivobody",
                "1. 設定 → 通知與狀態欄 → 應用通知管理 → Tasks：開啟允許通知、浮動通知和鎖定螢幕通知。\n2. 設定 → 電池 → 背景耗電管理 → Tasks：選允許背景高耗電。\n3. 應用管理裡把 Tasks 的自啟動打開。",
                "1. 设置 → 通知与状态栏 → 应用通知管理 → Tasks：开启允许通知、浮动通知和锁定屏幕通知。\n2. 设置 → 电池 → 后台耗电管理 → Tasks：选允许后台高耗电。\n3. 应用管理里把 Tasks 的自启动打开。",
                "1. Settings → Notifications → App notifications → Tasks: allow notifications, floating and lock-screen notifications.\n2. Settings → Battery → Background power → Tasks: allow high background power use.\n3. Turn on Autostart for Tasks in app management.",
                "1. 設定 → 通知 → アプリの通知 → Tasks：通知、フローティング、ロック画面通知を許可。\n2. 設定 → バッテリー → バックグラウンド電力 → Tasks：高電力使用を許可。\n3. アプリ管理で Tasks の自動起動をオン。",
                "1. 설정 → 알림 → 앱 알림 → Tasks: 알림, 플로팅, 잠금 화면 알림 허용.\n2. 설정 → 배터리 → 백그라운드 전력 → Tasks: 높은 백그라운드 사용 허용.\n3. 앱 관리에서 Tasks 자동 시작 켜기.",
                "1. Ajustes → Notificaciones → Notificaciones de aplicaciones → Tasks: permite avisos, flotantes y en pantalla de bloqueo.\n2. Ajustes → Batería → Energía en segundo plano → Tasks: permite uso alto.\n3. Activa Inicio automático para Tasks.");
        put("tutoppo", "OPPO / OnePlus ColorOS", "OPPO / OnePlus ColorOS", "OPPO / OnePlus ColorOS", "OPPO / OnePlus ColorOS", "OPPO / OnePlus ColorOS", "OPPO / OnePlus ColorOS");
        put("tutoppobody",
                "1. 設定 → 通知與狀態欄 → Tasks：開啟允許通知和鎖屏顯示。\n2. 設定 → 應用管理 → Tasks → 耗電管理：開啟允許背景活動和自啟動。",
                "1. 设置 → 通知与状态栏 → Tasks：开启允许通知和锁屏显示。\n2. 设置 → 应用管理 → Tasks → 耗电管理：开启允许后台活动和自启动。",
                "1. Settings → Notifications → Tasks: allow notifications and lock-screen display.\n2. Settings → App management → Tasks → Power usage: allow background activity and autostart.",
                "1. 設定 → 通知 → Tasks：通知とロック画面表示を許可。\n2. 設定 → アプリ管理 → Tasks → 電力使用：バックグラウンド活動と自動起動を許可。",
                "1. 설정 → 알림 → Tasks: 알림과 잠금 화면 표시 허용.\n2. 설정 → 앱 관리 → Tasks → 전력 사용: 백그라운드 활동과 자동 시작 허용.",
                "1. Ajustes → Notificaciones → Tasks: permite avisos y pantalla de bloqueo.\n2. Ajustes → Gestión de aplicaciones → Tasks → Uso de energía: permite actividad en segundo plano e inicio automático.");
        put("tutsamsung", "三星 One UI", "三星 One UI", "Samsung One UI", "Samsung One UI", "Samsung One UI", "Samsung One UI");
        put("tutsamsungbody",
                "1. 設定 → 應用程式 → Tasks → 通知：開啟允許通知。\n2. 同一頁電池選「不受限制」。\n3. 設定 → 通知 → 鎖定螢幕：開啟顯示通知，選顯示內容。選單名稱不同時，在設定搜尋「鎖定螢幕」。\n4. Now Bar（One UI 7 以上才有）沒出現 Tasks 時（進階）：先在設定搜尋「版本號碼」連點七次開啟開發人員選項，再搜尋「開放所有應用程式即時通知」並開啟，回到 Tasks 新增或編輯一件任務觸發通知。不想開開發人員選項可以跳過，通知欄常駐不受影響。",
                "1. 设置 → 应用程序 → Tasks → 通知：开启允许通知。\n2. 同一页电池选「不受限制」。\n3. 设置 → 通知 → 锁定屏幕：开启显示通知，选显示内容。菜单名称不同时，在设置搜索「锁定屏幕」。\n4. Now Bar（One UI 7 以上才有）没出现 Tasks 时（进阶）：先在设置搜索「版本号」连点七次开启开发者选项，再搜索「开放所有应用程序即时通知」并开启，回到 Tasks 新增或编辑一件任务触发通知。不想开开发者选项可以跳过，通知栏常驻不受影响。",
                "1. Settings → Apps → Tasks → Notifications: allow notifications.\n2. On the same page set Battery to Unrestricted.\n3. Settings → Notifications → Lock screen: turn on Show notifications and show content. If the menu name differs, search Settings for Lock screen.\n4. If Tasks does not appear in Now Bar (One UI 7 or later only, advanced): search Settings for Build number and tap it seven times to enable Developer options, then search for the option to allow live notifications for all apps and turn it on, then add or edit a task in Tasks to trigger a notification. Skip this if you do not want Developer options; the notification shade still works.",
                "1. 設定 → アプリ → Tasks → 通知：通知を許可。\n2. 同じ画面でバッテリーを「制限なし」に。\n3. 設定 → 通知 → ロック画面：通知を表示をオンにして内容を表示。メニュー名が違う場合は設定で「ロック画面」を検索。\n4. Now Bar（One UI 7以降のみ）に Tasks が出ない場合（上級）：設定で「ビルド番号」を検索して7回タップし開発者向けオプションを有効化、次にすべてのアプリのライブ通知を許可する項目を検索してオンにし、Tasks でタスクを追加・編集して通知を出してください。開発者向けオプションを使いたくない場合は飛ばして構いません。通知シェードの常駐には影響しません。",
                "1. 설정 → 애플리케이션 → Tasks → 알림: 알림 허용.\n2. 같은 화면에서 배터리를 제한 없음으로 설정.\n3. 설정 → 알림 → 잠금 화면: 알림 표시를 켜고 내용 표시. 메뉴 이름이 다르면 설정에서 잠금 화면 검색.\n4. Now Bar(One UI 7 이상에서만 제공)에 Tasks가 안 나올 때(고급): 설정에서 빌드 번호를 검색해 일곱 번 눌러 개발자 옵션을 켜고, 모든 앱의 실시간 알림 허용 항목을 검색해 켠 뒤, Tasks에서 작업을 추가·편집해 알림을 띄우세요. 개발자 옵션을 쓰기 싫으면 건너뛰어도 됩니다. 알림창 상주에는 영향 없습니다.",
                "1. Ajustes → Aplicaciones → Tasks → Notificaciones: permite avisos.\n2. En la misma pantalla, Batería: Sin restricciones.\n3. Ajustes → Notificaciones → Pantalla de bloqueo: activa Mostrar notificaciones y mostrar contenido. Si el menú se llama distinto, busca Pantalla de bloqueo en Ajustes.\n4. Si Tasks no aparece en Now Bar (solo One UI 7 o posterior, avanzado): busca Número de compilación en Ajustes y tócalo siete veces para activar Opciones de desarrollador, luego busca la opción para permitir notificaciones en vivo de todas las apps y actívala, y añade o edita una tarea en Tasks para generar un aviso. Sáltalo si no quieres Opciones de desarrollador; la bandeja de notificaciones sigue funcionando.");
        put("tuthuawei", "華為 EMUI / HarmonyOS", "华为 EMUI / HarmonyOS", "Huawei EMUI / HarmonyOS", "Huawei EMUI / HarmonyOS", "Huawei EMUI / HarmonyOS", "Huawei EMUI / HarmonyOS");
        put("tuthuaweibody",
                "1. 設定 → 應用程式 → Tasks → 通知：開啟允許通知和鎖屏通知。\n2. 設定 → 電池 → 啟動管理 → Tasks：改手動管理，自啟動、關聯啟動、背景活動全部開啟。",
                "1. 设置 → 应用程序 → Tasks → 通知：开启允许通知和锁屏通知。\n2. 设置 → 电池 → 启动管理 → Tasks：改手动管理，自启动、关联启动、后台活动全部开启。",
                "1. Settings → Apps → Tasks → Notifications: allow notifications and lock-screen notifications.\n2. Settings → Battery → App launch → Tasks: manage manually and turn on auto-launch, secondary launch and run in background.",
                "1. 設定 → アプリ → Tasks → 通知：通知とロック画面通知を許可。\n2. 設定 → バッテリー → アプリ起動 → Tasks：手動管理にして自動起動、二次起動、バックグラウンド実行をすべてオン。",
                "1. 설정 → 앱 → Tasks → 알림: 알림과 잠금 화면 알림 허용.\n2. 설정 → 배터리 → 앱 실행 → Tasks: 수동 관리로 바꾸고 자동 실행, 보조 실행, 백그라운드 실행 모두 켜기.",
                "1. Ajustes → Aplicaciones → Tasks → Notificaciones: permite avisos y en pantalla de bloqueo.\n2. Ajustes → Batería → Inicio de aplicaciones → Tasks: gestión manual y activa inicio automático, secundario y en segundo plano.");
        put("tutpixel", "原生 Android / Pixel", "原生 Android / Pixel", "Stock Android / Pixel", "素の Android / Pixel", "순정 Android / Pixel", "Android puro / Pixel");
        put("tutpixelbody",
                "1. 設定 → 應用程式 → Tasks → 通知：開啟所有通知。\n2. 同一頁電池選「不受限制」。\n3. 設定 → 通知 → 鎖定螢幕上的通知：選顯示所有內容。",
                "1. 设置 → 应用程序 → Tasks → 通知：开启所有通知。\n2. 同一页电池选「不受限制」。\n3. 设置 → 通知 → 锁定屏幕上的通知：选显示所有内容。",
                "1. Settings → Apps → Tasks → Notifications: turn on all notifications.\n2. On the same page set Battery to Unrestricted.\n3. Settings → Notifications → Notifications on lock screen: show all content.",
                "1. 設定 → アプリ → Tasks → 通知：すべての通知をオン。\n2. 同じ画面でバッテリーを「制限なし」に。\n3. 設定 → 通知 → ロック画面の通知：すべての内容を表示。",
                "1. 설정 → 앱 → Tasks → 알림: 모든 알림 켜기.\n2. 같은 화면에서 배터리를 제한 없음으로 설정.\n3. 설정 → 알림 → 잠금 화면 알림: 모든 콘텐츠 표시.",
                "1. Ajustes → Aplicaciones → Tasks → Notificaciones: activa todos los avisos.\n2. En la misma pantalla, Batería: Sin restricciones.\n3. Ajustes → Notificaciones → En pantalla de bloqueo: mostrar todo el contenido.");
        put("pasttimetitle", "時間已經過去了", "时间已经过去了", "That time has passed",
                "その時刻は過ぎています", "이미 지난 시간입니다", "Esa hora ya pasó");
        put("pasttimebody",
                "你選的時間已經過去了，同步日曆／同步鬧鐘沒辦法提醒過去的時間。請改成未來的時間，或者先在這一頁把「同步日曆」和「同步鬧鐘」關掉，再重新儲存這件任務。",
                "你选的时间已经过去了，同步日历／同步闹钟没办法提醒过去的时间。请改成未来的时间，或者先在这一页把「同步日历」和「同步闹钟」关掉，再重新保存这件任务。",
                "The time you picked is in the past, so Sync calendar / Sync alarm cannot remind you. Pick a future time, or turn off Sync calendar and Sync alarm on this page first, then save the task again.",
                "選んだ時刻は過ぎているため、カレンダー同期／アラーム同期では通知できません。未来の時刻に変えるか、この画面でカレンダー同期とアラーム同期をオフにしてから保存し直してください。",
                "선택한 시간이 이미 지나 캘린더 동기화/알람 동기화로 알릴 수 없습니다. 미래 시간으로 바꾸거나, 이 화면에서 캘린더 동기화와 알람 동기화를 끈 뒤 다시 저장하세요.",
                "La hora elegida ya pasó, así que Sinc. calendario / Sinc. alarma no pueden avisarte. Elige una hora futura o desactiva Sinc. calendario y Sinc. alarma en esta pantalla y guarda la tarea de nuevo.");
        put("stats", "統計", "统计", "Statistics", "統計", "통계", "Estadísticas");
        put("langopt", "語言 Language", "语言 Language",
                "Language", "言語 Language", "언어 Language", "Idioma Language");
        put("darklightopt", "深淺模式", "深浅模式", "Dark / light mode",
                "ダーク／ライトモード", "다크/라이트 모드", "Modo oscuro / claro");
        put("darkcur", "現在：深色", "现在：深色", "Now: Dark",
                "現在：ダーク", "현재: 다크", "Ahora: oscuro");
        put("lightcur", "現在：淺色", "现在：浅色", "Now: Light",
                "現在：ライト", "현재: 라이트", "Ahora: claro");
        put("followdark", "跟隨系統", "跟随系统", "Follow system",
                "システムに従う", "시스템 따르기", "Seguir el sistema");
        put("lightmode", "淺色模式", "浅色模式", "Light mode",
                "ライトモード", "라이트 모드", "Modo claro");
        put("obdarkt", "深淺模式", "深浅模式", "Dark / light",
                "ダーク／ライト", "다크/라이트", "Oscuro / claro");
        put("obdarkb", "跟隨系統、淺色還是深色？隨時可在設定裡改", "跟随系统、浅色还是深色？随时可在设置里改",
                "Follow the system, light, or dark? Change anytime in Settings",
                "システム、ライト、ダーク？設定でいつでも変更できます",
                "시스템, 라이트, 다크? 설정에서 언제든 변경 가능",
                "¿Sistema, claro u oscuro? Cámbialo cuando quieras en Ajustes");
        put("darkmode", "深色模式", "深色模式", "Dark mode",
                "ダークモード", "다크 모드", "Modo oscuro");
        put("tutorial", "重新看新手教學", "重新看新手教学", "Replay tutorial",
                "チュートリアルを再表示", "튜토리얼 다시 보기", "Ver tutorial");
        put("about", "關於 Tasks", "关于 Tasks", "About Tasks", "Tasks について", "Tasks 정보", "Acerca de Tasks");
        put("settingsub", "統計、語言、主題風格、深色模式都在這裡", "统计、语言、主题风格、深色模式都在这里",
                "Statistics, language, theme and dark mode live here",
                "統計・言語・テーマ・ダークモードはこちら",
                "통계, 언어, 테마, 다크 모드가 여기에 있어요",
                "IA, estadísticas, idioma y modo oscuro están aquí");
        put("darkon", "已開啟", "已开启", "On", "オン", "켜짐", "Activado");
        put("darkoff", "已關閉", "已关闭", "Off", "オフ", "꺼짐", "Desactivado");
        put("aboutbody", "開源離線待辦 App\n資料存手機本地\n支援日曆提醒與桌面小工具",
                "开源离线待办 App\n数据存手机本地\n支持日历提醒与桌面小组件",
                "Open-source offline todo app.\nData stays on your phone.\nCalendar reminders and a home-screen widget included.",
                "オープンソースのオフラインTodoアプリ\nデータは端末内のみ",
                "오픈소스 오프라인 할 일 앱\n데이터는 휴대폰에만 저장",
                "App de tareas sin conexión y de código abierto.\nLos datos quedan en tu teléfono.");
        put("version", "版本 v", "版本 v", "Version v", "バージョン v", "버전 v", "Versión v");
        put("previewbadge", "預覽版", "预览版", "Preview",
                "プレビュー版", "미리보기", "Vista previa");
        put("author", "作者：XIAO KE CHEN", "作者：XIAO KE CHEN", "Author: XIAO KE CHEN",
                "作者：XIAO KE CHEN", "제작자: XIAO KE CHEN", "Autor: XIAO KE CHEN");
        put("contact", "聯絡主要小可辰開發工程師", "联系主要小可辰开发工程师", "Contact lead developer \u5c0f\u53ef\u8fb0", "\u5c0f\u53ef\u8fb0\uff08主任開発者\uff09への連絡", "수석 개발자 \u5c0f\u53ef\u8fb0 연락처", "Contactar al desarrollador principal \u5c0f\u53ef\u8fb0");
        put("themesong", "\uD83C\uDFB5 Tasks 主題歌", "\uD83C\uDFB5 Tasks 主题歌", "\uD83C\uDFB5 Tasks theme song", "\uD83C\uDFB5 Tasks テーマソング", "\uD83C\uDFB5 Tasks 테마송", "\uD83C\uDFB5 Canción de Tasks");
        put("cocreators", "共同創作", "共同创作", "Co-creators", "共同制作者", "공동 제작자", "Cocreadores");
        put("roletester", "產品測試員·測試員", "产品测试员·测试员", "Product tester · Tester", "製品テスター・テスター", "제품 테스터 · 테스터", "Tester de producto · Tester");
        put("rolelead", "主體開發設計師·主體開發工程師", "主体开发设计师·主体开发工程师", "Lead designer · Lead developer", "主任デザイナー・主任開発者", "수석 디자이너 · 수석 개발자", "Diseñador principal · Desarrollador principal");
        put("waterline", "水生萬物", "水生万物", "Water & Life", "水と命", "물과 생명", "Agua y vida");
        put("newyear", "新年快樂", "新年快乐", "Happy New Year", "あけましておめでとうございます", "새해 복 많이 받으세요", "Feliz Año Nuevo");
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
                "隱私權政策\n\n最後更新：2026 年 12 月 24 日\n\n1. 資料儲存\nTasks 是離線優先的待辦 App。你建立的任務、分類、日期與設定，全部只儲存在你的手機本地（SharedPreferences），不會上傳到作者或任何伺服器。\n\n2. 不收集個人資料\n本 App 不要求註冊帳號，不收集姓名、電話、電子郵件、位置或裝置識別碼，也沒有廣告與第三方追蹤分析。\n\n3. 網路\n本 App 只有在你主動點「檢查更新」時才會連線到 GitHub 查看新版本；除此之外不傳送任何任務資料。\n\n4. 日曆與通知權限\n日曆權限只用於把任務（包括你填的地點）加入你的系統日曆並設定提醒；通知權限只用於任務到期提醒；同步鬧鐘開啟時，任務名稱與到期時間會寫入你手機的鬧鐘 App。都可以在編輯任務頁逐件關閉。權限不會用於其他用途，你可隨時在系統設定中撤銷。\n\n5. 開源\nTasks 為開源軟體，你可以檢視原始碼，確認上述資料處理方式。\n\n6. 政策變更\n本政策如有更新，會隨 App 新版本公布，並更新上方日期。\n\n如有疑問，請聯絡作者 XIAO KE CHEN。",
                "隐私政策\n\n最后更新：2026 年 12 月 24 日\n\n1. 数据存储：任务与设置全部只存手机本地，不上传任何服务器。\n2. 不收集个人资料：无需注册，没有广告与第三方追踪。\n3. 网络：只有你主动点「检查更新」时才连接 GitHub 查看新版本，其余时间不传送任务数据。\n4. 日历与通知权限仅用于加入日历与到期提醒，可随时在系统设置撤销。\n5. 本 App 为开源软件，可检视原始码确认数据处理方式。\n6. 政策更新会随新版本公布。\n\n如有疑问，请联系作者 XIAO KE CHEN。",
                "Privacy Policy\n\nLast updated: December 24, 2026\n\n1. Data storage\nTasks is an offline-first todo app. Your tasks, categories, dates and settings are stored only on your phone (SharedPreferences) and are never uploaded to the author or any server.\n\n2. No personal data collection\nNo account is required. The app does not collect your name, phone, email, location or device identifiers, and contains no ads or third-party tracking.\n\n3. Network\nThe app connects to GitHub only when you tap \u201cCheck for updates\u201d. No task data is sent anywhere at any other time.\n\n4. Calendar and notification permissions\nCalendar permission is used only to add a task (including any location you typed) to your system calendar with a reminder; notification permission is used only for due reminders. Both syncs can be turned off per task in the edit dialog. You may revoke them anytime in system settings.\n\n5. Open source\nTasks is open source; you can inspect the code to verify the above.\n\n6. Changes\nUpdates to this policy will be published with new app versions.\n\nQuestions: contact the author, XIAO KE CHEN.",
                "プライバシーポリシー\n\nタスクと設定は端末内にのみ保存され、サーバーへ送信されません。アカウント登録は不要で、個人情報の収集、広告、追跡はありません。ネットワーク接続は「更新を確認」をタップしたときにGitHubへ接続する場合のみです。カレンダーと通知の権限は、タスクの追加と期限通知にのみ使われます。本アプリはオープンソースです。",
                "개인정보 처리방침\n\n작업과 설정은 휴대폰에만 저장되며 서버로 전송되지 않습니다. 계정 등록이 필요 없고 개인정보 수집, 광고, 추적이 없습니다. 네트워크는 업데이트 확인을 눌렀을 때 GitHub에 연결하는 경우에만 사용됩니다. 캘린더와 알림 권한은 일정 추가와 마감 알림에만 사용됩니다. 이 앱은 오픈소스입니다.",
                "Política de privacidad\n\nTus tareas y ajustes se guardan solo en tu teléfono y nunca se suben a ningún servidor. No se requiere cuenta ni se recopilan datos personales; no hay anuncios ni rastreo. La red solo se usa para consultar GitHub cuando tocas «Buscar actualizaciones». Los permisos de calendario y notificaciones solo sirven para añadir tareas y avisos. La app es de código abierto.");
        put("termsbody",
                "用戶協議\n\n最後更新：2026 年 12 月 24 日\n\n1. 服務內容\nTasks 是由 XIAO KE CHEN 開發的免費開源待辦 App，提供離線任務管理與日曆提醒功能。\n\n2. 開源授權\n本 App 為開源軟體，你可以依其開源授權自由使用、研究與分享原始碼；再發布時請保留原作者署名。\n\n3. 按現狀提供\n本 App 按「現狀」提供，不附任何明示或默示保證。作者不保證功能永遠可用、不中斷或完全無錯誤。因使用本 App 造成的資料遺失或其他損失，作者不承擔責任，重要資料請自行備份。\n\n4. 用戶責任\n你應合法使用本 App。\n\n5. 第三方服務\n系統日曆與 GitHub 更新檢查為第三方服務，其條款與政策適用於你對該等服務的使用。\n\n6. 協議變更\n本協議如有更新，會隨 App 新版本公布；繼續使用即視為同意更新後的協議。\n\n點「開始使用」即表示你已閱讀並同意本協議與隱私權政策。",
                "用户协议\n\n最后更新：2026 年 12 月 24 日\n\n1. Tasks 是 XIAO KE CHEN 开发的免费开源待办 App，提供离线任务管理与日历提醒。\n2. 你可依开源授权使用与分享原始码，再发布请保留作者署名。\n3. 本 App 按「现状」提供，不附任何保证；数据遗失等损失作者不承担责任，重要数据请自行备份。\n4. 请合法使用本 App。\n5. 系统日历与 GitHub 更新检查为第三方服务，适用其各自条款。\n6. 协议更新会随新版本公布，继续使用即视为同意。\n\n点「开始使用」即表示同意本协议与隐私政策。",
                "Terms of Use\n\nLast updated: December 24, 2026\n\n1. Service\nTasks is a free, open-source todo app by XIAO KE CHEN, with offline task management and calendar reminders.\n\n2. Open-source licence\nYou may use, study and share the source code under its open-source licence; keep the author attribution when redistributing.\n\n3. Provided as is\nThe app is provided \"as is\" without warranties of any kind. The author does not guarantee uninterrupted or error-free operation and is not liable for data loss or other damages. Back up important data yourself.\n\n4. Your responsibilities\nUse the app lawfully.\n\n5. Third-party services\nThe system calendar and GitHub update check are third-party services governed by their own terms.\n\n6. Changes\nUpdates will be published with new versions; continued use means acceptance.\n\nBy tapping \"Get started\" you agree to these terms and the Privacy Policy.",
                "利用規約\n\nTasks は XIAO KE CHEN による無料のオープンソースTodoアプリです。本アプリは「現状のまま」提供され、保証はありません。データ損失等について作者は責任を負いません。法令を守ってご利用ください。「はじめる」をタップすると本規約とプライバシーポリシーに同意したことになります。",
                "이용 약관\n\nTasks는 XIAO KE CHEN이 만든 무료 오픈소스 할 일 앱입니다. 앱은 \"있는 그대로\" 제공되며 보증이 없습니다. 데이터 손실 등에 대해 제작자는 책임지지 않습니다. 법을 지켜 사용하세요. \"시작하기\"를 누르면 본 약관과 개인정보 처리방침에 동의한 것으로 봅니다.",
                "Términos de uso\n\nTasks es una app gratuita y de código abierto de XIAO KE CHEN. Se ofrece «tal cual», sin garantías; el autor no responde por pérdida de datos. Úsala conforme a la ley. Al tocar «Empezar» aceptas estos términos y la Política de privacidad.");
        put("setlang", "設定您的語言", "设置您的语言", "Set your language",
                "言語を設定", "언어 설정", "Configura tu idioma");
        put("current", "（當前）", "（当前）", " (current)", "（現在）", " (현재)", " (actual)");
        put("ok", "好", "好", "OK", "OK", "확인", "Vale");
        put("prev", "上一頁", "上一页", "Back", "戻る", "이전", "Atrás");
        put("next", "下一步", "下一步", "Next", "次へ", "다음", "Siguiente");
        put("start", "開始使用", "开始使用", "Get started", "はじめる", "시작하기", "Empezar");
        put("obslogan", "XKC TASKS 已煥然一新", "XKC TASKS 已焕然一新", "XKC TASKS, refreshed",
                "XKC TASKSが新しくなりました", "새로워진 XKC TASKS", "XKC TASKS, renovado");
        put("obline2", "已煥然一新", "已焕然一新", "refreshed",
                "新しくなりました", "새로워졌어요", "renovado");
        put("obwelcome", "歡迎使用 XKC TASKS", "欢迎使用 XKC TASKS", "Welcome to XKC TASKS",
                "XKC TASKSへようこそ", "XKC TASKS에 오신 것을 환영합니다", "Bienvenido a XKC TASKS");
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
        put("ob1t", "新增任務", "新增任务", "Add a task",
                "タスク追加", "작업 추가", "Añade una tarea");
        put("ob1b", "點右下角 + 新增任務，輸入標題，再選分類、優先級、重複和日期。點任務可以編輯。",
                "点右下角 + 新增任务，输入标题，再选分类、优先级、重复和日期。点任务可以编辑。",
                "Tap the + button to add a task: type a title, then pick category, priority, repeat and date. Tap a task to edit it.",
                "右下の + でタスク追加：タイトルを入力し、カテゴリ・優先度・繰り返し・日付を選択。タスクをタップで編集できます。",
                "오른쪽 아래 + 를 눌러 작업 추가: 제목 입력 후 분류·우선순위·반복·날짜 선택. 작업을 눌러 편집하세요.",
                "Toca + para añadir una tarea: escribe el título y elige categoría, prioridad, repetición y fecha. Toca una tarea para editarla.");
        put("ob2t", "底部欄", "底部栏", "The bottom bar",
                "下部バー", "하단 바", "La barra inferior");
        put("ob2b", "底部欄兩個分頁：任務看清單（上方有日曆檢視按鈕）、設定裡有統計、語言、主題和深淺模式。",
                "底部栏两个分页：任务看清单（上方有日历视图按钮）、设置里有统计、语言、主题和深浅模式。",
                "Bottom bar: Tasks for your list (calendar view button at the top), and Settings holds statistics, language, theme and dark / light mode.",
                "下部バー：タスク一覧（上部にカレンダー表示ボタン）、設定（統計・言語・テーマ・ダーク／ライト）。",
                "하단 바: 작업 목록(상단에 달력 보기 버튼), 설정(통계·언어·테마·다크/라이트 모드).",
                "Barra inferior: Tareas (botón de calendario arriba) y Ajustes (estadísticas, idioma, tema y modo oscuro/claro).");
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
        put("historycleared", "歷史記錄已清除", "历史记录已清除", "History cleared",
                "履歴を消去しました", "기록을 지웠습니다", "Historial borrado");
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
                "v3.0.3\n• 七種語言同步：關於頁主題歌、共同創作與職位跟隨語言\n• 關於頁新增水生萬物\n\nv3.0.2\n• 新增啟動配置動畫\n• 新增垃圾桶：刪除先移到垃圾桶，可還原\n• 新增清單項目：任務下可列清單打勾\n\nv3.0.1\n• 修復了一些已知問題\n• 修復了一些通知問題\n• 新增同步鬧鐘與日曆\n• 新增地點\n• 分類支持自定義\n\nv3.0.0\n• 全面換上 Material 3 Expressive：跟隨系統配色、大圓角形狀、強調字體與彈簧動畫\n• 液態玻璃升級顆粒版：玻璃面帶細膩顆粒質感，底欄與 + 按鈕一樣可以拖、可以彈\n• 預設語言跟隨系統，第一次打開就是你手機的語言\n• 移除 AI 提問功能，App 更輕、更專注，資料一樣只存手機本地\n• 支援 Android 17，設定頁圖標放大、深淺模式改名，新增「夜霧藍」主題風格；深淺模式可跟隨系統，小工具即時跟隨深淺切換\n\nv2.5.0\n• 全 App 液態玻璃：更透的玻璃面、邊緣折射高光與浮動膠囊底欄，深色模式一樣可讀\n\nv2.4.0\n• 修復了一些已知問題\n\nv2.3.0\n• 開屏嚮導新增主題風格選擇（奶油黃／藍／綠／紫／粉／青），選完即時套用\n• 設定新增「添加桌面小工具」：先彈說明再一鍵加到桌面，桌面沒跳出系統確認時有手動添加步驟\n• 「檢查更新」與「重新看新手教學」移入關於頁（設定 → 關於 Tasks），在關於頁內直接檢查，不閃跳\n• 全 App 毛玻璃效果：半透明卡片、漸層背景與柔光色塊，深色模式一樣可讀\n• AI 提問可解析日期：跟 AI 說「明天9點開會」「下週三期末考」「1/14選課」，會建立任務、提醒並加入本機日曆（+ 按鈕不解析，不影響手動新增）\n• 發布改用 release 打包（非除錯版），簽名沿用同一把鑰匙，可直接覆蓋升級\n• 取消子任務功能\n\nv2.2.0\n• 全新 App 圖示：藍色清單勾勾，關於頁 logo 同步換新\n• 任務可以左右滑：右滑完成／取消完成，左滑刪除\n• 新增桌面小工具，顯示今日任務\n• 設定可以匯出／匯入 JSON 備份（唔包 API Key）\n• 任務可左右滑動：右滑完成／取消完成，左滑刪除\n• 新增桌面小工具，顯示今日任務\n• 設定可匯出／匯入 JSON 備份（不含 API Key）\n• 設定頁頂部揮動 logo 動畫改為靜態新 logo；關於頁新增 GitHub 連結\n• AI 提問歷史記錄本地保存，重開還在，可清空\n• 切換語言平滑淡入淡出，不再閃屏\n• 加入日曆優先本機／系統日曆，不再預設 Google 帳戶日曆\n\nv2.1.0\n• 首頁刪除新增待辦區，改右下角 + 按鈕彈窗新增，任務直接顯示\n• 時鐘縮小；語言/主題改圓角主題彈窗\n• 所有彈窗統一圓角主題 UI（刪除/統計/更新/下載進度/API Key/日期時間選擇）\n• 修復深色模式編輯彈窗變白、日曆檢視文字看不清\n• 刪除本地自然語言日期解析，新增任務改用選日期與膠囊選擇；保留 AI 提問\n\nv2.0.0 正式版\n• 正式版發布，預覽時代結束\n• 新增粵語，七大語言，語言選項加國旗\n• 新增主題風格（奶油黃／藍／綠／紫／粉／青），設定裡切換\n• 首頁大字顯示星期、日期與時間，隨語言與主題\n• 關於頁 logo 放大；移除設定裡重複的 API Key 列\n• 修復語言按鈕文字對齊；修復 Android 15+/17 貼頂部太近（NeKo 回報）\n\nv1.1.4 (build)\n• 預覽版（最新預覽版），正式版之後陸續發布\n• 關於頁最下面新增 X、Discord、Telegram 聯絡連結\n• 圖標調大為中等尺寸\n\nv1.1.3\n• 所有圖標換成 morphicons 線條圖標，每個選項都有圖標\n• 底部菜單切換圖標彈簧變形動畫\n\nv1.1.2\n• 修復點「下載並安裝」閃退、後台沒下載\n• 下載顯示進度，失敗會顯示原因\n\nv1.1.1\n• 設定改底部菜單分頁，揮動 SVG\n• 新增 App 內檢查更新與更新日誌\n• 修復關於頁大空白\n\nv1.0.0\n• 首版發布",
                "v3.0.3\n• 七种语言同步：关于页主题歌、共同创作与职位跟随语言\n• 关于页新增水生万物\n\nv3.0.2\n• 新增启动配置动画\n• 新增垃圾桶：删除先移到垃圾桶，可还原\n• 新增清单项目：任务下可列清单打勾\n\nv3.0.1\n• 修复了一些已知问题\n• 修复了一些通知问题\n• 新增同步闹钟与日历\n• 新增地点\n• 分类支持自定义\n\nv3.0.0\n• 全面换上 Material 3 Expressive：跟随系统配色、大圆角形状、强调字体与弹簧动画\n• 液态玻璃升级颗粒版：玻璃面带细腻颗粒质感，底栏与 + 按钮一样可以拖、可以弹\n• 默认语言跟随系统，第一次打开就是你手机的语言\n• 移除 AI 提问功能，App 更轻、更专注，数据一样只存手机本地\n• 支持 Android 17，设置页图标放大、深浅模式改名，新增「夜雾蓝」主题风格；深浅模式可跟随系统，小组件即时跟随深浅切换\n\nv2.5.0\n• 全 App 液态玻璃：更透的玻璃面、边缘折射高光与浮动胶囊底栏，深色模式一样可读\n\nv2.4.0\n• 修复了一些已知问题\n\nv2.3.0\n• 开屏向导新增主题风格选择（奶油黄／蓝／绿／紫／粉／青），选完即时套用\n• 设置新增「添加桌面小组件」：先弹说明再一键加到桌面，桌面没跳出系统确认时有手动添加步骤\n• 「检查更新」和「重新看新手教学」移至关于页（设置 → 关于 Tasks）\n• 全 App 毛玻璃效果：半透明卡片、渐层背景与柔光色块，深色模式一样可读\n• AI 提问可解析日期：跟 AI 说「明天9点开会」「下周三期末考」「1/14选课」，会创建任务、提醒并加入本机日历（+ 按钮不解析，不影响手动新增）\n• 发布改用 release 打包（非调试版），签名沿用同一把钥匙，可直接覆盖升级\n• 取消子任务功能\n\nv2.2.0\n• 全新 App 图标：蓝色清单勾勾，关于页 logo 同步换新\n• 任务可左右滑动：右滑完成／取消完成，左滑删除\n• 新增桌面小工具，显示今日任务\n• 设置可导出／导入 JSON 备份（不含 API Key）\n• 设置页顶部挥动 logo 动画改为静态新 logo；关于页新增 GitHub 链接\n• AI 提问历史记录本地保存，重开还在，可清空\n• 切换语言平滑淡入淡出，不再闪屏\n• 加入日历优先本机／系统日历，不再默认 Google 账户日历\n\nv2.1.0\n• 首页删除新增待办区，改右下角 + 按钮弹窗新增，任务直接显示\n• 时钟缩小；语言/主题改圆角主题弹窗\n• 所有弹窗统一圆角主题 UI（删除/统计/更新/下载进度/API Key/日期时间选择）\n• 修复深色模式编辑弹窗变白、日历视图文字看不清\n• 删除本地自然语言日期解析，新增任务改用选日期与胶囊选择；保留 AI 提问\n\nv2.0.0 正式版\n• 正式版发布，预览时代结束\n• 新增粤语，七大语言，语言选项加国旗\n• 新增主题风格（奶油黄／蓝／绿／紫／粉／青），设置里切换\n• 首页大字显示星期、日期与时间，随语言与主题\n• 关于页 logo 放大；移除设置里重复的 API Key 列\n• 修复语言按钮文字对齐；修复 Android 15+/17 贴顶部太近（NeKo 回报）\n\nv1.1.4 (build)\n• 预览版（最新预览版），正式版之后陆续发布\n• 关于页最下面新增 X、Discord、Telegram 联系链接\n• 图标调大为中等尺寸\n\nv1.1.3\n• 所有图标换成 morphicons 线条图标，每个选项都有图标\n• 底部菜单切换图标弹簧变形动画\n\nv1.1.2\n• 修复点「下载并安装」闪退、后台没下载\n• 下载显示进度，失败会显示原因\n\nv1.1.1\n• 设置改底部菜单分页，挥动 SVG\n• 新增 App 内检查更新与更新日志\n• 修复关于页大空白\n\nv1.0.0\n• 首版发布",
                "v3.0.3\n• Seven languages in sync: About theme song, co-creators and roles follow your language\n• Added Water gives life to all things to About\n\nv3.0.2\n• Added startup setup animation\n• Added trash bin: deleted tasks can be restored\n• Added checklist items under a task\n\nv3.0.1\n• Fixed some known issues\n• Fixed some notification issues\n• Added alarm and calendar sync\n• Added location\n• Custom categories supported\n\nv3.0.0\n• Material 3 Expressive throughout: dynamic colour, larger expressive shapes, emphasized type and spring motion\n• Granular liquid glass: a fine, faint grain texture (clear glass, not frosted acrylic) over every glass surface; the bottom bar and + button still drag and spring\n• Language follows your system by default on first launch\n• AI Ask removed: lighter and more focused, data still stays on your phone\n• Android 17 support; larger Settings icons, a clearer dark / light mode label, a new Night mist blue theme, dark/light following the system, and a widget that follows dark/light instantly\n\nv2.5.0\n• Liquid glass across the app: clearer glass surfaces, refractive edge highlights and a floating capsule bottom bar, readable in dark mode\n\nv2.4.0\n• Fixed some known issues\n\nv2.3.0\n• Onboarding now asks for a theme style (cream / blue / green / purple / pink / teal), applied instantly\n• Settings now has \u201cAdd home-screen widget\u201d: explains first, then pins today's-tasks widget in one tap (manual steps if the launcher shows no system confirmation)\n• “Check for updates” and “Replay tutorial” moved into About (Settings → About Tasks); checking happens inside About with no flashing\n• Frosted-glass look across the app: translucent cards, gradient background and soft colour blobs, readable in dark mode\n• AI Ask parses dates: say \u201ctomorrow 9am meeting\u201d and it creates the task, sets a reminder and adds it to the local calendar (the + button does not parse)\n• Releases are now release builds (not debuggable), signed with the same key so upgrades install over the old version\n• Subtasks removed\n\nv2.2.0\n• New app icon: blue checklist with checkmarks; About logo updated to match\n• Swipe tasks: right to complete/undo, left to delete\n• Home-screen widget showing tasks due today\n• Export/import JSON backup in Settings (API keys excluded)\n• Waving logo at the top of Settings replaced with the static new logo; GitHub link added to About\n• AI Ask history saved on this phone, kept on reopen, can be cleared\n• Language switching crossfades smoothly, no screen flash\n• Add to calendar prefers the local/system calendar, not a Google account calendar\n\nv2.1.0\n• Home add-form removed: floating + button opens add dialog, tasks shown first\n• Smaller clock; rounded themed language/theme pickers\n• All dialogs unified in rounded themed UI (delete / stats / update / download progress / API key / date & time picker)\n• Fixed white edit dialog and unreadable calendar text in dark theme\n• Removed local natural-language date parsing; pick date/category in the add dialog. AI Ask kept\n\nv2.0.0\n• First stable release; the preview era ends\n• Cantonese added: 7 languages, flags on language options\n• Theme styles (cream / blue / green / purple / pink / teal) in Settings\n• Big weekday, date and time on the home screen, following language and theme\n• Bigger About logo; removed duplicate API Key row in Settings\n• Fixed language button alignment and edge-to-edge top spacing (reported by NeKo)\n\nv1.1.4 (build)\n• Preview (latest preview); stable releases will follow\n• X, Discord and Telegram contact links at the bottom of the About page\n• Icons enlarged to medium size\n\nv1.1.3\n• All icons replaced with morphicons-style line icons, every option has an icon\n• Bottom menu icon spring morph animation\n\nv1.1.2\n• Fixed crash / no download when tapping Download & install\n• Download progress; errors are shown\n\nv1.1.1\n• Settings bottom-menu tab, waving SVG\n• In-app update check and changelog\n• Fixed About page blank area\n\nv1.0.0\n• First release",
                "v3.0.3\n• 7言語を同期：概要のテーマソング、共同制作者、役割が言語に追従\n• 概要に水は万物を育むを追加\n\nv3.0.2\n• 起動セットアップアニメーションを追加\n• ゴミ箱を追加：削除したタスクを復元可能\n• タスク下のチェックリスト項目を追加\n\nv3.0.1\n• 既知の問題をいくつか修正\n• 通知の問題をいくつか修正\n• アラームとカレンダーの同期を追加\n• 場所を追加\n• カテゴリのカスタムに対応\n\nv3.0.0\n• Material 3 Expressive 全面採用：ダイナミックカラー、大きな形状、強調タイポグラフィ、スプリングモーション\n• 粒状リキッドグラス：ガラス面に細かな粒感、下部バーと＋ボタンはドラッグと弾みそのまま\n• 初回起動時の言語はシステム言語に追従\n• AI質問を削除：軽く、集中できるアプリに。データは端末内のみ\n• Android 17 対応。設定アイコンを拡大し、ダーク／ライト表示を分かりやすく\n\nv2.5.0\n• アプリ全体にリキッドグラス：より透明なガラス面、縁の屈折ハイライト、浮遊カプセル型ボトムバー。ダークモードでも読みやすく\n\nv2.4.0\n• 既知の問題をいくつか修正しました\n\nv2.3.0\n• Onboarding theme style picker, applied instantly\n• Settings: add the home-screen widget in one tap (manual steps if the launcher does not support pinning)\n• Check for updates and Replay tutorial moved into About (Settings → About Tasks), no flashing\n• Frosted-glass look across the app, readable in dark mode\n• AI Ask parses dates and creates tasks with reminders and local-calendar events\n• Release builds (not debuggable), same signing key for upgrades\n• Subtasks removed\n\nv2.2.0\n• New app icon (blue checklist); About logo updated\n• Swipe tasks: right to complete/undo, left to delete\n• Home-screen widget showing tasks due today\n• Export/import JSON backup in Settings (API keys excluded)\n• Static new logo at the top of Settings; GitHub link added to About\n• AI Ask history saved on this phone, kept on reopen, can be cleared\n• Language switching crossfades smoothly, no flash\n• Add to calendar prefers the local/system calendar, not a Google account calendar\n\nv2.1.0\n• Floating + add button, smaller clock, dark dialog/calendar fix\n• All dialogs use rounded themed UI\n\nv2.0.0\n• 正式版リリース\n• 広東語追加、7言語、国旗付き\n• テーマスタイル追加\n• ホームに曜日・日付・時刻を大きく表示\n• 概要ロゴ拡大、設定の重複APIキー行を削除\n• 言語ボタン整列と上部余白を修正\n\nv1.1.4 (build)\n• プレビュー版（最新プレビュー）。正式版は順次公開予定\n• 概要ページ最下部に X・Discord・Telegram リンク追加\n• アイコンを中サイズに拡大\n\nv1.1.3\n• 全アイコンを morphicons 風ラインアイコンに、全項目にアイコン\n• 下部メニューのスプリング変形アニメーション\n\nv1.1.2\n• ダウンロード時のクラッシュを修正\n• 進捗表示とエラー表示\n\nv1.1.1\n• 設定タブ、SVGアニメーション\n• アプリ内更新確認\n\nv1.0.0\n• 初版",
                "v3.0.3\n• 7개 언어 동기화: 정보 페이지 테마송, 공동 제작자, 역할이 언어를 따릅니다\n• 정보 페이지에 물은 만물을 기른다 추가\n\nv3.0.2\n• 시작 설정 애니메이션 추가\n• 휴지통 추가: 삭제한 작업 복원 가능\n• 작업 아래 체크리스트 항목 추가\n\nv3.0.1\n• 알려진 문제 몇 가지 수정\n• 알림 문제 몇 가지 수정\n• 알람 및 캘린더 동기화 추가\n• 장소 추가\n• 사용자 지정 분류 지원\n\nv3.0.0\n• Material 3 Expressive 전면 적용: 동적 색상, 큰 도형, 강조 타이포그래피, 스프링 모션\n• 입자 리퀴드 글래스: 유리 표면에 고운 입자 질감, 하단 바와 + 버튼의 드래그와 탄성은 그대로\n• 첫 실행 언어는 시스템 언어를 따릅니다\n• AI 질문 제거: 더 가볍고 집중된 앱, 데이터는 휴대폰에만 저장\n• Android 17 지원, 설정 아이콘 확대와 다크/라이트 모드 이름 개선\n\nv2.5.0\n• 앱 전체 리퀴드 글래스: 더 투명한 유리 표면, 가장자리 굴절 하이라이트와 떠 있는 캡슐형 하단 바, 다크 모드에서도 읽기 쉽게\n\nv2.4.0\n• 알려진 문제 몇 가지를 수정했습니다\n\nv2.3.0\n• Onboarding theme style picker, applied instantly\n• Settings: add the home-screen widget in one tap (manual steps if the launcher does not support pinning)\n• Check for updates and Replay tutorial moved into About (Settings → About Tasks), no flashing\n• Frosted-glass look across the app, readable in dark mode\n• AI Ask parses dates and creates tasks with reminders and local-calendar events\n• Release builds (not debuggable), same signing key for upgrades\n• Subtasks removed\n\nv2.2.0\n• New app icon (blue checklist); About logo updated\n• Swipe tasks: right to complete/undo, left to delete\n• Home-screen widget showing tasks due today\n• Export/import JSON backup in Settings (API keys excluded)\n• Static new logo at the top of Settings; GitHub link added to About\n• AI Ask history saved on this phone, kept on reopen, can be cleared\n• Language switching crossfades smoothly, no flash\n• Add to calendar prefers the local/system calendar, not a Google account calendar\n\nv2.1.0\n• Floating + add button, smaller clock, dark dialog/calendar fix\n• All dialogs use rounded themed UI\n\nv2.0.0\n• 정식 버전 출시\n• 광둥어 추가, 7개 언어, 국기 표시\n• 테마 스타일 추가\n• 홈에 요일·날짜·시간 크게 표시\n• 정보 로고 확대, 설정의 중복 API 키 행 제거\n• 언어 버튼 정렬과 상단 여백 수정\n\nv1.1.4 (build)\n• 미리보기(최신 미리보기), 정식 버전은 이후 순차 출시\n• 정보 페이지 맨 아래 X·Discord·Telegram 링크 추가\n• 아이콘을 중간 크기로 확대\n\nv1.1.3\n• 모든 아이콘 morphicons 스타일, 모든 항목에 아이콘\n• 하단 메뉴 스프링 변형 애니메이션\n\nv1.1.2\n• 다운로드 시 충돌 수정\n• 진행률 및 오류 표시\n\nv1.1.1\n• 설정 탭, SVG 애니메이션\n• 앱 내 업데이트 확인\n\nv1.0.0\n• 첫 출시",
                "v3.0.3\n• Siete idiomas en sincronía: canción, cocreadores y roles de Acerca de siguen tu idioma\n• Añadido El agua da vida a todo en Acerca de\n\nv3.0.2\n• Añadida animación de configuración inicial\n• Papelera: las tareas eliminadas se pueden restaurar\n• Elementos de lista bajo una tarea\n\nv3.0.1\n• Corregidos algunos problemas conocidos\n• Corregidos algunos problemas de notificaciones\n• Añadida sincronización de alarma y calendario\n• Añadido lugar\n• Categorías personalizadas compatibles\n\nv3.0.0\n• Material 3 Expressive en toda la app: color dinámico, formas más grandes, tipografía enfatizada y movimiento con muelles\n• Cristal líquido granular: textura fina de grano sobre cada superficie de cristal\n• El idioma sigue al sistema por defecto en el primer inicio\n• Preguntar a la IA eliminado: más ligera y centrada, los datos siguen en tu teléfono\n• Compatible con Android 17; iconos de Ajustes más grandes y modo oscuro / claro más claro\n\nv2.5.0\n• Cristal líquido en toda la app: superficies más transparentes, brillos de refracción en los bordes y barra inferior flotante en cápsula, legible en modo oscuro\n\nv2.4.0\n• Corregidos algunos problemas conocidos\n\nv2.3.0\n• Onboarding theme style picker, applied instantly\n• Settings: add the home-screen widget in one tap (manual steps if the launcher does not support pinning)\n• Check for updates and Replay tutorial moved into About (Settings → About Tasks), no flashing\n• Frosted-glass look across the app, readable in dark mode\n• AI Ask parses dates and creates tasks with reminders and local-calendar events\n• Release builds (not debuggable), same signing key for upgrades\n• Subtasks removed\n\nv2.2.0\n• New app icon (blue checklist); About logo updated\n• Swipe tasks: right to complete/undo, left to delete\n• Home-screen widget showing tasks due today\n• Export/import JSON backup in Settings (API keys excluded)\n• Static new logo at the top of Settings; GitHub link added to About\n• AI Ask history saved on this phone, kept on reopen, can be cleared\n• Language switching crossfades smoothly, no flash\n• Add to calendar prefers the local/system calendar, not a Google account calendar\n\nv2.1.0\n• Floating + add button, smaller clock, dark dialog/calendar fix\n• All dialogs use rounded themed UI\n\nv2.0.0\n• Primera versión estable\n• Cantonés añadido: 7 idiomas con banderas\n• Estilos de tema en Ajustes\n• Día, fecha y hora en grande en el inicio\n• Logo de Acerca de más grande; fila API Key duplicada eliminada\n• Alineación de idioma y margen superior corregidos\n\nv1.1.4 (build)\n• Vista previa (última vista previa); las versiones estables llegarán después\n• Enlaces de X, Discord y Telegram al final de Acerca de\n• Iconos ampliados a tamaño mediano\n\nv1.1.3\n• Todos los iconos estilo morphicons, cada opción con icono\n• Animación elástica en el menú inferior\n\nv1.1.2\n• Corregido el cierre al descargar\n• Progreso y errores visibles\n\nv1.1.1\n• Pestaña de ajustes, SVG animado\n• Actualización en la app\n\nv1.0.0\n• Primera versión");
        put("themeopt", "主題風格", "主题风格", "Theme style", "テーマ", "테마 스타일", "Estilo de tema");
        put("theme0", "奶油黃", "奶油黄", "Cream yellow", "クリームイエロー", "크림 옐로", "Amarillo crema");
        put("theme1", "藍色", "蓝色", "Blue", "ブルー", "블루", "Azul");
        put("theme2", "綠色", "绿色", "Green", "グリーン", "그린", "Verde");
        put("theme3", "紫色", "紫色", "Purple", "パープル", "퍼플", "Morado");
        put("theme4", "粉色", "粉色", "Pink", "ピンク", "핑크", "Rosa");
        put("theme5", "青色", "青色", "Teal", "ティール", "틸", "Verde azulado");
        put("followlang", "跟隨系統語言", "跟随系统语言", "Follow system language", "システム言語に従う", "시스템 언어 따르기", "Seguir el idioma del sistema");
        put("theme6", "跟隨系統配色", "跟随系统配色", "Dynamic colour", "システム配色", "시스템 색상", "Color dinámico");
        put("theme7", "夜霧藍", "夜雾蓝", "Night mist blue", "ナイトミストブルー", "나이트 미스트 블루", "Azul niebla nocturna");
        put("swipecomplete", "完成", "完成", "Done", "完了", "완료", "Hecho");
        put("swipeuncomplete", "取消完成", "取消完成", "Undo done", "未完了に戻す", "완료 취소", "Deshacer");
        put("taskdeleted", "已刪除任務", "已删除任务", "Task deleted", "タスクを削除しました", "작업이 삭제되었습니다", "Tarea eliminada");
        put("trash", "垃圾桶", "垃圾桶", "Trash", "ゴミ箱", "휴지통", "Papelera");
        put("trashempty", "垃圾桶是空的", "垃圾桶是空的", "Trash is empty", "ゴミ箱は空です", "휴지통이 비어 있습니다", "La papelera está vacía");
        put("trashintro", "刪除的任務先放在這裡，30 天後自動永久刪除。", "删除的任务先放在这里，30 天后自动永久删除。", "Deleted tasks stay here and are permanently removed after 30 days.", "削除したタスクはここに置かれ、30日後に完全に削除されます。", "삭제한 작업은 여기에 보관되며 30일 후 영구 삭제됩니다.", "Las tareas eliminadas se quedan aquí y se borran para siempre tras 30 días.");
        put("restore", "還原", "还原", "Restore", "復元", "복원", "Restaurar");
        put("permdelete", "永久刪除", "永久删除", "Delete forever", "完全に削除", "영구 삭제", "Eliminar para siempre");
        put("permdeleteask", "確定永久刪除這件任務？無法還原。", "确定永久删除这件任务？无法还原。", "Permanently delete this task? This cannot be undone.", "このタスクを完全に削除しますか？元に戻せません。", "이 작업을 영구 삭제할까요? 되돌릴 수 없습니다.", "¿Eliminar esta tarea para siempre? No se puede deshacer.");
        put("emptytrash", "清空垃圾桶", "清空垃圾桶", "Empty trash", "ゴミ箱を空にする", "휴지통 비우기", "Vaciar papelera");
        put("emptytrashask", "確定永久刪除垃圾桶裡的 %d 件任務？", "确定永久删除垃圾桶里的 %d 件任务？", "Permanently delete all %d tasks in trash?", "ゴミ箱の %d 件を完全に削除しますか？", "휴지통의 작업 %d개를 영구 삭제할까요?", "¿Eliminar para siempre las %d tareas de la papelera?");
        put("movedtotrash", "已移到垃圾桶", "已移到垃圾桶", "Moved to trash", "ゴミ箱に移動しました", "휴지통으로 이동했습니다", "Movida a la papelera");
        put("restored", "已還原任務", "已还原任务", "Task restored", "タスクを復元しました", "작업을 복원했습니다", "Tarea restaurada");
        put("checklist", "清單項目", "清单项目", "Checklist", "チェックリスト", "체크리스트", "Lista");
        put("checklisthint", "新增清單項目", "新增清单项目", "Add a checklist item", "チェックリスト項目を追加", "체크리스트 항목 추가", "Añade un elemento de la lista");
        put("additem", "加入", "加入", "Add", "追加", "추가", "Añadir");
        put("checklistprogress", "清單 %d/%d", "清单 %d/%d", "Checklist %d/%d", "チェック %d/%d", "체크 %d/%d", "Lista %d/%d");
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
    /** Display name of a task category, custom name when cat == 5. */
    private String catName(Task task) {
        if (task.cat == 5 && task.customCat != null
                && !task.customCat.trim().isEmpty()) return task.customCat.trim();
        return cats()[clamp(task.cat, 0, 4)];
    }
    /** Clean a user-typed category name; empty stays empty (not saved). */
    private static String cleanCustomCat(String raw) {
        if (raw == null) return "";
        String v = raw.replace('\u0001', ' ').replace('\n', ' ').trim();
        return v.length() > 20 ? v.substring(0, 20).trim() : v;
    }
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
        YUE.put("customcat", "自定義");
        YUE.put("customcathint", "輸入分類名稱");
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
        YUE.put("location", "地點");
        YUE.put("locationhint", "地點（可以唔填）");
        YUE.put("synccal", "同步日曆提醒");
        YUE.put("syncalarm", "同步鬧鐘提醒");
        YUE.put("synccalshort", "同步日曆");
        YUE.put("syncalarmshort", "同步鬧鐘");
        YUE.put("pickdatefirst", "請先揀日期，再開啟同步日曆同同步鬧鐘");
        YUE.put("cleardate", "清除日期");
        YUE.put("notifdenied", "通知權限未開，鬧鐘提醒唔會彈出，可以喺系統設定開返");
        YUE.put("clockfail", "搵唔到鬧鐘 App，同步唔到系統鬧鐘，通知提醒照常");
        YUE.put("notifhelp", "通知唔顯示？");
        YUE.put("notifopen", "開啟通知");
        YUE.put("bgopen", "開啟後台運行");
        YUE.put("stateon", "已開啟");
        YUE.put("stateoff", "未開啟");
        YUE.put("notifgoto", "去開啟");
        YUE.put("settingfail", "開唔到系統設定，請去手機設定入面手動開啟");

        YUE.put("selectall", "全選");
        YUE.put("selectedcount", "揀咗 %d 件");
        YUE.put("batchcomplete", "完成揀咗嘅");
        YUE.put("batchuncomplete", "取消完成");
        YUE.put("batchdeleteask", "確定刪除揀咗嘅 %d 件任務？");
        YUE.put("batchcategory", "改分類");
        YUE.put("back", "返去");
        YUE.put("notifpageintro", "通知唔出現，通常係系統擋住咗通知或者後台運行。先用上面兩個掣直達系統設定開啟，再跟下面你部手機系統嘅教程檢查一次。選單名可能因版本唔同有少少分別。");
        YUE.put("tutxiaomi", "小米 HyperOS / MIUI");
        YUE.put("tutxiaomibody", "1. 設定 → 應用設定 → 應用管理 → Tasks → 通知管理：開允許通知同鎖屏通知。\n2. 同一頁開自啟動。\n3. 省電策略揀「無限制」。");
        YUE.put("tutvivo", "vivo / iQOO OriginOS");
        YUE.put("tutvivobody", "1. 設定 → 通知與狀態欄 → 應用通知管理 → Tasks：開允許通知、浮動通知同鎖定螢幕通知。\n2. 設定 → 電池 → 背景耗電管理 → Tasks：揀允許背景高耗電。\n3. 應用管理入面開 Tasks 嘅自啟動。");
        YUE.put("tutoppo", "OPPO / OnePlus ColorOS");
        YUE.put("tutoppobody", "1. 設定 → 通知與狀態欄 → Tasks：開允許通知同鎖屏顯示。\n2. 設定 → 應用管理 → Tasks → 耗電管理：開允許背景活動同自啟動。");
        YUE.put("tutsamsung", "三星 One UI");
        YUE.put("tutsamsungbody", "1. 設定 → 應用程式 → Tasks → 通知：開允許通知。\n2. 同一頁電池揀「不受限制」。\n3. 設定 → 通知 → 鎖定螢幕：開顯示通知，揀顯示內容。選單名唔同時喺設定搜「鎖定螢幕」。\n4. Now Bar（One UI 7 以上先有）冇出現 Tasks 嗰陣（進階）：先喺設定搜「版本號碼」連撳七次開開發人員選項，再搜「開放所有應用程式即時通知」並開啟，返去 Tasks 新增或者編輯一件任務觸發通知。唔想開開發人員選項可以跳過，通知欄常駐唔受影響。");
        YUE.put("tuthuawei", "華為 EMUI / HarmonyOS");
        YUE.put("tuthuaweibody", "1. 設定 → 應用程式 → Tasks → 通知：開允許通知同鎖屏通知。\n2. 設定 → 電池 → 啟動管理 → Tasks：改手動管理，自啟動、關聯啟動、背景活動全部開。");
        YUE.put("tutpixel", "原生 Android / Pixel");
        YUE.put("tutpixelbody", "1. 設定 → 應用程式 → Tasks → 通知：開晒所有通知。\n2. 同一頁電池揀「不受限制」。\n3. 設定 → 通知 → 鎖定螢幕上嘅通知：揀顯示所有內容。");
        YUE.put("pasttimetitle", "時間已經過咗");
        YUE.put("pasttimebody", "你揀嘅時間已經過咗，同步日曆／同步鬧鐘冇辦法提醒過去嘅時間。請改做未來嘅時間，或者先喺呢一頁將「同步日曆」同「同步鬧鐘」閂咗，再重新儲存呢件任務。");
        YUE.put("stats", "統計");
        YUE.put("langopt", "語言 Language");
        YUE.put("darklightopt", "深淺模式");
        YUE.put("darkcur", "而家：深色");
        YUE.put("lightcur", "而家：淺色");
        YUE.put("followdark", "跟隨系統");
        YUE.put("lightmode", "淺色模式");
        YUE.put("obdarkt", "深淺模式");
        YUE.put("obdarkb", "跟隨系統、淺色定深色？隨時可以喺設定改");
        YUE.put("darkmode", "深色模式");
        YUE.put("tutorial", "重新睇新手教學");
        YUE.put("about", "關於 Tasks");
        YUE.put("settingsub", "統計、語言、主題風格、深色模式都喺呢度");
        YUE.put("darkon", "已開啟");
        YUE.put("darkoff", "已關閉");
        YUE.put("aboutbody", "開源離線待辦 App\n資料存手機本地\n支援日曆提醒同桌面小工具");
        YUE.put("version", "版本 v");
        YUE.put("previewbadge", "預覽版");
        YUE.put("author", "作者：XIAO KE CHEN");
        YUE.put("contact", "聯絡主要小可辰開發工程師");
        YUE.put("themesong", "\uD83C\uDFB5 Tasks 主題歌");
        YUE.put("cocreators", "共同創作");
        YUE.put("waterline", "水生萬物");
        YUE.put("roletester", "產品測試員·測試員");
        YUE.put("rolelead", "主體開發設計師·主體開發工程師");
        YUE.put("newyear", "新年快樂");
        YUE.put("discordserver", "Discord 服務器");
        YUE.put("telegramgroup", "Telegram 交流群");
        YUE.put("privacy", "私隱政策");
        YUE.put("terms", "用戶協議");
        YUE.put("close", "關閉");
        YUE.put("agreehint", "撳「開始使用」即表示你同意用戶協議同私隱政策。");
        YUE.put("privacybody", "私隱政策\n\n最後更新：2026 年 12 月 24 日\n\n1. 資料儲存：任務同設定全部只存手機本地，唔會上傳去任何伺服器。\n2. 唔收集個人資料：唔使註冊，冇廣告同第三方追蹤。\n3. 網絡：只有你主動撳「檢查更新」嗰陣先會連去 GitHub 睇新版本，其他時間唔會傳送任務資料。\n4. 日曆同通知權限只用嚟加入日曆同到期提醒；同步鬧鐘開咗嗰陣，任務名稱同時會寫入手機鬧鐘 App，可以隨時喺系統設定撤銷。\n5. 呢個 App 係開源軟件，可以睇原始碼確認資料點處理。\n6. 政策更新會跟新版本公布。\n\n有疑問請聯絡作者 XIAO KE CHEN。");
        YUE.put("termsbody", "用戶協議\n\n最後更新：2026 年 12 月 24 日\n\n1. Tasks 係 XIAO KE CHEN 開發嘅免費開源待辦 App，提供離線任務管理同日曆提醒。\n2. 你可以跟開源授權使用同分享原始碼，再發布請保留作者署名。\n3. 本 App 按「現狀」提供，唔附任何保證；資料遺失等損失作者唔承擔責任，重要資料請自己備份。\n4. 請合法使用本 App。\n5. 系統日曆同 GitHub 更新檢查係第三方服務，跟返佢哋自己嘅條款。\n6. 協議更新會跟新版本公布，繼續使用即視為同意。\n\n撳「開始使用」即表示同意本協議同私隱政策。");
        YUE.put("setlang", "設定你嘅語言");
        YUE.put("current", "（而家）");
        YUE.put("ok", "好");
        YUE.put("prev", "上一頁");
        YUE.put("next", "下一步");
        YUE.put("start", "開始使用");
        YUE.put("obslogan", "XKC TASKS 煥然一新啦");
        YUE.put("obline2", "煥然一新啦");
        YUE.put("obwelcome", "歡迎使用 XKC TASKS");
        YUE.put("ob0t", "設定你嘅語言");
        YUE.put("ob0b", "揀介面語言，之後隨時可以喺設定入面切換。");
        YUE.put("obthemet", "揀主題風格");
        YUE.put("obthemeb", "揀一個鍾意嘅顏色，藍色、綠色都得，之後隨時可以喺設定入面切換。");
        YUE.put("ob1t", "新增任務");
        YUE.put("ob1b", "撳右下角 + 新增任務，輸入標題，再揀分類、優先級、重複同日期。撳任務可以編輯。");
        YUE.put("ob2t", "底部欄");
        YUE.put("ob2b", "底部欄兩個分頁：任務睇清單（上面有日曆檢視按鈕）、設定入面有統計、語言、主題風格同深淺模式。");
        YUE.put("ob3t", "完成！");
        YUE.put("ob3b", "你學識喇。任務存手機本地，撳任務隔籬嘅日曆圖標可以加入系統日曆並提早通知。開始使用啦！");
        YUE.put("statstitle", "統計");
        YUE.put("statsbody", "總任務 %d 件\n已完成 %d 件（%d%%）\n今日到期 %d 件\n已逾期 %d 件");
        YUE.put("aicalcreated", "已經建立任務「%s」，到期 %s，已經加入本機日曆「%s」，會提醒你。");
        YUE.put("aicalcreatednocal", "已經建立任務「%s」，到期 %s，會提醒你。日曆仲未加入，可以撳任務隔籬嘅日曆圖標加入本機日曆。");
        YUE.put("aicalexists", "已經有呢件任務喇：「%s」，到期 %s，冇重複建立。");
        YUE.put("aicalneedtitle", "日期我明喇，但要做乜呢？例如講「聽日9點開會」。");
        YUE.put("historycleared", "歷史記錄已清除");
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
        YUE.put("changelogbody", "v3.0.3\n• 七種語言同步：關於頁主題歌、共同創作同職位跟隨語言\n• 關於頁新增水生萬物\n\nv3.0.2\n• 新增啟動配置動畫\n\nv3.0.1\n• 修復咗一啲已知問題\n• 修復咗一啲通知問題\n• 新增同步鬧鐘同日曆\n• 新增地點\n• 分類支援自定義\n\nv3.0.0\n• 全面換上 Material 3 Expressive：跟隨系統配色、大圓角形狀、強調字體同彈簧動畫\n• 液態玻璃升級顆粒版：玻璃面有細膩顆粒質感，底欄同 + 按鈕一樣可以拖、可以彈\n• 預設語言跟隨系統，第一次打開就係你手機嘅語言\n• 移除 AI 提問功能，App 更輕、更專注，資料一樣只存手機本地\n• 支援 Android 17，設定頁圖標放大、深淺模式改名\n\nv2.5.0\n• 全 App 液態玻璃：更透嘅玻璃面、邊緣折射高光同浮動膠囊底欄，深色模式一樣睇得清\n\nv2.4.0\n• 修復咗一啲已知問題\n\nv2.3.0\n• 開屏嚮導新增主題風格選擇，揀完即時套用\n• 設定新增「加桌面小工具」：先彈說明再一撳加到桌面，桌面冇跳出系統確認時有手動步驟\n• 「檢查更新」同「重新睇新手教學」搬入關於頁（設定 → 關於 Tasks），喺關於頁入面直接檢查，唔閃跳\n• 全 App 毛玻璃效果，深色模式一樣睇得清\n• AI 提問識解析日期：講「聽日9點開會」就會建立任務、提醒同加入本機日曆\n• 發布改用 release 打包，簽名沿用同一把鑰匙，可以直接覆蓋升級\n• 取消子任務功能\n\nv2.2.0\n• 全新 App 圖示：藍色清單勾勾，關於頁 logo 同步換新\n• 設定頁頂部改靜態新 logo；關於頁新增 GitHub 連結\n• AI 提問歷史記錄本地保存，重開還在，可清空\n• 揀語言平滑淡入淡出，唔再閃屏\n• 加入日曆優先本機／系統日曆，唔再預設 Google 帳戶日曆\n\nv2.1.0\n• 首頁刪除新增待辦區，改右下角 + 按鈕彈窗新增\n• 時鐘縮小；修復深色模式編輯彈窗變白、日曆檢視文字睇唔清\n• 所有彈窗統一圓角主題 UI\n• 刪除本地自然語言日期解析，新增任務改用揀日期同膠囊選擇；保留 AI 提問\n\nv2.0.0 正式版\n• 正式版發布，預覽時代結束\n• 新增粵語，七大語言，語言選項加國旗\n• 新增主題風格（奶油黃／藍／綠／紫／粉／青），設定入面切換\n• 首頁大字顯示星期、日期同時間，跟語言同主題\n• 關於頁 logo 放大；移除設定入面重複嘅 API Key 列\n• 修復語言按鈕文字對齊；修復貼頂部太近（NeKo 回報）\n\nv1.1.4 (build)\n• 最後一次預覽版\n• 關於頁新增 X、Discord、Telegram 聯絡連結\n• 圖標調大為中等尺寸\n\nv1.1.3\n• 所有圖標換成 morphicons 線條圖標\n\nv1.1.2\n• 修復下載閃退\n\nv1.1.1\n• 設定改底部菜單分頁，新增檢查更新\n\nv1.0.0\n• 首版發布");
        YUE.put("themeopt", "主題風格");
        YUE.put("theme0", "奶油黃");
        YUE.put("theme1", "藍色");
        YUE.put("theme2", "綠色");
        YUE.put("theme3", "紫色");
        YUE.put("theme4", "粉色");
        YUE.put("theme5", "青色");
        YUE.put("followlang", "跟隨系統語言");
        YUE.put("theme6", "跟隨系統配色");
        YUE.put("theme7", "夜霧藍");
        YUE.put("swipecomplete", "完成");
        YUE.put("swipeuncomplete", "取消完成");
        YUE.put("taskdeleted", "已刪除任務");
        YUE.put("trash", "垃圾桶");
        YUE.put("trashempty", "垃圾桶係空嘅");
        YUE.put("trashintro", "刪咗嘅任務先放喺呢度，30 日後自動永久刪除。");
        YUE.put("restore", "還原"); YUE.put("permdelete", "永久刪除");
        YUE.put("permdeleteask", "確定永久刪除呢件任務？冇得還原。");
        YUE.put("emptytrash", "清空垃圾桶");
        YUE.put("emptytrashask", "確定永久刪除垃圾桶入面嘅 %d 件任務？");
        YUE.put("movedtotrash", "已移到垃圾桶"); YUE.put("restored", "已還原任務");
        YUE.put("checklist", "清單項目"); YUE.put("checklisthint", "新增清單項目");
        YUE.put("additem", "加入"); YUE.put("checklistprogress", "清單 %d/%d");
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
    // Dynamic colour (theme 6) uses the phone's whole Material You
    // palette, not just the accent: system neutral tones drive the
    // background, cards and text, so a slate-blue system palette (for
    // example) tints the entire app slate blue-grey, matching the
    // wallpaper-derived colours the system itself uses.
    private int textC() {
        if (dynamicTheme()) {
            return getColor(dark ? android.R.color.system_neutral1_50
                    : android.R.color.system_neutral1_900);
        }
        return dark ? 0xFFE8EAED : 0xFF202124;
    }
    private int mutedC() {
        if (themeIdx == 7 && dark) return 0xFFB9C0D4;
        if (dynamicTheme()) {
            return getColor(dark ? android.R.color.system_neutral2_200
                    : android.R.color.system_neutral2_700);
        }
        return dark ? 0xFFB4BAC0 : 0xFF5F6368;
    }
    private int cardC() {
        if (themeIdx == 7 && dark) return 0xFF2E3444;
        if (dynamicTheme()) {
            return getColor(dark ? android.R.color.system_neutral1_800
                    : android.R.color.system_neutral1_0);
        }
        return dark ? 0xFF2D2E30 : 0xFFFFFFFF;
    }
    // Theme styles: cream yellow / blue / green / purple / pink / teal /
    // dynamic colour. Index 6 is Material You dynamic colour (Android 12+:
    // primary tone 40 in light, tone 80 in dark, from the wallpaper seed);
    // below Android 12 it falls back to the blue seed values in the arrays.
    private static final int[] THEME_ACCENTS =
            {0xFFB7791F, 0xFF0B57D0, 0xFF146C2E, 0xFF6750A4, 0xFFB3265E, 0xFF00696D, 0xFF0B57D0, 0xFF4A5FA5};
    private static final int[] THEME_SOFT_LIGHT =
            {0xFFFFF3C4, 0xFFD3E3FD, 0xFFC4EED0, 0xFFEADDFF, 0xFFFCE4EC, 0xFFCCECEF, 0xFFD3E3FD, 0xFFDCE3FA};
    private static final int[] THEME_SOFT_DARK =
            {0xFF4A3A12, 0xFF2C3E5A, 0xFF1E3A28, 0xFF4A4458, 0xFF4A1F33, 0xFF173F45, 0xFF2C3E5A, 0xFF3A4668};
    private static final int[] THEME_BG_LIGHT =
            {0xFFFFFBEB, 0xFFF8F9FA, 0xFFF4FAF5, 0xFFFAF5FF, 0xFFFFF5F8, 0xFFF2FAFB, 0xFFF8F9FA, 0xFFEEF1F8};
    private static final String[] THEME_DOTS = {"🟡", "🔵", "🟢", "🟣", "🩷", "🩵", "🎨", "🌫️"};
    // Display order in pickers: dynamic colour (6) first, then the
    // fixed styles, night mist blue (7) last. Stored indices unchanged.
    private static final int[] THEME_ORDER = {6, 0, 1, 2, 3, 4, 5, 7};
    private boolean dynamicTheme() {
        return themeIdx == 6 && Build.VERSION.SDK_INT >= 31;
    }
    private int accent() {
        if (dynamicTheme()) {
            return getColor(dark ? android.R.color.system_accent1_200
                    : android.R.color.system_accent1_600);
        }
        return THEME_ACCENTS[themeIdx];
    }
    /** Accent for text/icons sitting on glass: in dark mode the raw
     *  accent is too dark against the grey bubble (selected tab label
     *  was nearly invisible), so lift it toward white. */
    private int accentOnGlass() {
        return dark ? mixColor(accent(), Color.WHITE, 0.55f) : accent();
    }
    private int accentSoft() {
        if (dynamicTheme()) {
            return getColor(dark ? android.R.color.system_accent1_700
                    : android.R.color.system_accent1_100);
        }
        return dark ? THEME_SOFT_DARK[themeIdx] : THEME_SOFT_LIGHT[themeIdx];
    }
    private int chipC() {
        if (themeIdx == 7 && dark) return 0xFF3A4258;
        if (dynamicTheme()) {
            return getColor(dark ? android.R.color.system_neutral2_800
                    : android.R.color.system_neutral2_100);
        }
        return dark ? 0xFF3C4043 : mixColor(accentSoft(), Color.WHITE, 0.55f);
    }
    private int bgC() {
        if (themeIdx == 7 && dark) return 0xFF232733;
        if (dynamicTheme()) {
            return getColor(dark ? android.R.color.system_neutral1_900
                    : android.R.color.system_neutral1_50);
        }
        return dark ? 0xFF202124 : THEME_BG_LIGHT[themeIdx];
    }

    private Drawable bg(int color, float radius) {
        // Liquid-glass accent surface: bright top-left sheen falling
        // into the colour, with a light rim and fine grain, instead of
        // a flat fill.
        float r = expressiveRadius(radius);
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{mixColor(color, Color.WHITE, 0.34f), color,
                        mixColor(color, Color.BLACK, 0.10f)});
        g.setCornerRadius(r);
        g.setStroke(1, withAlpha(Color.WHITE, 0x30));
        return new LayerDrawable(new Drawable[]{g, new GrainDrawable(r, dark)});
    }

    /** Speech-bubble tag: pill body with a small triangle tail on
     *  the left-middle side, pointing left toward the version text.
     *  The tail lives in the left tailW pixels of the bounds, so
     *  the TextView adds that much extra left padding and the
     *  text stays centred in the body, clear of the tail. */
    private class SpeechBubbleDrawable extends Drawable {
        private final int color;
        private final float tailW;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        SpeechBubbleDrawable(int color, float tailW) {
            this.color = color;
            this.tailW = tailW;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1f);
            rim.setColor(withAlpha(Color.WHITE, 0x30));
        }
        @Override public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            float tail = Math.min(tailW, b.width() * 0.25f);
            RectF body = new RectF(b.left + tail, b.top, b.right, b.bottom);
            float radius = body.height() / 2f;
            Path shape = new Path();
            shape.addRoundRect(body, radius, radius, Path.Direction.CW);
            // Tail: base tucked into the body's left edge in its
            // middle, tip pointing left,
            // toward the version text beside the bubble.
            float tipY = body.top + body.height() * 0.50f;
            float baseX = body.left + body.height() * 0.35f;
            Path tailPath = new Path();
            tailPath.moveTo(baseX, body.top + body.height() * 0.28f);
            tailPath.lineTo(b.left, tipY);
            tailPath.lineTo(baseX, body.top + body.height() * 0.72f);
            tailPath.close();
            shape.op(tailPath, Path.Op.UNION);
            fill.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[]{mixColor(color, Color.WHITE, 0.34f), color,
                            mixColor(color, Color.BLACK, 0.10f)},
                    null, Shader.TileMode.CLAMP));
            canvas.drawPath(shape, fill);
            canvas.drawPath(shape, rim);
        }
        @Override public void setAlpha(int alpha) {
            fill.setAlpha(alpha);
            rim.setAlpha(alpha);
        }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            fill.setColorFilter(cf);
            rim.setColorFilter(cf);
        }
        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    /** M3 Expressive shape scale: larger corner radii than plain M3
     *  (large / extra-large tokens), pills stay pills. */
    private float expressiveRadius(float radius) {
        return radius >= 999f ? radius : radius * 1.4f;
    }

    /** Fine grain over a glass surface (granular liquid glass): a tiled
     *  noise bitmap clipped to the rounded shape, drawn at low alpha so
     *  text on top stays readable. Generated once, deterministic. */
    private static Bitmap grainTile;
    private static Bitmap grainTile() {
        if (grainTile == null) {
            int n = 128;
            grainTile = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            java.util.Random rnd = new java.util.Random(20261224L);
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    int v = rnd.nextInt(100);
                    int a = v < 46 ? 0 : (v < 86 ? 8 + rnd.nextInt(14)
                            : 4 + rnd.nextInt(8));
                    int c = v < 86 ? Color.WHITE : Color.BLACK;
                    grainTile.setPixel(x, y, (a << 24) | (c & 0x00FFFFFF));
                }
            }
        }
        return grainTile;
    }
    private static class GrainDrawable extends Drawable {
        private final float radius;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        GrainDrawable(float radius, boolean dark) {
            this.radius = radius;
            BitmapShader shader = new BitmapShader(grainTile(),
                    Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            android.graphics.Matrix grainScale = new android.graphics.Matrix();
            grainScale.setScale(0.55f, 0.55f); // finer grain
            shader.setLocalMatrix(grainScale);
            paint.setShader(shader);
            paint.setAlpha(dark ? 85 : 65);
        }
        @Override public void draw(Canvas canvas) {
            RectF rect = new RectF(getBounds());
            clip.reset();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(clip);
            canvas.drawRect(rect, paint);
            canvas.restoreToCount(save);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }
        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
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
        float r = expressiveRadius(radius);
        GradientDrawable body = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{
                        withAlpha(mixColor(base, Color.WHITE, dark ? 0.10f : 0.35f),
                                alphaTop),
                        withAlpha(mixColor(base, accentSoft(), 0.12f), alphaMid),
                        withAlpha(mixColor(base, accent(), 0.12f),
                                alphaBottom)});
        body.setCornerRadius(r);
        // Hairline rim only: user feedback (Samsung One UI as the
        // reference) was that a bright outline makes every surface
        // read as a separate block. Tone separates the cards now;
        // the rim is just a whisper of edge light.
        body.setStroke(1, withAlpha(
                dark ? Color.WHITE : mixColor(accent(), Color.WHITE, 0.45f),
                dark ? 0x2E : 0x40));
        // Granular liquid glass: fine grain layered over the body.
        return new LayerDrawable(new Drawable[]{body, new GrainDrawable(r, dark)});
    }
    private Drawable glassCard(float radius) { return glassBg(cardC(), radius); }
    /** Connected-list row: large outer corners, small inner corners. */
    private Drawable glassRow(boolean first, boolean last) {
        float outer = expressiveRadius(32f);
        float inner = expressiveRadius(10f);
        float top = first ? outer : inner;
        float bottom = last ? outer : inner;
        GradientDrawable body = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{withAlpha(mixColor(cardC(), Color.WHITE,
                                dark ? 0.10f : 0.35f), 0xFF),
                        withAlpha(mixColor(cardC(), accentSoft(), 0.12f), 0xFF),
                        withAlpha(mixColor(cardC(), accent(), 0.12f), 0xFF)});
        body.setCornerRadii(new float[]{top, top, top, top,
                bottom, bottom, bottom, bottom});
        body.setStroke(1, withAlpha(
                dark ? Color.WHITE : mixColor(accent(), Color.WHITE, 0.45f),
                dark ? 0x2E : 0x40));
        // Grain clipped to the outer radius is close enough visually.
        return new LayerDrawable(new Drawable[]{body,
                new GrainDrawable(outer, dark)});
    }
    private Drawable glassChip(float radius) { return glassBg(chipC(), radius); }
    /** Near-opaque glass for surfaces that sit over other text:
     *  dialogs, task rows (over the swipe backgrounds) and the
     *  bottom nav (over scrolling content). */
    private Drawable solidGlassCard(float radius) {
        return glassBg(cardC(), radius, 0xFF, 0xFF);
    }
    private Drawable pageBgDrawable() {
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{mixColor(bgC(), Color.BLACK, 0.25f),
                                mixColor(bgC(), accent(), 0.30f),
                                mixColor(bgC(), accent(), 0.12f)}
                     : new int[]{bgC(),
                                mixColor(bgC(), accentSoft(), 0.45f),
                                mixColor(bgC(), accent(), 0.08f)});
        return new LayerDrawable(new Drawable[]{gradient,
                new GrainDrawable(0f, dark)});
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
        int blobIdx = 0;
        for (int[] spec : specs) {
            View blob = new View(this);
            GradientDrawable g = new GradientDrawable();
            // M3 Expressive shape variety: mix ovals with a rounded
            // squircle-ish blob instead of uniform circles.
            if (blobIdx == 2) {
                g.setShape(GradientDrawable.RECTANGLE);
                g.setCornerRadius(dp(90));
            } else {
                g.setShape(GradientDrawable.OVAL);
            }
            blobIdx++;
            g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            int blobColor = blobIdx == 3
                    ? mixColor(accent(), 0xFFB3265E, 0.45f) : accent();
            g.setColors(new int[]{withAlpha(blobColor, spec[4]), withAlpha(blobColor, 0)});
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
        if (bold) {
            // M3 emphasized type: heavier weight for headlines/labels.
            v.setTypeface(Build.VERSION.SDK_INT >= 28
                    ? Typeface.create(Typeface.DEFAULT, 700, false)
                    : Typeface.DEFAULT_BOLD);
            v.setLetterSpacing(-0.01f);
        }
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
    // Font Awesome 4.7.0 icon font (assets/fonts, SIL OFL 1.1;
    // see assets/fonts/LICENSE.txt). Onboarding icons use FA
    // glyphs instead of self-drawn shapes.
    private Typeface faTypeface;
    private Typeface fa() {
        if (faTypeface == null) {
            try {
                faTypeface = Typeface.createFromAsset(getAssets(),
                        "fonts/fontawesome-webfont.ttf");
            } catch (Exception e) {
                faTypeface = Typeface.DEFAULT;
            }
        }
        return faTypeface;
    }
    private void compoundFa(TextView v, String glyph, int color) {
        int size = dp(20);
        Bitmap bmp = Bitmap.createBitmap(size, size,
                Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(fa());
        paint.setColor(color);
        paint.setTextSize(dp(17));
        paint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = paint.getFontMetrics();
        c.drawText(glyph, size / 2f,
                size / 2f - (fm.ascent + fm.descent) / 2f, paint);
        Drawable d = new android.graphics.drawable.BitmapDrawable(
                getResources(), bmp);
        d.setBounds(0, 0, size, size);
        v.setCompoundDrawables(d, null, null, null);
        v.setCompoundDrawablePadding(dp(8));
        if (v instanceof Button) {
            v.setGravity(Gravity.CENTER);
            v.post(() -> {
                if (v.getWidth() <= 0) return;
                float textW = v.getPaint().measureText(
                        v.getText() == null ? "" : v.getText().toString());
                int groupW = size + dp(8) + (int) Math.ceil(textW);
                int pad = Math.max(dp(14), (v.getWidth() - groupW) / 2);
                v.setPadding(pad, v.getPaddingTop(), pad,
                        v.getPaddingBottom());
            });
        }
    }
    private void compoundIcon(TextView v, int res, int color) {
        Drawable d = getDrawable(res);
        if (d == null) return;
        d = d.mutate();
        d.setTint(color);
        d.setBounds(0, 0, 56, 56);
        v.setCompoundDrawables(d, null, null, null);
        v.setCompoundDrawablePadding(18);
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
                int groupW = 56 + 18 + (int) Math.ceil(textW);
                int pad = Math.max(48, (v.getWidth() - groupW) / 2);
                v.setPadding(pad, v.getPaddingTop(), pad, v.getPaddingBottom());
            });
        }
    }
    /** Morph-style spring pop for tab icons. */
    private void morphPop(View v) {
        v.setScaleX(0.6f); v.setScaleY(0.6f); v.setRotation(-18f);
        v.animate().scaleX(1.15f).scaleY(1.15f).rotation(6f).setDuration(180)
                .setInterpolator(new OvershootInterpolator(2.6f))
                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).rotation(0f)
                        .setDuration(200).setInterpolator(new OvershootInterpolator(1.9f)).start())
                .start();
    }
    /** Stronger entry: rise + fade + slight scale, spring settle. */
    private void animateIn(View v, long delay) {
        final boolean wasClickable = v.isClickable();
        v.setClickable(false);
        v.postDelayed(() -> v.setClickable(wasClickable), delay + 300);
        v.setAlpha(0.8f);
        v.setTranslationY(30f);
        v.setScaleX(0.97f);
        v.setScaleY(0.97f);
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(delay).setDuration(400)
                .setInterpolator(new OvershootInterpolator(1.35f)).start();
    }
    /** Press squash with spring release; does not consume the touch. */
    private void pressable(View v) {
        v.setOnTouchListener((view, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                // Expressive press: shape squashes wider than tall.
                view.animate().scaleX(0.96f).scaleY(0.91f)
                        .setDuration(110).start();
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                    || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(360)
                        .setInterpolator(new OvershootInterpolator(2.4f)).start();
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


    /** Full-screen pages (About / changelog / legal / onboarding):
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
        TextView title = tv(text, 22, textC(), true);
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

    /** Map the system locale to one of the 7 app languages. */
    private int systemLang() {
        Locale loc = Locale.getDefault();
        String language = loc.getLanguage();
        if ("yue".equals(language)) return 2;
        if ("zh".equals(language)) {
            String script = "";
            try { script = loc.getScript(); } catch (Exception ignored) { }
            String country = loc.getCountry();
            if ("Hant".equals(script) || "TW".equals(country)
                    || "HK".equals(country) || "MO".equals(country)) return 0;
            return 1;
        }
        if ("ja".equals(language)) return 4;
        if ("ko".equals(language)) return 5;
        if ("es".equals(language)) return 6;
        return 3; // English for everything else
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Dark/light: follow the system by default (first in the
        // picker). One-time reset for v3.0.0: everyone starts on
        // follow-system; after that only the user's own pick in
        // the new picker changes it, never the app on its own.
        if (!prefs().getBoolean("darkModeV3", false)) {
            prefs().edit().putInt("darkMode", 0)
                    .putBoolean("darkModeV3", true).apply();
        }
        darkMode = prefs().getInt("darkMode", 0);
        if (darkMode < 0 || darkMode > 2) darkMode = 0;
        dark = resolveDark();
        prefs().edit().putBoolean("dark", dark).apply();
        // New installs start on dynamic colour; existing users keep
        // the theme style they already chose.
        themeIdx = prefs().getInt("themeIdx", 6);
        if (themeIdx < 0 || themeIdx >= THEME_ACCENTS.length) themeIdx = 6;
        // v3.0.0: first use follows the system language instead of
        // defaulting to Simplified Chinese. The choice is only saved
        // when the user picks a language themselves, so a fresh
        // install keeps following the system until then. Existing
        // users keep their saved language untouched.
        langFollowSystem = prefs().getBoolean("langFollow",
                !prefs().contains("langIdx"));
        if (langFollowSystem) {
            lang = systemLang();
            prefs().edit().putBoolean("langV2", true)
                    .putInt("langIdx", lang).apply();
        } else if (prefs().contains("langIdx")) {
            lang = prefs().getInt("langIdx", systemLang());
            // v2.0.0 inserted Cantonese at index 2; shift older choices.
            if (!prefs().getBoolean("langV2", false)) {
                if (lang >= 2) lang++;
                prefs().edit().putInt("langIdx", lang)
                        .putBoolean("langV2", true).apply();
            }
        } else {
            lang = systemLang();
            prefs().edit().putBoolean("langV2", true).apply();
        }
        if (lang < 0 || lang > 6) lang = systemLang();
        // One-time cleanup of the removed AI feature's local data.
        if (!prefs().getBoolean("aiRemovedV3", false)) {
            prefs().edit().putBoolean("aiRemovedV3", true)
                    .remove("aihistory1").remove("provider")
                    .remove("deepseekkey").remove("openaikey")
                    .remove("geminikey").apply();
        }
        load();
        ensureTaskIds();
        purgeOldTrash();
        save();
        // Re-arm every future reminder under the stable per-task
        // identity; this also cancels v3.0.0-era legacy alarms.
        for (Task task : tasks) scheduleReminder(task);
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
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshNotifStatus();
        if (Build.VERSION.SDK_INT >= 33) {
            for (int i = 0; i < permissions.length; i++) {
                if ("android.permission.POST_NOTIFICATIONS".equals(permissions[i])
                        && grantResults[i] != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    showMessageDialog(t("notifhelp"), t("notifdenied"),
                            t("notifgoto"), () -> openNotificationSettings(),
                            t("cancel"), null, false);
                }
            }
        }
    }

    @Override
    protected void onPause() {
        if (welcomeAnim != null) welcomeAnim.setRunning(false);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (welcomeAnim != null && welcomeAnim.getVisibility() == View.VISIBLE
                && welcomeAnim.isAttachedToWindow()) welcomeAnim.setRunning(true);
        // Follow-system: if the phone switched dark/light while we
        // were away, repaint at once instead of staying stale.
        if (darkMode == 0 && resolveDark() != dark) {
            dark = resolveDark();
            prefs().edit().putBoolean("dark", dark).apply();
            rebuildWithCrossfade();
        }
        // Back from the "install unknown apps" settings screen: continue installing.
        if (pendingUpdateApk != null && pendingUpdateApk.exists()
                && (Build.VERSION.SDK_INT < 26
                || getPackageManager().canRequestPackageInstalls())) {
            File apk = pendingUpdateApk;
            pendingUpdateApk = null;
            try { installApk(apk); } catch (Exception ignored) { }
        }
        TodayTasksWidget.updateAll(this);
        // Back from system notification / battery settings: re-read
        // the live status so 已開啟/未開啟 flips without a restart.
        refreshNotifStatus();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (darkMode == 0 && resolveDark() != dark) {
            dark = resolveDark();
            prefs().edit().putBoolean("dark", dark).apply();
            TodayTasksWidget.updateAll(this);
            rebuildWithCrossfade();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_BACKUP) exportBackupTo(uri);
        else if (requestCode == REQ_IMPORT_BACKUP) importBackupFrom(uri);
    }

    // Edge-to-edge (Android 15+/16, targetSdk 37): keep content clear of the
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
        root.setPadding(64, 48, 64, 280);
        scroll.addView(root);
        rootFrame.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (selectedTab == 1) {
            root.setPadding(64, 48, 64, 280);
            addSettingsContent(root);
            addBottomNav();
            return rootFrame;
        }

        // header
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv(t("mytasks"), 28, textC(), true);
        head.addView(title, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ImageView themeBtn = icon(dark ? R.drawable.ic_sun : R.drawable.ic_moon, 72, textC());
        themeBtn.setPadding(18, 18, 18, 18);
        themeBtn.setBackground(glassChip(999));
        themeBtn.setOnClickListener(v -> applyDarkMode(dark ? 1 : 2));
        pressable(themeBtn);
        head.addView(themeBtn);
        root.addView(head);

        // Supporting line under the title (M3 top app bar style):
        // time + weekday/date, no separate clock card.
        LinearLayout clockCard = new LinearLayout(this);
        clockCard.setOrientation(LinearLayout.HORIZONTAL);
        clockCard.setGravity(Gravity.CENTER_VERTICAL);
        clockCard.setPadding(4, 10, 4, 2);
        final TextView clockTime = tv("", 20, accentOnGlass(), true);
        clockTime.setSingleLine(true);
        final TextView clockDate = tv("", 14, mutedC(), false);
        clockDate.setPadding(20, 0, 0, 0);
        clockCard.addView(clockTime);
        clockCard.addView(clockDate);
        root.addView(clockCard);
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

        statsLine = tv("", 13, mutedC(), false);
        statsLine.setPadding(4, 6, 4, 10);
        statsLine.setLineSpacing(0, 1.3f);
        root.addView(statsLine);

        // search
        EditText search = new EditText(this);
        search.setHint(t("search"));
        search.setTextColor(textC());
        search.setHintTextColor(mutedC());
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(108, 28, 36, 28);
        search.setTextSize(15);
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
        searchRow.setBackground(glassChip(999));
        ImageView searchIcon = icon(R.drawable.ic_search, 56, mutedC());
        FrameLayout.LayoutParams searchIconLp =
                new FrameLayout.LayoutParams(56, 56);
        searchIconLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        searchIconLp.leftMargin = 32;
        searchRow.addView(searchIcon, searchIconLp);
        searchRow.addView(search, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(searchRow, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 16, 0, 8));

        // calendar view toggle
        TextView calBtn = tv(t("calview"), 14, accentOnGlass(), true);
        calBtn.setBackground(glassBg(accentSoft(), 999, 0xFF, 0xFF));
        calBtn.setPadding(34, 20, 34, 20);
        compoundIcon(calBtn, R.drawable.ic_calendar, accentOnGlass());
        pressable(calBtn);
        // Calendar toggle + small dynamic trash-bin icon at its
        // right (user screenshot, red-circled spot): Material trash
        // icon in a glass circle, count badge, gentle lid-wiggle
        // pulse while trash is non-empty; tap opens trash page.
        LinearLayout calRow = new LinearLayout(this);
        calRow.setOrientation(LinearLayout.HORIZONTAL);
        calRow.setGravity(Gravity.CENTER_VERTICAL);
        calRow.addView(calBtn, lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        int trashN = 0;
        for (Task task : tasks) if (task.trashedAt > 0) trashN++;
        FrameLayout trashBtn = new FrameLayout(this);
        trashBtn.setBackground(glassBg(accentSoft(), 999, 0xFF, 0xFF));
        trashBtn.setContentDescription(t("trash"));
        trashBtn.setClickable(true);
        trashBtn.setFocusable(true);
        pressable(trashBtn);
        ImageView trashIcon = icon(R.drawable.ic_trash, 64, accentOnGlass());
        trashIcon.setPadding(14, 14, 14, 14);
        FrameLayout.LayoutParams trashIconLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        trashIconLp.gravity = Gravity.CENTER;
        trashBtn.addView(trashIcon, trashIconLp);
        if (trashN > 0) {
            TextView badge = tv(String.valueOf(trashN), 11, Color.WHITE, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(bg(0xFFD93025, 999));
            badge.setPadding(12, 2, 12, 2);
            badge.setMinWidth(36);
            FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.gravity = Gravity.TOP | Gravity.END;
            trashBtn.addView(badge, badgeLp);
            // Subtle wiggle/pulse loop while non-empty; stops when
            // the view leaves the window (rebuild / tab switch).
            final Runnable[] wiggle = new Runnable[1];
            wiggle[0] = () -> {
                if (!trashIcon.isAttachedToWindow()) return;
                trashIcon.animate().rotation(-7f).scaleX(1.06f).scaleY(1.06f)
                        .setDuration(260)
                        .withEndAction(() -> {
                            if (!trashIcon.isAttachedToWindow()) return;
                            trashIcon.animate().rotation(7f)
                                    .setDuration(260)
                                    .withEndAction(() -> {
                                        if (!trashIcon.isAttachedToWindow()) return;
                                        trashIcon.animate().rotation(0f)
                                                .scaleX(1f).scaleY(1f)
                                                .setDuration(260)
                                                .withEndAction(() ->
                                                        trashIcon.postDelayed(
                                                                wiggle[0], 1600))
                                                .start();
                                    }).start();
                        }).start();
            };
            trashIcon.postDelayed(wiggle[0], 600);
        }
        trashBtn.setOnClickListener(v -> trashPage());
        calRow.addView(trashBtn, margins(lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 18, 0, 0, 0));
        root.addView(calRow, margins(lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 10, 0, 6));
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
                if (task.trashedAt == 0 && task.due >= start && task.due < end) {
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
        ArrayList<String[]> filterList = new ArrayList<>();
        filterList.add(new String[]{"all", t("all")});
        filterList.add(new String[]{"today", t("today")});
        filterList.add(new String[]{"overdue", t("overdue")});
        filterList.add(new String[]{"done", t("donefilter")});
        for (int i = 0; i < 5; i++) filterList.add(new String[]{"cat" + i, t("cat" + i)});
        // Custom categories that exist on tasks get their own chip.
        for (Task task : tasks) {
            if (task.trashedAt == 0 && task.cat == 5) {
                String name = cleanCustomCat(task.customCat);
                if (!name.isEmpty()) {
                    boolean seen = false;
                    for (String[] f : filterList) if (f[0].equals("custom:" + name)) seen = true;
                    if (!seen) filterList.add(new String[]{"custom:" + name, name});
                }
            }
        }
        if (filter.startsWith("custom:")) {
            boolean alive = false;
            for (String[] f : filterList) if (f[0].equals(filter)) alive = true;
            if (!alive) filter = "all";
        }
        String[][] filters = filterList.toArray(new String[0][]);
        for (String[] f : filters) {
            final String key = f[0];
            TextView chip = tv((filter.equals(key) ? "✓ " : "") + f[1], 14,
                    filter.equals(key) ? accentOnGlass() : textC(),
                    filter.equals(key));
            chip.setBackground(filter.equals(key)
                    ? glassBg(accentSoft(), 40, 0xFF, 0xFF)
                    : glassChip(40));
            chip.setPadding(36, 17, 36, 17);
            pressable(chip);
            chip.setOnClickListener(v -> { filter = key; build(); });
            chipRow.addView(chip, margins(lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 10, 14, 10));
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
        ImageView fab = icon(R.drawable.ic_plus, 72, Color.WHITE);
        // M3 Expressive FAB: large squircle in the primary colour,
        // granular liquid-glass sheen over it.
        fab.setBackground(bg(accent(), 40));
        fab.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(),
                        view.getHeight(), expressiveRadius(40f));
            }
        });
        fab.setPadding(40, 40, 40, 40);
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
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(152, 152);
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
    /** Compact on/off chip for the per-task sync switches. */
    private TextView syncChip(String label, final boolean[] state,
                              final boolean[] enabled) {
        final TextView chip = tv("", 14, textC(), true);
        chip.setGravity(Gravity.CENTER);
        chip.setMinimumHeight(80);
        chip.setPadding(12, 10, 12, 10);
        Runnable paint = () -> {
            chip.setText((state[0] ? "✓ " : "✕ ") + label);
            // No date chosen: both sync switches are greyed out
            // (they do nothing without a date) but still tappable
            // so the user gets the pick-a-date-first prompt.
            chip.setAlpha(enabled[0] ? 1f : 0.38f);
            chip.setTextColor(enabled[0] && state[0]
                    ? accentOnGlass() : mutedC());
            chip.setBackground(enabled[0] && state[0]
                    ? glassBg(accentSoft(), 999, 0xFF, 0xFF) : glassChip(999));
        };
        paint.run();
        chip.setTag(paint);
        chip.setOnClickListener(v -> {
            if (!enabled[0]) {
                // Forcing a sync switch on without a date: prompt
                // first, switch stays OFF.
                Toast.makeText(this, t("pickdatefirst"),
                        Toast.LENGTH_SHORT).show();
                return;
            }
            state[0] = !state[0];
            paint.run();
        });
        return chip;
    }

    private void showTaskDialog(final Task task) {
        final boolean isNew = task == null;
        LinearLayout box = dialogCard();
        // Compact (v3.0.1): options grew (location added), so the whole
        // dialog shrinks to fit one screen without scrolling.
        box.setPadding(40, 26, 40, 22);
        TextView title = dialogTitle(isNew ? t("add") : t("edit"));
        title.setTextSize(19);
        box.addView(title, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 14));

        EditText titleIn = new EditText(this);
        if (isNew) titleIn.setHint(t("addhint"));
        else titleIn.setText(task.title);
        titleIn.setTextColor(textC());
        titleIn.setHintTextColor(mutedC());
        titleIn.setBackground(glassChip( 24));
        titleIn.setPadding(28, 16, 28, 16);
        titleIn.setMinimumHeight(80);
        box.addView(titleIn);

        EditText locIn = new EditText(this);
        locIn.setHint(t("locationhint"));
        if (!isNew) locIn.setText(task.location);
        locIn.setTextColor(textC());
        locIn.setHintTextColor(mutedC());
        locIn.setBackground(glassChip( 24));
        locIn.setPadding(28, 16, 28, 16);
        locIn.setMinimumHeight(80);
        box.addView(locIn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 8, 0, 0));

        Chooser catSp = catChooser(isNew ? 0 : task.cat, isNew ? "" : task.customCat);
        Chooser priSp = priChooser(isNew ? 1 : task.pri);
        Chooser repSp = repChooser(isNew ? 0 : task.repeat);
        catSp.view.setMinimumHeight(80);
        priSp.view.setMinimumHeight(80);
        repSp.view.setMinimumHeight(80);
        box.addView(catSp.view, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 8, 0, 8));
        box.addView(priSp.view, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 8));
        box.addView(repSp.view, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 8));

        final long[] dueHolder = {isNew ? 0 : task.due};
        // Per-task sync switches (v3.0.1): one compact row, two chips.
        // No global settings switches; each task decides for itself.
        // Both default OFF for a new task: without a chosen date they
        // do nothing, so they stay greyed (tapping prompts to pick a
        // date first) until a date is chosen, and still start OFF.
        // Editing shows the task's stored flags.
        final boolean[] syncCalState = {!isNew && task.due > 0 && task.syncCal};
        final boolean[] syncAlarmState = {!isNew && task.due > 0 && task.syncAlarm};
        final boolean[] syncEnabled = {dueHolder[0] > 0};
        final TextView syncCalChip = syncChip(t("synccalshort"),
                syncCalState, syncEnabled);
        final TextView syncAlarmChip = syncChip(t("syncalarmshort"),
                syncAlarmState, syncEnabled);
        final Runnable refreshSyncChips = () -> {
            syncEnabled[0] = dueHolder[0] > 0;
            if (!syncEnabled[0]) {
                // Date cleared: both switches reset to OFF, greyed.
                syncCalState[0] = false;
                syncAlarmState[0] = false;
            }
            ((Runnable) syncCalChip.getTag()).run();
            ((Runnable) syncAlarmChip.getTag()).run();
        };
        TextView dateBtn = tv(dueHolder[0] > 0 ? "" + fmt(dueHolder[0]) : t("pickdate"),
                15, textC(), false);
        dateBtn.setBackground(glassChip( 28));
        dateBtn.setPadding(32, 0, 32, 0);
        dateBtn.setMinimumHeight(80);
        dateBtn.setGravity(Gravity.CENTER_VERTICAL);
        compoundIcon(dateBtn, R.drawable.ic_calendar, textC());
        dateBtn.setOnClickListener(v -> pickDateTime(dueHolder[0], ms -> {
            dueHolder[0] = ms;
            dateBtn.setText(ms > 0 ? "" + fmt(ms) : t("pickdate"));
            refreshSyncChips.run();
        }));
        box.addView(dateBtn);

        LinearLayout syncRow = new LinearLayout(this);
        syncRow.setOrientation(LinearLayout.HORIZONTAL);
        syncRow.addView(syncCalChip,
                margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 0, 0, 6, 0));
        syncRow.addView(syncAlarmChip,
                margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 6, 0, 0, 0));
        box.addView(syncRow, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 8, 0, 0));

        // Checklist items (v3.0.2): e.g. shopping list under a
        // shopping task. Edited on a working copy; saved with task.
        final ArrayList<CheckItem> checkWork = new ArrayList<>();
        if (!isNew) {
            for (CheckItem ci : task.checklist) {
                checkWork.add(new CheckItem(ci.text, ci.done));
            }
        }
        TextView checkLabel = tv(t("checklist"), 15, textC(), true);
        box.addView(checkLabel, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 14, 0, 6));
        final LinearLayout checkBox = new LinearLayout(this);
        checkBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(checkBox);
        final Runnable[] renderCheck = new Runnable[1];
        renderCheck[0] = () -> {
            checkBox.removeAllViews();
            for (final CheckItem ci : checkWork) {
                LinearLayout crow = new LinearLayout(this);
                crow.setOrientation(LinearLayout.HORIZONTAL);
                crow.setGravity(Gravity.CENTER_VERTICAL);
                CheckBox ccb = new CheckBox(this);
                ccb.setButtonTintList(ColorStateList.valueOf(
                        dark ? 0xFFE8EAED : accent()));
                ccb.setChecked(ci.done);
                ccb.setOnCheckedChangeListener(
                        (button, checked) -> ci.done = checked);
                crow.addView(ccb);
                final EditText cin = new EditText(this);
                cin.setText(ci.text);
                cin.setSingleLine(true);
                cin.setTextColor(textC());
                cin.setBackground(glassChip(20));
                cin.setPadding(22, 10, 22, 10);
                cin.setMinimumHeight(72);
                cin.addTextChangedListener(new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
                    @Override public void onTextChanged(CharSequence a, int b, int c, int d) {
                        ci.text = a.toString();
                    }
                    @Override public void afterTextChanged(android.text.Editable a) { }
                });
                crow.addView(cin, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                TextView del = tv("✕", 16, mutedC(), true);
                del.setGravity(Gravity.CENTER);
                del.setPadding(24, 14, 24, 14);
                del.setClickable(true);
                del.setOnClickListener(v -> {
                    checkWork.remove(ci);
                    renderCheck[0].run();
                });
                crow.addView(del);
                checkBox.addView(crow, margins(lp(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 6));
            }
        };
        renderCheck[0].run();
        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText newItemIn = new EditText(this);
        newItemIn.setHint(t("checklisthint"));
        newItemIn.setSingleLine(true);
        newItemIn.setTextColor(textC());
        newItemIn.setHintTextColor(mutedC());
        newItemIn.setBackground(glassChip(20));
        newItemIn.setPadding(22, 10, 22, 10);
        newItemIn.setMinimumHeight(72);
        addRow.addView(newItemIn, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView addItemBtn = tv(t("additem"), 15, accentOnGlass(), true);
        addItemBtn.setGravity(Gravity.CENTER);
        addItemBtn.setBackground(glassChip(999));
        addItemBtn.setPadding(30, 16, 30, 16);
        addItemBtn.setClickable(true);
        addItemBtn.setOnClickListener(v -> {
            String name = newItemIn.getText().toString().trim();
            if (name.isEmpty()) return;
            checkWork.add(new CheckItem(name, false));
            newItemIn.setText("");
            renderCheck[0].run();
        });
        addRow.addView(addItemBtn, margins(lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 10, 0, 0, 0));
        box.addView(addRow);

        final Dialog dlg = createStyledDialog(box, 0.9f, true);
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel = dialogButton(t("cancel"), false);
        cancel.setMinimumHeight(80); cancel.setPadding(32, 14, 32, 14);
        cancel.setOnClickListener(v -> dlg.dismiss());
        btnRow.addView(cancel, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 0, 0, 10, 0));
        Button ok = dialogButton(isNew ? t("add") : t("save"), true);
        ok.setMinimumHeight(80); ok.setPadding(32, 14, 32, 14);
        if (isNew) compoundIcon(ok, R.drawable.ic_plus, Color.WHITE);
        ok.setOnClickListener(v -> {
            String text = titleIn.getText().toString().trim();
            if (text.isEmpty()) return;
            // Past-time guard (v3.0.1): calendar/alarm sync cannot
            // remind about a time that already passed. Block saving,
            // keep the dialog and input intact, and tell the user to
            // pick a future time or turn both sync switches off here
            // first. Past time with both switches off is allowed
            // (overdue tasks are legitimate).
            if (dueHolder[0] > 0
                    && dueHolder[0] <= System.currentTimeMillis()
                    && (syncCalState[0] || syncAlarmState[0])) {
                showInfoDialog(t("pasttimetitle"), t("pasttimebody"));
                return;
            }
            String loc = locIn.getText().toString().trim();
            if (isNew) {
                // no natural-language parsing here (+ button): title as typed,
                // category/priority/repeat from choosers, date from picker
                Task nt = new Task(text, catSp.selected, priSp.selected,
                        dueHolder[0], false, repSp.selected);
                nt.id = nextTaskId();
                nt.location = loc;
                nt.customCat = catSp.selected == 5
                        ? cleanCustomCat(catSp.customName) : "";
                if (nt.cat == 5 && nt.customCat.isEmpty()) nt.cat = 4;
                nt.syncCal = syncCalState[0];
                nt.syncAlarm = syncAlarmState[0];
                for (CheckItem ci : checkWork) {
                    String cn = ci.text == null ? "" : ci.text.trim();
                    if (!cn.isEmpty()) nt.checklist.add(new CheckItem(cn, ci.done));
                }
                tasks.add(0, nt);
                save();
                scheduleReminder(nt);
                syncSystemClockAlarm(nt);
                syncCalendarEvent(nt);
                save();
            } else {
                cancelReminder(task); // old alarm identity/time first
                task.title = text;
                task.cat = catSp.selected;
                task.customCat = catSp.selected == 5
                        ? cleanCustomCat(catSp.customName) : "";
                if (task.cat == 5 && task.customCat.isEmpty()) task.cat = 4;
                task.pri = priSp.selected;
                task.repeat = repSp.selected;
                task.due = dueHolder[0];
                task.location = loc;
                task.syncCal = syncCalState[0];
                task.syncAlarm = syncAlarmState[0];
                task.checklist.clear();
                for (CheckItem ci : checkWork) {
                    String cn = ci.text == null ? "" : ci.text.trim();
                    if (!cn.isEmpty()) task.checklist.add(new CheckItem(cn, ci.done));
                }
                save();
                scheduleReminder(task); // shade notice always; sync gates alarm
                syncSystemClockAlarm(task); // no-op unless due changed / newly on
                if (task.syncCal) syncCalendarEvent(task);
                else deleteCalendarEvent(task);
                save();
            }
            dlg.dismiss();
            build(); // filter chips may gain a custom category
        });
        btnRow.addView(ok, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 10, 0, 0, 0));
        box.addView(btnRow, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 16, 0, 0));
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
        indicator.setBackground(glassBg(accentSoft(), 999, 0xFF, 0xFF));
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
            ImageView icon = icon(tabIcons[i], 56,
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
                    float target = Math.max(cellW * 0.19f, Math.min(cellW * 1.19f,
                            e.getX() - 14 - cellW * 0.31f));
                    // Direct follow: any chasing animation feels laggy.
                    indicator.animate().cancel();
                    indicator.setTranslationX(target);
                    indicator.setScaleX(1.03f);
                    indicator.setScaleY(1.18f);
                }
            } else if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                indicator.animate().scaleX(1f).scaleY(1f)
                        .translationX(selectedTab * cellW + cellW * 0.19f)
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
                    indicator.animate().translationX(selectedTab * cellW + cellW * 0.19f)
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
        navLp.setMargins(48, 0, 48, 40);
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
                    Math.max(0, (int) (cellW * 0.62f)), Math.max(0, nav.getHeight() - 32));
            ilp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            indicator.setLayoutParams(ilp);
            float from = prevTab * cellW + cellW * 0.19f;
            float to = selectedTab * cellW + cellW * 0.19f;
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
        boolean isCategory = false; // category chooser has a custom option
        String customName = "";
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
            leadIcon = icon(icons[selected], 56, accentOnGlass());
            label = tv(items[selected], 14, textC(), true);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            ImageView chev = icon(R.drawable.ic_chevron_down, 44, mutedC());
            LinearLayout.LayoutParams iconLp = lp(56, 56, 0);
            iconLp.gravity = Gravity.CENTER_VERTICAL;
            view.addView(leadIcon, iconLp);
            LinearLayout.LayoutParams labelLp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            labelLp.gravity = Gravity.CENTER_VERTICAL;
            view.addView(label, margins(labelLp, 8, 0, 8, 0));
            LinearLayout.LayoutParams chevLp = lp(44, 44, 0);
            chevLp.gravity = Gravity.CENTER_VERTICAL;
            view.addView(chev, chevLp);
            view.setOnClickListener(v -> showChooser(this));
        }

        void setSelected(int idx) {
            selected = idx;
            label.setText(isCategory && idx == 5
                    && !cleanCustomCat(customName).isEmpty()
                    ? cleanCustomCat(customName) : items[idx]);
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

    private Chooser catChooser(int initial, String customName) {
        String[] base = cats();
        String[] items = new String[6];
        System.arraycopy(base, 0, items, 0, 5);
        items[5] = t("customcat");
        Chooser ch = chooser(t("category"), items, new int[]{R.drawable.ic_user,
                R.drawable.ic_briefcase, R.drawable.ic_cart, R.drawable.ic_book,
                R.drawable.ic_tag, R.drawable.ic_plus}, clamp(initial, 0, 5));
        ch.isCategory = true;
        ch.customName = cleanCustomCat(customName);
        if (ch.selected == 5 && !ch.customName.isEmpty()) {
            ch.label.setText(ch.customName);
        }
        return ch;
    }

    /** Small input dialog for a custom category name. */
    private void promptCustomCat(final Chooser ch, final Dialog pickerDlg) {
        LinearLayout card = dialogCard();
        card.setPadding(40, 30, 40, 26);
        TextView title = dialogTitle(t("customcat"));
        title.setTextSize(19);
        card.addView(title, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 14));
        final EditText in = new EditText(this);
        in.setHint(t("customcathint"));
        in.setText(ch.customName);
        in.setSelection(in.getText().length());
        in.setSingleLine(true);
        in.setTextColor(textC());
        in.setHintTextColor(mutedC());
        in.setBackground(glassChip(24));
        in.setPadding(28, 16, 28, 16);
        in.setMinimumHeight(88);
        card.addView(in);
        final Dialog dlg = createStyledDialog(card, 0.86f, true);
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel = dialogButton(t("cancel"), false);
        cancel.setMinimumHeight(88); cancel.setPadding(32, 14, 32, 14);
        cancel.setOnClickListener(v -> dlg.dismiss());
        btnRow.addView(cancel, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 0, 0, 10, 0));
        Button ok = dialogButton(t("save"), true);
        ok.setMinimumHeight(88); ok.setPadding(32, 14, 32, 14);
        ok.setOnClickListener(v -> {
            String name = cleanCustomCat(in.getText().toString());
            if (name.isEmpty()) return; // empty is not saved as custom
            ch.customName = name;
            ch.setSelected(5);
            dlg.dismiss();
            pickerDlg.dismiss();
        });
        btnRow.addView(ok, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 10, 0, 0, 0));
        card.addView(btnRow, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 16, 0, 0));
        dlg.show();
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
            String rowLabel = ch.isCategory && idx == 5
                    && !cleanCustomCat(ch.customName).isEmpty()
                    ? ch.items[idx] + " · " + cleanCustomCat(ch.customName)
                    : ch.items[idx];
            TextView name = tv(rowLabel, 16, sel ? accentOnGlass() : textC(), sel);
            row.addView(name, margins(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1), 24, 0, 0, 0));
            if (sel) row.addView(icon(R.drawable.ic_check, 60, accentOnGlass()));
            animateIn(row, idx * 60L);
            row.setOnClickListener(v -> {
                if (ch.isCategory && idx == 5) {
                    promptCustomCat(ch, dlg);
                } else {
                    ch.setSelected(idx);
                    dlg.dismiss();
                }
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
        // Clear date: back to no date (sync switches grey out again).
        TextView clearBtn = tv(t("cleardate"), 14, mutedC(), true);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setBackground(glassChip(999));
        clearBtn.setPadding(28, 14, 28, 14);
        clearBtn.setClickable(true);
        clearBtn.setFocusable(true);
        clearBtn.setOnClickListener(v -> {
            cb.onPicked(0);
            dlg.dismiss();
        });
        card.addView(clearBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 18, 0, 0));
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
        int done = 0, dueToday = 0, overdue = 0, active = 0;
        for (Task task : tasks) {
            if (task.trashedAt > 0) continue;
            active++;
            if (task.done) done++;
            else if (task.due >= todayStart && task.due < todayStart + 86400000L) dueToday++;
            else if (task.due > 0 && task.due < todayStart) overdue++;
        }
        if (statsLine != null) {
            statsLine.setText(String.format(t("statsfmt"), active, done)
                    + "\n" + String.format(t("duefmt"), dueToday, overdue));
        }
        ArrayList<Task> visible = visibleTasks();
        boolean any = !visible.isEmpty();
        if (selectMode) listBox.addView(selectActionBar());
        for (int i = 0; i < visible.size(); i++) {
            listBox.addView(taskRow(visible.get(i),
                    i == 0, i == visible.size() - 1));
        }
        if (!any) {
            TextView empty = tv(t("empty"), 15, mutedC(), false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, 64, 0, 64);
            listBox.addView(empty);
        }
    }

    /** Tasks currently shown (filter + search applied). */
    private ArrayList<Task> visibleTasks() {
        long todayStart = startOfToday();
        ArrayList<Task> visible = new ArrayList<>();
        for (Task task : tasks) {
            if (matches(task, todayStart)) visible.add(task);
        }
        return visible;
    }

    private void exitSelectMode() {
        selectMode = false;
        selectedTasks.clear();
        refreshList();
    }

    private void toggleSelected(Task task) {
        if (!selectedTasks.remove(task)) selectedTasks.add(task);
        refreshList();
    }

    /** Action bar shown above the list while multi-selecting. */
    private View selectActionBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackground(glassCard(32));
        bar.setPadding(24, 18, 24, 18);
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        TextView count = tv(String.format(t("selectedcount"),
                selectedTasks.size()), 16, textC(), true);
        row1.addView(count, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row1.addView(selectChip(t("selectall"), false, v -> {
            selectedTasks.addAll(visibleTasks());
            refreshList();
        }));
        row1.addView(selectChip(t("cancel"), false, v -> exitSelectMode()));
        bar.addView(row1);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        row2.addView(selectChip(t("batchcomplete"), false,
                v -> batchSetDone(true)));
        row2.addView(selectChip(t("batchuncomplete"), false,
                v -> batchSetDone(false)));
        row2.addView(selectChip(t("batchcategory"), false,
                v -> batchCategoryDialog()));
        row2.addView(selectChip(t("delete"), true, v -> batchDelete()));
        bar.addView(row2, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 12, 0, 0));
        LinearLayout.LayoutParams barLp = lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0);
        barLp.setMargins(0, 0, 0, 10);
        bar.setLayoutParams(barLp);
        return bar;
    }

    private TextView selectChip(String label, boolean danger,
                                View.OnClickListener action) {
        TextView chip = tv(label, 14,
                danger ? (dark ? 0xFFF2B8B5 : 0xFFB3261E) : accentOnGlass(), true);
        chip.setGravity(Gravity.CENTER);
        chip.setBackground(glassChip(999));
        chip.setPadding(26, 14, 26, 14);
        chip.setClickable(true);
        chip.setFocusable(true);
        pressable(chip);
        chip.setOnClickListener(action);
        LinearLayout.LayoutParams chipLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0);
        chipLp.setMargins(6, 0, 6, 0);
        chip.setLayoutParams(chipLp);
        return chip;
    }

    /** Batch complete / uncomplete through the shared per-task logic
     *  (notification, alarm, calendar cleanup and the one-next
     *  repeat rule all run exactly as for a single task). */
    private void batchSetDone(boolean done) {
        if (selectedTasks.isEmpty()) return;
        ArrayList<Task> batch = new ArrayList<>(selectedTasks);
        selectMode = false;
        selectedTasks.clear();
        for (Task task : batch) {
            if (tasks.contains(task)) setTaskDone(task, done);
        }
        refreshList();
    }

    private void batchDelete() {
        if (selectedTasks.isEmpty()) return;
        final ArrayList<Task> batch = new ArrayList<>(selectedTasks);
        showMessageDialog(t("delete"),
                String.format(t("batchdeleteask"), batch.size()),
                t("delete"), () -> {
                    for (Task task : batch) trashTask(task, false);
                    selectMode = false;
                    selectedTasks.clear();
                    save();
                    refreshList();
                }, t("cancel"), null, true);
    }

    /** Batch change category (including a custom name). */
    private void batchCategoryDialog() {
        if (selectedTasks.isEmpty()) return;
        final ArrayList<Task> batch = new ArrayList<>(selectedTasks);
        LinearLayout card = dialogCard();
        card.setPadding(40, 34, 40, 28);
        card.addView(dialogTitle(t("batchcategory")), margins(
                lp(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 20));
        final Chooser ch = catChooser(0, "");
        card.addView(ch.view);
        final Dialog dlg = createStyledDialog(card, 0.86f, true);
        card.addView(dialogButtonRow(dlg, t("cancel"), null, t("save"), () -> {
            if (ch.selected == 5 && cleanCustomCat(ch.customName).isEmpty()) {
                return; // empty custom name is not saved
            }
            for (Task task : batch) {
                task.cat = ch.selected;
                task.customCat = ch.selected == 5
                        ? cleanCustomCat(ch.customName) : "";
            }
            selectMode = false;
            selectedTasks.clear();
            save();
            refreshList();
        }, false), margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 24, 0, 0));
        dlg.show();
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
        if (task.trashedAt > 0) return false; // trash bin only
        if (!query.isEmpty()
                && !task.title.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))
                && !catName(task).toLowerCase(Locale.ROOT)
                        .contains(query.toLowerCase(Locale.ROOT))) {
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
                if (filter.startsWith("custom:")) {
                    return task.cat == 5 && filter.substring(7)
                            .equals(cleanCustomCat(task.customCat));
                }
                return true;
        }
    }

    private View taskRow(final Task task, boolean first, boolean last) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        boolean selected = selectMode && selectedTasks.contains(task);
        item.setBackground(selected
                ? glassBg(accentSoft(), 32, 0xFF, 0xFF) : glassRow(first, last));
        item.setPadding(30, 30, 24, 30);
        // Long-press enters multi-select with this task selected.
        item.setOnLongClickListener(v -> {
            if (!selectMode) {
                selectMode = true;
                selectedTasks.clear();
                selectedTasks.add(task);
                refreshList();
            }
            return true;
        });

        CheckBox cb = new CheckBox(this);
        cb.setButtonTintList(ColorStateList.valueOf(
                dark ? 0xFFE8EAED : accent()));
        if (selectMode) {
            // In selection mode the checkbox means selected, not done.
            cb.setChecked(selected);
            cb.setOnCheckedChangeListener(
                    (button, checked) -> toggleSelected(task));
        } else {
            cb.setChecked(task.done);
            cb.setOnCheckedChangeListener(
                    (button, checked) -> setTaskDone(task, checked));
        }
        item.addView(cb);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        TextView title = tv(task.title, 16, textC(), !task.done);
        if (task.done) {
            title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            title.setTextColor(mutedC());
        }
        mid.addView(title);
        String meta = (task.pri == 2 ? "" : "") + catName(task)
                + " · " + t("priority") + pris()[task.pri]
                + (task.repeat > 0 ? " · " + reps()[task.repeat] : "")
                + (task.due > 0 ? " · " + t("duelabel") + " " + fmt(task.due) : "")
                + (task.location != null && !task.location.isEmpty()
                        ? " · 📍" + task.location : "");
        if (!task.checklist.isEmpty()) {
            int cdone = 0;
            for (CheckItem ci : task.checklist) if (ci.done) cdone++;
            meta += " · " + String.format(t("checklistprogress"),
                    cdone, task.checklist.size());
        }
        mid.addView(tv(meta, 14, mutedC(), false));
        // Checklist items expanded under the task, tap to check off
        // (e.g. shopping list under a shopping task).
        for (final CheckItem ci : task.checklist) {
            LinearLayout crow = new LinearLayout(this);
            crow.setOrientation(LinearLayout.HORIZONTAL);
            crow.setGravity(Gravity.CENTER_VERTICAL);
            CheckBox ccb = new CheckBox(this);
            ccb.setButtonTintList(ColorStateList.valueOf(
                    dark ? 0xFFE8EAED : accent()));
            ccb.setChecked(ci.done);
            ccb.setEnabled(!selectMode);
            ccb.setOnCheckedChangeListener((button, checked) -> {
                ci.done = checked;
                save();
                refreshList();
            });
            crow.addView(ccb);
            TextView ct = tv(ci.text, 15, ci.done ? mutedC() : textC(), false);
            if (ci.done) ct.setPaintFlags(
                    ct.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            crow.addView(ct, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            mid.addView(crow);
        }
        mid.setOnClickListener(v -> {
            if (selectMode) toggleSelected(task);
            else editTask(task);
        });
        mid.setOnLongClickListener(v -> {
            if (!selectMode) {
                selectMode = true;
                selectedTasks.clear();
                selectedTasks.add(task);
                refreshList();
            }
            return true;
        });
        item.addView(mid, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // Priority badge: expressive shape + colour (high = error
        // container, medium = secondary container, low = plain glass).
        TextView priBadge = tv(pris()[task.pri], 12,
                task.pri == 2 ? (dark ? 0xFFF2B8B5 : 0xFFB3261E)
                        : accentOnGlass(), true);
        priBadge.setGravity(Gravity.CENTER);
        priBadge.setPadding(22, 10, 22, 10);
        priBadge.setBackground(glassBg(task.pri == 2
                ? (dark ? 0xFF8C1D18 : 0xFFF9DEDC) : accentSoft(),
                999, 0xFF, 0xFF));
        item.addView(priBadge, margins(lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 12, 0, 4, 0));

        ImageView calBtn = icon(R.drawable.ic_calendar_plus, 76, textC());
        calBtn.setPadding(16, 16, 16, 16);
        if (selectMode) {
            calBtn.setAlpha(0.3f);
            calBtn.setOnClickListener(v -> toggleSelected(task));
        } else {
            calBtn.setOnClickListener(v -> addToCalendar(task));
        }
        item.addView(calBtn);

        ImageView delBtn = icon(R.drawable.ic_trash, 72, mutedC());
        delBtn.setPadding(16, 16, 16, 16);
        if (selectMode) {
            delBtn.setAlpha(0.3f);
            delBtn.setOnClickListener(v -> toggleSelected(task));
        } else delBtn.setOnClickListener(v -> showMessageDialog(t("delete"),
                t("deleteask") + "\n" + task.title, t("delete"), () -> {
                    trashTask(task, true);
                    refreshList();
                }, t("cancel"), null, true));
        item.addView(delBtn);

        return wrapSwipeRow(task, item);
    }

    /** Shared complete/uncomplete logic for the checkbox and right-swipe. */
    private void setTaskDone(Task task, boolean checked) {
        if (task.done == checked) { refreshList(); return; }
        task.done = checked;
        if (checked) {
            cancelReminder(task);
            deleteCalendarEvent(task);
        } else {
            scheduleReminder(task);
            syncCalendarEvent(task);
        }
        if (checked && task.repeat > 0 && task.due > 0 && !task.spawnedNext) {
            // Exactly one next occurrence per completed instance.
            // Mark first so un-complete + re-complete never re-spawns,
            // and skip if an identical incomplete occurrence exists.
            task.spawnedNext = true;
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(task.due);
            if (task.repeat == 1) c.add(Calendar.DAY_OF_YEAR, 1);
            else if (task.repeat == 2) c.add(Calendar.WEEK_OF_YEAR, 1);
            else c.add(Calendar.MONTH, 1);
            long nextDue = c.getTimeInMillis();
            boolean exists = false;
            for (Task other : tasks) {
                if (other != task && other.trashedAt == 0 && !other.done
                        && other.repeat == task.repeat
                        && other.due == nextDue
                        && other.title.equals(task.title)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                Task next = new Task(task.title, task.cat, task.pri,
                        nextDue, false, task.repeat);
                next.id = nextTaskId();
                next.location = task.location;
                next.customCat = task.customCat;
                next.syncCal = task.syncCal;
                next.syncAlarm = task.syncAlarm;
                for (CheckItem ci : task.checklist) {
                    next.checklist.add(new CheckItem(ci.text, false));
                }
                // Insert right after the completed instance, NOT at the
                // top: at the top the identical-looking next copy landed
                // under the user's finger and repeated taps chain-
                // completed future copies (12/26, 12/27, ... pile-up).
                int idx = tasks.indexOf(task);
                tasks.add(idx >= 0 ? idx + 1 : tasks.size(), next);
                scheduleReminder(next);
                syncSystemClockAlarm(next); // genuinely new occurrence
                syncCalendarEvent(next);
            }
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
        p.setMargins(0, 0, 0, 8);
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
            if (selectMode) return false; // no swipe while selecting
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
                                    trashTask(task, true);
                                    refreshList();
                                    Toast.makeText(MainActivity.this,
                                            t("movedtotrash"),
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



    // ---------- JSON backup export / import (Storage Access Framework) ----------
    // Backup contains tasks only.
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
            o.put("customCategory", task.cat == 5
                    ? cleanCustomCat(task.customCat) : "");
            o.put("priority", task.pri);
            o.put("due", task.due);
            o.put("done", task.done);
            o.put("repeat", task.repeat);
            o.put("location", task.location == null ? "" : task.location);
            o.put("syncCalendar", task.syncCal);
            o.put("syncAlarm", task.syncAlarm);
            o.put("clockAlarmDue", task.clockAlarmDue);
            o.put("spawnedNext", task.spawnedNext);
            o.put("trashedAt", task.trashedAt);
            org.json.JSONArray checks = new org.json.JSONArray();
            for (CheckItem ci : task.checklist) {
                org.json.JSONObject co = new org.json.JSONObject();
                co.put("text", ci.text);
                co.put("done", ci.done);
                checks.put(co);
            }
            o.put("checklist", checks);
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
                        for (Task old : tasks) {
                            cancelReminder(old);
                            deleteCalendarEvent(old);
                        }
                        tasks.clear();
                        tasks.addAll(imported);
                        ensureTaskIds();
                        save(); // also refreshes the widget
                        for (Task task : tasks) {
                            scheduleReminder(task);
                            syncCalendarEvent(task);
                        }
                        save();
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
                String customCat = cleanCustomCat(
                        o.optString("customCategory", ""));
                int catIdx = clamp(o.optInt("category", o.optInt("cat", 0)), 0, 5);
                if (!customCat.isEmpty()) catIdx = 5;
                else if (catIdx == 5) catIdx = 4; // custom without a name
                Task bt = new Task(title, catIdx,
                        clamp(o.optInt("priority", o.optInt("pri", 1)), 0, 2),
                        Math.max(0L, o.optLong("due", 0L)),
                        o.optBoolean("done", false),
                        clamp(o.optInt("repeat", 0), 0, 3));
                // Old backups have no location: optString defaults to "".
                bt.location = o.optString("location", "").trim();
                bt.customCat = customCat;
                // Old backups have no sync flags: default ON.
                bt.syncCal = o.optBoolean("syncCalendar", true);
                bt.syncAlarm = o.optBoolean("syncAlarm", true);
                // Import never writes system alarms; keep marker so a
                // later edit of the same due time does not duplicate.
                bt.clockAlarmDue = Math.max(0L, o.optLong("clockAlarmDue", 0L));
                // Old backups: a completed repeating task already
                // spawned its next occurrence when it was completed.
                bt.spawnedNext = o.optBoolean("spawnedNext",
                        bt.done && bt.repeat > 0);
                // Old backups: no trash / checklist fields.
                bt.trashedAt = Math.max(0L, o.optLong("trashedAt", 0L));
                org.json.JSONArray checks = o.optJSONArray("checklist");
                if (checks != null) {
                    for (int k = 0; k < checks.length(); k++) {
                        org.json.JSONObject co = checks.optJSONObject(k);
                        if (co == null) continue;
                        String ct = co.optString("text", "").trim();
                        if (!ct.isEmpty()) {
                            bt.checklist.add(new CheckItem(ct,
                                    co.optBoolean("done", false)));
                        }
                    }
                }
                out.add(bt);
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- trash bin + checklist helpers (v3.0.2) ----------
    /** Checklist field encoding: items joined by \u0002, each
     *  "1"/"0" + \u0003 + escaped text. Separators stripped from
     *  item text so user input can never break the record. */
    private String encodeChecklist(Task task) {
        StringBuilder sb = new StringBuilder();
        for (CheckItem ci : task.checklist) {
            if (sb.length() > 0) sb.append('\u0002');
            String clean = ci.text == null ? "" : ci.text
                    .replace("\u0002", " ").replace("\u0003", " ");
            sb.append(ci.done ? '1' : '0').append('\u0003').append(esc(clean));
        }
        return sb.toString();
    }

    private void decodeChecklist(Task task, String field) {
        task.checklist.clear();
        if (field == null || field.isEmpty()) return;
        for (String part : field.split("\u0002", -1)) {
            if (part.length() < 3 || part.charAt(1) != '\u0003') continue;
            String text = unesc(part.substring(2)).trim();
            if (!text.isEmpty()) {
                task.checklist.add(new CheckItem(text, part.charAt(0) == '1'));
            }
        }
    }

    /** Delete = move to trash (Edison Wen feedback): notifications,
     *  alarms and calendar event are cancelled now; restore
     *  reschedules future ones. */
    private void trashTask(Task task, boolean persist) {
        cancelReminder(task);
        deleteCalendarEvent(task);
        task.trashedAt = System.currentTimeMillis();
        if (persist) save();
    }

    private void restoreTask(Task task) {
        task.trashedAt = 0;
        save();
        scheduleReminder(task);
        syncSystemClockAlarm(task);
        syncCalendarEvent(task);
        save();
    }

    private void purgeOldTrash() {
        long cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000;
        java.util.Iterator<Task> it = tasks.iterator();
        while (it.hasNext()) {
            Task task = it.next();
            if (task.trashedAt > 0 && task.trashedAt < cutoff) {
                cancelReminder(task);
                deleteCalendarEvent(task);
                it.remove();
            }
        }
    }

    /** Trash bin page: restore / permanent delete / empty trash. */
    private void trashPage() {
        final Dialog dlg = fullPageDialog();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(64, 56, 64, 48);
        page.setBackground(pageBgDrawable());
        TextView title = tv(t("trash"), 26, textC(), true);
        title.setGravity(Gravity.CENTER);
        page.addView(title);
        TextView intro = tv(t("trashintro"), 15, mutedC(), false);
        intro.setGravity(Gravity.CENTER);
        intro.setPadding(0, 16, 0, 24);
        page.addView(intro);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        page.addView(list);
        final Runnable[] render = new Runnable[1];
        render[0] = () -> {
            list.removeAllViews();
            ArrayList<Task> trashed = new ArrayList<>();
            for (Task task : tasks) if (task.trashedAt > 0) trashed.add(task);
            java.util.Collections.sort(trashed,
                    (a, b) -> Long.compare(b.trashedAt, a.trashedAt));
            if (trashed.isEmpty()) {
                TextView empty = tv(t("trashempty"), 15, mutedC(), false);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, 48, 0, 48);
                list.addView(empty);
            }
            for (final Task task : trashed) {
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(glassCard(32));
                card.setPadding(36, 26, 36, 26);
                card.addView(tv(task.title, 16, textC(), true));
                String meta = catName(task)
                        + (task.due > 0 ? " · " + fmt(task.due) : "")
                        + (task.checklist.isEmpty() ? ""
                                : " · " + String.format(t("checklistprogress"),
                                        countCheckDone(task), task.checklist.size()));
                card.addView(tv(meta, 14, mutedC(), false));
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                Button restore = dialogButton(t("restore"), true);
                restore.setMinimumHeight(88);
                restore.setOnClickListener(v -> {
                    restoreTask(task);
                    Toast.makeText(this, t("restored"),
                            Toast.LENGTH_SHORT).show();
                    render[0].run();
                    refreshList();
                });
                row.addView(restore, margins(lp(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1), 0, 0, 10, 0));
                Button perm = dialogButton(t("permdelete"), true, true);
                perm.setMinimumHeight(88);
                perm.setOnClickListener(v -> showMessageDialog(
                        t("permdelete"),
                        t("permdeleteask") + "\n" + task.title,
                        t("permdelete"), () -> {
                            cancelReminder(task);
                            deleteCalendarEvent(task);
                            tasks.remove(task);
                            save();
                            render[0].run();
                        }, t("cancel"), null, true));
                row.addView(perm, margins(lp(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1), 10, 0, 0, 0));
                card.addView(row, margins(lp(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 18, 0, 0));
                list.addView(card, margins(lp(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 16));
            }
            if (!trashed.isEmpty()) {
                Button emptyBtn = pageButton(t("emptytrash"), false);
                emptyBtn.setOnClickListener(v -> showMessageDialog(
                        t("emptytrash"),
                        String.format(t("emptytrashask"), trashed.size()),
                        t("emptytrash"), () -> {
                            for (Task task : trashed) {
                                cancelReminder(task);
                                deleteCalendarEvent(task);
                                tasks.remove(task);
                            }
                            save();
                            render[0].run();
                        }, t("cancel"), null, true));
                list.addView(emptyBtn);
            }
        };
        render[0].run();
        Button backBtn = pageButton(t("back"), true);
        backBtn.setOnClickListener(v -> { dlg.dismiss(); build(); });
        page.addView(backBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 32, 0, 0));
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        dlg.setContentView(sv);
        applySystemInsets(sv);
        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setBackgroundDrawable(pageBgDrawable());
        }
    }

    private int countCheckDone(Task task) {
        int n = 0;
        for (CheckItem ci : task.checklist) if (ci.done) n++;
        return n;
    }

    // ---------- persistence ----------
    private void save() {
        StringBuilder sb = new StringBuilder();
        for (Task task : tasks) {
            // Fields 7-14 appended in v3.0.1 (id, location, calEventId,
            // customCat, syncCal, syncAlarm, clockAlarmDue, spawnedNext);
            // older parsers read the first six and ignore the rest.
            sb.append(esc(task.title)).append('\u0001')
                    .append(task.cat).append('\u0001')
                    .append(task.pri).append('\u0001')
                    .append(task.due).append('\u0001')
                    .append(task.done ? 1 : 0).append('\u0001')
                    .append(task.repeat).append('\u0001')
                    .append(task.id).append('\u0001')
                    .append(esc(task.location == null ? "" : task.location))
                    .append('\u0001')
                    .append(task.calEventId).append('\u0001')
                    .append(esc(task.cat == 5
                            ? cleanCustomCat(task.customCat) : ""))
                    .append('\u0001').append(task.syncCal ? 1 : 0)
                    .append('\u0001').append(task.syncAlarm ? 1 : 0)
                    .append('\u0001').append(task.clockAlarmDue)
                    .append('\u0001').append(task.spawnedNext ? 1 : 0)
                    .append('\u0001').append(task.trashedAt)
                    .append('\u0001').append(encodeChecklist(task))
                    .append('\n');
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
            if (p.length < 6) continue; // pre-v3.0.1 lines have 6 fields
            try {
                Task task = new Task(unesc(p[0]),
                        clamp(Integer.parseInt(p[1]), 0, 5),
                        clamp(Integer.parseInt(p[2]), 0, 2),
                        Long.parseLong(p[3]),
                        "1".equals(p[4]),
                        clamp(Integer.parseInt(p[5]), 0, 3));
                if (p.length > 6) {
                    try { task.id = Long.parseLong(p[6]); }
                    catch (NumberFormatException ignored) { task.id = 0; }
                }
                if (p.length > 7) task.location = unesc(p[7]);
                if (p.length > 8) {
                    try { task.calEventId = Long.parseLong(p[8]); }
                    catch (NumberFormatException ignored) { task.calEventId = 0; }
                }
                if (p.length > 9) task.customCat = cleanCustomCat(unesc(p[9]));
                // Absent flags (old records) default ON.
                if (p.length > 10) task.syncCal = !"0".equals(p[10]);
                if (p.length > 11) task.syncAlarm = !"0".equals(p[11]);
                if (p.length > 12) {
                    try { task.clockAlarmDue = Long.parseLong(p[12]); }
                    catch (NumberFormatException ignored) { task.clockAlarmDue = 0; }
                }
                if (p.length > 13) task.spawnedNext = "1".equals(p[13]);
                if (p.length > 14) {
                    try { task.trashedAt = Long.parseLong(p[14]); }
                    catch (NumberFormatException ignored) { task.trashedAt = 0; }
                }
                if (p.length > 15) decodeChecklist(task, p[15]);
                else if (task.done && task.repeat > 0) {
                    // Old record: completed repeating tasks already
                    // spawned when completed; never spawn again.
                    task.spawnedNext = true;
                }
                if (task.cat == 5 && task.customCat.isEmpty()) task.cat = 4;
                tasks.add(task);
            } catch (NumberFormatException ignored) {
                // skip a corrupted line instead of crashing
            }
        }
    }

    private int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    // ---------- reminder notification / per-task sync switches ----------
    // No global sync switches (removed from Settings): each task carries
    // its own syncCal / syncAlarm flags, set in the add/edit dialog.

    private long nextTaskId() {
        long id = prefs().getLong("nextTaskId", 1L);
        prefs().edit().putLong("nextTaskId", id + 1).apply();
        return id;
    }

    /** Give every task a unique stable id (old data / imports have none). */
    private void ensureTaskIds() {
        java.util.HashSet<Long> seen = new java.util.HashSet<>();
        for (Task task : tasks) {
            if (task.id <= 0 || seen.contains(task.id)) task.id = nextTaskId();
            seen.add(task.id);
            if (task.location == null) task.location = "";
        }
    }

    private void scheduleReminder(Task task) {
        if (task.trashedAt > 0) { cancelReminder(task); return; }
        // Every incomplete task gets a persistent 24h shade
        // notification, even with both sync switches off; the
        // syncAlarm flag only gates the due-moment alert alarm.
        ReminderScheduler.schedule(this, task.id, task.title,
                task.location, task.due, task.done, task.syncAlarm);
    }

    private void cancelReminder(Task task) {
        ReminderScheduler.cancel(this, task.id, task.title, task.due);
    }

    /**
     * 同步鬧鐘 also writes a REAL alarm into the system Clock app
     * (title = task name), on top of the app notification.
     * System alarms are time-of-day only and cannot be deleted by us,
     * so: only send when the due moment is within the next 24h (the
     * clock alarm then matches the intended occurrence; a past
     * time-of-day would roll to tomorrow), and only once per due
     * value per task (clockAlarmDue marker) so title-only edits,
     * app opens, boots and imports never duplicate alarms.
     * Called only from create / edit / repeat-next-occurrence.
     */
    private void syncSystemClockAlarm(Task task) {
        if (!task.syncAlarm || task.done || task.trashedAt > 0 || task.due <= 0) return;
        if (task.clockAlarmDue == task.due) return; // already written
        long now = System.currentTimeMillis();
        if (task.due <= now || task.due > now + 24L * 60 * 60 * 1000) return;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(task.due);
        Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, c.get(Calendar.HOUR_OF_DAY))
                .putExtra(AlarmClock.EXTRA_MINUTES, c.get(Calendar.MINUTE))
                .putExtra(AlarmClock.EXTRA_MESSAGE, task.title)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        try {
            startActivity(intent);
            task.clockAlarmDue = task.due;
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, t("clockfail"), Toast.LENGTH_LONG).show();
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
            cv.put(CalendarContract.Events.DESCRIPTION, catName(task) + " \u00b7 Tasks");
            cv.put(CalendarContract.Events.EVENT_LOCATION,
                    task.location == null ? "" : task.location);
            cv.put(CalendarContract.Events.DTSTART, begin);
            cv.put(CalendarContract.Events.DTEND, begin + 3600000L);
            cv.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().getID());
            cv.put(CalendarContract.Events.HAS_ALARM, 1);
            // Dedup: a task remembers its synced event id, so editing
            // updates that event instead of piling up duplicates.
            long eventId = task.calEventId;
            if (eventId > 0) {
                int rows = getContentResolver().update(
                        android.content.ContentUris.withAppendedId(
                                CalendarContract.Events.CONTENT_URI, eventId),
                        cv, null, null);
                if (rows <= 0) eventId = 0; // event was deleted outside
            }
            if (eventId <= 0) {
                Uri uri = getContentResolver().insert(CalendarContract.Events.CONTENT_URI, cv);
                if (uri == null) return -1;
                eventId = Long.parseLong(uri.getLastPathSegment());
                task.calEventId = eventId;
            }
            // Ensure the 10-minute reminder exists exactly once.
            boolean hasReminder = false;
            Cursor rc = getContentResolver().query(
                    CalendarContract.Reminders.CONTENT_URI,
                    new String[]{CalendarContract.Reminders._ID},
                    CalendarContract.Reminders.EVENT_ID + "=?",
                    new String[]{String.valueOf(eventId)}, null);
            if (rc != null) { hasReminder = rc.moveToFirst(); rc.close(); }
            if (!hasReminder) {
                ContentValues rv = new ContentValues();
                rv.put(CalendarContract.Reminders.EVENT_ID, eventId);
                rv.put(CalendarContract.Reminders.MINUTES, 10);
                rv.put(CalendarContract.Reminders.METHOD,
                        CalendarContract.Reminders.METHOD_ALERT);
                getContentResolver().insert(CalendarContract.Reminders.CONTENT_URI, rv);
            }
            return 1;
        } catch (SecurityException e) {
            return 0;
        } catch (Exception e) {
            return -1;
        }
    }

    private void addToCalendar(Task task) {
        task.syncCal = true; // explicit tap opts this task in
        save();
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

    /** Auto calendar sync (no toast): only future, unfinished tasks. */
    private void syncCalendarEvent(Task task) {
        if (!task.syncCal || task.trashedAt > 0) return;
        if (task.done || task.due <= System.currentTimeMillis()) return;
        addToCalendarSilent(task, new String[]{""});
    }

    /** Remove the synced calendar event when its task goes away. */
    private void deleteCalendarEvent(Task task) {
        if (task.calEventId <= 0) return;
        try {
            getContentResolver().delete(
                    android.content.ContentUris.withAppendedId(
                            CalendarContract.Events.CONTENT_URI, task.calEventId),
                    null, null);
        } catch (Exception ignored) { }
        task.calEventId = 0;
    }

    // ---------- settings tab: shown in the main screen via the bottom menu ----------
    // (stats / language / dark / theme / widget / backup / about --
    //  replay-tutorial and check-for-updates live inside About)
    private void addSettingsContent(LinearLayout page) {
        // header: title only (bottom menu switches back to tasks)
        LinearLayout setHead = new LinearLayout(this);
        setHead.setOrientation(LinearLayout.HORIZONTAL);
        setHead.setGravity(Gravity.CENTER_VERTICAL);
        setHead.addView(icon(R.drawable.ic_settings, 84, textC()));
        TextView setTitle = tv(t("settings"), 28, textC(), true);
        setTitle.setPadding(24, 0, 0, 0);
        setHead.addView(setTitle);
        page.addView(setHead);

        // static new logo at the top of Settings (no animation)
        LinearLayout.LayoutParams settingsLogoLp = lp(dp(56), dp(56), 0);
        settingsLogoLp.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(logoView(56), margins(settingsLogoLp, 0, 24, 0, 2));

        TextView sub = tv(t("settingsub"), 15, mutedC(), false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(24, 12, 24, 28);
        page.addView(sub);

        // one card holding every settings row
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glassCard( 32));
        card.setPadding(12, 12, 12, 12);
        page.addView(card, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));

        settingRow(card, R.drawable.ic_chart, t("stats"), "", v -> statsPage());
        settingRow(card, R.drawable.ic_globe, t("langopt"),
                langFollowSystem ? t("followlang")
                        : LANG_FLAGS[lang] + " " + LANG_NAMES[lang],
                v -> languageDialog());
        // Stable label; the value names the current mode, so the row
        // never reads as the opposite of what is on screen.
        settingRow(card, dark ? R.drawable.ic_sun : R.drawable.ic_moon,
                t("darklightopt"),
                darkMode == 0
                        ? t("followdark") + " · " + t(dark ? "darkcur" : "lightcur")
                        : t(darkMode == 2 ? "darkmode" : "lightmode"),
                v -> darkModeDialog());
        settingRow(card, R.drawable.ic_star, t("themeopt"), t("theme" + themeIdx), v -> themeDialog());
        LinearLayout card2 = new LinearLayout(this);
        card2.setOrientation(LinearLayout.VERTICAL);
        card2.setBackground(glassCard(32));
        card2.setPadding(12, 12, 12, 12);
        page.addView(card2, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 28, 0, 0));
        settingRow(card2, R.drawable.ic_grid, t("addwidget"), "", v -> addHomeWidget());
        // Notification troubleshooting (v3.0.1): ONE row in this
        // block opening its own page (direct system jumps plus
        // per-system tutorials), instead of two separate rows.
        // Second in this block, per user direction.
        notifHelpStatusView = settingRow(card2, R.drawable.ic_bell, t("notifhelp"),
                t(notificationsEnabled() && batteryUnrestricted()
                        ? "stateon" : "stateoff"),
                v -> notifHelpPage());
        settingRow(card2, R.drawable.ic_upload, t("exportbackup"), t("backupdetail"), v -> startExportBackup());
        settingRow(card2, R.drawable.ic_download, t("importbackup"), t("backupdetail"), v -> startImportBackup());
        settingRow(card2, R.drawable.ic_info, t("about"), t("version") + currentVersionName(), v -> aboutPage());

        if (animateSettingsEntry) {
            animateSettingsEntry = false;
            for (int i = 0; i < card.getChildCount(); i++) {
                animateIn(card.getChildAt(i), i * 30L);
            }
            for (int i = 0; i < card2.getChildCount(); i++) {
                animateIn(card2.getChildAt(i), (card.getChildCount() + i) * 30L);
            }
        } else {
            page.setAlpha(1f);
        }
        // Settings just shown: status must match the system right now.
        refreshNotifStatus();
    }

    /**
     * Notification troubleshooting page (v3.0.1): the two direct
     * system jumps （開啟通知 / 開啟後台運行） with live status, plus
     * step-by-step guides for the major Android skins.
     */
    private void notifHelpPage() {
        final Dialog dlg = fullPageDialog();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(64, 56, 64, 48);
        page.setBackground(pageBgDrawable());

        TextView title = tv(t("notifhelp"), 26, textC(), true);
        title.setGravity(Gravity.CENTER);
        page.addView(title);
        TextView intro = tv(t("notifpageintro"), 15, mutedC(), false);
        intro.setLineSpacing(0, 1.35f);
        intro.setPadding(0, 20, 0, 24);
        page.addView(intro);

        // Direct jumps with current status.
        LinearLayout jumpCard = new LinearLayout(this);
        jumpCard.setOrientation(LinearLayout.VERTICAL);
        jumpCard.setBackground(glassCard(32));
        jumpCard.setPadding(12, 12, 12, 12);
        page.addView(jumpCard, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        notifOpenStatusView = settingRow(jumpCard, R.drawable.ic_bell, t("notifopen"),
                t(notificationsEnabled() ? "stateon" : "stateoff"),
                v -> openNotificationSettings());
        bgOpenStatusView = settingRow(jumpCard, R.drawable.ic_update, t("bgopen"),
                t(batteryUnrestricted() ? "stateon" : "stateoff"),
                v -> openBackgroundSettings());

        // Per-system tutorials.
        String[][] guides = {
                {"tutxiaomi", "tutxiaomibody"},
                {"tutvivo", "tutvivobody"},
                {"tutoppo", "tutoppobody"},
                {"tutsamsung", "tutsamsungbody"},
                {"tuthuawei", "tuthuaweibody"},
                {"tutpixel", "tutpixelbody"},
        };
        for (String[] g : guides) {
            LinearLayout guideCard = new LinearLayout(this);
            guideCard.setOrientation(LinearLayout.VERTICAL);
            guideCard.setBackground(glassCard(32));
            guideCard.setPadding(36, 28, 36, 28);
            TextView guideTitle = tv(t(g[0]), 17, textC(), true);
            guideCard.addView(guideTitle);
            TextView guideBody = tv(t(g[1]), 15, mutedC(), false);
            guideBody.setLineSpacing(0, 1.4f);
            guideBody.setPadding(0, 14, 0, 0);
            guideCard.addView(guideBody);
            page.addView(guideCard, margins(
                    lp(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 0),
                    0, 24, 0, 0));
        }

        Button backBtn = pageButton(t("back"), true);
        backBtn.setOnClickListener(v -> dlg.dismiss());
        page.addView(backBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 32, 0, 0));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        dlg.setContentView(sv);
        applySystemInsets(sv);
        dlg.setOnDismissListener(d -> {
            notifOpenStatusView = null;
            bgOpenStatusView = null;
            refreshNotifStatus();
        });
        dlg.show();
        refreshNotifStatus();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setBackgroundDrawable(pageBgDrawable());
        }
    }

    /**
     * Re-read live notification + battery status and update the
     * existing status labels in place (no rows are rebuilt, so
     * nothing duplicates). Called on resume (returning from system
     * settings), after a permission result, and when the settings /
     * troubleshooting pages are shown.
     */
    private void refreshNotifStatus() {
        boolean notif = notificationsEnabled();
        boolean bg = batteryUnrestricted();
        if (notifHelpStatusView != null) {
            notifHelpStatusView.setText(t(notif && bg ? "stateon" : "stateoff"));
        }
        if (notifOpenStatusView != null) {
            notifOpenStatusView.setText(t(notif ? "stateon" : "stateoff"));
        }
        if (bgOpenStatusView != null) {
            bgOpenStatusView.setText(t(bg ? "stateon" : "stateoff"));
        }
    }

    /** Are notifications currently allowed for this app? */
    private boolean notificationsEnabled() {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= 24) {
                android.app.NotificationManager nm = (android.app.NotificationManager)
                        getSystemService(NOTIFICATION_SERVICE);
                if (nm == null || !nm.areNotificationsEnabled()) return false;
                // Channel switched off in system settings also counts
                // as notifications off, even if the app toggle is on.
                if (Build.VERSION.SDK_INT >= 26) {
                    android.app.NotificationChannel ch =
                            nm.getNotificationChannel("tasks");
                    if (ch != null && ch.getImportance()
                            == android.app.NotificationManager.IMPORTANCE_NONE) {
                        return false;
                    }
                }
                return true;
            }
        } catch (Exception ignored) { }
        return true;
    }

    /** Is the app exempt from battery optimization (background OK)? */
    private boolean batteryUnrestricted() {
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                android.os.PowerManager pm = (android.os.PowerManager)
                        getSystemService(POWER_SERVICE);
                return pm != null
                        && pm.isIgnoringBatteryOptimizations(getPackageName());
            }
        } catch (Exception ignored) { }
        return true;
    }

    private void openAppDetailsSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, t("settingfail"), Toast.LENGTH_LONG).show();
        }
    }

    /** Jump to this app's system notification settings page. */
    private void openNotificationSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                startActivity(i);
                return;
            }
        } catch (Exception ignored) { }
        openAppDetailsSettings();
    }

    /**
     * Jump to battery settings so the app can keep running in the
     * background. OEM autostart pages (Xiaomi/vivo/iQOO) have no
     * standard intent, so app details is the fallback there.
     */
    private void openBackgroundSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 23 && !batteryUnrestricted()) {
                Intent i = new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
                return;
            }
            if (Build.VERSION.SDK_INT >= 23) {
                startActivity(new Intent(
                        Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                return;
            }
        } catch (Exception ignored) { }
        openAppDetailsSettings();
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
    private TextView settingRow(LinearLayout parent, int iconRes, String label, String detail,
                            View.OnClickListener action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(28, 26, 24, 26);
        row.setBackground(glassChip( 28));
        pressable(row);
        row.setOnClickListener(action);
        ImageView rowIcon = icon(iconRes, 96, accentOnGlass());
        rowIcon.setPadding(20, 20, 20, 20);
        rowIcon.setBackground(glassBg(accentSoft(), 999, 0xFF, 0xFF));
        row.addView(rowIcon);
        TextView rowLabel = tv(label, 17, textC(), false);
        rowLabel.setPadding(28, 0, 0, 0);
        row.addView(rowLabel,
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView detailView = null;
        if (detail != null && !detail.isEmpty()) {
            detailView = tv(detail, 15, mutedC(), false);
            detailView.setPadding(16, 0, 8, 0);
            row.addView(detailView);
        }
        row.addView(icon(R.drawable.ic_chevron_right, 52, mutedC()));
        // Connected group: hairline gaps between rows (M3 Expressive).
        parent.addView(row, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 3, 0, 3));
        return detailView;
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
    // Logo drawn in code (blue rounded square, white checklist):
    // no drawable resource, no tint, no alpha surprises, so it is
    // fully visible on light, dark and black backgrounds alike.
    private static final RectF LOGO_BOX = new RectF();
    private static void drawLogo(Canvas c, float left, float top,
            float size, int alpha, Paint p) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF1C7BDD);
        p.setAlpha(alpha);
        LOGO_BOX.set(left, top, left + size, top + size);
        c.drawRoundRect(LOGO_BOX, size * 0.22f, size * 0.22f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(size * 0.055f);
        p.setColor(0xFFFFFFFF);
        p.setAlpha(alpha);
        for (int i = 0; i < 3; i++) {
            float y = top + size * (0.32f + i * 0.18f);
            // check mark
            c.drawLine(left + size * 0.20f, y,
                    left + size * 0.28f, y + size * 0.07f, p);
            c.drawLine(left + size * 0.28f, y + size * 0.07f,
                    left + size * 0.40f, y - size * 0.08f, p);
            // list line
            c.drawLine(left + size * 0.50f, y,
                    left + size * 0.79f, y, p);
        }
        p.setAlpha(255);
    }

    private class LogoView extends View {
        private final Paint logoPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        LogoView() { super(MainActivity.this); }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float size = Math.min(getWidth(), getHeight());
            if (size <= 0) return;
            drawLogo(c, (getWidth() - size) / 2f,
                    (getHeight() - size) / 2f, size, 255, logoPaint);
        }
    }

    private LogoView logoView() { return logoView(80); }
    private LogoView logoView(int sizeDp) {
        LogoView logo = new LogoView();
        logo.setAlpha(1f);
        int px = dp(sizeDp);
        LinearLayout.LayoutParams logoParams =
                new LinearLayout.LayoutParams(px, px);
        logoParams.gravity = Gravity.CENTER_HORIZONTAL;
        logo.setLayoutParams(logoParams);
        return logo;
    }


    /** Animated page icon (not the logo): a different drawn icon
     *  per setup page, looping smoothly - globe meridians turn,
     *  sun rays rotate around a moon, palette dots orbit, the
     *  plus pulses, the bottom-bar capsule slides, the check
     *  draws itself. Colourful + ink outline, readable on the
     *  light and dark gradient alike. */
    private class AnimatedIconView extends View {
        private final Paint ip = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final Path path = new Path();
        private final int[] cols = {0xFF2E7CF6, 0xFF7A5CFF,
                0xFFFF5C8A, 0xFFFF9A4D, 0xFF2EBF8F};
        private int kind = 1;
        private boolean darkInk = false;
        private boolean iconRunning = false;
        private final Choreographer.FrameCallback iconFrame =
                new Choreographer.FrameCallback() {
            @Override public void doFrame(long frameTimeNanos) {
                if (!iconRunning) return;
                invalidate();
                Choreographer.getInstance().postFrameCallback(this);
            }
        };
        AnimatedIconView() {
            super(MainActivity.this);
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
        void setKind(int k) { if (kind != k) { kind = k; invalidate(); } }
        void setDarkInk(boolean d) {
            if (darkInk != d) { darkInk = d; invalidate(); }
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            iconRunning = true;
            Choreographer.getInstance().removeFrameCallback(iconFrame);
            Choreographer.getInstance().postFrameCallback(iconFrame);
        }
        @Override protected void onDetachedFromWindow() {
            iconRunning = false;
            Choreographer.getInstance().removeFrameCallback(iconFrame);
            super.onDetachedFromWindow();
        }
        @Override protected void onVisibilityChanged(View v, int vis) {
            super.onVisibilityChanged(v, vis);
            boolean run = vis == VISIBLE && isAttachedToWindow();
            if (run && !iconRunning) {
                iconRunning = true;
                Choreographer.getInstance().postFrameCallback(iconFrame);
            } else if (!run) {
                iconRunning = false;
                Choreographer.getInstance().removeFrameCallback(iconFrame);
            }
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) * 0.34f;
            float t = (SystemClock.uptimeMillis() % 60000L) / 1000f;
            int ink = darkInk ? 0xFFF2F6FF : 0xFF1A2433;
            float lw = Math.max(2.5f, r * 0.09f);
            ip.setShader(null);
            ip.setStrokeCap(Paint.Cap.ROUND);
            ip.setStrokeJoin(Paint.Join.ROUND);
            float bob = (float) Math.sin(t * 2.2) * r * 0.05f;
            cy += bob;
            if (kind == 0) { // globe, meridians turning
                ip.setStyle(Paint.Style.STROKE);
                ip.setStrokeWidth(lw);
                ip.setColor(cols[0]); ip.setAlpha(255);
                c.drawCircle(cx, cy, r, ip);
                for (int i = 0; i < 3; i++) {
                    float ph = (float) Math.cos(t * 1.8 + i * 2.09);
                    box.set(cx - r * Math.abs(ph), cy - r,
                            cx + r * Math.abs(ph), cy + r);
                    ip.setColor(cols[i % cols.length]);
                    c.drawOval(box, ip);
                }
                for (int i = -1; i <= 1; i++) {
                    float yy = cy + i * r * 0.5f;
                    float half = (float) Math.sqrt(Math.max(0f,
                            r * r - (i * r * 0.5f) * (i * r * 0.5f)));
                    ip.setColor(ink); ip.setAlpha(160);
                    c.drawLine(cx - half, yy, cx + half, yy, ip);
                }
                ip.setAlpha(255);
            } else if (kind == 1) { // sun rays rotate, moon centre
                ip.setStyle(Paint.Style.STROKE);
                ip.setStrokeWidth(lw);
                for (int i = 0; i < 8; i++) {
                    double a = t * 0.9 + i * Math.PI / 4;
                    ip.setColor(cols[i % cols.length]); ip.setAlpha(255);
                    c.drawLine(cx + (float) Math.cos(a) * r * 0.82f,
                            cy + (float) Math.sin(a) * r * 0.82f,
                            cx + (float) Math.cos(a) * r * 1.12f,
                            cy + (float) Math.sin(a) * r * 1.12f, ip);
                }
                ip.setStyle(Paint.Style.FILL);
                ip.setColor(0xFFFFC94D);
                c.drawCircle(cx, cy, r * 0.62f, ip);
                ip.setColor(darkInk ? 0xFF16263F : 0xFFE8F3FF);
                float off = r * (0.28f + 0.10f
                        * (float) Math.sin(t * 1.6));
                c.drawCircle(cx + off, cy - r * 0.14f, r * 0.52f, ip);
            } else if (kind == 2) { // palette, dots orbit + pulse
                ip.setStyle(Paint.Style.FILL);
                ip.setColor(darkInk ? 0x33FFFFFF : 0xE6FFFFFF);
                c.drawCircle(cx, cy, r, ip);
                ip.setStyle(Paint.Style.STROKE);
                ip.setStrokeWidth(lw);
                ip.setColor(ink); ip.setAlpha(200);
                c.drawCircle(cx, cy, r, ip);
                ip.setAlpha(255);
                ip.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 5; i++) {
                    double a = t * 1.4 + i * Math.PI * 2 / 5;
                    float rr = r * 0.58f;
                    float dr = r * (0.17f + 0.04f
                            * (float) Math.sin(t * 3 + i * 1.3));
                    ip.setColor(cols[i]);
                    c.drawCircle(cx + (float) Math.cos(a) * rr,
                            cy + (float) Math.sin(a) * rr, dr, ip);
                }
                ip.setColor(ink);
                c.drawCircle(cx, cy, r * 0.12f, ip);
            } else if (kind == 3) { // add: card + pulsing plus
                float sc = 1f + 0.05f * (float) Math.sin(t * 2.6);
                box.set(cx - r * sc, cy - r * sc, cx + r * sc, cy + r * sc);
                ip.setStyle(Paint.Style.FILL);
                ip.setColor(cols[0]); ip.setAlpha(255);
                c.drawRoundRect(box, r * 0.35f, r * 0.35f, ip);
                ip.setStyle(Paint.Style.STROKE);
                ip.setStrokeWidth(lw * 1.5f);
                ip.setColor(0xFFFFFFFF);
                float arm = r * (0.42f + 0.07f
                        * (float) Math.sin(t * 2.6));
                c.drawLine(cx - arm, cy, cx + arm, cy, ip);
                c.drawLine(cx, cy - arm, cx, cy + arm, ip);
                for (int i = 0; i < 3; i++) {
                    double a = t * 1.8 + i * 2.09;
                    ip.setStyle(Paint.Style.FILL);
                    ip.setColor(cols[(i + 2) % cols.length]);
                    c.drawCircle(cx + (float) Math.cos(a) * r * 1.18f,
                            cy + (float) Math.sin(a) * r * 1.18f,
                            r * 0.10f, ip);
                }
            } else if (kind == 4) { // bottom bar, capsule slides
                box.set(cx - r * 1.25f, cy - r * 0.42f,
                        cx + r * 1.25f, cy + r * 0.42f);
                ip.setStyle(Paint.Style.FILL);
                ip.setColor(darkInk ? 0x33FFFFFF : 0xE6FFFFFF);
                ip.setAlpha(255);
                c.drawRoundRect(box, r * 0.42f, r * 0.42f, ip);
                float slide = (float) Math.sin(t * 1.7) * r * 0.62f;
                box.set(cx + slide - r * 0.42f, cy - r * 0.30f,
                        cx + slide + r * 0.42f, cy + r * 0.30f);
                ip.setColor(cols[0]);
                c.drawRoundRect(box, r * 0.30f, r * 0.30f, ip);
                ip.setColor(ink);
                for (int i = -1; i <= 1; i++) {
                    ip.setAlpha(170);
                    c.drawCircle(cx + i * r * 0.72f, cy, r * 0.09f, ip);
                }
                ip.setAlpha(255);
                ip.setStyle(Paint.Style.STROKE);
                ip.setStrokeWidth(lw);
                ip.setColor(cols[2]);
                float waveY = cy - r * 0.85f;
                path.reset();
                for (int i = 0; i <= 24; i++) {
                    float fx = cx - r * 1.25f + i / 24f * r * 2.5f;
                    float fy = waveY + (float) Math.sin(
                            i / 24f * 6.28f + t * 3.2) * r * 0.10f;
                    if (i == 0) path.moveTo(fx, fy); else path.lineTo(fx, fy);
                }
                c.drawPath(path, ip);
            } else { // done: check draws itself in a loop
                ip.setStyle(Paint.Style.FILL);
                ip.setColor(cols[4]); ip.setAlpha(255);
                float pulse = 1f + 0.04f * (float) Math.sin(t * 2.4);
                c.drawCircle(cx, cy, r * pulse, ip);
                float f = (t % 2.4f) / 2.4f;
                float draw = f < 0.45f ? f / 0.45f
                        : f < 0.85f ? 1f : 1f - (f - 0.85f) / 0.15f;
                ip.setStyle(Paint.Style.STROKE);
                ip.setStrokeWidth(lw * 1.6f);
                ip.setColor(0xFFFFFFFF);
                float x1 = cx - r * 0.45f, y1 = cy + r * 0.02f;
                float x2 = cx - r * 0.14f, y2 = cy + r * 0.36f;
                float x3 = cx + r * 0.50f, y3 = cy - r * 0.38f;
                if (draw <= 0.4f) {
                    float g = draw / 0.4f;
                    c.drawLine(x1, y1, x1 + (x2 - x1) * g,
                            y1 + (y2 - y1) * g, ip);
                } else {
                    c.drawLine(x1, y1, x2, y2, ip);
                    float g = (draw - 0.4f) / 0.6f;
                    c.drawLine(x2, y2, x2 + (x3 - x2) * g,
                            y2 + (y3 - y2) * g, ip);
                }
                for (int i = 0; i < 5; i++) {
                    double a = t * 1.5 + i * Math.PI * 2 / 5;
                    ip.setStyle(Paint.Style.FILL);
                    ip.setColor(cols[i]);
                    c.drawCircle(cx + (float) Math.cos(a) * r * 1.22f,
                            cy + (float) Math.sin(a) * r * 1.22f,
                            r * 0.09f, ip);
                }
            }
            ip.setAlpha(255);
        }
    }

    private Button pageButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextColor(primary ? Color.WHITE : textC());
        b.setBackground(primary ? bg(accent(), 48) : glassChip(48));
        b.setTextSize(15);
        b.setPadding(40, 12, 40, 12);
        return b;
    }

    private void aboutPage() {
        final Dialog dlg = fullPageDialog();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(56, 40, 56, 36);
        page.setBackground(pageBgDrawable());

        LinearLayout.LayoutParams logoLp = lp(dp(72), dp(72), 0);
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(logoView(72), logoLp);

        TextView name = tv("Tasks", 30, textC(), true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, 18, 0, 4);
        page.addView(name);
        TextView version = tv(t("version") + currentVersionName(), 16, mutedC(), true);
        version.setGravity(Gravity.CENTER);
        version.setPadding(40, 16, 40, 16);
        final int[] versionTaps = {0};
        final long[] versionTapAt = {0};
        version.setOnClickListener(v -> {
            long now = SystemClock.uptimeMillis();
            if (now - versionTapAt[0] > 2000) versionTaps[0] = 0;
            versionTapAt[0] = now;
            versionTaps[0]++;
            if (versionTaps[0] >= 7) {
                versionTaps[0] = 0;
                showFireworks();
            }
        });
        // Version text stays at the true centre of the page; the
        // waterline speech bubble is absolutely positioned to its
        // right in a FrameLayout, so it never pushes the version
        // off-centre.
        FrameLayout versionRow = new FrameLayout(this);
        FrameLayout.LayoutParams versionLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        versionRow.addView(version, versionLp);
        TextView waterPill = tv(t("waterline"), 12, accentOnGlass(), true);
        waterPill.setGravity(Gravity.CENTER);
        waterPill.setSingleLine(true);
        waterPill.setLetterSpacing(0.08f);
        // Extra left padding is the bubble tail's room: text
        // centres in the pill body, tail points left from the
        // upper-left toward the version text.
        waterPill.setPadding(dp(10) + dp(7), dp(4), dp(10), dp(4));
        waterPill.setBackground(new SpeechBubbleDrawable(accentSoft(), dp(7)));
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        versionRow.addView(waterPill, pillLp);
        versionRow.post(() -> {
            // Version view has 40px right padding; subtract it so
            // the bubble tail tip sits right against the version
            // glyphs (about 1dp gap) instead of floating away.
            float shift = version.getWidth() / 2f - 40f
                    + waterPill.getWidth() / 2f + dp(1);
            float maxShift = Math.max(0, (versionRow.getWidth() - waterPill.getWidth()) / 2f);
            waterPill.setTranslationX(Math.min(shift, maxShift));
        });
        page.addView(versionRow, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        TextView author = tv(t("author"), 16, mutedC(), false);
        author.setGravity(Gravity.CENTER);
        author.setPadding(0, 4, 0, 0);
        page.addView(author);
        TextView intro = tv(t("aboutbody"), 16, textC(), false);
        intro.setGravity(Gravity.CENTER);
        intro.setPadding(0, 14, 0, 22);
        page.addView(intro);

        Button changelogBtn = pageButton(t("changelog"), false);
        compoundIcon(changelogBtn, R.drawable.ic_list, textC());
        changelogBtn.setOnClickListener(v -> changelogPage());
        page.addView(changelogBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 12));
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
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 12));
        Button updateBtn = pageButton(t("updateopt") + "  " + currentVersionName(), false);
        compoundIcon(updateBtn, R.drawable.ic_update, textC());
        updateBtn.setOnClickListener(v -> checkForUpdate());
        page.addView(updateBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 12));
        Button privacyBtn = pageButton(t("privacy"), false);
        compoundIcon(privacyBtn, R.drawable.ic_info, textC());
        privacyBtn.setOnClickListener(v -> legalPage(true));
        page.addView(privacyBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 12));
        Button termsBtn = pageButton(t("terms"), false);
        compoundIcon(termsBtn, R.drawable.ic_book, textC());
        termsBtn.setOnClickListener(v -> legalPage(false));
        page.addView(termsBtn, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 12));
        // contact links below Terms, above Close (low-key row)
        TextView contactTitle = tv(t("contact"), 15, mutedC(), false);
        contactTitle.setGravity(Gravity.CENTER);
        contactTitle.setPadding(0, 8, 0, 10);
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
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 6));
        LinearLayout contactRow2 = new LinearLayout(this);
        contactRow2.setOrientation(LinearLayout.HORIZONTAL);
        contactRow2.setGravity(Gravity.CENTER);
        contactRow2.addView(contactItem(R.drawable.ic_mastodon, "Mastodon", 0,
                "https://mastodon.social/@xkchen"));
        contactRow2.addView(contactItem(R.drawable.ic_deltachat, "Delta Chat", 0,
                "https://i.delta.chat/#9E895D4AF0F6F46D8745706645F4D1C184BFE6AB&v=3&i=2rp3nT3761WgHA5knLqS6gMR&s=2VZLmXe_GYGaNnDFoaP94Ghm&a=49iga2vpm%40nine.testrun.org&n=%E5%B0%8F%E5%8F%AF%E8%BE%B0"));
        // keep the second row's columns the same width as the first
        for (int i = 0; i < 2; i++) {
            View contactSpacer = new View(this);
            contactSpacer.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            contactRow2.addView(contactSpacer);
        }
        page.addView(contactRow2, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 18));

        // theme song hyperlink between contact icons and contributors
        TextView themeSongLink = tv(t("themesong"), 16, accent(), true);
        themeSongLink.setGravity(Gravity.CENTER);
        themeSongLink.setPadding(0, 4, 0, 18);
        themeSongLink.setPaintFlags(themeSongLink.getPaintFlags()
                | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        themeSongLink.setOnClickListener(v ->
                openUrl("https://xkcblog.online/media/tasks-theme.mp3"));
        page.addView(themeSongLink);

        // contributors below contact icons, above Close: tester left, author right
        LinearLayout contribCard = new LinearLayout(this);
        contribCard.setOrientation(LinearLayout.VERTICAL);
        contribCard.setGravity(Gravity.CENTER_HORIZONTAL);
        contribCard.setBackground(glassChip(64));
        contribCard.setPadding(24, 20, 24, 22);
        TextView contribTitle = tv(t("cocreators"), 17, mutedC(), true);
        contribTitle.setGravity(Gravity.CENTER);
        contribTitle.setPadding(0, 0, 0, 14);
        contribCard.addView(contribTitle);
        LinearLayout contribRow = new LinearLayout(this);
        contribRow.setOrientation(LinearLayout.HORIZONTAL);
        contribRow.setGravity(Gravity.CENTER);
        contribRow.addView(contributorItem(R.drawable.avatar_tester,
                "\u7199\u7136", t("roletester"),
                "https://github.com/xiran0420"));
        contribRow.addView(contributorItem(R.drawable.avatar_author,
                "\u5c0f\u53ef\u8fb0", t("rolelead"),
                "https://xkcblog.online"));
        contribCard.addView(contribRow, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        page.addView(contribCard, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, 18));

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



    // ---------- New Year fireworks easter egg: tap About version 7 times ----------
    private MediaPlayer fireworksPlayer;

    private void showFireworks() {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        FireworksView view = new FireworksView(this);
        view.setOnClickListener(v -> dlg.dismiss());
        dlg.setContentView(view);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            dlg.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        }
        dlg.setOnDismissListener(d -> { view.stop(); stopFireworksSound(); });
        dlg.show();
        playFireworksSound();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (dlg.isShowing()) dlg.dismiss();
        }, 4500);
    }

    private void playFireworksSound() {
        stopFireworksSound();
        try {
            fireworksPlayer = MediaPlayer.create(this, R.raw.fireworks);
            if (fireworksPlayer == null) return;
            fireworksPlayer.setOnCompletionListener(mp -> stopFireworksSound());
            fireworksPlayer.setOnErrorListener((mp, what, extra) -> {
                stopFireworksSound();
                return true;
            });
            fireworksPlayer.start();
        } catch (Exception ignored) {
            stopFireworksSound();
        }
    }

    private void stopFireworksSound() {
        if (fireworksPlayer != null) {
            try { fireworksPlayer.release(); } catch (Exception ignored) { }
            fireworksPlayer = null;
        }
    }

    private class FireworksView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final java.util.Random rnd = new java.util.Random();
        private final ArrayList<float[]> parts = new ArrayList<>();
        private final int[] colors = {0xFFFFD54F, 0xFFFF5252, 0xFF40C4FF,
                0xFF69F0AE, 0xFFE040FB, 0xFFFF9100, 0xFFFFFFFF};
        private long startAt;
        private boolean running = true;

        FireworksView(android.content.Context ctx) {
            super(ctx);
            startAt = SystemClock.uptimeMillis();
        }

        void stop() { running = false; }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
        }

        private void burst(float cx, float cy) {
            int color = colors[rnd.nextInt(colors.length)];
            for (int i = 0; i < 90; i++) {
                double a = rnd.nextDouble() * Math.PI * 2;
                float sp = 3 + rnd.nextFloat() * 11;
                parts.add(new float[]{cx, cy, (float) (Math.cos(a) * sp),
                        (float) (Math.sin(a) * sp), 1f, color});
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawColor(0xCC050510);
            long elapsed = SystemClock.uptimeMillis() - startAt;
            if (running && elapsed < 3200 && rnd.nextInt(18) == 0) {
                burst(getWidth() * (0.15f + rnd.nextFloat() * 0.7f),
                        getHeight() * (0.15f + rnd.nextFloat() * 0.45f));
            }
            if (parts.isEmpty() && elapsed < 300) {
                burst(getWidth() / 2f, getHeight() * 0.35f);
            }
            java.util.Iterator<float[]> it = parts.iterator();
            while (it.hasNext()) {
                float[] q = it.next();
                q[0] += q[2]; q[1] += q[3];
                q[2] *= 0.985f; q[3] = q[3] * 0.985f + 0.12f;
                q[4] -= 0.012f;
                if (q[4] <= 0) { it.remove(); continue; }
                paint.setColor((int) q[5]);
                paint.setAlpha((int) (255 * q[4]));
                canvas.drawCircle(q[0], q[1], 3.5f, paint);
            }
            paint.setAlpha(255);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(dp(30));
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            canvas.drawText(t("newyear"), getWidth() / 2f,
                    getHeight() * 0.78f, paint);
            if (running) postInvalidateDelayed(16);
        }
    }

    private LinearLayout contributorItem(int res, String name, String role, String url) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        item.setPadding(12, 4, 12, 4);
        item.setClickable(true);
        item.setFocusable(true);
        item.setContentDescription(name);
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(80), dp(80)));
        iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        iv.setClipToOutline(true);
        item.addView(iv);
        TextView tvName = tv(name, 17, textC(), true);
        tvName.setGravity(Gravity.CENTER);
        tvName.setPadding(0, 8, 0, 1);
        item.addView(tvName);
        TextView tvRole = tv(role, 13, mutedC(), false);
        tvRole.setGravity(Gravity.CENTER);
        item.addView(tvRole);
        item.setOnClickListener(v -> openUrl(url));
        return item;
    }

    /** One small low-key contact item: official icon over a tiny label. */
    private LinearLayout contactItem(int res, String label, int tint, String url) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        // Equal-width columns so labels (Discord / Telegram) are never truncated
        item.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        item.setPadding(10, 4, 10, 4);
        item.setClickable(true);
        item.setFocusable(true);
        item.setContentDescription(label);
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        if (tint != 0) iv.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(32), dp(32)));
        item.addView(iv);
        TextView tvLabel = tv(label, 13, mutedC(), false);
        tvLabel.setGravity(Gravity.CENTER);
        tvLabel.setSingleLine(true);
        tvLabel.setEllipsize(null);
        tvLabel.setPadding(0, 6, 0, 0);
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
        page.setPadding(64, 56, 64, 48);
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
        page.setPadding(64, 56, 64, 48);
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

    private boolean systemDark() {
        return (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }
    private boolean resolveDark() {
        return darkMode == 0 ? systemDark() : darkMode == 2;
    }
    /** Apply a dark/light choice and refresh the widget at once, so
     *  the home-screen widget never waits for an app restart. */
    private void applyDarkMode(int mode) {
        darkMode = mode;
        dark = resolveDark();
        prefs().edit().putInt("darkMode", darkMode)
                .putBoolean("dark", dark).apply();
        TodayTasksWidget.updateAll(this);
        rebuildWithCrossfade();
    }
    private void darkModeDialog() {
        String[] items = {
                "📱 " + t("followdark")
                        + (darkMode == 0 ? " ✓" + t("current") : ""),
                "☀️ " + t("lightmode")
                        + (darkMode == 1 ? " ✓" + t("current") : ""),
                "🌙 " + t("darkmode")
                        + (darkMode == 2 ? " ✓" + t("current") : "")};
        showPickDialog(t("darklightopt"), items, darkMode, w -> {
            if (w != darkMode) applyDarkMode(w);
        });
    }

    private void themeDialog() {
        String[] items = new String[THEME_ORDER.length];
        int selected = 0;
        for (int pos = 0; pos < items.length; pos++) {
            int i = THEME_ORDER[pos];
            if (i == themeIdx) selected = pos;
            items[pos] = THEME_DOTS[i] + " " + t("theme" + i)
                    + (i == themeIdx ? " ✓" + t("current") : "");
        }
        showPickDialog(t("themeopt"), items, selected, pos -> {
            int w = THEME_ORDER[pos];
            if (w == themeIdx) return;
            themeIdx = w;
            prefs().edit().putInt("themeIdx", themeIdx).apply();
            TodayTasksWidget.updateAll(this);
            rebuildWithCrossfade();
        });
    }

    private void languageDialog() {
        // "Follow system language" is first and is the default.
        String[] items = new String[LANG_NAMES.length + 1];
        items[0] = "📱" + (langFollowSystem ? " ✓ " : " ") + t("followlang")
                + (langFollowSystem ? t("current") : "");
        int selectedPos = langFollowSystem ? 0 : 1;
        for (int pos = 0; pos < LANG_ORDER.length; pos++) {
            int i = LANG_ORDER[pos];
            boolean sel = !langFollowSystem && i == lang;
            if (sel) selectedPos = pos + 1;
            items[pos + 1] = LANG_FLAGS[i] + (sel ? " ✓ " : " ") + LANG_NAMES[i]
                    + (sel ? t("current") : "");
        }
        showPickDialog(t("setlang"), items, selectedPos,
                w -> setLanguage(w == 0 ? -1 : LANG_ORDER[w - 1]));
    }

    /** idx -1 = follow the system language (the default). */
    private void setLanguage(int idx) {
        if (idx < 0) {
            if (langFollowSystem) return;
            langFollowSystem = true;
            lang = systemLang();
            prefs().edit().putBoolean("langFollow", true)
                    .putInt("langIdx", lang).apply();
        } else {
            if (!langFollowSystem && idx == lang) return;
            langFollowSystem = false;
            lang = idx;
            prefs().edit().putBoolean("langFollow", false)
                    .putInt("langIdx", lang).apply();
                    TodayTasksWidget.updateAll(this);
        }
        TodayTasksWidget.updateAll(this);
        rebuildWithCrossfade();
    }

    private void statsPage() {
        long todayStart = startOfToday();
        int done = 0, dueToday = 0, overdue = 0, active = 0;
        for (Task task : tasks) {
            if (task.trashedAt > 0) continue;
            active++;
            if (task.done) done++;
            else if (task.due >= todayStart && task.due < todayStart + 86400000L) dueToday++;
            else if (task.due > 0 && task.due < todayStart) overdue++;
        }
        int pct = active == 0 ? 0 : done * 100 / active;
        showInfoDialog(t("statstitle"), String.format(t("statsbody"),
                active, done, pct, dueToday, overdue));
    }


    /** Full-page welcome animation for onboarding page 1: this view
     *  fills the whole dialog edge to edge (no card, no panel, no
     *  border) and the language UI sits directly on it. Clean
     *  self-contained stage timeline recreating a system boot/setup
     *  sequence in our own Canvas code (no assets, no mascot): black
     *  page, one dot, four breathing dots in a tilted diamond, dots
     *  fuse into a glowing orb, orb dissolves into a light-blue/pink
     *  diagonal gradient, typewriter greeting upper-left, typewriter
     *  "XKC TASKS" + per-character gradient slogan line, constellation
     *  with welcome subtitle, multilingual greeting carousel with
     *  morphing colourful lines, then the language setup fades in
     *  over the settled gradient. The sequence plays alone
     *  full-screen first; no setup UI overlays it.
     *  Stops when detached or hidden; reduced motion draws the
     *  static gradient + slogan only. */
    private class WelcomeAnimView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        // Preallocated draw objects: zero allocation per frame.
        private final RectF pageRect = new RectF();
        private final RectF arcRect = new RectF();
        private final Path linePath = new Path();
        private final Typeface boldFace =
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD);
        private final int[] gradStops = {0xFF2E7CF6, 0xFF7A5CFF,
                0xFFFF5C8A, 0xFFD6339E};
        private final int[] lineCols = {0xFF2E7CF6, 0xFF7A5CFF,
                0xFFFF5C8A, 0xFFFF9A4D, 0xFF2EBF8F};
        private final float[] constAngs = {0.2f, 0.9f, 1.5f, 2.2f, 2.8f,
                3.4f, 4.0f, 4.6f, 5.2f, 5.8f};
        private final float[] constRads = {0.95f, 0.7f, 1f, 0.62f, 0.88f,
                0.74f, 1f, 0.66f, 0.92f, 0.78f};
        private final float[] constCos = new float[10];
        private final float[] constSin = new float[10];
        private final float[] dotCos = new float[4];
        private final float[] dotSin = new float[4];
        private final String[] greetings = {"你好", "Hello", "Bonjour", "Hola"};
        private final String[] greetLines = {"你好", "Hello."};
        private final String[] tasksLines = {"XKC TASKS", "已煥然一新"};
        private final String[] welcomeLines = {"歡迎使用 XKC TASKS"};
        private LinearGradient bgShader;
        private LinearGradient darkBgShader;
        private float darkMix = 0f;
        private float darkTarget = 0f;
        private long lastDarkMs = 0;
        private RadialGradient orbShader;
        private RadialGradient expandShader;
        private final RectF orbRect = new RectF();
        private float density = 1f;
        private String line2 = "已煥然一新";
        private String welcomeText = "歡迎使用 XKC TASKS";
        private boolean running = false;
        private boolean reduced = false;
        // Continuous one-shot timeline (seconds): dots -> orb ->
        // gradient -> greeting -> brand -> constellation ->
        // greetings -> language setup settles in. No loop back to
        // black while the setup UI is on screen.
        private float animT = 0f;
        private long lastFrameMs = 0;
        private boolean setupNotified = false;
        private Runnable onSetupReady;
        static final float SETUP_T = 16.4f;
        // Vsync-aligned frame callback: one invalidate per display
        // frame (60fps+), continuous float time, no timer drift.
        private final Choreographer.FrameCallback frame =
                new Choreographer.FrameCallback() {
            @Override public void doFrame(long frameTimeNanos) {
                if (!running) return;
                long now = SystemClock.uptimeMillis();
                if (lastFrameMs != 0) {
                    // Slow, calm pacing like the reference: the
                    // 16.4s timeline plays at 0.5x, about 33s
                    // real time. Tapping does NOT accelerate it;
                    // only the next capsule advances.
                    float dt = Math.min(0.05f,
                            (now - lastFrameMs) / 1000f);
                    animT += dt * 0.5f;
                }
                lastFrameMs = now;
                if (lastDarkMs != 0 && darkMix != darkTarget) {
                    float step = Math.min(0.05f,
                            (now - lastDarkMs) / 1000f) * 2.8f;
                    darkMix += Math.max(-step,
                            Math.min(step, darkTarget - darkMix));
                }
                lastDarkMs = now;
                // Hold indefinitely on the setup page: cap the
                // timeline at the settled frame, never loop back
                // to black or auto-advance. Only the next
                // capsule moves on.
                if (animT > SETUP_T + 0.6f) animT = SETUP_T + 0.6f;
                if (animT >= SETUP_T && !setupNotified) {
                    setupNotified = true;
                    if (onSetupReady != null) onSetupReady.run();
                }
                invalidate();
                Choreographer.getInstance().postFrameCallback(this);
            }
        };

        WelcomeAnimView() {
            super(MainActivity.this);
            float scale = android.provider.Settings.Global.getFloat(
                    getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            reduced = scale == 0f;
            density = getResources().getDisplayMetrics().density;
            double tilt = Math.toRadians(18);
            for (int i = 0; i < 4; i++) {
                dotCos[i] = (float) Math.cos(tilt + i * Math.PI / 2);
                dotSin[i] = (float) Math.sin(tilt + i * Math.PI / 2);
            }
            for (int i = 0; i < constAngs.length; i++) {
                constCos[i] = (float) Math.cos(constAngs[i]);
                constSin[i] = (float) Math.sin(constAngs[i]);
            }
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        @Override protected void onSizeChanged(int w, int h,
                int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            pageRect.set(0, 0, w, h);
            bgShader = new LinearGradient(0, 0, w, h,
                    new int[]{0xFFD9EEFF, 0xFF8FC7F7, 0xFFB7A6F2,
                            0xFFF2A3C6, 0xFFFFD3AE},
                    new float[]{0f, 0.34f, 0.58f, 0.82f, 1f},
                    Shader.TileMode.CLAMP);
            darkBgShader = new LinearGradient(0, 0, w, h,
                    new int[]{0xFF070D1F, 0xFF122A52, 0xFF2B1B52,
                            0xFF4A1E4D, 0xFF14264A},
                    new float[]{0f, 0.34f, 0.58f, 0.82f, 1f},
                    Shader.TileMode.CLAMP);
            float orbR = Math.max(1f, w * 0.30f);
            // Smooth radial glow (white core, warm then blue halo,
            // transparent rim): no concentric rings.
            orbShader = new RadialGradient(0f, 0f, orbR,
                    new int[]{0xFFFFFFFF, 0xFFFFE3D0, 0xFF9CC2FF,
                            0x007FB0FF},
                    new float[]{0f, 0.38f, 0.72f, 1f},
                    Shader.TileMode.CLAMP);
            // Feathered expansion: gradient colours fading to
            // transparent at the rim, scaled up from the orb.
            float diag = (float) Math.sqrt(w * w + h * h);
            expandShader = new RadialGradient(0f, 0f, diag * 0.62f,
                    new int[]{0xFFD9EEFF, 0xFF8FC7F7, 0xFFF2A3C6,
                            0x00F2A3C6},
                    new float[]{0f, 0.55f, 0.85f, 1f},
                    Shader.TileMode.CLAMP);
        }

        void setSlogan(String sloganLine2, String welcome, boolean isDark) {
            line2 = sloganLine2 == null || sloganLine2.isEmpty()
                    ? "已煥然一新" : sloganLine2;
            welcomeText = welcome == null || welcome.isEmpty()
                    ? "歡迎使用 XKC TASKS" : welcome;
            tasksLines[1] = line2;
            welcomeLines[0] = welcomeText;
            invalidate();
        }

        boolean reducedMotion() { return reduced; }

        void setOnSetupReady(Runnable r) { onSetupReady = r; }

        // Settled wave decoration: page 1 only. Later pages keep
        // the clean gradient so waves never cross the logo.
        private boolean decorVisible = true;
        void setDecorVisible(boolean v) {
            if (decorVisible != v) { decorVisible = v; invalidate(); }
        }

        /** Dark/light preview: gradient crossfades smoothly. */
        void setDarkPreview(boolean darkPreview) {
            darkTarget = darkPreview ? 1f : 0f;
            if (reduced) { darkMix = darkTarget; invalidate(); }
            else if (!running) setRunning(true);
        }

        /** Jump straight to the settled gradient (leaving page 1
         *  early, or returning to it): no stage text behind later
         *  pages, no replay of the activation sequence. */
        void settleNow() {
            if (animT < SETUP_T + 0.6f) animT = SETUP_T + 0.6f;
            setupNotified = true;
            invalidate();
        }

        void setRunning(boolean run) {
            if (run == running) return;
            running = run;
            Choreographer.getInstance().removeFrameCallback(frame);
            if (run && !reduced) {
                // Resume the continuous clock where it paused; never
                // restart to black under a revealed setup page.
                lastFrameMs = 0;
                Choreographer.getInstance().postFrameCallback(frame);
            } else {
                invalidate();
            }
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (getVisibility() == VISIBLE) setRunning(true);
        }

        @Override protected void onDetachedFromWindow() {
            setRunning(false);
            super.onDetachedFromWindow();
        }

        @Override protected void onVisibilityChanged(View changed, int vis) {
            super.onVisibilityChanged(changed, vis);
            setRunning(vis == VISIBLE && isAttachedToWindow());
        }

        private float clamp01(float v) {
            return v < 0f ? 0f : v > 1f ? 1f : v;
        }

        private float easeOut(float v) {
            v = clamp01(v);
            return 1f - (1f - v) * (1f - v) * (1f - v);
        }

        private float seg(float t, float a, float b) {
            return clamp01((t - a) / (b - a));
        }

        private int lerpColor(int c1, int c2, float f) {
            f = clamp01(f);
            int a = (int) (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * f);
            int r = (int) (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * f);
            int g = (int) (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * f);
            int b = (int) (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * f);
            return Color.argb(a, r, g, b);
        }

        private void drawGradientBg(Canvas c, float w, float h, float alpha,
                                    float density) {
            if (alpha <= 0f || bgShader == null) return;
            paint.setShader(bgShader);
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha((int) (255 * clamp01(alpha)));
            c.drawRect(pageRect, paint);
            paint.setAlpha(255);
            paint.setShader(null);
        }

        /** Typewriter lines, left aligned. progress = chars revealed
         *  (float; each new char fades light to dark). If gradient is
         *  true, second line chars take blue-violet-pink-magenta. */
        private void drawTypewriter(Canvas c, String[] lines, float progress,
                                    float x, float y, float lineH,
                                    float textSize, float fade, boolean gradient,
                                    long now, float density) {
            if (fade <= 0f) return;
            textPaint.setTextAlign(Paint.Align.LEFT);
            textPaint.setTypeface(boldFace);
            textPaint.setTextSize(textSize);
            float seen = 0f;
            float cursorX = x, cursorY = y;
            for (int li = 0; li < lines.length; li++) {
                String line = lines[li];
                float cx = x;
                for (int i = 0; i < line.length(); i++) {
                    float charFade = clamp01(progress - seen);
                    float chw = textPaint.measureText(line, i, i + 1);
                    if (charFade > 0f) {
                        int col = 0xFF1A2433;
                        if (gradient && li == 1 && line.length() > 1) {
                            float f = (float) i / (line.length() - 1);
                            int idx = Math.min(2, (int) (f * 3));
                            col = lerpColor(gradStops[idx], gradStops[idx + 1],
                                    f * 3 - idx);
                        }
                        textPaint.setColor(col);
                        textPaint.setAlpha((int) (255 * fade
                                * (0.25f + 0.75f * charFade)));
                        c.drawText(line, i, i + 1, cx, y + li * lineH, textPaint);
                    }
                    if (progress >= seen) {
                        cursorX = cx + chw;
                        cursorY = y + li * lineH;
                    }
                    cx += chw;
                    seen += 1f;
                }
                seen += 0.6f; // pause between lines
            }
            textPaint.setAlpha(255);
            if ((now / 450) % 2 == 0) {
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF1A2433);
                paint.setAlpha((int) (255 * fade));
                float curX = cursorX + 3 * density;
                c.drawRect(curX, cursorY - textSize * 0.82f,
                        curX + 2.2f * density, cursorY + textSize * 0.14f, paint);
                paint.setAlpha(255);
            }
        }

        // ---- TRUE MORPH helpers ----
        // One graphic element for the whole sequence: ten paths
        // (each 33 samples) plus their endpoint dots. Every point
        // position / radius / alpha / colour is a continuous
        // function of time; shapes blend by lerping the SAME
        // points between keyframe shapes. Nothing crossfades
        // between separate drawings, no stage hard-switches.
        private final float[] ptA = new float[2];
        private final float[] ptB = new float[2];
        private final Path clipCircle = new Path();
        // keyframe times and shape ids:
        // 0 constellation, 1 wave, 2 arcs, 3 loop, 4 pinwheel,
        // 5 settled wave
        // Lines graphic appears only at the constellation stage
        // (nothing beside the typewriter text), then morphs
        // constellation -> wave -> arcs -> loop -> pinwheel ->
        // settled wave as the language setup slides in.
        private final float[] morphT = {10.8f, 11.5f, 12.4f, 13.2f,
                14.0f, 14.8f, 15.6f, 16.4f};
        private final int[] morphShape = {0, 0, 1, 2, 3, 4, 4, 5};
        private final float[] morphScale = {0f, 1f, 1f, 1f, 1f,
                1f, 1f, 0.8f};
        private final float[] morphDotR = {0f, 5f, 1.8f, 0f, 0f,
                0f, 0f, 0f};
        private final float[] morphAlpha = {0f, 1f, 0.95f, 0.95f,
                0.95f, 0.85f, 0.85f, 0f};
        private final float[] morphCY = {0.42f, 0.42f, 0.42f, 0.42f,
                0.42f, 0.42f, 0.42f, 0.13f};

        private float smooth(float v) {
            v = clamp01(v);
            return v * v * (3f - 2f * v);
        }

        private float keyLerp(float t, float[] vals) {
            if (t <= morphT[0]) return vals[0];
            for (int i = 1; i < morphT.length; i++) {
                if (t <= morphT[i]) {
                    float f = smooth((t - morphT[i - 1])
                            / (morphT[i] - morphT[i - 1]));
                    return vals[i - 1] + (vals[i] - vals[i - 1]) * f;
                }
            }
            return vals[vals.length - 1];
        }

        /** Point s (0..1) of path k in a keyframe shape. */
        private void shapePoint(int shape, int k, float s, float cx,
                                float cy, float maxR, float t,
                                float[] out) {
            float x, y;
            // Continuous rotation: the whole line graphic turns
            // in circles the entire time, like the reference.
            double rot = t * 0.55;
            if (shape == 0) { // constellation spoke, slowly turning
                float rr = maxR * constRads[k] * s;
                double a = constAngs[k] + rot * 0.45;
                x = cx + (float) Math.cos(a) * rr;
                y = cy + (float) Math.sin(a) * rr;
            } else if (shape == 1 || shape == 5) { // full-width waves
                x = cx - maxR + s * maxR * 2f;
                y = cy + (k - 4.5f) * 26f * density
                        + (float) Math.sin(s * 6.28f + t * 1.6f + k)
                        * 26f * density;
            } else if (shape == 2) { // full-screen rotating arcs
                float rr = maxR * (0.16f + (k % 5) * 0.21f);
                double a = Math.toRadians(-160 + (k % 5) * 14
                        + (k / 5) * 180 + s * 300) + rot;
                x = cx + (float) Math.cos(a) * rr;
                y = cy + (float) Math.sin(a) * rr;
            } else if (shape == 3) { // rotating loop spiral
                double a = s * Math.PI * 4 + k * 0.63 + rot;
                float rr = maxR * (0.12f + 0.88f * s)
                        * (1f + 0.10f * (float) Math.sin(t * 1.6f + k));
                x = cx + (float) Math.cos(a) * rr;
                y = cy + (float) Math.sin(a) * rr;
            } else { // pinwheel petals, turning
                double a = t * 0.9 + k * Math.PI / 5 + s * 0.9;
                float rr = (float) Math.sin(s * Math.PI) * maxR;
                x = cx + (float) Math.cos(a) * rr;
                y = cy + (float) Math.sin(a) * rr;
            }
            out[0] = x;
            out[1] = y;
        }

        /** The one morphing element: same ten paths + endpoint
         *  dots, points lerped between keyframe shapes. */
        private void drawMorph(Canvas c, float w, float h, float t) {
            float alpha = keyLerp(t, morphAlpha);
            if (t >= SETUP_T && !decorVisible) alpha = 0f;
            // After the setup reveals, waves fade away so the
            // logo sits clean at the top (no wave rectangle).
            if (t > SETUP_T - 0.6f) alpha *= 1f - smooth(seg(t,
                    SETUP_T - 0.6f, SETUP_T));
            if (alpha <= 0.01f) return;
            float cx = w / 2f;
            float cy = h * keyLerp(t, morphCY);
            // Full-screen lines: radius reaches past the edges.
            float maxR = Math.max(w, h) * 0.60f * keyLerp(t, morphScale);
            if (maxR < 1f) maxR = 1f;
            // current segment + blend between its two shapes
            int segI = morphT.length - 1;
            for (int i = 1; i < morphT.length; i++) {
                if (t <= morphT[i]) { segI = i; break; }
            }
            int shapeA = morphShape[Math.max(0, segI - 1)];
            int shapeB = morphShape[segI];
            float blend = segI == 0 ? 0f : smooth(
                    (t - morphT[segI - 1]) / (morphT[segI] - morphT[segI - 1]));
            float dotR = keyLerp(t, morphDotR) * density;
            // colour: dark constellation -> colourful lines,
            // continuously, as greetings begin
            float colF = smooth(seg(t, 10.8f, 11.6f));
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(2.2f * density);
            for (int k = 0; k < 10; k++) {
                paint.setColor(lerpColor(0xFF2A3648,
                        lineCols[k % lineCols.length], colF));
                paint.setAlpha((int) (205 * alpha));
                linePath.reset();
                for (int i = 0; i <= 32; i++) {
                    float s = i / 32f;
                    shapePoint(shapeA, k, s, cx, cy, maxR, t, ptA);
                    shapePoint(shapeB, k, s, cx, cy, maxR, t, ptB);
                    float px = ptA[0] + (ptB[0] - ptA[0]) * blend;
                    float py = ptA[1] + (ptB[1] - ptA[1]) * blend;
                    if (i == 0) linePath.moveTo(px, py);
                    else linePath.lineTo(px, py);
                    if (i == 32 && dotR > 0.3f) {
                        // endpoint dot: same node, radius morphs
                        paint.setStyle(Paint.Style.FILL);
                        paint.setColor(lerpColor(0xFF1A2433,
                                lineCols[k % lineCols.length], colF));
                        paint.setAlpha((int) (255 * alpha));
                        c.drawCircle(px, py, dotR * (0.7f + (k % 3) * 0.25f),
                                paint);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setColor(lerpColor(0xFF2A3648,
                                lineCols[k % lineCols.length], colF));
                        paint.setAlpha((int) (205 * alpha));
                    }
                }
                c.drawPath(linePath, paint);
            }
            paint.setAlpha(255);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            long now = SystemClock.uptimeMillis();
            float t = reduced ? SETUP_T + 1f : animT;
            float cx = w / 2f, cy = h * 0.42f;

            // black page base, edge to edge (black until the orb)
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF050708);
            paint.setAlpha(255);
            c.drawRect(pageRect, paint);

            // Orb expands to fill the page: a feathered radial
            // gradient scaled up from the orb centre (soft rim,
            // no hard circle edge), then the full diagonal
            // gradient takes over seamlessly at full cover.
            float expand = smooth(seg(t, 5.8f, 6.8f));
            if (expand > 0f && bgShader != null) {
                float diag = (float) Math.sqrt(w * w + h * h);
                if (expand < 1f && expandShader != null) {
                    c.save();
                    c.translate(cx, cy);
                    float sc = 0.12f + expand * 1.15f;
                    c.scale(sc, sc);
                    paint.setShader(expandShader);
                    paint.setAlpha(255);
                    c.drawCircle(0f, 0f, diag * 0.62f, paint);
                    paint.setShader(null);
                    c.restore();
                }
                float full = smooth(seg(t, 6.45f, 6.85f));
                if (full > 0f) {
                    paint.setShader(bgShader);
                    paint.setAlpha((int) (255 * full));
                    c.drawRect(pageRect, paint);
                    if (darkMix > 0.01f && darkBgShader != null) {
                        paint.setShader(darkBgShader);
                        paint.setAlpha((int) (255 * full
                                * clamp01(darkMix)));
                        c.drawRect(pageRect, paint);
                    }
                    paint.setAlpha(255);
                    paint.setShader(null);
                }
            } else if (darkMix > 0.01f && t >= SETUP_T
                    && darkBgShader != null) {
                paint.setShader(darkBgShader);
                paint.setAlpha((int) (255 * clamp01(darkMix)));
                c.drawRect(pageRect, paint);
                paint.setAlpha(255);
                paint.setShader(null);
            }
            if (reduced) {
                drawMorph(c, w, h, SETUP_T + 1f);
                return;
            }

            // ---- opening, strictly per reference ----
            // 1) Complete logo static on black, centre-upper,
            //    brand name below; no grow-in. Then it disappears.
            if (t < 2.1f) {
                float logoA = 1f - smooth(seg(t, 1.8f, 2.05f));
                if (logoA > 0.01f) {
                    float size = w * 0.27f;
                    float lx = cx - size / 2f;
                    float ly = h * 0.44f - size / 2f;
                    drawLogo(c, lx, ly, size,
                            (int) (255 * logoA), paint);
                    textPaint.setTextAlign(Paint.Align.CENTER);
                    textPaint.setTypeface(boldFace);
                    textPaint.setTextSize(17 * density);
                    textPaint.setColor(0xFFF4F8FF);
                    textPaint.setAlpha((int) (255 * logoA));
                    c.drawText("XKC TASKS", cx,
                            ly + size + 30 * density, textPaint);
                    textPaint.setAlpha(255);
                }
            }

            // 2-4) Two big eye dots -> capsule -> one dot -> four
            // big diamond dots -> fuse into the glowing orb.
            // Same dots throughout, sizes per reference.
            if (t >= 1.95f && t < 6.9f) {
                float eyeIn = smooth(seg(t, 1.95f, 2.2f));
                float capsule = smooth(seg(t, 2.7f, 3.3f));
                float oneDot = smooth(seg(t, 3.3f, 3.7f));
                float split = smooth(seg(t, 3.7f, 4.4f));
                float fuse = smooth(seg(t, 5.0f, 5.8f));
                float breathe = 1f + 0.05f * (float) Math.sin(t * 2.4)
                        * split * (1f - fuse);
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFF4F8FF);
                if (split < 1f) {
                    // eyes -> capsule/dumbbell -> one round dot
                    float sep = w * 0.075f * (1f - capsule);
                    float r = w * (0.035f + 0.010f * oneDot);
                    float diagY = w * 0.012f * (1f - capsule);
                    paint.setAlpha((int) (255 * eyeIn));
                    if (capsule > 0.01f && oneDot < 1f) {
                        orbRect.set(cx - sep - r, cy - r,
                                cx + sep + r, cy + r);
                        c.drawRoundRect(orbRect, r, r, paint);
                    }
                    c.drawCircle(cx - sep, cy - diagY, r, paint);
                    c.drawCircle(cx + sep, cy + diagY, r, paint);
                    paint.setAlpha(255);
                }
                if (split > 0f) {
                    // four big dots, tilted diamond, slight rotation
                    double rot = Math.toRadians(18
                            - 7 * smooth(seg(t, 4.4f, 5.0f)));
                    float dist = w * 0.14f * split * (1f - fuse);
                    float r = w * 0.055f * breathe
                            * (0.55f + 0.45f * split)
                            * (1f - expand * 0.9f);
                    paint.setAlpha((int) (255 * (1f - fuse * 0.55f)));
                    for (int i = 0; i < 4; i++) {
                        double a = rot + i * Math.PI / 2;
                        float px = cx + (float) Math.cos(a) * dist;
                        float py = cy + (float) Math.sin(a) * dist;
                        if (r > 0.3f) c.drawCircle(px, py, r, paint);
                    }
                    paint.setAlpha(255);
                }
                // glowing rounded-square orb the dots fuse into:
                // one smooth radial glow, no target rings
                if (fuse > 0.01f && orbShader != null) {
                    float orbA = fuse * (1f - expand);
                    if (orbA > 0.01f) {
                        c.save();
                        c.translate(cx, cy);
                        float sc = 0.35f + 0.65f * fuse
                                + expand * 1.6f;
                        c.scale(sc, sc);
                        paint.setShader(orbShader);
                        paint.setAlpha((int) (255 * orbA));
                        float half = w * 0.30f;
                        orbRect.set(-half, -half, half, half);
                        c.drawRoundRect(orbRect, half * 0.72f,
                                half * 0.72f, paint);
                        paint.setAlpha(255);
                        paint.setShader(null);
                        c.restore();
                    }
                }
            }

            // ---- one morphing element from constellation on ----
            drawMorph(c, w, h, t);

            // Typewriter block upper-left, large, per reference.
            float tx = w * 0.08f;
            float ty = h * 0.16f;
            float lineH = 44 * density;
            float textSize = 34 * density;

            // ---- typewriter greeting ----
            if (t >= 6.7f && t < 8.7f) {
                float fade = smooth(seg(t, 6.7f, 7.0f))
                        * (1f - smooth(seg(t, 8.3f, 8.7f)));
                drawTypewriter(c, greetLines, (t - 6.85f) * 7f,
                        tx, ty + (1f - fade) * 12 * density,
                        lineH, textSize, fade, false, now, density);
            }
            // ---- typewriter XKC TASKS + gradient slogan ----
            if (t >= 8.7f && t < 11.0f) {
                float fade = smooth(seg(t, 8.7f, 9.0f))
                        * (1f - smooth(seg(t, 10.6f, 11.0f)));
                drawTypewriter(c, tasksLines, (t - 8.85f) * 9f,
                        tx, ty + (1f - fade) * 12 * density,
                        lineH, textSize, fade, true, now, density);
            }
            // ---- welcome subtitle under constellation ----
            if (t >= 10.8f && t < 12.6f) {
                float fade = smooth(seg(t, 11.2f, 11.6f))
                        * (1f - smooth(seg(t, 12.35f, 12.65f)));
                textPaint.setTextAlign(Paint.Align.LEFT);
                textPaint.setTypeface(Typeface.DEFAULT);
                float welcomeSize = 17 * density;
                textPaint.setTextSize(welcomeSize);
                float fullW = textPaint.measureText(welcomeText);
                if (fullW > w * 0.86f && fullW > 0f) {
                    welcomeSize *= (w * 0.86f) / fullW;
                    textPaint.setTextSize(welcomeSize);
                    fullW = textPaint.measureText(welcomeText);
                }
                drawTypewriter(c, welcomeLines, (t - 11.3f) * 15f,
                        cx - fullW / 2f,
                        h * 0.74f
                                + (1f - fade) * 10 * density,
                        lineH, welcomeSize, fade, false, now, density);
            }
            // ---- greeting words, one at a time, no ghosting ----
            if (t >= 12.4f && t < SETUP_T + 0.2f) {
                float gt = t - 12.4f;
                int gi = Math.min(3, (int) (gt / 1.0f));
                float gf = gt - gi * 1.0f;
                // fully out before the next word starts; each
                // greeting holds, no dead blank before setup
                float gFade = Math.min(smooth(seg(gf, 0.05f, 0.35f)),
                        1f - smooth(seg(gf, 0.72f, 0.97f)));
                if (gFade > 0.01f) {
                    textPaint.setTextAlign(Paint.Align.CENTER);
                    textPaint.setTypeface(boldFace);
                    textPaint.setTextSize(30 * density);
                    textPaint.setColor(0xFF1A2433);
                    textPaint.setAlpha((int) (255 * gFade));
                    c.drawText(greetings[gi], cx,
                            h * 0.80f,
                            textPaint);
                    textPaint.setAlpha(255);
                }
            }
        }
    }

    // ---------- onboarding: language -> dark/light -> theme -> add -> bottom bar -> done ----------
    private interface OnboardingDone { void run(boolean uiChanged); }

    private boolean obTransitioning = false;

    /** Onboarding page change: fade the old page fully out, swap
     *  content while invisible, then fade the new page in. Only
     *  one page is ever visible, so no double-text ghosting. */
    private void fadeToStep(View page, int[] step, int target, Runnable render) {
        if (obTransitioning || target == step[0]) return;
        obTransitioning = true;
        page.animate().cancel();
        page.animate().alpha(0f).translationY(dp(10)).setDuration(160)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    page.setVisibility(View.INVISIBLE);
                    step[0] = target;
                    render.run();
                    page.setAlpha(0f);
                    page.setTranslationY(dp(14));
                    page.postOnAnimation(() -> {
                        page.setVisibility(View.VISIBLE);
                        page.animate().alpha(1f).translationY(0f)
                                .setDuration(300)
                                .setInterpolator(new DecelerateInterpolator())
                                .withEndAction(() -> obTransitioning = false)
                                .start();
                    });
                }).start();
    }

    /** Language pill directly on the animation: translucent
     *  white like a system setup page, dark text; selected pill
     *  dark with white text. No panel behind them. */
    private Drawable welcomeChipBg(boolean selected) {
        return welcomeChipBg(selected, false);
    }

    private Drawable welcomeChipBg(boolean selected, boolean darkBg) {
        float r = dp(24);
        GradientDrawable body = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                darkBg
                        ? (selected
                                ? new int[]{0xFFF2F6FF, 0xFFDCE8FA}
                                : new int[]{0x33FFFFFF, 0x26FFFFFF})
                        : (selected
                                ? new int[]{0xFF1A2433, 0xFF24344A}
                                : new int[]{0xE6FFFFFF, 0xD9FFFFFF}));
        body.setCornerRadius(r);
        body.setStroke(1, darkBg ? 0x66FFFFFF
                : selected ? 0xFF1A2433 : 0x66FFFFFF);
        return new LayerDrawable(new Drawable[]{body,
                new GrainDrawable(r, true)});
    }

    private void onboarding() { onboarding(null); }

    private void onboarding(final OnboardingDone onDone) {
        final Dialog dlg = fullPageDialog();
        if (Build.VERSION.SDK_INT >= 30 && dlg.getWindow() != null) {
            // Content runs behind the system bars; insets pad only
            // the scrolling UI, never the animation.
            dlg.getWindow().setDecorFitsSystemWindows(false);
        }
        // Page 1 is a full-page boot animation: the anim view fills
        // the whole dialog edge to edge behind everything and the
        // language UI sits directly on it, no panel or border.
        // Later pages hide the anim and restore the page background.
        final FrameLayout obRoot = new FrameLayout(this);
        obRoot.setBackgroundColor(0xFF050708);
        final WelcomeAnimView welcome = new WelcomeAnimView();
        welcomeAnim = welcome;
        obRoot.addView(welcome, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(dp(16), 0, dp(16), dp(14));
        page.setBackgroundColor(Color.TRANSPARENT);

        // Flexible spacers (pages 2-6) centre the content
        // vertically instead of leaving the bottom half empty.
        final View topFlex = new View(this);
        // Declared here (added to the page at the bottom later) so
        // the render lambda below can capture it.
        final View bottomFlex = new View(this);
        page.addView(topFlex, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LogoView logo = logoView(88); // canvas-drawn, bigger top icon
        LinearLayout.LayoutParams logoLp = lp(dp(88), dp(88), 0);
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(logo, logoLp);
        // Gentle breathing float so the top icon feels alive.
        final android.animation.ValueAnimator logoFloat =
                android.animation.ValueAnimator.ofFloat(0f, 1f);
        logoFloat.setDuration(2400);
        logoFloat.setRepeatCount(
                android.animation.ValueAnimator.INFINITE);
        logoFloat.setRepeatMode(
                android.animation.ValueAnimator.REVERSE);
        logoFloat.setInterpolator(
                new android.view.animation.AccelerateDecelerateInterpolator());
        logoFloat.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            float sc = 1f + f * 0.045f;
            logo.setScaleX(sc);
            logo.setScaleY(sc);
            logo.setTranslationY(-dp(4) * f);
        });
        logoFloat.start();
        // Font Awesome per-page icon (pages 2-6).
        final TextView pageIcon = new TextView(this);
        pageIcon.setTypeface(fa());
        pageIcon.setTextSize(64);
        pageIcon.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pageIconLp =
                lp(dp(112), dp(112), 0);
        pageIconLp.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(pageIcon, pageIconLp);

        final ImageView icon = icon(R.drawable.ic_globe, 160, accentOnGlass());
        LinearLayout.LayoutParams obIconLp = lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0);
        obIconLp.gravity = Gravity.CENTER_HORIZONTAL;
        obIconLp.setMargins(0, 22, 0, 4);
        page.addView(icon, obIconLp);

        // Page-1 spacer: keeps the animation stage clear above the
        // content, sized so title + all 8 language options + Next fit
        // one screen (the page still scrolls on very short screens).
        final View spacer = new View(this);
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int spacerH = Math.max(dp(96), Math.min(
                (int) (screenH * 0.30f), screenH - dp(452)));
        page.addView(spacer, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                spacerH, 0));

        // Panel holds title/body/dots/options/controls on every
        // page; only page 1 gives it the dark glass background.
        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        page.addView(content, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));

        final TextView title = tv("", 24, textC(), true);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(false);
        title.setPadding(dp(24), dp(14), dp(24), dp(10));
        content.addView(title);
        final TextView body = tv("", 16, mutedC(), false);
        body.setGravity(Gravity.CENTER);
        body.setSingleLine(false);
        body.setPadding(dp(24), 0, dp(24), 0);
        body.setLineSpacing(0f, 1.25f);
        content.addView(body);
        final TextView dots = tv("", 16, accentOnGlass(), false);
        dots.setGravity(Gravity.CENTER);
        dots.setPadding(0, 18, 0, 14);
        content.addView(dots);

        // language buttons (only visible on page 0)
        final LinearLayout langBox = new LinearLayout(this);
        langBox.setOrientation(LinearLayout.VERTICAL);
        final Button[] langBtns = new Button[LANG_NAMES.length];
        final Button followLangBtn = new Button(this);
        // theme style buttons (only visible on page 1): same six styles
        // as Settings > Theme style, applied instantly like language.
        final LinearLayout themeBox = new LinearLayout(this);
        themeBox.setOrientation(LinearLayout.VERTICAL);
        final Button[] themeBtns = new Button[THEME_ACCENTS.length];
        // dark/light buttons (only visible on page 1, the second page)
        final LinearLayout darkBox = new LinearLayout(this);
        darkBox.setOrientation(LinearLayout.VERTICAL);
        final Button[] darkBtns = new Button[3];
        final int[] step = {0};
        final boolean[] uiChanged = {false};
        final int[] icons = {R.drawable.ic_globe, R.drawable.ic_moon,
                R.drawable.ic_star, R.drawable.ic_check, R.drawable.ic_grid,
                R.drawable.ic_star};
        final Button prev = new Button(this);
        final Button next = new Button(this);
        // Language setup stays hidden while the activation
        // sequence plays alone, then fades/slides in.
        final boolean[] setupRevealed = {welcome.reducedMotion()};
        final boolean[] darkPreview = {false};
        // legal buttons + agree hint (only visible on last page)
        final LinearLayout legalBox = new LinearLayout(this);
        legalBox.setOrientation(LinearLayout.VERTICAL);
        final TextView agreeText = tv("", 14, mutedC(), false);
        agreeText.setGravity(Gravity.CENTER);
        agreeText.setPadding(dp(24), dp(8), dp(24), dp(24));
        agreeText.setSingleLine(false);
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
                String[] titleKeys = {"ob0t", "obdarkt", "obthemet", "ob1t", "ob2t", "ob3t"};
                String[] bodyKeys = {"ob0b", "obdarkb", "obthemeb", "ob1b", "ob2b", "ob3b"};
                icon.setImageResource(icons[step[0]]);
                icon.setColorFilter(0xFF1A2433, PorterDuff.Mode.SRC_IN);
                // icon morph pop on page change only (not language/theme
                // re-render): scale + rotation, no alpha, so nothing flashes
                if (step[0] != lastStep[0]) {
                    lastStep[0] = step[0];
                    icon.animate().cancel();
                    morphPop(icon);
                }
                boolean first = step[0] == 0;
                if (!first) darkPreview[0] = true;
                boolean obDark = darkPreview[0] && dark;
                int ink = obDark ? 0xFFF2F6FF : 0xFF1A2433;
                int mutedInk = obDark ? 0xFFB9C6DA : 0xFF3D4C63;
                welcome.setDarkPreview(obDark);
                // Page 1: transparent window/page so the animation
                // reaches every edge; white icons over the black
                // stage. Other pages restore the normal page look.
                if (dlg.getWindow() != null) {
                    dlg.getWindow().setBackgroundDrawable(
                            new android.graphics.drawable.ColorDrawable(
                                    Color.TRANSPARENT));
                    dlg.getWindow().setStatusBarColor(Color.TRANSPARENT);
                    dlg.getWindow().setNavigationBarColor(
                            Color.TRANSPARENT);
                    dlg.getWindow().getDecorView().setSystemUiVisibility(
                            (first && !setupRevealed[0]) || obDark ? 0
                            : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                }
                // Every page sits on the same settled blue-pink
                // gradient (the welcome view stays as background),
                // so there is no dark jump after page 1.
                obRoot.setBackgroundColor(0xFF050708);
                spacer.setVisibility(first ? View.VISIBLE : View.GONE);
                page.setBackgroundColor(Color.TRANSPARENT);
                if (first) page.setPadding(dp(16), 0, dp(16), dp(110));
                else page.setPadding(dp(28), dp(8), dp(28), dp(100));
                content.setBackground(null);
                content.setPadding(0, 0, 0, 0);
                if (!first) setupRevealed[0] = true;
                if (!first || setupRevealed[0]) {
                    // Setup revealed (or later page): fully visible.
                    // The reveal animation itself is not cancelled
                    // here so language taps mid-fade stay smooth.
                    content.setVisibility(View.VISIBLE);
                    if (!first) {
                        content.animate().cancel();
                        content.setAlpha(1f);
                        content.setTranslationY(0f);
                    }
                } else {
                    // Activation still playing alone: setup hidden
                    // and untappable, the sequence plays through.
                    content.setVisibility(View.INVISIBLE);
                    content.setAlpha(0f);
                    content.setTranslationY(dp(28));
                }
                title.setTextSize(first ? 21 : 20);
                body.setTextSize(first ? 14 : 13);
                dots.setTextSize(first ? 13 : 13);
                if (first) {
                    title.setPadding(dp(24), dp(2), dp(24), dp(4));
                    dots.setPadding(0, dp(6), 0, dp(10));
                } else {
                    title.setPadding(dp(24), dp(8), dp(24), dp(6));
                    dots.setPadding(0, dp(8), 0, dp(10));
                }
                // Dark setup-page text directly on the animation,
                // soft white shadow only; no panel behind it.
                title.setTextColor(ink);
                body.setTextColor(mutedInk);
                dots.setTextColor(ink);
                title.setShadowLayer(6f, 0f, 1f, obDark ? 0x66000000 : 0x99FFFFFF);
                body.setShadowLayer(6f, 0f, 1f, obDark ? 0x66000000 : 0x99FFFFFF);
                dots.setShadowLayer(6f, 0f, 1f, obDark ? 0x66000000 : 0x99FFFFFF);
                title.setText(t(titleKeys[step[0]]));
                body.setText(t(bodyKeys[step[0]]));
                StringBuilder d = new StringBuilder();
                for (int i = 0; i < 6; i++) d.append(i == step[0] ? "● " : "○ ");
                dots.setText(d.toString().trim());
                welcome.setVisibility(View.VISIBLE);
                welcome.setSlogan(t("obline2"), t("obwelcome"), dark);
                if (!first || setupRevealed[0]) welcome.settleNow();
                welcome.setRunning(true);
                // After the animation settles, the logo returns
                // at the top of the language page, filling the
                // empty stage area; waves have faded out.
                boolean showLogo = first && setupRevealed[0];
                logo.setVisibility(showLogo ? View.VISIBLE : View.GONE);
                String[] faPageIcons = {"\uf0ac", "\uf042",
                        "\uf1fc", "\uf055", "\uf009", "\uf058"};
                pageIcon.setText(faPageIcons[step[0]]);
                pageIcon.setTextColor(ink);
                pageIcon.setVisibility(first ? View.GONE : View.VISIBLE);
                // Canvas logo at full opacity, no plate/padding:
                // blue square reads on light and dark alike.
                logo.animate().cancel();
                logo.setAlpha(1f);
                logo.setBackground(null);
                logo.setPadding(0, 0, 0, 0);
                logo.setElevation(0f);
                logoLp.setMargins(0, first ? dp(44) : 0, 0, 0);
                logo.setLayoutParams(logoLp);
                ViewGroup.LayoutParams spacerLp = spacer.getLayoutParams();
                spacerLp.height = first && setupRevealed[0]
                        ? dp(14) : spacerH;
                spacer.setLayoutParams(spacerLp);
                // No stray page icon under the logo.
                icon.setVisibility(View.GONE);
                topFlex.setVisibility(first ? View.GONE : View.VISIBLE);
                bottomFlex.setVisibility(first ? View.GONE : View.VISIBLE);
                welcome.setDecorVisible(first);
                langBox.setVisibility(step[0] == 0 ? View.VISIBLE : View.GONE);
                darkBox.setVisibility(step[0] == 1 ? View.VISIBLE : View.GONE);
                themeBox.setVisibility(step[0] == 2 ? View.VISIBLE : View.GONE);
                legalBox.setVisibility(step[0] == 5 ? View.VISIBLE : View.GONE);
                agreeText.setText(t("agreehint"));
                agreeText.setTextColor(mutedInk);
                obPrivacyBtn.setText(t("privacy"));
                obPrivacyBtn.setTextColor(ink);
                obPrivacyBtn.setBackground(welcomeChipBg(false, obDark));
                obTermsBtn.setText(t("terms"));
                obTermsBtn.setTextColor(ink);
                obTermsBtn.setBackground(welcomeChipBg(false, obDark));
                followLangBtn.setText((langFollowSystem ? "✓ " : "")
                        + t("followlang")
                        + (langFollowSystem ? t("current") : ""));
                followLangBtn.setBackground(first
                        ? welcomeChipBg(langFollowSystem, obDark)
                        : langFollowSystem
                        ? glassBg(accentSoft(), 28) : glassCard(28));
                followLangBtn.setTextColor(obDark
                        ? (langFollowSystem ? 0xFF1A2433 : ink)
                        : langFollowSystem ? Color.WHITE : ink);
                compoundFa(followLangBtn, "\uf10b",
                        followLangBtn.getCurrentTextColor());
                for (int i = 0; i < LANG_NAMES.length; i++) {
                    boolean sel = !langFollowSystem && i == lang;
                    // Grid chips are half-width: the ✓ marks the
                    // current language (the full-width follow row
                    // above keeps the "(current)" wording).
                    langBtns[i].setText(LANG_FLAGS[i] + (sel ? " ✓ " : " ")
                            + LANG_NAMES[i]);
                    langBtns[i].setBackground(first
                            ? welcomeChipBg(sel, obDark)
                            : sel ? glassChip(28) : glassCard(28));
                    langBtns[i].setTextColor(obDark ? (sel ? 0xFF1A2433 : ink) : (sel ? Color.WHITE : ink));
                }
                String[] darkLabels = {t("followdark"),
                        t("lightmode"), t("darkmode")};
                String[] darkFa = {"\uf10b", "\uf185", "\uf186"};
                for (int i = 0; i < 3; i++) {
                    boolean sel = i == darkMode;
                    darkBtns[i].setText(darkLabels[i]
                            + (sel ? " ✓" + t("current") : ""));
                    darkBtns[i].setBackground(welcomeChipBg(sel, obDark));
                    darkBtns[i].setTextColor(obDark ? (sel ? 0xFF1A2433 : ink) : (sel ? Color.WHITE : ink));
                    compoundFa(darkBtns[i], darkFa[i],
                            darkBtns[i].getCurrentTextColor());
                }
                for (int i = 0; i < THEME_ACCENTS.length; i++) {
                    if (themeBtns[i] == null) continue;
                    themeBtns[i].setText(t("theme" + i)
                            + (i == themeIdx ? " \u2713" + t("current") : ""));
                    themeBtns[i].setBackground(welcomeChipBg(i == themeIdx, obDark));
                    themeBtns[i].setTextColor(obDark
                            ? (i == themeIdx ? 0xFF1A2433 : ink)
                            : (i == themeIdx ? Color.WHITE : ink));
                    compoundFa(themeBtns[i],
                            i == 6 ? "\uf1fc" : i == 7 ? "\uf186" : "\uf111",
                            i == 6 || i == 7
                                    ? themeBtns[i].getCurrentTextColor()
                                    : THEME_ACCENTS[i]);
                }
                // Grey capsule buttons like the reference:
                // light grey pill, black arrow; reads on the
                // black opening stage too.
                GradientDrawable prevBg = new GradientDrawable();
                prevBg.setShape(GradientDrawable.RECTANGLE);
                prevBg.setCornerRadius(dp(999));
                prevBg.setColor(0xE6E9E9EC);
                prev.setTextColor(0xFF1A2433);
                prev.setBackground(prevBg);
                GradientDrawable nextBg = new GradientDrawable();
                nextBg.setShape(GradientDrawable.RECTANGLE);
                nextBg.setCornerRadius(dp(999));
                nextBg.setColor(0xE6E9E9EC);
                next.setTextColor(0xFF1A2433);
                next.setBackground(nextBg);
                next.setElevation(dp(6));
                prev.setText(t("prev"));
                compoundFa(prev, "\uf060", 0xFF1A2433);
                compoundFa(obPrivacyBtn, "\uf05a", ink);
                compoundFa(obTermsBtn, "\uf02d", ink);
                prev.setVisibility(first ? View.GONE : View.VISIBLE);
                next.setTypeface(fa());
                next.setText(step[0] == 5 ? "\uf00c" : "\uf061");
                next.setContentDescription(
                        step[0] == 5 ? t("start") : t("next"));
            }
        };

        followLangBtn.setAllCaps(false);
        followLangBtn.setSingleLine(true);
        followLangBtn.setGravity(Gravity.CENTER);
        followLangBtn.setTextSize(15);
        followLangBtn.setMinimumHeight(dp(42));
        followLangBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        followLangBtn.setOnClickListener(v -> {
            if (!langFollowSystem) {
                langFollowSystem = true;
                lang = systemLang();
                prefs().edit().putBoolean("langFollow", true)
                        .putInt("langIdx", lang).apply();
                TodayTasksWidget.updateAll(this);
                uiChanged[0] = true;
            }
            render.run();
        });
        langBox.addView(followLangBtn, margins(lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, dp(8)));
        // Two-column grid so all 8 options fit one screen under the
        // animation stage instead of a tall single-column list.
        LinearLayout langRow = null;
        for (int pos = 0; pos < LANG_ORDER.length; pos++) {
            final int idx = LANG_ORDER[pos];
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setGravity(Gravity.CENTER);
            b.setTextSize(14);
            b.setMinimumHeight(dp(42));
            b.setPadding(dp(8), dp(6), dp(8), dp(6));
            b.setOnClickListener(v -> {
                if (langFollowSystem || idx != lang) {
                    langFollowSystem = false;
                    lang = idx;
                    prefs().edit().putBoolean("langFollow", false)
                            .putInt("langIdx", lang).apply();
                    uiChanged[0] = true; // rebuild main UI on dismiss, not behind
                }
                render.run();
            });
            langBtns[idx] = b;
            if (pos % 2 == 0) {
                langRow = new LinearLayout(this);
                langRow.setOrientation(LinearLayout.HORIZONTAL);
                langBox.addView(langRow, margins(lp(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0),
                        0, 0, 0, dp(6)));
            }
            langRow.addView(b, margins(lp(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1),
                    0, 0, pos % 2 == 0 ? dp(8) : 0, 0));
            if (pos == LANG_ORDER.length - 1 && pos % 2 == 0) {
                // Keep the last chip half-width like the others.
                langRow.addView(new View(this), lp(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
        }
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setGravity(Gravity.CENTER);
            b.setTextSize(14);
            b.setMinimumHeight(dp(42));
            b.setPadding(dp(14), dp(7), dp(14), dp(7));
            b.setOnClickListener(v -> {
                if (mode != darkMode) {
                    darkMode = mode;
                    dark = resolveDark();
                    prefs().edit().putInt("darkMode", darkMode)
                            .putBoolean("dark", dark).apply();
                    TodayTasksWidget.updateAll(this);
                    uiChanged[0] = true;
                }
                render.run(); // in place; page colours update at once
            });
            darkBtns[i] = b;
            darkBox.addView(b, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, dp(8)));
        }
        // Fewer choices here: follow-system, night mist and three
        // main colours. Settings keeps the full list, and a
        // previously chosen hidden style is appended so its
        // check mark still shows and the stored value is kept.
        int[] obThemes = {6, 7, 1, 2, 3};
        boolean themeShown = false;
        for (int v : obThemes) if (v == themeIdx) themeShown = true;
        if (!themeShown) {
            int[] grown = new int[obThemes.length + 1];
            System.arraycopy(obThemes, 0, grown, 0, obThemes.length);
            grown[obThemes.length] = themeIdx;
            obThemes = grown;
        }
        for (int pos = 0; pos < obThemes.length; pos++) {
            final int idx = obThemes[pos];
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setGravity(Gravity.CENTER);
            b.setTextSize(14);
            b.setMinimumHeight(dp(42));
            b.setPadding(dp(14), dp(7), dp(14), dp(7));
            b.setOnClickListener(v -> {
                if (idx != themeIdx) {
                    themeIdx = idx;
                    prefs().edit().putInt("themeIdx", themeIdx).apply();
                    TodayTasksWidget.updateAll(this);
                    uiChanged[0] = true; // rebuild main UI on dismiss, not behind
                }
                render.run(); // in place, no flash; colours update at once
            });
            themeBtns[idx] = b;
            // Original full-width pill look, just fewer of them.
            themeBox.addView(b, margins(lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0), 0, 0, 0, dp(8)));
        }
        content.addView(langBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        content.addView(darkBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        content.addView(themeBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        content.addView(legalBox, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        page.addView(bottomFlex, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.3f));

        prev.setAllCaps(false);
        prev.setTextColor(textC());
        prev.setBackground(glassChip( 48));
        prev.setMinimumWidth(dp(104));
        prev.setMinimumHeight(dp(56));
        prev.setPadding(dp(18), dp(12), dp(18), dp(12));
        prev.setOnClickListener(v -> {
            if (step[0] > 0) fadeToStep(page, step, step[0] - 1, render);
        });

        next.setAllCaps(false);
        next.setTextColor(Color.WHITE);
        next.setTextSize(26);
        next.setGravity(Gravity.CENTER);
        next.setPadding(0, 0, 0, dp(2));
        next.setOnClickListener(v -> {
            if (obTransitioning) return;
            if (step[0] >= 5) {
                prefs().edit().putBoolean("onboarded", true).apply();
                page.animate().alpha(0f).setDuration(220)
                        .withEndAction(dlg::dismiss).start();
            } else {
                fadeToStep(page, step, step[0] + 1, render);
            }
        });
        // Setup reveal: language UI fades/slides in over the
        // settled gradient when the sequence reaches it .
        final boolean[] revealStarted = {false};
        welcome.setOnSetupReady(() -> {
            if (revealStarted[0]) return;
            revealStarted[0] = true;
            setupRevealed[0] = true;
            if (step[0] == 0) {
                render.run();
                logo.setAlpha(0f);
                logo.animate().alpha(1f).setDuration(700)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
                content.setVisibility(View.VISIBLE);
                content.animate().cancel();
                content.animate().alpha(1f).translationY(0f)
                        .setDuration(850)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            } else {
                content.setAlpha(1f);
                content.setTranslationY(0f);
            }
        });
        // No tap-to-skip: tapping the page does nothing to the
        // animation speed. Only the next capsule advances.

        render.run();
        page.setAlpha(0f);
        page.animate().alpha(1f).setDuration(360).start();
        // Activation plays full-screen alone first; the setup
        // reveal callback above brings the options in. Reduced
        // motion: setup visible immediately.
        if (welcome.reducedMotion()) {
            content.setVisibility(View.VISIBLE);
            content.setAlpha(1f);
            content.setTranslationY(0f);
        }
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        obRoot.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // Controls anchored to the page bottom OUTSIDE the scroll
        // view: the next arrow can never scroll off-screen.
        final FrameLayout controls = new FrameLayout(this);
        FrameLayout.LayoutParams prevLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56));
        prevLp.gravity = Gravity.BOTTOM | Gravity.START;
        controls.addView(prev, prevLp);
        FrameLayout.LayoutParams nextLp = new FrameLayout.LayoutParams(
                dp(136), dp(56));
        nextLp.gravity = Gravity.BOTTOM | Gravity.END;
        controls.addView(next, nextLp);
        obRoot.addView(controls, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // Pad controls above the navigation bar; the animation
        // itself still runs edge to edge behind the bars.
        controls.setOnApplyWindowInsetsListener((view, insets) -> {
            int l, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout());
                l = bars.left; r = bars.right; b = bars.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft();
                r = insets.getSystemWindowInsetRight();
                b = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(dp(20) + l, 0, dp(20) + r, dp(22) + b);
            return insets;
        });
        controls.requestApplyInsets();
        dlg.setContentView(obRoot);
        // Insets pad only the scrolling content; the animation
        // itself runs edge to edge behind the system bars.
        applySystemInsets(sv);
        dlg.setOnDismissListener(d -> {
            content.animate().cancel();
            logoFloat.cancel();
            welcome.setRunning(false);
            if (welcomeAnim == welcome) welcomeAnim = null;
            if (uiChanged[0]) build();
            if (onDone != null) onDone.run(uiChanged[0]);
        });
        dlg.show();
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
