"""Compile the alarm and onboarding sources against memory-backed Android test doubles.

Run with python run.py [path-to-jdk-bin]. Requires JDK 17. No emulator or downloads.
"""
from pathlib import Path
import json
import os
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
PROJECT = HERE.parent
APP = PROJECT / "app/src/cn/xiaomeng/bell"
JDK = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(os.environ["JAVA_HOME"]) / "bin"
sources = {}


def mock(fullname, body, imports=""):
    package, _, name = fullname.rpartition(".")
    sources[name] = f"package {package};\n{imports}\npublic class {name} {{\n{body}\n}}\n"


mock("android.net.Uri", """
public String path;
public static Uri parse(String path){Uri u=new Uri();u.path=path;return u;}""")
mock("android.media.AudioAttributes", """
public static final int USAGE_NOTIFICATION=5,CONTENT_TYPE_SONIFICATION=4;
public static class Builder {
    public Builder setUsage(int i){return this;}
    public Builder setContentType(int i){return this;}
    public AudioAttributes build(){return new AudioAttributes();}
}""")
mock("android.media.AudioManager", """
public static final int STREAM_NOTIFICATION=5,RINGER_MODE_SILENT=0,RINGER_MODE_VIBRATE=1;
public int volume=5,ringer=2;
public int getRingerMode(){return ringer;}
public int getStreamVolume(int s){return volume;}
public int getStreamMaxVolume(int s){return 10;}
public boolean isStreamMute(int s){return volume==0;}""")
mock("android.media.RingtoneManager", """
public static final int TYPE_NOTIFICATION=2;
public static boolean isDefault(android.net.Uri u){return "default".equals(u.path);}
public static android.net.Uri getActualDefaultRingtoneUri(android.content.Context c,int type){return android.net.Uri.parse("tone");}""")
mock("android.app.ActivityManager","public boolean restricted=false; public boolean isBackgroundRestricted(){return restricted;}")
mock("android.Manifest", 'public static class permission { public static String POST_NOTIFICATIONS = "notif"; }')
mock("android.content.pm.PackageManager", "public static final int PERMISSION_GRANTED = 0;")
mock("android.os.Build", 'public static String BRAND="generic",MANUFACTURER="generic"; public static class VERSION { public static int SDK_INT = 35; }')
mock("android.os.SystemClock", "public static long elapsedRealtime(){return cn.xiaomeng.bell.System.currentTimeMillis()-100000L;}")
mock("android.os.Bundle", """private final java.util.Map<String,Integer> items=new java.util.HashMap<>();
public int getInt(String key,int fallback){return items.getOrDefault(key,fallback);}
public void putInt(String key,int value){items.put(key,value);}""")
mock("android.os.Looper", "public static Looper getMainLooper(){return new Looper();}")
mock("android.os.Handler", """public Handler(Looper l){}
public void removeCallbacks(Runnable r){}
public void postDelayed(Runnable r,long ms){}""")
mock("android.view.Gravity", "public static int START=1,CENTER_VERTICAL=2,CENTER=3;")
mock("android.widget.TextView", """public String title; public Runnable click;
public TextView(String title,Runnable click){this.title=title;this.click=click;}
public void setGravity(int n){} public void setPadding(int a,int b,int c,int d){}
public void setBackground(Object o){} public void setTextSize(int n){} public void setSelected(boolean v){}
public void setContentDescription(String s){} public void setLineSpacing(int i,int j){} public void setMinHeight(int i){}""")
mock("android.widget.LinearLayout", """public static class LayoutParams{public LayoutParams(int w,int h){}}
public void setBackground(Object o){} public void addView(Object v,LayoutParams p){}""")
mock("android.widget.ImageView", """public ImageView(Object c){} public void setImageResource(int id){}
public void setBackground(Object o){}""")
mock("android.os.PowerManager", "public boolean awake = false; public boolean isInteractive(){return awake;}")
mock("android.app.KeyguardManager", "public boolean locked = true; public boolean isKeyguardLocked(){return locked;}")
mock("android.util.Log", "public static int w(String t, String m, Throwable e) {return 0;}")
mock("android.content.BroadcastReceiver", "public void onReceive(Context c, Intent i) {}")
mock("android.content.Context", """
public static final int MODE_PRIVATE = 0;
public boolean grant = true;
public String getPackageName(){return "cn.xiaomeng.bell";}
public final ActivityManager activity=new ActivityManager();
public final android.media.AudioManager audio=new android.media.AudioManager();
public final AlarmManager a = new AlarmManager();
public final NotificationManager n = new NotificationManager();
public final android.os.PowerManager power = new android.os.PowerManager();
public final KeyguardManager keyguard = new KeyguardManager();
public final Map<Integer,PendingIntent> broadcasts = new HashMap<>();
public final Map<Integer,PendingIntent> legacy = new HashMap<>();
public final Map<Integer,PendingIntent> activities = new HashMap<>();
public final Map<String,SharedPreferences> prefs = new HashMap<>();
public int checkSelfPermission(String p){ return grant ? 0 : -1; }
public <T> T getSystemService(Class<T> k) {
    if(k == ActivityManager.class) return k.cast(activity);
    if(k == android.media.AudioManager.class) return k.cast(audio);
    if(k == AlarmManager.class) return k.cast(a);
    if(k == NotificationManager.class) return k.cast(n);
    if(k == android.os.PowerManager.class) return k.cast(power);
    if(k == KeyguardManager.class) return k.cast(keyguard);
    throw new AssertionError("unexpected service: "+k);
}
public SharedPreferences getSharedPreferences(String name, int mode) {
    return prefs.computeIfAbsent(name, x -> new SharedPreferences());
}
""", "import java.util.*; import android.app.*;")
mock("android.content.SharedPreferences", """
final Map<String,Object> data = new HashMap<>();
public Map<String,?> getAll() { return new HashMap<>(data); }
public long getLong(String key, long fallback) { return (long)data.getOrDefault(key, fallback); }
public int getInt(String key, int fallback) { return (int)data.getOrDefault(key, fallback); }
public String getString(String key,String fallback){return (String)data.getOrDefault(key, fallback);}
public boolean getBoolean(String key,boolean fallback){return (boolean)data.getOrDefault(key,fallback);}
public boolean contains(String key){return data.containsKey(key);}
public Editor edit() { return new Editor(); }
public class Editor {
    Map<String, Object> staged = new HashMap<>();
    public Editor putLong(String key,long value) { staged.put(key,value); return this; }
    public Editor putInt(String key,int value) { staged.put(key,value); return this; }
    public Editor putString(String key,String value) { staged.put(key,value); return this; }
    public Editor putBoolean(String key,boolean value) { staged.put(key,value); return this; }
    public Editor remove(String key) { staged.put(key,null); return this; }
    public void apply() { staged.forEach((k,v) -> {if(v == null)data.remove(k);else data.put(k,v);}); }
    public boolean commit(){apply();return true;}
}
""", "import java.util.*;")
mock("android.content.Intent", """
public static final String ACTION_MAIN="main";
public boolean hasExtra(String key){return extras.containsKey(key);}
public boolean getBooleanExtra(String k,boolean fallback){return (boolean)extras.getOrDefault(k,fallback);}
public static final int FLAG_ACTIVITY_CLEAR_TOP=1, FLAG_ACTIVITY_SINGLE_TOP=2, FLAG_RECEIVER_FOREGROUND=4,
    FLAG_ACTIVITY_NEW_TASK=8;
public static final String ACTION_BOOT_COMPLETED="boot", ACTION_TIME_CHANGED="time",
    ACTION_MY_PACKAGE_REPLACED="update", ACTION_TIMEZONE_CHANGED="tz";
public String action;
public int flags;
public Class<?> target;
public final Map<String,Object> extras = new HashMap<>();
public Intent(Context c,Class<?> target){this.target=target;}
public Intent(String action){this.action=action;}
public String getAction(){return action;}
public Intent setAction(String s){action=s; return this;}
public Intent putExtra(String k,Object v){extras.put(k,v);return this;}
public int getIntExtra(String k,int value){return (int)extras.getOrDefault(k,value);}
public long getLongExtra(String k,long value){return (long)extras.getOrDefault(k,value);}
public String getStringExtra(String k){return (String)extras.get(k);}
public Intent addFlags(int flags){this.flags|=flags; return this;}
""", "import java.util.*;")
mock("android.app.PendingIntent", """
public static final int FLAG_IMMUTABLE=1,FLAG_ONE_SHOT=2,FLAG_NO_CREATE=4,FLAG_UPDATE_CURRENT=8,FLAG_CANCEL_CURRENT=16;
public final int id;
public final boolean oneShot;
private final Map<Integer,PendingIntent> registry;
public Intent intent;
public boolean cancelled;
public int updates;
public long lastUpdated;
private PendingIntent(Map<Integer,PendingIntent> registry,int i,Intent in,int flags) {
    this.registry=registry; id=i; intent=in; oneShot=(flags & FLAG_ONE_SHOT)!=0;
    lastUpdated=cn.xiaomeng.bell.System.currentTimeMillis();
}
private static PendingIntent find(Map<Integer,PendingIntent> registry,int id,Intent in,int flags){
    if ((flags & FLAG_IMMUTABLE)==0) throw new AssertionError("unsafe flags");
    PendingIntent pi=registry.get(id);
    if(pi!=null && (!Objects.equals(pi.intent.action,in.action) || pi.intent.target!=in.target)){
        if((flags & FLAG_NO_CREATE)!=0) return null;
        pi=null;
    }
    if(pi!=null && (flags & FLAG_CANCEL_CURRENT)!=0){pi.cancel();pi=null;}
    if(pi==null && (flags & FLAG_NO_CREATE)==0){
        pi=new PendingIntent(registry,id,in,flags);
        registry.put(id,pi);
    } else if(pi!=null && (flags & FLAG_UPDATE_CURRENT)!=0){
        pi.intent=in;
        pi.updates++;
        pi.lastUpdated=cn.xiaomeng.bell.System.currentTimeMillis();
    }
    return pi;
}
public static PendingIntent getBroadcast(Context c,int id,Intent in,int flags){
    return find((flags&FLAG_ONE_SHOT)!=0 ? c.legacy : c.broadcasts,id,in,flags);
}
public static PendingIntent getActivity(Context c,int id,Intent in,int flags) {
    return find(c.activities,id,in,flags);
}
public void cancel(){cancelled=true; registry.remove(id,this);}
""", "import android.content.*; import java.util.*;")
mock("android.app.AlarmManager", """
public static final int RTC_WAKEUP=0, ELAPSED_REALTIME_WAKEUP=2;
public static final String ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED="precise";
public static class AlarmClockInfo {
    final long due;
    public final PendingIntent show;
    public AlarmClockInfo(long t,PendingIntent show){this.due=t;this.show=show;}
    public long getTriggerTime(){return due;}
    public PendingIntent getShowIntent(){return show;}
}
public final Map<Integer, Long> jobs = new HashMap<>();
public final Map<Integer, Integer> types = new HashMap<>();
public final Map<Integer, PendingIntent> operations = new HashMap<>();
public final Map<Integer, AlarmClockInfo> clocks = new HashMap<>();
public final Set<PendingIntent> cancelled = new HashSet<>();
public boolean precise=true, revokeDuringSet=false, rejectAll=false;
public int calls=0, cancels=0;
public boolean canScheduleExactAlarms(){return precise;}
public void setExactAndAllowWhileIdle(int type,long due,PendingIntent p){
    if(revokeDuringSet || !precise) throw new SecurityException();
    register(p,type,due);
}
public void setAlarmClock(AlarmClockInfo info,PendingIntent p){
    if(revokeDuringSet || !precise) throw new SecurityException();
    register(p,RTC_WAKEUP,info.getTriggerTime());
    clocks.put(p.id,info);
}
public void setAndAllowWhileIdle(int type,long due,PendingIntent p){register(p,type,-due);}
private void register(PendingIntent p,int type,long t){
    if(rejectAll) throw new IllegalStateException();
    if(p.cancelled) throw new AssertionError("reuse of cancelled token");
    calls++;
    jobs.put(p.id,t);
    operations.put(p.id,p);
    types.put(p.id,type);
    clocks.remove(p.id);
}
public PendingIntent consume(int id){
    PendingIntent p=operations.remove(id);
    jobs.remove(id); clocks.remove(id); types.remove(id);
    if(p!=null && p.oneShot)p.cancel();
    return p;
}
public void cancel(PendingIntent p){
    cancels++;
    cancelled.add(p);
    if(operations.get(p.id)==p)consume(p.id);
}
""", "import java.util.*;")
mock("android.app.NotificationChannel", """
public final String name;
public int importance;
public android.net.Uri sound=android.net.Uri.parse("default");
public void setSound(android.net.Uri s,android.media.AudioAttributes a){sound=s;}
public android.net.Uri getSound(){return sound;}
public int getLockscreenVisibility(){return 0;}
public NotificationChannel(String id,String title,int i){importance=i; name=id;}
public int getImportance(){return importance;}
public void setDescription(String description){}
public void enableVibration(boolean v){}
""")
mock("android.app.NotificationManager", """
public static final int IMPORTANCE_NONE=0,IMPORTANCE_HIGH=4,IMPORTANCE_DEFAULT=3;
public static final int INTERRUPTION_FILTER_ALL=1,INTERRUPTION_FILTER_UNKNOWN=0;
public int filter=1;
public boolean areNotificationsPaused(){return false;}
public int getCurrentInterruptionFilter(){return filter;}
public boolean enabled=true, reject=false;
public int sent=0;
public NotificationChannel channel;
public Map<Integer,Notification> visible = new HashMap<>();
public void cancel(int id){visible.remove(id);}
public final Map<String,NotificationChannel> channels=new HashMap<>();
public NotificationChannel getNotificationChannel(String id){return channels.get(id);}
public void createNotificationChannel(NotificationChannel ch){channels.putIfAbsent(ch.name,ch);if(channel==null)channel=ch;}
public boolean areNotificationsEnabled(){return enabled;}
public void notify(int id,Notification n){
    if(reject) throw new SecurityException();
    visible.put(id,n);
    sent++;
}
""", "import java.util.*;")
mock("android.app.Notification", """
public static final String CATEGORY_REMINDER="reminder";
public static final int VISIBILITY_PRIVATE=0,VISIBILITY_PUBLIC=1,VISIBILITY_SECRET=-1;
public String title, line, detail,channel;
public int visibility;
public PendingIntent tap;
public long timeout;
public static class BigTextStyle {
    String text;
    public BigTextStyle bigText(String s){text=s;return this;}
    public BigTextStyle setBigContentTitle(String s){return this;}
}
public static class Builder {
    final Notification n = new Notification();
    public Builder(Context c,String ch){n.channel=ch;}
    public Builder setSmallIcon(int i){return this;}
    public Builder setCategory(String s){return this;}
    public Builder setVisibility(int i){n.visibility=i;return this;}
    public Builder setContentIntent(PendingIntent p){n.tap=p;return this;}
    public Builder setAutoCancel(boolean b){return this;}
    public Builder setOnlyAlertOnce(boolean b){return this;}
    public Builder setContentTitle(String s){n.title=s;return this;}
    public Builder setContentText(String s){n.line=s;return this;}
    public Builder setStyle(BigTextStyle style){n.detail=style.text;return this;}
    public Builder setTimeoutAfter(long t){n.timeout=t;return this;}
    public Notification build(){return n;}
}
""", "import android.content.*;")

