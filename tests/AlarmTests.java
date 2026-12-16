package cn.xiaomeng.bell;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.os.SystemClock;
import java.util.*;

public final class AlarmTests {
    static int checks = 0;
    static Context c;
    static Schedule s;
    static Lesson first;
    static final long DUE = Lesson.at("2026-12-15", "08:15");

    static void expect(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }
    static void setup(){
        c = new Context();
        Schedule.active = s = new Schedule();
        first = s.courses.get(1);
        System.now = Lesson.at("2026-12-14", "23:00");
        Build.VERSION.SDK_INT = 35;
    }
    static Intent fire(int id) {
        long now = c.a.types.get(id)==AlarmManager.ELAPSED_REALTIME_WAKEUP
                ? SystemClock.elapsedRealtime() : System.now;
        long due = Math.abs(c.a.jobs.get(id));
        PendingIntent pi = c.a.consume(id);
        expect(now >= due-1500L, "fake alarm would fire too early");
        expect(pi != null && !pi.oneShot && !pi.cancelled,"reusable token");
        expect(pi.intent.target == AlarmReceiver.class, "target");
        expect(pi.intent.action!=null && !pi.intent.action.isEmpty(),"named alarm");
        expect((pi.intent.flags & Intent.FLAG_RECEIVER_FOREGROUND)!=0,"foreground delivery flag");
        new AlarmReceiver().onReceive(c,pi.intent);
        return pi.intent;
    }

    static void permissions() {
        setup();
        c.grant = false;
        expect(!Alerts.allowed(c) && Alerts.sync(c) == 0, "API 35 requires runtime permission");
        expect(!Alerts.test(c,first) && c.n.sent == 0, "test without grant");
        c.grant = true;
        expect(Alerts.allowed(c) && Alerts.sync(c) == 47, "permission granted");
        expect(c.n.channel.importance == 4, "high importance channel");
        c.grant = false;
        expect(Alerts.sync(c) == 0 && c.a.jobs.isEmpty(), "revoke clears pending alarms");
        Build.VERSION.SDK_INT = 26;
        expect(Alerts.allowed(c) && Alerts.exact(c) && Alerts.sync(c)==47, "API 26 permissions");
        c.n.enabled=false;
        expect(Alerts.sync(c)==0 && c.a.jobs.isEmpty(), "app-wide notification opt-out");
        c.n.enabled=true;
        c.n.channel.importance = 0;
        expect(!Alerts.allowed(c) && !Alerts.test(c,null), "channel disabled");
        c.n.channel.importance=4;
        c.n.reject=true;
        expect(!Alerts.test(c,first), "revocation race while posting");
        c.n.reject=false;
        expect(Alerts.test(c,null) && Alerts.test(c,first) && c.n.sent==2, "manual tests");
        expect(c.n.visible.get(-1).title.startsWith("立即测试"), "test clearly marked");
        expect(!Alerts.showDetails(c) && c.n.visible.get(-1).visibility==Notification.VISIBILITY_PRIVATE,
                "private lock screen by default");
        Alerts.setShowDetails(c,true);
        expect(Alerts.test(c,first) && c.n.visible.get(-1).visibility==Notification.VISIBILITY_PUBLIC,
                "explicit public display opt-in");
        java.lang.System.out.println("PASS permission changes, channel, manual notification");
    }

