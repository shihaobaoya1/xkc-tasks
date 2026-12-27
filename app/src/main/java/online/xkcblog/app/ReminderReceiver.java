package online.xkcblog.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Fires the phone notification for a due task. Title is the task name.
 * Before showing anything it re-checks stored data: if the task was
 * deleted or completed (including orphan alarms left by v3.0.0), the
 * notification is suppressed instead of reminding about a gone task.
 */
public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        SharedPreferences prefs = c.getSharedPreferences("tasks", Context.MODE_PRIVATE);
        // Per-task syncAlarm flag is checked in taskStillActive().
        long taskId = i.getLongExtra("taskId", 0);
        String title = i.getStringExtra("title");
        String location = i.getStringExtra("location");
        long due = i.getLongExtra("due", 0);
        if (!taskStillActive(prefs, taskId, title)) return;
        // Due moment: re-post the same persistent notification id
        // with alert so it sounds/heads-up again, still ongoing
        // afterwards until the task is completed or deleted.
        // taskStillActive already ensured syncAlarm is on.
        ReminderScheduler.postNotification(c, taskId, title, location, due, true);
    }

    private boolean taskStillActive(SharedPreferences prefs,
            long taskId, String title) {
        String data = prefs.getString("data3", "");
        if (data == null || data.isEmpty()) return false;
        long now = System.currentTimeMillis();
        for (String line : data.split("\n")) {
            if (line.trim().isEmpty()) continue;
            String[] p = line.split("\u0001", -1);
            if (p.length < 6) continue;
            if ("1".equals(p[4])) continue; // completed
            if (p.length > 14 && !"0".equals(p[14])) continue; // in trash bin
            if (taskId > 0) {
                if (p.length > 6) {
                    try {
                        if (Long.parseLong(p[6]) == taskId) {
                            // Field 12 = per-task syncAlarm, absent = ON.
                            return p.length <= 11 || !"0".equals(p[11]);
                        }
                    } catch (NumberFormatException ignored) { }
                }
            } else {
                // Legacy v3.0.0 alarm: no id, match title due about now.
                try {
                    long due = Long.parseLong(p[3]);
                    String t = p[0].replace("\\n", "\n").replace("\\\\", "\\");
                    if (t.equals(title) && Math.abs(due - now) < 10 * 60000L) {
                        return true;
                    }
                } catch (NumberFormatException ignored) { }
            }
        }
        return false;
    }
}