# Production sources remain unchanged. A package-local clock makes boundary cases deterministic.
mock("cn.xiaomeng.bell.System", "static long now; public static long currentTimeMillis(){return now;}")
mock("cn.xiaomeng.bell.R", "static class drawable {static int ic_bell=1, logo=2;}")
mock("cn.xiaomeng.bell.BellWidget", "static int calls; static void refresh(android.content.Context c){calls++;}")
from datetime import date, timedelta
data = json.loads((PROJECT / "app/defaults.json").read_text(encoding="utf-8"))
data["periods"].extend([["18:20","19:05"],["19:10","19:55"],["20:00","20:45"]])
# Entirely synthetic schedules for deterministic replay. Never load private timetables.
for day in range(28):
    slots = [(1,2),(5,6)] if 1<=day<=20 else [(10,10)]
    for first,last in slots:
        data["courses"].append(dict(date=str(date(2026,12,14)+timedelta(days=day)),
            first=first,last=last,name="示例课",room="A-101",note="用例"))
periods = json.dumps(data["periods"]).replace("[", "{").replace("]", "}")
rows = []
for idx, row in enumerate(data["courses"], 1):
    args = [str(row.get("id", idx))] + [json.dumps(row[k], ensure_ascii=False)
                                        for k in ("date", "first", "last", "name", "room", "note")]
    rows.append(f'courses.add(new Lesson({", ".join(args)},false,periods));')
