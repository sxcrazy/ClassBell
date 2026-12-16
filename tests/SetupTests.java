package cn.xiaomeng.bell;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static cn.xiaomeng.bell.SetupProgress.*;

// Retain labels and button actions so the real guide can be navigated on a desktop JVM.
class Screen extends Context {
    static final int PAPER=1,INK=2,PINE=3,FOREST=4,MINT=5,LIGHT=6,GOLD=7,WHITE=8,SUB=9,BROWN=10;
    final List<TextView> views=new ArrayList<>();
    int dp(int n) {return n;}
    int rounded(int bg,int radius) {return bg;}
    LinearLayout box(boolean row) {return new LinearLayout();}
    LinearLayout pad(LinearLayout parent,int x,int y) {return parent;}
    <T> T add(LinearLayout p,T v,int margin) {return v;}
    <T> T flex(LinearLayout p,T v) {return v;}
    TextView label(String text,int size,int fg,boolean bold) {return button(text,0,0,null);}
    TextView button(String text,int bg,int fg,Runnable action) {
        TextView v=new TextView(text,action);
        views.add(v);
        return v;
    }
    boolean has(String part) {return views.stream().anyMatch(v->v.title.contains(part));}
    void tap(String text) {
        for (TextView v:views) {
            if (v.title.startsWith(text) && v.click!=null) {v.click.run();return;}
        }
        throw new AssertionError("Missing button "+text);
    }
}

class MainActivity extends Screen {
    final MainActivity importer=this;
    Schedule schedule=Schedule.active=new Schedule();
    SetupGuide guide;
    int planned;
    String called;
    void launch(Bundle saved,Intent intent) {
        guide=new SetupGuide(this);
        guide.restore(saved,intent);
        reload();
    }
    void reload() {guide.onScheduleLoaded();planned=Alerts.sync(this);render();}
    void render() {
        views.clear();
        if (guide.visible()) guide.draw(box(false),planned);
        else guide.suggestion(box(false),planned);
    }
    void refreshPage() {render();}
    boolean isFinishing() {return false;}
    boolean isDestroyed() {return false;}
    void open() {called="import";}
    void edit(Lesson c,LocalDate day) {called="edit";}
    BellTimes draft;
    void paste(){called="import";}
    void choose(){called="excel";}
    void timeInputs(LinearLayout body,BellTimes rule,Runnable redraw) {draft=rule;}
    void editPeriods(String[][] preview,Runnable saved){called="periods";}
    void chooseLead(boolean settings) {called="lead";}
    String leadText() {return "提前 "+schedule.lead+" 分钟";}
    void commit(LocalDate d) {reload();}
    void channelSettings(){called="channel";}
    void deviceSound(){called="volume";}
    void exportCalendar(){called="ics";}
    void appInfo(){called="app";}
    void audition(){Alerts.test(this,null);}
    void changeSound(){Alerts.chooseChime(this,!Alerts.chime(this));reload();audition();}
    void clockAndRetry(){Alerts.setClockMode(this,true);reload();startTest();}
    void notifications() {called="notifications";}
    void alarmAccess() {called="exact";}
    void startTest() {Alerts.testLater(this);render();}
    void lockTest() {called="diagnostics";}
    void showHelp() {called="help";}
    void pin() {called="pin";}
    void toast(String text) {}
}

public final class SetupTests {
    static int checks;
    static Intent main() {return new Intent(Intent.ACTION_MAIN);}
    static void check(boolean condition) {
        checks++;
        if (!condition) throw new AssertionError("setup check "+checks);
    }

