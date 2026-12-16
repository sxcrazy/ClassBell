package cn.xiaomeng.bell;

import android.Manifest;
import android.media.AudioAttributes;
import android.net.Uri;
import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.util.HashSet;
import java.util.Set;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class Alerts {
    private static final String CHANNEL = "lessons";
    private static final String CHIME = "bell_chime";

    static boolean chime(Context c) { return state(c).getBoolean("chime",false); }
    static String channel(Context c) { return chime(c) ? CHIME : CHANNEL; }
    static String channelName(Context c) { return chime(c) ? "课铃双音" : "上课提醒"; }

    // Only change channels on explicit user selection. Never replace a silenced channel.
    static void chooseChime(Context c,boolean enabled) {
        if (enabled==chime(c)) return;
        state(c).edit().putBoolean("chime",enabled).remove("probe.sentFor").apply();
        ensureChannel(c);
    }
    private static final String TAG = "ClassBell";
    private static final String PLANNED = "planned.";
    private static final String SENT = "sent.";
    private static final long EARLY_TOLERANCE = 1500;
    private static final String FIRE = "cn.xiaomeng.bell.FIRE";
    static final int LOCK_TEST = -2;
    private static final int IMMEDIATE = -1;

    private Alerts() {}

    static void ensureChannel(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager.getNotificationChannel(channel(context)) != null) return;
        NotificationChannel channel = new NotificationChannel(
                channel(context), channelName(context), NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("显示课程、教室和上课时间");
        channel.enableVibration(true);
        if (chime(context)) {
            channel.setSound(Uri.parse("android.resource://"+context.getPackageName()+"/raw/chime"),
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        }
        try {
            manager.createNotificationChannel(channel);
        } catch (RuntimeException rejected) {
            if (!chime(context)) throw rejected;
            state(context).edit().putBoolean("chime",false).apply();
            ensureChannel(context);
        }
    }

    static boolean allowed(Context context) {
        if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        ensureChannel(context);
        NotificationChannel channel = manager.getNotificationChannel(channel(context));
        return manager.areNotificationsEnabled() && channel != null
                && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    static boolean exact(Context context) {
        return Build.VERSION.SDK_INT < 31 ||
                context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    private static SharedPreferences state(Context context) {
        return context.getSharedPreferences("class_alarms", Context.MODE_PRIVATE);
    }

    private static PendingIntent alarm(Context context, int id, boolean findOnly) {
        Intent intent = new Intent(context, AlarmReceiver.class).setAction(FIRE)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra("id", id);
        return PendingIntent.getBroadcast(context, id, intent,
                PendingIntent.FLAG_IMMUTABLE |
                        (findOnly ? PendingIntent.FLAG_NO_CREATE : PendingIntent.FLAG_UPDATE_CURRENT));
    }

    private static void retireLegacy(Context context, int id) {
        PendingIntent old = PendingIntent.getBroadcast(context, id,
                new Intent(context, AlarmReceiver.class).putExtra("id", id),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_NO_CREATE);
        if (old == null) return;
        context.getSystemService(AlarmManager.class).cancel(old);
        old.cancel();
    }

    static boolean clockMode(Context context) {
        return state(context).getBoolean("clockMode",false);
    }

    static void setClockMode(Context context, boolean enable) {
        state(context).edit().putBoolean("clockMode", enable).apply();
    }

    static boolean showDetails(Context context) {
        return state(context).getBoolean("showDetails", false);
    }

    static void setShowDetails(Context context, boolean enable) {
        state(context).edit().putBoolean("showDetails", enable).apply();
    }

    private static void setClock(Context context, AlarmManager manager, int id, long due,
                                 Lesson lesson, PendingIntent operation) {
        Intent view = new Intent(context, MainActivity.class)
                .setAction("cn.xiaomeng.bell.VIEW_CLOCK")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (lesson != null) view.putExtra("date", lesson.date);
        PendingIntent show = PendingIntent.getActivity(context, id, view,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        manager.setAlarmClock(new AlarmManager.AlarmClockInfo(due, show), operation);
    }

    private static void cancel(Context context, int id) {
        PendingIntent old = alarm(context, id, true);
        if (old != null) {
            context.getSystemService(AlarmManager.class).cancel(old);
            old.cancel();
        }
    }

    static int sync(Context context) {
        return sync(context, false);
    }

    // A positive timestamp denotes an exact alarm. A negative one is an inexact fallback.
    static int sync(Context context, boolean restore) {
        Schedule schedule = Schedule.load(context);
        SharedPreferences prefs = state(context);
        SharedPreferences.Editor changes = prefs.edit();
        Set<Integer> obsolete = new HashSet<>();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(PLANNED)) obsolete.add(Integer.parseInt(key.substring(PLANNED.length())));
        }
        // An explicit action changes PendingIntent identity. Retire v1 alarms only once.
        if (!prefs.getBoolean("migratedV11", false)) {
            for (int id : obsolete) retireLegacy(context,id);
            if (prefs.getLong("testDue",0)>0) retireLegacy(context,0);
            changes.putBoolean("migratedV11",true).remove("testDue");
            restore = true;
        }

        int count = 0;
        boolean asClock = clockMode(context);
        if (prefs.getBoolean("usingClock",false) != asClock) restore = true;
        changes.putBoolean("usingClock",asClock);
        if (schedule.enabled && allowed(context)) {
            AlarmManager manager = context.getSystemService(AlarmManager.class);
            boolean precise = exact(context);
            for (Lesson lesson : schedule.courses) {
                int id = lesson.id;
                if (lesson.muted || prefs.getLong(SENT + id, 0) == lesson.start) continue;
                long due = lesson.start - schedule.lead * 60_000L;
                long old = prefs.getLong(PLANNED + id, 0);
                long now = System.currentTimeMillis();
                if (due <= now) {
                    // Do not cancel a queued broadcast or resubmit a missed alarm.
                    if (Math.abs(old) == due && !expired(lesson, now)) {
                        obsolete.remove(id);
                        if (alarm(context, id, true) != null) count++;
                    }
                    continue;
                }
                long wanted = precise ? due : -due;
                if (!restore && old == wanted && alarm(context, id, true) != null) {
                    obsolete.remove(id);
                    count++;
                    continue;
                }
                PendingIntent operation = alarm(context, id, false);
                try {
                    if (precise) {
                        try {
                            if (asClock) setClock(context, manager, id, due, lesson, operation);
                            else manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, operation);
                        } catch (SecurityException revoked) {
                            precise = false;
                        }
                    }
                    if (!precise) {
                        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, operation);
                    }
                    changes.putLong(PLANNED + id, precise ? due : -due);
                    obsolete.remove(id);
                    count++;
                } catch (RuntimeException rejected) {
                    Log.w(TAG, "Could not schedule lesson " + id, rejected);
                    obsolete.add(id);
                }
            }
        }
        for (int id : obsolete) {
            cancel(context, id);
            changes.remove(PLANNED + id);
        }
        changes.apply();
        return count;
    }

    // Allow a small delivery delay for an alert set to the exact start of class.
    private static boolean expired(Lesson lesson, long now) {
        return now >= lesson.end || now >= lesson.start + 60_000L;
    }

    static void deliver(Context context, int id) {
        Schedule schedule = Schedule.load(context);
        if (!schedule.enabled || !allowed(context)) return;
        SharedPreferences prefs = state(context);
        for (Lesson lesson : schedule.courses) {
            if (lesson.id != id) continue;
            long due = lesson.start - schedule.lead * 60_000L;
            long now = System.currentTimeMillis();
            if (lesson.muted || now + EARLY_TOLERANCE < due || expired(lesson, now)
                    || Math.abs(prefs.getLong(PLANNED + id, 0)) != due
                    || prefs.getLong(SENT + id, 0) == lesson.start) return;
            if (post(context, lesson, lesson.id)) {
                prefs.edit().putLong(SENT + id, lesson.start).remove(PLANNED + id).apply();
            }
            return;
        }
    }

    static boolean test(Context context, Lesson lesson) {
        if (!allowed(context)) return false;
        context.getSystemService(NotificationManager.class).cancel(IMMEDIATE);
        return post(context,lesson,IMMEDIATE);
    }

    // 课程编号始终为正，0 专用于主动发起的锁屏测试。
    static boolean testLater(Context context) {
        if (!allowed(context) || !exact(context)) return false;
        long now = System.currentTimeMillis();
        long due = now + 30_000L;
        long elapsedDue = SystemClock.elapsedRealtime() + 30_000L;
        boolean asClock = clockMode(context);
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        SharedPreferences prefs = state(context);
        cancel(context,0);
        // A retest should create a fresh notification, not silently update the last card.
        context.getSystemService(NotificationManager.class).cancel(LOCK_TEST);
        prefs.edit().putLong("probe.due",due).putLong("probe.elapsed",elapsedDue)
            .putString("probe.channel",channel(context)).putBoolean("probe.clock",asClock).putLong("probe.received",0)
            .putBoolean("probe.lockedOrOff",false).remove("probe.sentFor")
            .putLong("probe.sent",0).putString("probe.screen","").putString("probe.result","").apply();
        try {
            PendingIntent operation = alarm(context, 0, false);
            if (asClock) setClock(context,manager,0,due,null,operation);
            else manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, elapsedDue, operation);
            return true;
        } catch (RuntimeException rejected) {
            cancel(context, 0);
            prefs.edit().putString("probe.result","系统未接受定时请求 · "+rejected.getClass().getSimpleName()).apply();
            return false;
        }
    }

    static void deliverTest(Context context) {
        SharedPreferences prefs = state(context);
        long due = prefs.getLong("probe.due",0);
        long now = System.currentTimeMillis();
        if (due <= 0 || prefs.getLong("probe.received",0)!=0 ||
                !prefs.getString("probe.result","").isEmpty()) return;
        long delay = prefs.getBoolean("probe.clock",false) ? now - due :
                SystemClock.elapsedRealtime() - prefs.getLong("probe.elapsed",0);
        if (delay < -EARLY_TOLERANCE) return;
        boolean lit = context.getSystemService(PowerManager.class).isInteractive();
        boolean locked = context.getSystemService(KeyguardManager.class).isKeyguardLocked();
        prefs.edit().putLong("probe.received",now)
                .putBoolean("probe.lockedOrOff",!lit || locked)
                .putString("probe.screen",(lit?"亮屏":"熄屏")+(locked?" · 已锁定":" · 未锁定")).apply();
        String outcome;
        try {
            if (delay > 120_000L) outcome="系统唤起晚了两分钟以上，已跳过过期测试";
            else if (!allowed(context)) outcome="已触发，通知权限或通知类别已关闭";
            else {
                Lesson next = null;
                for (Lesson c : Schedule.load(context).courses) {
                    if (c.end > now) { next = c; break; }
                }
                if (post(context,next,LOCK_TEST)) {
                    prefs.edit().putLong("probe.sent",System.currentTimeMillis())
                            .putLong("probe.sentFor",due).apply();
                    outcome="通知已提交给系统";
                } else outcome="系统拒绝发送通知";
            }
        } catch (RuntimeException error) {
            outcome="通知未发出 · "+error.getClass().getSimpleName();
        }
        prefs.edit().putString("probe.result",outcome).apply();
    }

    static long testDue(Context context) { return state(context).getLong("probe.due",0); }
    static long testSent(Context context) { return state(context).getLong("probe.sent",0); }

    static boolean missedTest(Context context) {
        SharedPreferences prefs=state(context);
        return testDue(context)>0 && !testPending(context) && prefs.getLong("probe.received",0)==0
                && prefs.getString("probe.result","").isEmpty();
    }

    static boolean testPending(Context context) {
        SharedPreferences prefs=state(context);
        long due=testDue(context);
        return due>0 && System.currentTimeMillis()<due+5000L && testSent(context)==0
                && prefs.getString("probe.result","").isEmpty();
    }

    // This records a submission while locked or asleep. Only the user can verify visibility.
    static long lockEvidence(Context context) {
        SharedPreferences prefs = state(context);
        long due = prefs.getLong("probe.due",0);
        if (!channel(context).equals(prefs.getString("probe.channel","")) || due <= 0 || prefs.getLong("probe.sentFor",0) != due
                || prefs.getLong("probe.received",0) <= 0
                || !prefs.getBoolean("probe.lockedOrOff",false)
                || prefs.getBoolean("probe.clock",false) != clockMode(context)) return 0;
        return prefs.getLong("probe.sent",0);
    }

    private static String time(long millis) {
        return DateTimeFormatter.ofPattern("HH:mm:ss", Locale.CHINA).withZone(ZoneId.of("Asia/Shanghai"))
                .format(Instant.ofEpochMilli(millis));
    }

    static String testStatus(Context context, boolean detail) {
        SharedPreferences prefs = state(context);
        long due = testDue(context), now = System.currentTimeMillis();
        if (due == 0) return "还没有进行锁屏测试";
        long fired = prefs.getLong("probe.received",0), sent = testSent(context);
        String result = prefs.getString("probe.result","");
        String mode = prefs.getBoolean("probe.clock",false) ? "系统闹钟" : "普通提醒";
        if (result.isEmpty()) {
            if (fired>0) result="已触发，正在提交通知";
            else if (due > now) result="请锁屏等待，预计 "+time(due)+" 提醒";
            else if (now < due+5_000L) result="等待系统触发";
            else result="已过预定时间，尚未收到系统触发";
        }
        if (!detail) return result;
        String report = mode+"  ·  计划 "+time(due);
        if (fired>0) report+="\n实际触发 "+time(fired)+"  ·  "+prefs.getString("probe.screen","");
        if (sent>0) report+="\n提交通知 "+time(sent);
        return report+"\n"+result;
    }

    private static boolean post(Context context, Lesson lesson, int id) {
        boolean test = id < 0;
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (lesson != null) open.putExtra("date", lesson.date);
        if (id == LOCK_TEST) open.putExtra("lockTest",true);
        PendingIntent tap = PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = id == LOCK_TEST ? "锁屏测试 · " : test ? "立即测试 · " : "";
        title += lesson == null ? "上课提醒" : lesson.room + "  ·  " + lesson.name;
        String line = lesson == null ? "收到这条通知，说明通知权限已开启。"
                : lesson.timeLabel() + "  ·  " + lesson.periodLabel();
        String detail = lesson == null ? line : lesson.name + "\n" + line;
        if (lesson != null && lesson.note != null && !lesson.note.isEmpty()) {
            detail += "\n" + lesson.note;
        }
        Notification.Builder builder = new Notification.Builder(context, channel(context))
                .setSmallIcon(R.drawable.ic_bell)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(showDetails(context) ? Notification.VISIBILITY_PUBLIC : Notification.VISIBILITY_PRIVATE)
                .setContentIntent(tap).setAutoCancel(true)
                .setContentTitle(title).setContentText(line)
                .setStyle(new Notification.BigTextStyle().bigText(detail))
                .setTimeoutAfter(id == LOCK_TEST ? 300_000L : test ? 60_000L :
                        Math.max(1, lesson.end - System.currentTimeMillis()));
        try {
            context.getSystemService(NotificationManager.class).notify(id, builder.build());
            return true;
        } catch (SecurityException revoked) {
            return false;
        }
    }
}
