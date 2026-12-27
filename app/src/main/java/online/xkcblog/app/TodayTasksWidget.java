package online.xkcblog.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

/**
 * Home-screen widget: tasks due today (not completed), read from the same
 * SharedPreferences the app uses. Tapping opens Tasks. MainActivity calls
 * updateAll() whenever tasks are saved, so the widget stays current; the
 * system also refreshes it periodically (see today_tasks_widget_info.xml).
 */
public class TodayTasksWidget extends AppWidgetProvider {

    // langIdx: 0 zh-TW 1 zh-CN 2 yue-HK 3 en 4 ja 5 ko 6 es
    private static final String[] TITLE = {
            "今日任務", "今日任务", "今日任務", "Today's tasks",
            "今日のタスク", "오늘 작업", "Tareas de hoy"};
    private static final String[] EMPTY = {
            "今天沒有到期任務 🎉", "今天没有到期任务 🎉", "今日冇到期任務 🎉",
            "Nothing due today 🎉", "今日が期限のタスクはありません 🎉",
            "오늘 마감 작업이 없습니다 🎉", "Nada vence hoy 🎉"};
    private static final String[] MORE = {
            "…還有 %d 件", "…还有 %d 件", "…仲有 %d 件", "…and %d more",
            "…他 %d 件", "…%d개 더", "…y %d más"};
    private static final int[] ACCENTS =
            {0xFFB7791F, 0xFF1A73E8, 0xFF188038, 0xFF7B1FA2, 0xFFC2185B, 0xFF00838F, 0xFF1A73E8, 0xFF4A5FA5};
    private static final int MAX_SHOWN = 6;

    private static class Row {
        String title;
        long due;
        int pri;
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) updateOne(context, manager, id);
    }

    /** System dark/light flipped: repaint at once instead of waiting
     *  for the periodic update or an app restart. */
    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (Intent.ACTION_CONFIGURATION_CHANGED.equals(intent.getAction())) {
            updateAll(context);
        }
    }

    /** Refresh every placed widget; safe to call when none are placed. */
    public static void updateAll(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(
                    new ComponentName(context, TodayTasksWidget.class));
            for (int id : ids) updateOne(context, manager, id);
        } catch (Exception ignored) {
            // Widget refresh is best-effort; never break saving a task.
        }
    }

    private static void updateOne(Context context, AppWidgetManager manager, int id) {
        SharedPreferences prefs = context.getSharedPreferences("tasks",
                Context.MODE_PRIVATE);
        // Follow-system dark/light resolves against the phone's
        // current night mode, same as the app.
        int darkMode = prefs.contains("darkMode")
                ? prefs.getInt("darkMode", 0)
                : (prefs.contains("dark")
                        ? (prefs.getBoolean("dark", false) ? 2 : 1) : 0);
        boolean systemDark = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        boolean dark = darkMode == 0 ? systemDark : darkMode == 2;
        int lang = prefs.getInt("langIdx", 1);
        if (lang < 0 || lang >= TITLE.length) lang = 1;
        int theme = prefs.getInt("themeIdx", 1);
        if (theme < 0 || theme > 7) theme = 1;

        ArrayList<Row> today = loadToday(prefs);
        RemoteViews views = new RemoteViews(context.getPackageName(),
                R.layout.widget_today_tasks);
        // Background follows the theme style too, so switching
        // style visibly recolours the whole widget at once.
        int bgRes = context.getResources().getIdentifier(
                "widget_bg_" + theme + (dark ? "_dark" : "_light"),
                "drawable", context.getPackageName());
        views.setInt(R.id.widget_root, "setBackgroundResource",
                bgRes != 0 ? bgRes
                        : (dark ? R.drawable.widget_bg_dark
                                : R.drawable.widget_bg_light));
        views.setTextViewText(R.id.widget_title, "✓ " + TITLE[lang]
                + (today.isEmpty() ? "" : "  (" + today.size() + ")"));
        // Theme 6 follows the system (Material You) palette, same as
        // the app; older Android falls back to the blue accent.
        int titleColor = (theme == 6
                && android.os.Build.VERSION.SDK_INT >= 31)
                ? context.getColor(dark
                        ? android.R.color.system_accent1_200
                        : android.R.color.system_accent1_600)
                : ACCENTS[Math.min(theme, ACCENTS.length - 1)];
        views.setTextColor(R.id.widget_title, titleColor);
        views.setTextViewText(R.id.widget_body, bodyText(today, lang));
        views.setTextColor(R.id.widget_body, dark ? 0xFFE8EAED : 0xFF202124);

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, pi);
        manager.updateAppWidget(id, views);
    }

    private static String bodyText(ArrayList<Row> today, int lang) {
        if (today.isEmpty()) return EMPTY[lang];
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int shown = Math.min(today.size(), MAX_SHOWN);
        for (int i = 0; i < shown; i++) {
            Row r = today.get(i);
            if (i > 0) sb.append('\n');
            sb.append("☐ ");
            if (r.due > 0) sb.append(time.format(new Date(r.due))).append("  ");
            sb.append(r.title);
        }
        if (today.size() > shown) {
            sb.append('\n').append(String.format(MORE[lang], today.size() - shown));
        }
        return sb.toString();
    }

    /** Parse the app's data3 format; keep unfinished tasks due today. */
    private static ArrayList<Row> loadToday(SharedPreferences prefs) {
        ArrayList<Row> out = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long start = c.getTimeInMillis();
        long end = start + 86400000L;
        String data = prefs.getString("data3", "");
        if (data == null || data.isEmpty()) return out;
        for (String line : data.split("\n")) {
            if (line.trim().isEmpty()) continue;
            String[] p = line.split("\u0001", -1);
            if (p.length < 6) continue; // fields 7+ (id/location/calEventId/customCat/syncCal/syncAlarm/clockAlarmDue, v3.0.1) ignored here
            try {
                long due = Long.parseLong(p[3]);
                boolean done = "1".equals(p[4]);
                boolean trashed = p.length > 14 && !"0".equals(p[14]); // field 15 = trashedAt (v3.0.2)
                if (done || trashed || due < start || due >= end) continue;
                Row r = new Row();
                r.title = unesc(p[0]);
                r.due = due;
                r.pri = Integer.parseInt(p[2]);
                out.add(r);
            } catch (NumberFormatException ignored) {
                // skip a corrupted line instead of breaking the widget
            }
        }
        Collections.sort(out, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) {
                if (a.due != b.due) return a.due < b.due ? -1 : 1;
                return b.pri - a.pri; // higher priority first at same time
            }
        });
        return out;
    }

    private static String unesc(String s) {
        return s.replace("\\n", "\n").replace("\\\\", "\\");
    }
}