    static void firstUse() {
        MainActivity a=new MainActivity();
        a.schedule.courses.clear();
        a.launch(null,main());
        check(a.guide.visible() && a.has("导入自己的课表"));
        check(a.called==null && a.n.sent==0 && a.a.jobs.isEmpty());
        a.tap("使用说明");
        check("help".equals(a.called) && a.guide.visible());
        a.tap("粘贴链接并读取课表");
        check("import".equals(a.called));
        a.tap("手动添加");
        check("edit".equals(a.called));
        a.tap("稍后设置");
        check(!a.guide.visible() && a.has("新手教程"));
        a.launch(null,main());
        check(!a.guide.visible() && a.has("新手教程"));
        a.tap("新手教程");
        check(a.guide.back() && !a.guide.visible() && !a.guide.back());
        a.tap("×");
        a.launch(null,main());
        check(!a.guide.visible() && !a.has("新手教程"));
        a.guide.open(COURSES);
        check(a.has("粘贴链接并读取课表"));
        a.tap("作息");
        check(a.has("保存作息，去添加课程") && !a.has("时间没问题"));
        a.tap("保存作息，去添加课程");
        a.schedule=Schedule.active=new Schedule();
        a.guide.afterCourseChange();
        a.grant=false;
        a.a.precise=false;
        a.schedule.enabled=false;
        a.reload();
        check(a.has("核对上课时间") && a.has("共 3 步") && a.has("08:30"));
        a.tap("查看每一节");
        check("periods".equals(a.called));
        a.tap("时间没问题");
        check(a.has("开启课前提醒") && a.has("08:15") && !a.has("允许准时提醒"));
        a.tap("提醒时间");
        check("lead".equals(a.called));
        a.tap("开启课前提醒");
        check(a.schedule.enabled && a.planned==0);
        check("notifications".equals(a.called));
        a.grant=true;
        a.reload();
        check(a.has("通知已开启") && a.has("允许准时提醒"));
        a.tap("允许准时提醒");
        check("exact".equals(a.called));
        Bundle saved=new Bundle();
        a.guide.save(saved);
        a.a.precise=true;
        a.launch(saved,main());
        check(a.has("提醒已开启") && a.has("已安排 47 次提醒"));
        check(a.has("完成，查看课表") && !a.has("30 秒后测试"));
        a.tap("可选");
        check(a.has("30 秒后测试") && Alerts.testDue(a)==0);
        a.power.awake=true;
        a.keyguard.locked=false;
        a.tap("30 秒后测试");
        check(Alerts.testPending(a) && a.has("请现在锁屏"));
        System.now+=30_000;
        Alerts.deliverTest(a);
        a.reload();
        check(!a.has("看到了，也听到了") && !a.has("课前提醒已配置"));
        a.power.awake=false;
        a.keyguard.locked=true;
        a.tap("30 秒后测试");
        System.now+=30_000;
        Alerts.deliverTest(a);
        a.launch(null,a.n.visible.get(Alerts.LOCK_TEST).tap.intent);
        check(a.has("看到了，也听到了") && !a.has("你已确认锁屏"));
        a.tap("锁屏上没看到");
        a.tap("测试记录");
        check("diagnostics".equals(a.called) && !a.has("你已确认锁屏"));
        a.guide.open(LOCK);
        a.tap("看到了，也听到了");
        check(a.has("你已确认锁屏") && a.has("已安排 47 次"));
        a.tap("完成，查看课表");
        check(!a.guide.visible() && !a.has("新手教程"));
        SetupProgress p=new SetupProgress(a);
        check(p.nextStep(a.schedule,a.planned)==DONE);
        Alerts.setClockMode(a,true);
        check(!p.lockConfirmed() && p.nextStep(a.schedule,a.planned)==DONE);
        long old=Alerts.testSent(a);
        check(!p.confirmLock(old,true));
        Alerts.testLater(a);
        check(!p.lockConfirmed() && !p.confirmLock(old,true) && !p.confirmLock(0,true));
        a.grant=false;
        check(p.nextStep(a.schedule,a.planned)==ACCESS);
        a.grant=true;
        a.schedule.periods[0][0]="08:25";
        check(p.nextStep(a.schedule,a.planned)==TIMES);
        p.confirmTimes(a.schedule);
        a.schedule.monday=a.schedule.monday.plusWeeks(1);
        check(p.nextStep(a.schedule,a.planned)==TIMES);
    }

    static void upgrade() {
        MainActivity a=new MainActivity();
        a.launch(null,main());
        check(!a.guide.visible() && a.has("核对上课时间") && a.schedule.courses.size()==48);
        a.tap("新手教程");
        check(a.has("时间没问题"));
        a.guide.back();
        check(a.has("沿用当前课表"));
        a.tap("沿用当前课表");
        a.tap("时间没问题");
        a.tap("稍后设置");
        check(!a.has("新手教程") && Alerts.testDue(a)==0);
        a.guide.diagnostics();
        a.a.rejectAll=true;
        a.tap("30 秒后测试");
        check(!Alerts.testPending(a) && a.has("系统未接受") && !a.has("请现在锁屏"));
        SetupProgress p=new SetupProgress(a);
        check(p.nextStep(a.schedule,0)==ACCESS);
        a.schedule.courses.clear();
        a.schedule.courses.add(new Lesson(5,"2026-12-16",1,2,"Sample","Lab","",true,a.schedule.periods));
        check(p.nextStep(a.schedule,0)==DONE);
        a.schedule.courses.clear();
        a.schedule.courses.add(new Lesson(6,"2026-12-13",1,2,"Sample","Lab","",false,a.schedule.periods));
        check(p.nextStep(a.schedule,0)==DONE);
        a.schedule.courses.clear();
        check(p.nextStep(a.schedule,0)==COURSES);
        MainActivity widget=new MainActivity();
        widget.schedule.courses.clear();
        widget.launch(null,new Intent("widget").putExtra("date","2026-12-14"));
        check(!widget.guide.visible());
        widget.launch(null,main());
        check(widget.guide.visible());
    }

