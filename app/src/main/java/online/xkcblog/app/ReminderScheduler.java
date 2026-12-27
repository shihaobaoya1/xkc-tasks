package online.xkcblog.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Single place that arms/cancels task reminder alarms.
 *
 * Identity is stable per task id (v3.0.1), so delete / complete / edit
 * can cancel exactly the alarm that was scheduled. v3.0.0 derived the
 * request code from due+title and never cancelled, which is why a
 * deleted task ("買武則天") still reminded; cancel() therefore also
 * cancels that legacy identity.
 */
public final class ReminderScheduler {
    private ReminderScheduler() { }

    static int requestCode(long taskId) {
        return (int) (taskId ^ (taskId >>> 32)) | 0x40000000;
    }

    private static PendingIntent pendingIntent(Context c, long taskId,
            String title, String location, long due) {
        Intent intent = new Intent(c, ReminderReceiver.class);
        intent.putExtra("taskId", taskId);
        intent.putExtra("title", title);
        intent.putExtra("location", location == null ? "" : location);
        intent.putExtra("due", due);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, requestCode(taskId), intent, flags);
    }

    private static PendingIntent legacyPendingIntent(Context c,
            String title, long due) {
        Intent intent = new Intent(c, ReminderReceiver.class);
        intent.putExtra("title", title);
        int req = (int) (due / 1000) ^ (title == null ? 0 : title.hashCode());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, req, intent, flags);
    }

    public static void cancel(Context c, long taskId, String title, long due) {
        // Clear the ongoing shade notification and any armed alarm:
        // completing/deleting a task removes both.
        try {
            NotificationManager nm = (NotificationManager)
                    c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(requestCode(taskId));
        } catch (Exception ignored) { }
        cancelAlarm(c, taskId, title, due);
    }

    private static void cancelAlarm(Context c, long taskId,
            String title, long due) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try { am.cancel(pendingIntent(c, taskId, title, "", due)); }
        catch (Exception ignored) { }
        try { am.cancel(legacyPendingIntent(c, title, due)); }
        catch (Exception ignored) { }
    }

    /**
     * Post/update the persistent shade notification for a task.
     * Every incomplete task has one, 24h, regardless of the sync
     * switches: title = task name on top, due-time line only when a
     * date is set, location line only when a location was entered.
     * Silent updates (alert=false) never buzz; the due-moment
     * re-post (alert=true, only when syncAlarm is on) alerts again.
     * Removed on complete/delete via cancel().
     */
    public static void postNotification(Context c, long taskId,
            String title, String location, long due, boolean alert) {
        if (title == null || title.isEmpty()) title = "Tasks";
        NotificationManager nm = (NotificationManager)
                c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            // Existing channel is already IMPORTANCE_HIGH, so no new
            // channel id is needed for lock-screen display. Set the
            // channel lock-screen visibility explicitly; recreating
            // with the same id updates name/visibility but not the
            // user-controlled importance.
            NotificationChannel ch = new NotificationChannel(
                    "tasks", "任務提醒", NotificationManager.IMPORTANCE_HIGH);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        SharedPreferences prefs =
                c.getSharedPreferences("tasks", Context.MODE_PRIVATE);
        String body = "";
        if (due > 0) {
            body = dueLabel(prefs) + " " + new SimpleDateFormat(
                    "MM/dd HH:mm", Locale.getDefault()).format(new Date(due));
        }
        String loc = location == null ? "" : location.trim();
        if (!loc.isEmpty()) {
            body = body.isEmpty() ? "📍 " + loc : body + "\n📍 " + loc;
        }
        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent content = PendingIntent.getActivity(
                c, requestCode(taskId), open, flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, "tasks")
                : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(content)
                // Forced to stay in the notification shade 24h:
                // ongoing, not swipe-dismissible, tapping does not
                // clear it. Complete/delete removes it.
                .setOngoing(true)
                .setAutoCancel(false)
                // Full content on the lock screen too, 24h.
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setPriority(Notification.PRIORITY_HIGH)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis())
                // Updates to the same id never re-alert; the
                // due-moment post (alert=true) alerts once.
                // NOTE: do NOT setSound(null)/setVibrate(null)/
                // setDefaults(0)/setSilent(true) here: vivo/iQOO
                // OriginOS classifies such notifications as silent
                // and hides them from the lock screen even though
                // they show in the shade (verified on iQOO Z10x).
                .setOnlyAlertOnce(!alert);
        if (Build.VERSION.SDK_INT >= 36) {
            // Android 16 Live Updates / Samsung One UI Now Bar:
            // request promotion of this ongoing notification so it
            // can appear as a live chip on the lock screen / status
            // bar where the system allows it. The system may decline
            // (promotion is limited to certain categories); the
            // request is harmless then and the shade notification
            // behaves exactly as before. Category stays REMINDER:
            // reclassifying every task as ALARM would misrepresent
            // tasks without sync alarm and could change how the
            // user's channel settings apply.
            b.setRequestPromotedOngoing(true);
            String critical = due > 0
                    ? new SimpleDateFormat("HH:mm", Locale.getDefault())
                            .format(new Date(due))
                    : title;
            if (critical.length() > 16) {
                critical = critical.substring(0, 16);
            }
            android.os.Bundle extras = new android.os.Bundle();
            extras.putString("android.shortCriticalText", critical);
            b.addExtras(extras);
        }
        try {
            nm.notify(requestCode(taskId), b.build());
        } catch (SecurityException ignored) {
            // Notification permission denied: stay silent, never crash.
        } catch (Exception ignored) { }
    }

    /** "Due" in the app's current language (7 languages). */
    private static String dueLabel(SharedPreferences prefs) {
        int lang;
        if (prefs.getBoolean("langFollow", !prefs.contains("langIdx"))) {
            Locale loc = Locale.getDefault();
            String l = loc.getLanguage();
            if ("yue".equals(l)) lang = 2;
            else if ("zh".equals(l)) {
                String cc = loc.getCountry();
                lang = ("CN".equals(cc) || "SG".equals(cc)) ? 1 : 0;
            }
            else if ("ja".equals(l)) lang = 4;
            else if ("ko".equals(l)) lang = 5;
            else if ("es".equals(l)) lang = 6;
            else lang = 3;
        } else {
            lang = prefs.getInt("langIdx", 3);
        }
        switch (lang) {
            case 0: case 1: case 2: return "到期";
            case 4: return "期限";
            case 5: return "마감";
            case 6: return "Vence";
            default: return "Due";
        }
    }

    /**
     * Refresh one task: persistent shade notification for every
     * incomplete task (sync switches do not gate it), plus the
     * due-moment alarm only when syncAlarm is on and due is future.
     */
    public static void schedule(Context c, long taskId, String title,
            String location, long due, boolean done, boolean syncAlarm) {
        // Clear any previous alarm first so an edit that moves the
        // time cannot leave the old one behind. The shade
        // notification is updated in place, not cancelled, so
        // re-posts stay silent.
        cancelAlarm(c, taskId, title, due);
        if (done) {
            cancel(c, taskId, title, due);
            return;
        }
        postNotification(c, taskId, title, location, due, false);
        if (!syncAlarm || due <= System.currentTimeMillis()) return;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pendingIntent(c, taskId, title, location, due);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, due, pi);
            }
        } catch (SecurityException e) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pi);
            } catch (Exception ignored) { }
        } catch (Exception ignored) { }
    }

    /** Re-post shade notifications + re-arm alarms (boot / update). */
    public static void rescheduleAll(Context c) {
        SharedPreferences prefs = c.getSharedPreferences("tasks", Context.MODE_PRIVATE);
        // No global switch: each task's own syncAlarm flag (field 12,
        // absent = ON) decides.
        String data = prefs.getString("data3", "");
        if (data == null || data.isEmpty()) return;
        for (String line : data.split("\n")) {
            if (line.trim().isEmpty()) continue;
            String[] p = line.split("\u0001", -1);
            if (p.length < 6) continue;
            try {
                String title = unesc(p[0]);
                long due = Long.parseLong(p[3]);
                boolean done = "1".equals(p[4]);
                long id = 0;
                String location = "";
                if (p.length > 6) {
                    try { id = Long.parseLong(p[6]); }
                    catch (NumberFormatException ignored) { }
                }
                if (p.length > 7) location = unesc(p[7]);
                boolean syncAlarm = p.length <= 11 || !"0".equals(p[11]);
                if (p.length > 14 && !"0".equals(p[14])) done = true; // trashed: cancel, never remind
                if (id > 0) {
                    // Persistent shade notification for every
                    // incomplete task; syncAlarm only gates the
                    // due-moment alarm. Done tasks are cancelled
                    // inside schedule().
                    schedule(c, id, title, location, due, done, syncAlarm);
                }
            } catch (NumberFormatException ignored) { }
        }
    }

    private static String unesc(String s) {
        return s.replace("\\n", "\n").replace("\\\\", "\\");
    }
}
