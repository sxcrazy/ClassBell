package cn.xiaomeng.bell;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;

/** 教程只记住用户的确认，不复制课程、链接或系统权限。 */
final class SetupProgress {
    static final int COURSES=0, TIMES=1, ACCESS=2, LOCK=3, DONE=4;
    private final Context context;
    private final SharedPreferences prefs;

    SetupProgress(Context context) {
        this.context=context;
        prefs=context.getSharedPreferences("setup",Context.MODE_PRIVATE);
    }

    boolean enter(boolean launcher,boolean hasCourses) {
        if (!launcher || prefs.getBoolean("seen",false)) return false;
        prefs.edit().putBoolean("seen",true).apply();
        return !hasCourses && suggest();
    }

    boolean suggest() { return !prefs.getBoolean("hidden",false); }
    void dismiss() { prefs.edit().putBoolean("hidden",true).apply(); }

    private static String timesKey(Schedule s) {
        return s.term+"|"+s.monday+"|"+Arrays.deepToString(s.periods);
    }

    void confirmTimes(Schedule s) {
        if (!s.courses.isEmpty()) prefs.edit().putString("times",timesKey(s)).apply();
    }

    boolean confirmLock(long shown,boolean heard) {
        if (shown<=0 || shown!=Alerts.lockEvidence(context)) return false;
        prefs.edit().putLong("seenTest",shown).putBoolean("heard",heard).apply();
        return true;
    }

    boolean heard() { return lockConfirmed() && prefs.getBoolean("heard",false); }

    boolean lockConfirmed() {
        long seen=prefs.getLong("seenTest",0);
        return seen>0 && seen==Alerts.lockEvidence(context);
    }

    static Lesson upcoming(Schedule s,long now) {
        for (Lesson lesson : s.courses) {
            if (!lesson.muted && lesson.start-s.lead*60_000L>now) return lesson;
        }
        return null;
    }

    int nextStep(Schedule s,int planned) {
        if (s.courses.isEmpty()) return COURSES;
        if (!timesKey(s).equals(prefs.getString("times",""))) return TIMES;
        if (!s.enabled || !Alerts.allowed(context) || !Alerts.exact(context) ||
                (planned==0 && upcoming(s,System.currentTimeMillis())!=null)) return ACCESS;
        return DONE;
    }
}