    static void phones() {
        MainActivity a=new MainActivity();
        String[] makers={"vivo","iQOO","Xiaomi","Redmi","POCO","HUAWEI","HONOR",
                "OPPO","realme","OnePlus","Samsung","Nothing"};
        String[] menus={"后台耗电管理","后台耗电管理","后台自启动","后台自启动","后台自启动",
                "应用启动管理","应用启动管理","应用耗电管理","应用耗电管理","应用耗电管理","后台使用限制","电池设置"};
        String original=android.os.Build.BRAND;
        a.launch(null,main());
        for (int i=0;i<makers.length;i++) {
            android.os.Build.BRAND=makers[i];
            a.guide.open(LOCK);
            check(a.has("立即试听") && a.has("锁屏没显示？检查锁屏通知") && !a.has(makers[i]));
            a.tap("锁屏没显示");
            check(a.has("通知亮屏") && a.has("查看课铃的锁屏通知设置"));
            a.tap("返回自检");
            a.tap("没声音？");
            check(a.has("换用课铃双音并试听"));
            a.tap("返回自检");
            a.tap("解锁才收到");
            check(a.has(menus[i]));
            a.tap("返回自检");
        }
        android.os.Build.BRAND=original;
        a.audio.volume=0;
        a.render();
        check(a.has("通知音量为零"));
        a.tap("调整声音");
        check("volume".equals(a.called));
        a.audio.volume=3;
        a.audio.ringer=0;
        check(new PhoneCheck(a).sound.contains("静音"));
        a.audio.ringer=1;
        check(new PhoneCheck(a).sound.contains("振动"));
        a.audio.ringer=2;
        a.n.filter=2;
        check(new PhoneCheck(a).sound.contains("勿扰"));
        a.n.filter=1;
        a.n.channel.importance=2;
        check(new PhoneCheck(a).channel.contains("静默"));
        a.n.channel.importance=4;
        a.n.channel.sound=null;
        a.activity.restricted=true;
        a.render();
        check(a.has("没有选择铃声") && a.has("限制了课铃"));
        a.tap("选择通知铃声");
        check("channel".equals(a.called));
        a.tap("30 秒后测试");
        System.now+=40_000;
        a.render();
        check(a.has("还没收到系统触发") && Alerts.missedTest(a));
        a.tap("改用系统闹钟");
        check(a.a.clocks.containsKey(0) && a.a.clocks.containsKey(2));
        System.now+=30_000;
        Alerts.deliverTest(a);
        a.render();
        a.tap("看到了，但没声音");
        check(a.has("跳过声音验证") && !a.has("你已确认锁屏"));
        a.tap("换用课铃双音");
        check(a.n.visible.get(-1).channel.equals("bell_chime"));
        check(a.n.channels.get("bell_chime").sound.path.endsWith("/raw/chime"));
        check(a.n.channel.sound==null && Alerts.lockEvidence(a)==0);
        a.tap("30 秒后测试");
        System.now+=30_000;
        Alerts.deliverTest(a);
        a.render();
        check(a.n.visible.get(-2).channel.equals("bell_chime"));
        a.tap("看到了，但没声音");
        a.tap("只确认看到了");
        check(a.has("声音未验证") && !new SetupProgress(a).heard());
        System.now=Lesson.at("2026-12-15","08:15");
        Alerts.deliver(a,2);
        check(a.n.visible.get(2).channel.equals("bell_chime") && a.n.sent==4);
        if (!a.has("换回原通知")) a.tap("没声音？");
        a.tap("换回原通知");
        check(a.n.visible.get(-1).channel.equals("lessons") && !Alerts.chime(a));
        a.guide.diagnostics();
        check(a.has("铃声和锁屏自检") && a.guide.back() && !a.guide.visible());
        android.os.Build.VERSION.SDK_INT=26;
        check(new PhoneCheck(a).background.isEmpty());
        android.os.Build.VERSION.SDK_INT=35;
    }