mock("cn.xiaomeng.bell.Schedule", """
static Schedule active;
static final java.time.ZoneId ZONE=java.time.ZoneId.of("Asia/Shanghai");
String term="sample";
java.time.LocalDate monday=java.time.LocalDate.of(2026,8,31);
int weekCount=19;
void applyTimes(String[][] times){periods=times;}
static Schedule load(android.content.Context c){return active;}
boolean enabled=true;
final List<Lesson> courses = new ArrayList<>();
""" + "int lead=" + str(data["lead"]) + ";\nString[][] periods=" + periods + ";\nSchedule(){\n" +
     "\n".join(rows) + "\n}", "import java.util.*;")
with tempfile.TemporaryDirectory(dir=HERE) as tmp:
    root = Path(tmp)
    for name, source in sources.items():
        (root / (name + ".java")).write_text(source, encoding="utf-8")
    files = list(root.glob("*.java")) + [HERE / "AlarmTests.java", HERE / "SetupTests.java"] + [
        APP / (item + ".java") for item in ["Alerts", "AlarmReceiver", "RestoreReceiver", "Lesson",
                                         "SetupProgress", "SetupGuide", "PhoneCheck", "BellTimes", "Repeat", "CalendarFile"]]
    env = os.environ.copy()
    env.pop("CLASSPATH", None)
    subprocess.run([JDK / ("javac.exe" if os.name=="nt" else "javac"), "--release", "8", "-encoding", "UTF-8", "-d", root, *files],
                   check=True, env=env)
    subprocess.run([JDK / ("java.exe" if os.name=="nt" else "java"), "-ea", "-cp", root, "cn.xiaomeng.bell.AlarmTests"],
                   check=True, env=env)
    subprocess.run([JDK / ("java.exe" if os.name=="nt" else "java"), "-ea", "-cp", root, "cn.xiaomeng.bell.SetupTests"],
                   check=True, env=env)

# Import parsing uses only synthetic workbooks and in-memory HTTPS responses.
with tempfile.TemporaryDirectory(dir=HERE) as tmp:
    files = [APP / (name + ".java") for name in ("SchoolReport","SchoolWeb","SchoolXls","Lesson")]
    cases = ["XlsTests","ReportTests","WebTests"]
    files.extend(HERE / (name + ".java") for name in cases)
    subprocess.run([JDK / ("javac.exe" if os.name=="nt" else "javac"), "--release", "8",
                    "-encoding","UTF-8","-d",tmp,*files],check=True,env=env)
    for name in cases:
        subprocess.run([JDK / ("java.exe" if os.name=="nt" else "java"), "-ea","-cp",tmp,
                        "cn.xiaomeng.bell."+name],check=True,env=env)
