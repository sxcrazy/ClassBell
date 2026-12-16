package cn.xiaomeng.bell;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioManager;
import android.media.RingtoneManager;
import android.os.Build;
import java.util.Locale;

/** 只读取公开的系统状态。无法判断的开关由用户在手机上核对。 */
final class PhoneCheck {
    String sound="", channel="", display="", background="";
    String volume="";
    final String brand;
    final String batteryHelp;

    PhoneCheck(Context c) {
        String id=(Build.BRAND+" "+Build.MANUFACTURER).toLowerCase(Locale.ROOT);
        if (id.contains("vivo") || id.contains("iqoo")) {
            brand=id.contains("iqoo")?"iQOO":"vivo";
            batteryHelp="在设置里搜「自启动」，允许课铃自启动。再搜「后台耗电管理」，找到课铃，允许后台运行。部分版本叫「允许后台高耗电」。";
        } else if (id.contains("xiaomi") || id.contains("redmi") || id.contains("poco")) {
            brand="小米 / Redmi";
            batteryHelp="在设置里搜「后台自启动」，允许课铃。再查看课铃的省电策略，必要时选「无限制」。";
        } else if (id.contains("oppo") || id.contains("realme") || id.contains("oneplus")) {
            brand="OPPO / 一加 / 真我";
            batteryHelp="在设置里搜「自启动」和「应用耗电管理」，找到课铃，检查是否允许后台活动。";
        } else if (id.contains("huawei") || id.contains("honor")) {
            brand=id.contains("honor")?"荣耀":"华为";
            batteryHelp="在设置里搜「应用启动管理」，找到课铃，检查自启动和后台活动。";
        } else if (id.contains("samsung")) {
            brand="三星";
            batteryHelp="在设置里搜「后台使用限制」，检查课铃是否在休眠或深度休眠应用中。";
        } else {
            brand="Android";
            batteryHelp="在课铃的应用信息里查看电池设置，检查是否允许后台活动。还可以在系统设置中搜索「自启动」。";
        }
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        try {
            NotificationChannel ch=nm.getNotificationChannel(Alerts.channel(c));
            if (ch!=null) {
                if (ch.getImportance()<NotificationManager.IMPORTANCE_DEFAULT) channel="通知类别处于静默或关闭状态";
                else if (ch.getSound()==null) channel="通知类别没有选择铃声";
                else if (RingtoneManager.isDefault(ch.getSound()) &&
                        RingtoneManager.getActualDefaultRingtoneUri(c,RingtoneManager.TYPE_NOTIFICATION)==null)
                    channel="系统默认通知铃声可能为空";
                if (ch.getLockscreenVisibility()==Notification.VISIBILITY_SECRET) display="此通知类别可能不在锁屏显示";
            }
        } catch (RuntimeException unavailable) { channel="请手动核对通知类别的声音"; }
        try {
            if (Build.VERSION.SDK_INT>=29 && nm.areNotificationsPaused()) display="系统暂时隐藏了课铃通知";
            int filter=nm.getCurrentInterruptionFilter();
            if (filter!=NotificationManager.INTERRUPTION_FILTER_ALL && filter!=NotificationManager.INTERRUPTION_FILTER_UNKNOWN)
                sound="勿扰或专注模式可能会静音";
        } catch (RuntimeException ignored) { }
        try {
            AudioManager audio=c.getSystemService(AudioManager.class);
            int v=audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION);
            int r=audio.getRingerMode();
            volume="通知音量 "+v+" / "+audio.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION);
            if (r==AudioManager.RINGER_MODE_SILENT) sound="手机处于静音模式";
            else if (r==AudioManager.RINGER_MODE_VIBRATE) sound="手机处于振动模式";
            else if (v==0 || audio.isStreamMute(AudioManager.STREAM_NOTIFICATION)) sound="通知音量为零或已静音";
        } catch (RuntimeException ignored) { volume="请手动查看通知音量"; }
        try {
            if (Build.VERSION.SDK_INT>=28 && c.getSystemService(ActivityManager.class).isBackgroundRestricted())
                background="系统限制了课铃在后台运行";
        } catch (RuntimeException ignored) { }
    }

    String displayHelp() {
        if (brand.equals("vivo") || brand.equals("iQOO"))
            return "到「通知与状态栏 → 应用通知管理 → 课铃」，打开锁屏通知。点进当前通知类别，选择有声提醒。若屏幕没亮，请手动点亮查看。";
        return "在课铃的通知设置里打开锁屏通知，检查对应类别的提醒方式。想让屏幕亮起，可在系统设置里搜「通知亮屏」。";
    }
}
