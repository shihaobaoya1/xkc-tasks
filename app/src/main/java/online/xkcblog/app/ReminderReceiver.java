package online.xkcblog.app;
import android.app.*;
import android.content.*;
import android.os.Build;
public class ReminderReceiver extends BroadcastReceiver {
    public void onReceive(Context c, Intent i){
        NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        if(Build.VERSION.SDK_INT>=26) nm.createNotificationChannel(
            new NotificationChannel("tasks","任務提醒",NotificationManager.IMPORTANCE_HIGH));
        Notification n=new Notification.Builder(c,"tasks")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Tasks 提醒")
            .setContentText(i.getStringExtra("title"))
            .setAutoCancel(true).build();
        nm.notify((int)System.currentTimeMillis(),n);
    }
}