    static void scheduling() {
        setup();
        expect(Alerts.sync(c)==47 && !c.a.jobs.containsKey(1), "no past course");
        expect(c.a.jobs.get(first.id)==DUE, "first reminder at 08:15");
        expect(c.a.jobs.get(48)==Lesson.at("2027-01-10","18:55"), "last Sunday lead time");
        expect(Alerts.sync(c)==47 && c.a.calls==47, "reopen should not re-arm");
        c.a.precise=false;
        expect(!Alerts.exact(c) && Alerts.sync(c)==47 && c.a.jobs.get(first.id)==-DUE,
                "exact permission revoked: use inexact");
        c.a.precise=true;
        new RestoreReceiver().onReceive(c,new Intent(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED));
        expect(c.a.jobs.get(first.id)==DUE, "upgrade inexact alarm after grant");
        c.a.jobs.clear();
        c.a.types.clear();
        c.a.operations.clear();
        c.a.clocks.clear();
        c.broadcasts.clear();
        new RestoreReceiver().onReceive(c,new Intent(Intent.ACTION_BOOT_COMPLETED));
        expect(c.a.jobs.size()==47 && BellWidget.calls==2, "restart and refresh");
        int calls=c.a.calls;
        for(String a : new String[]{Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED, "unrelated"}) {
            new RestoreReceiver().onReceive(c,new Intent(a));
        }
        expect(c.a.calls==calls+3*47 && BellWidget.calls==5, "time/timezone/update restore");
        s.lead=30;
        expect(Alerts.sync(c)==47 && c.a.jobs.get(first.id)==DUE-15*60_000L, "changed lead");
        s.courses.set(1,new Lesson(first.id,first.date,3,4,first.name,"B-205","",false,s.periods));
        expect(Alerts.sync(c)==47 && c.a.jobs.get(first.id)==Lesson.at("2026-12-15","09:50"),
                "changed period replaces alarm");
        s.courses.set(1,new Lesson(first.id,first.date,3,4,first.name,"B-205","",true,s.periods));
        expect(Alerts.sync(c)==46 && !c.a.jobs.containsKey(first.id),"muted course");
        s.courses.remove(2);
        expect(Alerts.sync(c)==45 && !c.a.jobs.containsKey(3),"deleted course");
        s.enabled=false;
        expect(Alerts.sync(c)==0 && c.a.jobs.isEmpty() && c.broadcasts.isEmpty(),"master mute");
        setup();
        c.a.revokeDuringSet=true;
        expect(Alerts.sync(c)==47 && c.a.jobs.get(first.id)==-DUE,"permission revoked while scheduling");
        setup();
        c.a.rejectAll=true;
        expect(Alerts.sync(c)==0 && c.broadcasts.isEmpty(),"rejected alarms must not count");
        java.lang.System.out.println("PASS exact/inexact switching, reboot, edits, removals, repeated sync");
    }

    static void delivery() {
        for(int early : new int[]{1,1500}){
            setup();
            Alerts.sync(c);
            System.now=DUE-early;
            Intent copy=fire(first.id);
            new AlarmReceiver().onReceive(c, copy);
            expect(c.n.sent==1 && Alerts.sync(c)==46,"early course handled once: "+early);
        }
        setup();
        Alerts.sync(c);
        Alerts.deliver(c,first.id);
        expect(c.n.sent==0,"early broadcast ignored");
        System.now=DUE;
        expect(Alerts.sync(c)==47,"preserve alarm at boundary");
        Intent duplicate=fire(first.id);
        Notification n=c.n.visible.get(first.id);
        expect(n!=null && n.title.contains("A-101") && n.title.contains("示例课"),"title");
        expect(n.line.contains("08:30") && n.line.contains("10:10") && n.line.contains("1–2"),"time and period");
        expect(n.tap.intent.target==MainActivity.class && first.date.equals(n.tap.intent.extras.get("date")),"tap date");
        expect(!n.tap.intent.extras.containsKey("lockTest"),"course tap does not open setup");
        expect(n.timeout==first.end-System.now,"automatic expiry");
        new AlarmReceiver().onReceive(c,duplicate);
        expect(c.n.sent==1 && Alerts.sync(c)==46,"no duplicate delivery from stale broadcast");
        System.now=DUE-1000;
        expect(Alerts.sync(c)==46 && !c.a.jobs.containsKey(first.id),"clock rollback deduplication");
        s.courses.set(1,new Lesson(first.id,first.date,3,4,first.name,"B-205","",false,s.periods));
        expect(Alerts.sync(c)==47 && c.a.jobs.get(first.id)==Lesson.at("2026-12-15","10:05"),
                "move already notified lesson to new time");
        System.now=DUE;
        new AlarmReceiver().onReceive(c,duplicate);
        expect(c.n.sent==1,"old broadcast after reschedule");
        setup();
        System.now=DUE+1;
        expect(Alerts.sync(c)==46 && !c.a.jobs.containsKey(first.id),"no catch-up reminder");
        setup();
        Alerts.sync(c);
        System.now=first.start+120_000L;
        fire(first.id);
        expect(c.n.sent==0,"expired inexact alarm ignored");
        setup();
        s.lead=0;
        Alerts.sync(c);
        System.now=first.start+800L;
        fire(first.id);
        expect(c.n.sent==1,"near-start alarm tolerated");
        setup();
        Alerts.sync(c);
        c.grant=false;
        System.now=DUE;
        fire(first.id);
        expect(c.n.sent==0,"permission revoked before delivery");
        java.lang.System.out.println("PASS delivery, payload, notification tap, deduplication, expired and moved lessons");
    }

