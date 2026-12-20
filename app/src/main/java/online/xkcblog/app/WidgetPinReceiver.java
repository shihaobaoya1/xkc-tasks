package online.xkcblog.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/**
 * Success callback for AppWidgetManager.requestPinAppWidget(): the
 * launcher sends this PendingIntent only when the widget was actually
 * pinned, so the user gets a real confirmation instead of silence.
 * Registered exported=false; the PendingIntent carries this app's
 * identity, so delivery still works.
 */
public class WidgetPinReceiver extends BroadcastReceiver {
    public static final String ACTION_PINNED =
            "online.xkcblog.app.action.WIDGET_PINNED";

    // Indexed by saved langIdx: 0 zh-TW, 1 zh-CN, 2 yue, 3 en, 4 ja, 5 ko, 6 es
    private static final String[] ADDED = {
            "已添加桌面小工具",
            "已添加桌面小组件",
            "已加桌面小工具",
            "Widget added to your home screen",
            "ウィジェットをホーム画面に追加しました",
            "위젯이 홈 화면에 추가되었습니다",
            "Widget añadido a tu pantalla de inicio"
    };

    @Override
    public void onReceive(Context context, Intent intent) {
        int lang = context.getSharedPreferences("tasks", Context.MODE_PRIVATE)
                .getInt("langIdx", 1);
        if (lang < 0 || lang >= ADDED.length) lang = 1;
        Toast.makeText(context, ADDED[lang], Toast.LENGTH_LONG).show();
        TodayTasksWidget.updateAll(context);
    }
}
