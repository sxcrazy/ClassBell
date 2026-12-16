package cn.xiaomeng.bell;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class BellWidget extends AppWidgetProvider {
    private static final String CHANGE = "cn.xiaomeng.bell.WIDGET_CHANGE";
    private static final String OPEN = "cn.xiaomeng.bell.WIDGET_OPEN";
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("M/d  E", Locale.CHINA);

    @Override public void onReceive(Context context, Intent intent) {
        if (CHANGE.equals(intent.getAction())) {
            refresh(context);
        } else {
            super.onReceive(context, intent);
        }
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        refresh(context);
    }

    @Override public void onDisabled(Context context) {
        cancelChange(context);
    }

    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, BellWidget.class));
        if (ids.length == 0) return;

        Schedule schedule = Schedule.load(context);
        long now = System.currentTimeMillis();
        Lesson next = null;
        for (Lesson lesson : schedule.courses) {
            // 静音只关闭通知，桌面仍需显示课程和教室。
            if (lesson.end > now) {
                next = lesson;
                break;
            }
        }

        RemoteViews card = new RemoteViews(context.getPackageName(), R.layout.widget);
        String date;
        if (next == null) {
            date = schedule.courses.isEmpty() ? LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
                    : schedule.courses.get(schedule.courses.size() - 1).date;
            card.setTextViewText(R.id.widget_state, "课铃");
            card.setTextViewText(R.id.widget_date, "");
            card.setTextViewText(R.id.widget_name, schedule.courses.isEmpty() ? "打开课铃导入课表" : "暂无后续课程");
            card.setViewVisibility(R.id.widget_room, View.GONE);
            card.setTextViewText(R.id.widget_time, "轻触查看课表  ›");
            cancelChange(context);
        } else {
            date = next.date;
            boolean inClass = next.start <= now;
            card.setTextViewText(R.id.widget_state, inClass ? "上课中" : "下一堂");
            card.setTextViewText(R.id.widget_date, DATE.format(LocalDate.parse(date)));
            card.setTextViewText(R.id.widget_name, next.name);
            card.setViewVisibility(R.id.widget_room, View.VISIBLE);
            card.setTextViewText(R.id.widget_room, next.room);
            card.setTextViewText(R.id.widget_time, next.timeLabel() + "   " + next.periodLabel());
            scheduleChange(context, inClass ? next.end : next.start);
        }

        Intent open = new Intent(context, MainActivity.class).setAction(OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("date", date);
        card.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        manager.updateAppWidget(ids, card);
    }

    private static PendingIntent change(Context context, int flags) {
        Intent intent = new Intent(context, BellWidget.class).setAction(CHANGE);
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE | flags);
    }

    private static void cancelChange(Context context) {
        PendingIntent existing = change(context, PendingIntent.FLAG_NO_CREATE);
        if (existing == null) return;
        context.getSystemService(AlarmManager.class).cancel(existing);
        existing.cancel();
    }

    private static void scheduleChange(Context context, long when) {
        // 所有实例共享下一次切课时间。RTC 不会为刷新桌面唤醒休眠中的手机。
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent operation = change(context, 0);
        try {
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                alarms.setExact(AlarmManager.RTC, when, operation);
                return;
            }
        } catch (SecurityException revoked) {
            // 用户刚刚取消了精确闹钟权限。
        }
        alarms.setWindow(AlarmManager.RTC, when, 10 * 60_000L, operation);
    }
}