    static void times() {
        MainActivity a=new MainActivity();
        a.launch(null,main());
        a.guide.timeSettings();
        BellTimes day=a.draft;
        check(day.result(10)==a.schedule.periods && day.count[2]==3);
        day.changed=true;
        day.start[0]=480; day.count[0]=5;
        day.duration=40; day.rest=10;
        day.start[1]=840; day.count[1]=3;
        day.count[2]=2; day.start[2]=1140;
        String[][] times=day.result(10);
        check(times.length==10 && times[0][0].equals("08:00") && times[4][1].equals("12:00"));
        check(times[5][0].equals("14:00") && times[7][1].equals("16:20"));
        check(times[8][0].equals("19:00") && times[9][1].equals("20:30"));
        Bundle saved=new Bundle();
        a.guide.save(saved);
        a.launch(saved,main());
        check(a.has("快速设置作息") && a.has("12:00") && a.has("20:30"));
        a.tap("保存作息");
        check(!a.guide.visible() && a.schedule.periods[4][1].equals("12:00"));
        day.count[2]=0;
        check(day.result(8).length==8);
        try {day.result(10); throw new AssertionError();}catch(IllegalArgumentException e){check(e.getMessage().contains("第 10 节"));}
        day.start[1]=715;
        try {day.result(7); throw new AssertionError();}catch(IllegalArgumentException e){check(e.getMessage().contains("太早"));}
        day.start[1]=840; day.count[2]=8;
        try {day.result(7); throw new AssertionError();}catch(IllegalArgumentException e){check(e.getMessage().contains("第二天"));}
        day.count[2]=15;
        try {day.result(7); throw new AssertionError();}catch(IllegalArgumentException e){check(e.getMessage().contains("20"));}
        day.rest=0; day.count[2]=0; day.count[1]=0;
        check(day.result(1)[1][0].equals("08:40"));
        check(BellTimes.extend(java.util.Arrays.copyOf(times,8),11).length==11);
        check(BellTimes.extend(times,8)==times);
    }

    static void repeat() {
        Schedule s=new Schedule();
        s.courses.clear();
        LocalDate day=LocalDate.of(2026,12,22);
        Lesson seed=new Lesson(101,day.toString(),3,4,"示例","A","",false,s.periods);
        List<Lesson> series=Repeat.build(s,seed,2,day.plusWeeks(6));
        check(series.size()==4 && series.get(3).id==104 && series.get(3).date.equals("2027-02-02"));
        check(Repeat.build(s,seed,1,day.plusWeeks(6)).size()==7 && s.courses.isEmpty());
        check(Repeat.build(s,seed,0,null).size()==1);
        s.courses.add(new Lesson(8,day.plusWeeks(4).toString(),4,5,"冲突","B","",false,s.periods));
        for(LocalDate until:new LocalDate[]{null,day,day.plusDays(8),day.plusWeeks(6),day.plusYears(2)}) {
            try { Repeat.build(s,seed,2,until); throw new AssertionError("invalid series accepted"); }
            catch(IllegalArgumentException expected) { check(s.courses.size()==1); }
        }
    }

    static void calendar() {
        Schedule s=new Schedule();
        long now=Lesson.at("2026-12-14","23:00");
        String export=new String(CalendarFile.reminders(s,now),java.nio.charset.StandardCharsets.UTF_8);
        check(export.split("BEGIN:VEVENT").length==48 && export.split("TRIGGER:-PT15M").length==48);
        check(export.contains("DTSTART:20261215T003000Z") && export.contains("DTEND:20261215T021000Z"));
        s.courses.clear();
        s.courses.add(new Lesson(501,"2026-12-16",2,3,"静音","B","",true,s.periods));
        check(CalendarFile.reminders(s,now)==null);
        s.lead=0;
        s.courses.add(new Lesson(502,"2026-12-16",4,5,"试验,甲;乙\nEND:VEVENT","教室长名称教学楼测试折行的例子小组课很长的地点与班级","私密备注",false,s.periods));
        export=new String(CalendarFile.reminders(s,now),java.nio.charset.StandardCharsets.UTF_8);
        check(!export.contains("私密备注") && !export.contains("静音") && export.contains("TRIGGER:PT0S"));
        check(export.replace("\r\n ","").contains("试验\\,甲\\;乙\\nEND:VEVENT"));
        for (String line:export.split("\r\n")) check(line.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=75);
        check(CalendarFile.reminders(s,Lesson.at("2026-12-16","11:15"))==null);
    }

    public static void main(String[] args) {
        System.now=Lesson.at("2026-12-14","23:00");
        firstUse();
        upgrade();
        phones();
        times();
        repeat();
        calendar();
        java.lang.System.out.println("PASS "+checks+" setup and guide checks");
    }
}