    static void replay() {
        setup();
        System.now=Lesson.at("2026-12-14","00:00");
        expect(Alerts.sync(c)==48,"full initial load");
        int i=0;
        for(Lesson course:s.courses) {
            System.now=course.start-900_000L;
            expect(c.a.jobs.get(course.id)==System.now,"expected reminder "+course.id);
            Intent dup=fire(course.id);
            new AlarmReceiver().onReceive(c,dup);
            expect(c.n.sent==++i,"no duplicates for course "+course.id);
            Notification notice=c.n.visible.get(course.id);
            expect(notice.title.contains(course.room) && notice.title.contains(course.name),"course room and name");
            expect(notice.detail.contains(course.note),"details");
            expect(Alerts.sync(c)==48-i,"remaining count");
        }
        expect(c.a.jobs.isEmpty() && c.n.sent==48,"all delivered");
        java.lang.System.out.println("PASS complete four-week schedule replay, 48 notifications");
    }
    static void lockScreenTest() {
        setup();
        c.grant=false;
        expect(!Alerts.testLater(c), "test requires notification permission");
        c.grant=true;
        c.a.precise=false;
        expect(!Alerts.testLater(c), "test requires exact permission");
        c.a.precise=true;
        Alerts.sync(c);
        expect(Alerts.test(c,first),"immediate notification before locked test");
        expect(Alerts.testLater(c) && c.a.jobs.size()==48, "test added to course alarms");
        expect(Alerts.testDue(c)==System.now+30000L && Alerts.testSent(c)==0
                && Alerts.testStatus(c,true).contains("普通提醒") && Alerts.testStatus(c,true).contains("23:00:30"),
                "test status provides the expected wall-clock time");
        expect(c.a.types.get(0)==AlarmManager.ELAPSED_REALTIME_WAKEUP
                && c.a.jobs.get(0)==SystemClock.elapsedRealtime()+30000L && !c.a.clocks.containsKey(0),
                "30s from elapsed time; no wall clock substitution");
        PendingIntent original=c.a.operations.get(0);
        Intent stale=original.intent;
        System.now+=10_000L;
        expect(Alerts.testLater(c) && c.a.jobs.get(0)==SystemClock.elapsedRealtime()+30000L
                && c.a.jobs.size()==48, "30 seconds, replace previous test");
        expect(original.cancelled || (original.updates>0 && original.lastUpdated==System.now),
                "replacement has fresh extras");
        System.now+=20_000L;
        new AlarmReceiver().onReceive(c,stale);
        expect(c.n.sent==1, "superseded alarm cannot consume newer test");
        System.now+=9999L;
        Intent one=fire(0);
        new AlarmReceiver().onReceive(c,one);
        Notification locked=c.n.visible.get(-2);
        expect(c.n.sent==2 && locked!=null && locked.title.contains("锁屏测试"), "separate delayed test");
        expect(locked.timeout==300_000L, "test notification survives for five minutes");
        String info=Alerts.testStatus(c,true);
        expect(Alerts.testSent(c)==System.now && info.contains("23:00:40") && info.contains("23:00:39")
                && info.contains("熄屏") && info.contains("已锁定") && info.contains("通知已提交"),
                "diagnostic distinguishes expected time, actual time, screen state and submission");
        expect(c.n.visible.get(-1).title.contains("A-101") && c.n.visible.size()==2,
                "immediate notification remains distinct");
        expect(Alerts.sync(c)==47 && c.a.jobs.get(first.id)==DUE, "does not change next alarm");
        expect(Alerts.testLater(c), "schedule second test");
        expect(!c.n.visible.containsKey(-2) && c.n.visible.containsKey(-1),
                "a fresh lock test clears only the previous delayed notice");
        System.now+=151000;
        fire(0);
        expect(c.n.sent==2, "ignore stale test");
        expect(Alerts.testSent(c)==0 && Alerts.testStatus(c,true).contains("过期"),"record expired test");
        expect(Alerts.testLater(c), "schedule test after timeout");
        System.now+=30_000L;
        fire(0);
        expect(c.n.sent==3, "retest at exact elapsed deadline");
        expect(Alerts.testLater(c),"schedule before revocation");
        c.grant=false;
        System.now+=30_000L;
        fire(0);
        expect(c.n.sent==3,"revocation during countdown");
        expect(Alerts.testSent(c)==0 && Alerts.testStatus(c,true).contains("权限"),"record revocation");
        java.lang.System.out.println("PASS delayed test, real alarm unchanged");
    }
    static void diagnostics() {
        setup();
        expect(Alerts.testDue(c)==0 && Alerts.testSent(c)==0,"no prior test");
        c.a.rejectAll=true;
        expect(!Alerts.testLater(c) && Alerts.testStatus(c,true).contains("未接受")
                && c.a.jobs.isEmpty(), "diagnose alarm scheduling failure");
        c.a.rejectAll=false;
        expect(Alerts.testLater(c),"retry rejected test");
        System.now+=36_000;
        expect(Alerts.testStatus(c,true).contains("尚未") && Alerts.testSent(c)==0,
                "no false success when system does not deliver alarm");
        c.n.reject=true;
        c.power.awake=true;
        c.keyguard.locked=false;
        fire(0);
        String info=Alerts.testStatus(c,true);
        expect(info.contains("拒绝发送") && info.contains("亮屏") && info.contains("未锁定")
                && Alerts.testSent(c)==0,"diagnose posting failure after successful wakeup");
        c.n.reject=false;
        expect(Alerts.testLater(c),"retry after posting failure");
        System.now+=150_000L;
        fire(0);
        expect(c.n.sent==1 && Alerts.testSent(c)==System.now,"exactly two minutes late is still accepted");
        expect(Alerts.testLater(c),"retry to test upper boundary");
        System.now+=150_001L;
        fire(0);
        expect(c.n.sent==1 && Alerts.testSent(c)==0,"over two minutes late is skipped");
        java.lang.System.out.println("PASS lock status, separate wake and post failures, exact expiry boundary");
    }
    static void lockEvidence() {
        setup();
        expect(Alerts.lockEvidence(c)==0,"no evidence on a fresh install");
        expect(Alerts.test(c,first) && Alerts.lockEvidence(c)==0
                && !c.n.visible.get(-1).tap.intent.extras.containsKey("lockTest"),
                "immediate tests are separate from lock verification");
        c.power.awake=true;
        c.keyguard.locked=false;
        expect(Alerts.testLater(c),"start while unlocked");
        System.now+=30_000L;
        fire(0);
        expect(Alerts.testSent(c)>0 && Alerts.lockEvidence(c)==0,"awake and unlocked is insufficient");
        c.keyguard.locked=true;
        expect(Alerts.lockEvidence(c)==0,"locking after the alert is too late");
        expect(Alerts.testLater(c),"start locked, screen on");
        System.now+=30_000L;
        fire(0);
        long sent=Alerts.testSent(c);
        c.keyguard.locked=false;
        expect(sent==System.now && Alerts.lockEvidence(c)==sent,"lock state captured at trigger");
        expect(Boolean.TRUE.equals(c.n.visible.get(Alerts.LOCK_TEST).tap.intent.extras.get("lockTest")),
                "delayed test returns to verification");
        Alerts.setClockMode(c,true);
        expect(Alerts.lockEvidence(c)==0,"evidence from another mode does not qualify");
        Alerts.setClockMode(c,false);
        expect(Alerts.testLater(c) && Alerts.lockEvidence(c)==0,"retry clears prior evidence");
        c.power.awake=false;
        System.now+=30_000L;
        fire(0);
        expect(Alerts.lockEvidence(c)==System.now && Alerts.lockEvidence(c)!=sent,
                "screen off without a keyguard is sufficient");
        SharedPreferences prefs=c.getSharedPreferences("class_alarms",0);
        prefs.edit().putLong("probe.due",Alerts.testDue(c)+1L).apply();
        expect(Alerts.lockEvidence(c)==0,"stale submission cannot prove a different test");
        Alerts.setClockMode(c,true);
        expect(Alerts.testLater(c),"start alarm clock test");
        System.now+=30_000L;
        fire(0);
        expect(Alerts.lockEvidence(c)==System.now,"alarm clock evidence");
        c.n.reject=true;
        expect(Alerts.testLater(c) && Alerts.lockEvidence(c)==0,"clear before another attempt");
        System.now+=30_000L;
        fire(0);
        expect(Alerts.lockEvidence(c)==0,"failed post while locked is not evidence");
        java.lang.System.out.println("PASS lock evidence, mode, retry, stale results and notification destination");
    }
    static void clockMode(){
        setup();
        expect(!Alerts.clockMode(c),"clock mode requires opt-in");
        expect(Alerts.sync(c)==47 && c.a.clocks.isEmpty()
                && c.a.types.get(first.id)==AlarmManager.RTC_WAKEUP, "default course uses RTC_WAKEUP");
        Alerts.setClockMode(c,true);
        expect(Alerts.clockMode(c) && Alerts.sync(c)==47 && c.a.clocks.size()==47,
                "switch to AlarmClock API for every future lesson");
        AlarmManager.AlarmClockInfo clock=c.a.clocks.get(first.id);
        expect(clock.getTriggerTime()==DUE && clock.getShowIntent()!=null
                && clock.getShowIntent().intent.target==MainActivity.class,"clock trigger and show intent");
        int calls=c.a.calls;
        expect(Alerts.sync(c)==47 && c.a.calls==calls,"clock mode remains stable after resume");
        expect(Alerts.testLater(c) && c.a.clocks.size()==48
                && c.a.clocks.get(0).getTriggerTime()==System.now+30_000L, "clock test uses wall time");
        expect(Alerts.testStatus(c,true).contains("系统闹钟"),"clock test diagnostic mode");
        System.now+=29_999L;
        Intent delivered=fire(0);
        new AlarmReceiver().onReceive(c,delivered);
        expect(c.n.sent==1 && c.n.visible.get(-2).title.contains("锁屏测试"), "single clock test 1 ms early");
        c.a.precise=false;
        expect(Alerts.sync(c)==47 && c.a.jobs.get(first.id)==-DUE && c.a.clocks.isEmpty(),
                "clock fallback when permission revoked");
        expect(!Alerts.testLater(c),"no clock test without exact permission");
        c.a.precise=true;
        expect(Alerts.sync(c)==47 && c.a.clocks.size()==47,"restore clock mode after permission");
        Alerts.setClockMode(c,false);
        expect(!Alerts.clockMode(c) && Alerts.sync(c)==47 && c.a.clocks.isEmpty()
                && c.a.jobs.get(first.id)==DUE,"return to normal exact mode");
        Alerts.setClockMode(c,true);
        Alerts.sync(c);
        System.now=DUE;
        fire(first.id);
        expect(c.n.sent==2 && c.n.visible.containsKey(first.id) && Alerts.sync(c)==46,
                "real course fires through clock path");
        java.lang.System.out.println("PASS clock mode, permission fallback, clock test and delivery");
    }
    static void upgrade(){
        setup();
        PendingIntent legacy=PendingIntent.getBroadcast(c,first.id,
                new Intent(c,AlarmReceiver.class).putExtra("id",first.id),
                PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_IMMUTABLE);
        c.a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,DUE,legacy);
        PendingIntent oldTest=PendingIntent.getBroadcast(c,0,
                new Intent(c,AlarmReceiver.class).putExtra("id",0),
                PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_IMMUTABLE);
        c.a.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,System.now+30_000L,oldTest);
        SharedPreferences prefs=c.getSharedPreferences("class_alarms",0);
        prefs.edit().putLong("planned."+first.id,DUE).putLong("testDue",System.now+30_000L).apply();
        expect(Alerts.sync(c)==47 && (legacy.cancelled || c.a.cancelled.contains(legacy)),
                "cancel legacy token at migration");
        expect(oldTest.cancelled && !prefs.contains("testDue") && prefs.getBoolean("migratedV11",false),
                "legacy test removed; migration marked complete");
        expect(c.a.operations.get(first.id)!=legacy && c.a.jobs.get(first.id)==DUE,
                "replaces cancelled token with a live alarm");
        int before=c.a.cancels;
        Alerts.sync(c);
        expect(before==c.a.cancels,"no additional legacy cancellation on reopen");
        java.lang.System.out.println("PASS legacy one-shot alarm migration");
    }
    public static void main(String[] args) {
        permissions();
        scheduling();
        delivery();
        replay();
        lockScreenTest();
        diagnostics();
        lockEvidence();
        clockMode();
        upgrade();
        java.lang.System.out.println("PASS "+checks+" assertions");
    }
}
