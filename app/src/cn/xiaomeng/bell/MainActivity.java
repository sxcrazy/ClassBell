package cn.xiaomeng.bell;

import android.Manifest;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.CalendarContract;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Editor {
    private static final int SAVE_ICS=202;
    private LocalDate selected;
    private ScrollView scroll;
    private int planned;
    private boolean follow = true;
    final ImportFlow importer = new ImportFlow(this);
    private SetupGuide guide;
    private AlertDialog testDialog;
    private TextView testReport;
    private boolean reopenTest;
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable updateReport = new Runnable() {
        @Override public void run() {
            if (testDialog == null || !testDialog.isShowing() || testReport == null) return;
            String result = Alerts.testStatus(MainActivity.this,true);
            long sent = Alerts.testSent(MainActivity.this);
            if (sent>0 && System.currentTimeMillis()-sent<300_000L) {
                try {
                    boolean inTray = false;
                    for (StatusBarNotification n : getSystemService(NotificationManager.class).getActiveNotifications()) {
                        if (n.getId()==Alerts.LOCK_TEST && n.getPostTime()>=sent-2000L) {
                            inTray = true;
                            break;
                        }
                    }
                    result += inTray ? "\n通知栏中能查到这条测试通知" : "\n当前通知栏中未查到，可能已清除";
                } catch (RuntimeException ignored) { }
            }
            if (!result.contentEquals(testReport.getText())) testReport.setText(result);
            long due = Alerts.testDue(MainActivity.this);
            if (due>0 && due+300_000L>System.currentTimeMillis()) {
                clock.postDelayed(this,sent>0 ? 4000L : 1000L);
            }
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            clock.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            scroll.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
            scroll.setClipToPadding(true);
        }
        setContentView(scroll);
        Alerts.ensureChannel(this);
        guide=new SetupGuide(this);
        guide.restore(state,getIntent());
        receiveDate(state == null ? getIntent().getStringExtra("date") : state.getString("selected"));
        if (state!=null) reopenTest=state.getBoolean("testing",false);
    }

    private void receiveDate(String date) {
        if (date == null || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return;
        try {
            selected = LocalDate.parse(date);
            follow = false;
        } catch (DateTimeException ignored) { }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getBooleanExtra("lockTest",false)) {
            guide.showTestResult();
            reopenTest=false;
            if (testDialog!=null) testDialog.dismiss();
        } else if (intent.hasExtra("date")) {
            guide.hide();
            reopenTest=false;
            if (testDialog!=null) testDialog.dismiss();
            receiveDate(intent.getStringExtra("date"));
        }
        scroll.scrollTo(0,0);
        reload();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        guide.save(state);
        if (!follow && selected != null) state.putString("selected",selected.toString());
        state.putBoolean("testing",reopenTest || (testDialog!=null && testDialog.isShowing()));
    }

    @Override public void onBackPressed() {
        if (!guide.back()) super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        reload();
        if (reopenTest) { reopenTest=false; lockTest(); }
        else refreshReport();
        clock.removeCallbacks(tick);
        clock.postDelayed(tick, 60_000 - System.currentTimeMillis() % 60_000);
    }

    @Override protected void onPause() {
        guide.pause();
        clock.removeCallbacks(tick);
        clock.removeCallbacks(updateReport);
        super.onPause();
    }

    @Override protected void onDestroy() {
        guide.hide();
        importer.close();
        if (testDialog!=null) testDialog.dismiss();
        clock.removeCallbacks(updateReport);
        super.onDestroy();
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if (requestCode==SAVE_ICS && resultCode==RESULT_OK && data!=null) {
            writeCalendar(data.getData());
            return;
        }
        if (requestCode==ImportFlow.CHOOSE && resultCode==RESULT_OK && data!=null)
            importer.loadFile(data.getData());
    }

    void imported() {
        follow=true;
        scroll.scrollTo(0,0);
        reload(true);
        if (schedule.courses.isEmpty()) toast("已恢复原课表");
        else if (guide.visible()) toast("已载入 "+schedule.courses.size()+" 堂课，请核对时间");
        else if (!schedule.enabled) toast("课表已更新，课前提醒仍暂停");
        else if (!Alerts.allowed(this)) toast("课表已更新，点首页「开启通知」启用提醒");
        else toast("课表已更新，已安排 "+planned+" 次提醒");
    }

    @Override void commit(LocalDate goTo) {
        schedule.save(this);
        if (goTo != null) { selected = goTo; follow = false; }
        reload(goTo!=null);
    }

    void reload() { reload(false); }

    private void reload(boolean changedCourses) {
        schedule = Schedule.load(this);
        guide.onScheduleLoaded();
        planned = Alerts.sync(this);
        BellWidget.refresh(this);
        if (changedCourses && guide.visible()) {
            guide.afterCourseChange();
            scroll.scrollTo(0,0);
        }
        render();
    }

    private void select(LocalDate day) {
        selected = day;
        follow = false;
        render();
    }

    void refreshPage() {
        scroll.scrollTo(0,0);
        render();
    }

    void render() {
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now(Schedule.ZONE);
        Lesson next = schedule.next(now);
        if (follow || selected == null) selected = next == null ? today : LocalDate.parse(next.date);
        LinearLayout body = pad(box(false),18,16);
        if (guide.visible()) {
            guide.draw(body,planned);
            showBody(body);
            return;
        }
        LinearLayout toolbar = add(body,box(true),0);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setBackground(rounded(PINE,13));
        toolbar.addView(logo,new LinearLayout.LayoutParams(dp(39),dp(39)));
        flex(toolbar,label("  课铃",21,INK,true));
        android.content.res.Configuration config=getResources().getConfiguration();
        boolean stacked=config.screenWidthDp<340 || config.fontScale>1.2f;
        boolean narrow=config.screenWidthDp<395 || stacked;
        LinearLayout commands=stacked?add(body,box(true),10):toolbar;
        TextView[] buttons={
            button(narrow?"导入":"导入课表",MINT,FOREST,importer::open),
            button(narrow?"自检":"提醒自检",PAPER,FOREST,guide::diagnostics),
            button(narrow?"设置":"提醒设置",WHITE,FOREST,this::settings)
        };
        for (TextView b:buttons) {
            if (stacked) flex(commands,b);
            else add(commands,b,0);
        }
        hero(body,next,now);
        if (!schedule.courses.isEmpty()) notice(body);
        guide.suggestion(body,planned);
        week(body,today);
        LinearLayout heading = add(body,box(true),17);
        List<Lesson> lessons = schedule.on(selected);
        flex(heading,label(dayName(selected),17,INK,true));
        add(heading,button("＋ 添加",MINT,FOREST,()->edit(null,selected)),0);
        if (lessons.isEmpty()) {
            boolean known = !selected.isBefore(schedule.monday) && selected.isBefore(schedule.monday.plusWeeks(schedule.weekCount));
            TextView empty = add(body,label(known ? "这一天没有排课" : "这一天还没有录入课程",15,SUB,false),10);
            empty.setBackground(rounded(WHITE,17));
            empty.setGravity(Gravity.CENTER);
            empty.setMinHeight(dp(80));
        }
        for (Lesson lesson : lessons) lessonRow(body,lesson,now);
        int missing = 0;
        for (Lesson c : schedule.courses) if (c.room.contains("待确认")) missing++;
        if (missing > 0) {
            add(body,button("有 " + missing + " 堂课的地点待确认   ›",WARM,BROWN,this::pending),18);
        }
        String term = schedule.term.isEmpty() ? "本机课表" : schedule.term+" 学期";
        TextView info = add(body,label(term+"  ·  北京时间\n"
                + (schedule.weekCount>0 ? "第 1 周周一 "+schedule.monday+"  ·  调课后可重新导入":"可导入个人课表，也可手动添加课程"),12,SUB,false),20);
        info.setGravity(Gravity.CENTER);
        info.setLineSpacing(dp(4),1);
        showBody(body);
    }

    private void showBody(LinearLayout body) {
        scroll.removeAllViews();
        scroll.addView(body,new ScrollView.LayoutParams(MATCH,WRAP));
    }

    private void hero(LinearLayout body, Lesson next, long now) {
        LinearLayout card = add(body,pad(new Cover(),20,20),17);
        card.setOrientation(LinearLayout.VERTICAL);
        if (next == null) {
            boolean blank=schedule.courses.isEmpty();
            tap(card,PINE,23,importer::open);
            add(card,label(blank?"导入我的课表":"暂无后续课程",23,WHITE,true),0);
            add(card,label("学习通 → 我的课表 → 右上角下载 → 复制链接",15,LIGHT,false),12);
            add(card,button("粘贴链接或选 Excel   ›",GOLD,INK,importer::open),16);
            return;
        }
        LocalDate day = LocalDate.parse(next.date);
        tap(card,PINE,23,()->select(day));
        LinearLayout top = add(card,box(true),0);
        TextView stamp = add(top,label(now >= next.start ? "上课中" : "下一堂",13,PINE,true),0);
        stamp.setBackground(rounded(MINT,8));
        stamp.setPadding(dp(9),dp(4),dp(9),dp(4));
        flex(top,label("   " + dayName(day),14,LIGHT,true));
        add(card,label(next.name,22,WHITE,true),15);
        add(card,label(next.room,30,GOLD,true),4);
        add(card,label(next.timeLabel()+"   ·   "+next.periodLabel()+(next.muted?"   ·   本次静音":""),15,LIGHT,false),12);
    }

    // 右上角的小铃铛只作背景装饰，始终画在文字下方。
    private final class Cover extends LinearLayout {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Cover() { super(MainActivity.this); setWillNotDraw(false); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int x = getWidth()-dp(35), y=dp(33);
            paint.setColor(0x2246e9ae);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.4f));
            canvas.drawCircle(x,y,dp(44),paint);
            canvas.drawCircle(x,y,dp(60),paint);
            canvas.drawCircle(x,y,dp(76),paint);
            android.graphics.drawable.Drawable mark = getDrawable(R.drawable.logo);
            mark.setAlpha(82);
            mark.setBounds(x-dp(36), y-dp(36), x+dp(36), y+dp(36));
            mark.draw(canvas);
        }
    }

    private void notice(LinearLayout body) {
        String message;
        int bg = WARM, fg = BROWN;
        Runnable action = this::settings;
        if (!schedule.enabled) message = "课前提醒已暂停   ·   点此设置";
        else if (!Alerts.allowed(this)) {
            message = "开启通知，提醒上课时间和教室   ›";
            action = this::notifications;
        } else if (!Alerts.exact(this)) {
            message = "提醒可能延迟   ·   允许准时提醒   ›";
            action = this::alarmAccess;
        } else {
            long now = System.currentTimeMillis();
            Lesson due = SetupProgress.upcoming(schedule,now);
            if (due != null && planned == 0) message = "未能安排提醒   ·   检查设置   ›";
            else {
                bg = MINT;
                fg = FOREST;
                if (due == null) message = "暂无待发送的课前提醒";
                else {
                    ZonedDateTime when = Instant.ofEpochMilli(due.start-schedule.lead*60_000L).atZone(Schedule.ZONE);
                    message = "下次提醒   " + when.format(DateTimeFormatter.ofPattern("M月d日 HH:mm",Locale.CHINA))
                        + "   ·   " + leadText();
                }
            }
        }
        add(body,button(message,bg,fg,action),9);
    }

    private void week(LinearLayout body, LocalDate today) {
        LocalDate monday = selected.minusDays(selected.getDayOfWeek().getValue()-1);
        long i = ChronoUnit.WEEKS.between(schedule.monday,monday);
        LinearLayout month = add(body,box(true),17);
        String text = (i>=0 && i<schedule.weekCount) ? "第 "+(1+i)+" 周" : selected.getYear()+" 年";
        flex(month,label(text+"   /   "+selected.getMonthValue()+" 月",17,INK,true));
        add(month,button("今天",PAPER,FOREST,()->select(today)),0);
        TextView back = add(month,button("‹",WHITE,INK,()->select(selected.minusDays(7))),0);
        back.setTextSize(20);
        back.setContentDescription("上一周");
        TextView forward = add(month,button("›",WHITE,INK,()->select(selected.plusDays(7))),0);
        forward.setTextSize(20);
        forward.setContentDescription("下一周");
        LinearLayout strip = add(body,pad(box(true),4,5),8);
        strip.setBackground(rounded(WHITE,19));
        for (int j=0;j<7;j++) {
            LocalDate d = monday.plusDays(j);
            boolean active = d.equals(selected);
            boolean has = !schedule.on(d).isEmpty();
            LinearLayout cell = flex(strip,tap(pad(box(false),1,8),active?PINE:WHITE,15,()->select(d)));
            cell.setContentDescription(d.format(DAY)+(has?"，有课":"，无排课"));
            String title = d.equals(today) ? "今" : "一二三四五六日".substring(j,j+1);
            add(cell,label(title,12,active?LIGHT:SUB,false),0).setGravity(Gravity.CENTER);
            add(cell,label(String.valueOf(d.getDayOfMonth()),17,active?WHITE:INK,true),4).setGravity(Gravity.CENTER);
            View dot = new View(this);
            dot.setBackground(rounded(has?(active?GOLD:FOREST):Color.TRANSPARENT,3));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(5),dp(5));
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            lp.topMargin = dp(5);
            cell.addView(dot,lp);
        }
    }

    private void lessonRow(LinearLayout body,Lesson c,long now) {
        LinearLayout card = add(body,tap(pad(box(true),14,15),WHITE,17,()->edit(c,selected)),10);
        LinearLayout time = box(false);
        card.addView(time,new LinearLayout.LayoutParams(dp(67),WRAP));
        add(time,label(c.from,17,INK,true),0);
        add(time,label(c.until,14,SUB,false),4);
        View rule = new View(this);
        rule.setBackground(rounded(c.room.contains("待确认") ? GOLD : c.first < 5 ? 0xff56b79f : 0xff95acde,3));
        card.addView(rule,new LinearLayout.LayoutParams(dp(4),dp(47)));
        LinearLayout detail = flex(card,pad(box(false),12,0));
        add(detail,label(c.name,16,INK,true),0);
        add(detail,label(c.room,16,c.room.contains("待确认")?BROWN:FOREST,true),4);
        String status = now>=c.end ? "已结束" : now>=c.start ? "上课中" : c.muted ? "本次静音" : "";
        add(detail,label(c.periodLabel()+(status.isEmpty()?"":"   ·   "+status),12,SUB,false),6);
        if (!c.note.isEmpty()) add(detail,label(c.note,13,BROWN,false),6);
        add(card,label("›",22,SUB,false),0);
    }

    String leadText() { return schedule.lead == 0 ? "上课时" : "提前 "+schedule.lead+" 分钟"; }

    void chooseLead(boolean returnToSettings) {
        String[] options = {"上课时","提前 5 分钟","提前 10 分钟","提前 15 分钟","提前 20 分钟","提前 30 分钟","提前 45 分钟","提前 60 分钟"};
        int[] minutes = {0,5,10,15,20,30,45,60};
        int current = -1;
        for (int i=0;i<minutes.length;i++) if (minutes[i]==schedule.lead) current=i;
        new AlertDialog.Builder(this).setTitle("提前多久提醒？")
                .setSingleChoiceItems(options,current,(d,i)->{
                    schedule.lead=minutes[i];
                    commit(null);
                    d.dismiss();
                    if (returnToSettings) settings();
                }).setNegativeButton("返回",(d,i)->{ if (returnToSettings) settings(); }).show();
    }

    void showHelp() {
        LinearLayout body=box(false);
        String[][] items={
            {"第一次用，从哪开始？","回到教程，按「课表 → 作息 → 提醒」依次设置。想先看课表就点「稍后设置」。以后可以从首页的「设置」重看。"},
            {"怎么调作息？","点「设置 → 快速设置作息与逐节微调」，改每节时长、课间、各时段的开始时间和节数。晚自习可以单独加。大课间或某一节不同，最后点「查看每一节并微调」。"},
            {"怎么手动排课？","先核对或增加节次。点「＋ 添加」，日期选第一次上课的那天。每周上课选每周重复，单双周选每两周重复，再选截止日期。保存后可逐堂修改，放假时可删除当天的课。"},
            {"链接过期，或者导入失败？","在学习通打开「我的课表」，点右上角「下载」再复制链接。也可以在浏览器里点绿色 Excel 图标，选择原始 .xls 文件。不要把个人网址或表格转发给别人。"},
            {"周次对不上，或者学校调课了？","课铃不会自动同步调课。重新导入时，在预览中点「第 1 周周一」修正日期。确认替换会覆盖手动修改，如需恢复，点「导入 → 撤销上次导入」。"},
            {"如何改教室或暂停一堂课？","在首页选日期，点课程卡片改地点或勾选「这堂课不提醒」，再点保存。漏了课可以点「＋ 添加」。"},
            {"为什么安排了 0 次提醒？","先看「提醒」页的开关和权限。已过提醒时间、单独静音的课不会补发。连堂课只在第一节开始前提醒一次。"},
            {"亮屏有通知，锁屏却没有？","点首页「自检」做 30 秒测试。若没有触发，试试系统闹钟模式并检查后台自启动。若已提交，检查锁屏通知、勿扰模式和通知亮屏。"},
            {"想在桌面看下一堂课？","首页点「设置 → 添加桌面小组件」。也可以长按桌面空白处，从安卓小组件里添加「课铃」。"}
        };
        for (String[] item:items) {
            add(body,label(item[0],16,FOREST,true),12);
            add(body,label(item[1],14,INK,false),6).setLineSpacing(dp(4),1);
        }
        panel("使用说明",body).setPositiveButton("返回教程",null).show();
    }

    private void settings() {
        LinearLayout body = box(false);
        CheckBox enabled = add(body,new CheckBox(this),0);
        enabled.setText("开启课前提醒");
        enabled.setTextSize(16);
        enabled.setChecked(schedule.enabled);
        TextView count = add(body,label("",13,SUB,false),3);
        count.setText("已安排 "+planned+" 次提醒，连堂课只在开始前提醒一次。");
        enabled.setOnCheckedChangeListener((v,on)->{
            schedule.enabled = on;
            commit(null);
            count.setText("已安排 "+planned+" 次提醒");
        });
        AlertDialog dialog = panel("提醒设置",body).setPositiveButton("完成",null).create();
        add(body,button("新手教程与使用说明   ›",PINE,WHITE,()->{
            dialog.dismiss();
            guide.open(SetupProgress.COURSES);
        }),12);
        add(body,button("提醒时间    "+leadText()+"   ›",MINT,FOREST,()->{
            dialog.dismiss();
            chooseLead(true);
        }),14);
        boolean allowed = Alerts.allowed(this), exact = Alerts.exact(this);
        add(body,button(allowed?"通知已允许   ·   管理通知":"允许通知   ›",allowed?PAPER:WARM,
                allowed?FOREST:BROWN,()->{ dialog.dismiss(); notifications(); }),9);
        if (Build.VERSION.SDK_INT>=31) {
            add(body,button(exact?"准时提醒已允许":"允许准时提醒   ›",exact?PAPER:WARM,exact?FOREST:BROWN,()->{
                dialog.dismiss(); alarmAccess();
            }),9);
        }
        add(body,button("铃声和锁屏自检  ·  "+(Alerts.clockMode(this)?"系统闹钟模式":"普通提醒"),PINE,WHITE,
                ()->{dialog.dismiss();guide.diagnostics();}),10);
        add(body,button("导出后续课程到日历（.ics）",PAPER,FOREST,()->{dialog.dismiss();exportCalendar();}),10);
        add(body,button("添加桌面小组件   ›",PAPER,FOREST,()->{dialog.dismiss();pin();}),10);
        add(body,button("快速设置作息与逐节微调   ›",PAPER,FOREST,()->{dialog.dismiss();guide.timeSettings();}),10);
        add(body,label("点首页「自检」可以试听铃声、排查锁屏提醒。只会在你点击测试时发送测试通知。",13,SUB,false),15);
        add(body,label("作息可以按上午、下午和晚上生成，特殊节次可以单独调整。学校调课后请重新导入或手动修改。",13,SUB,false),10);
        dialog.show();
    }

    private void refreshReport() {
        clock.removeCallbacks(updateReport);
        updateReport.run();
    }

    void startTest() {
        if (!Alerts.allowed(this)) { toast("允许通知后，请再点一次测试"); notifications(); return; }
        if (!Alerts.exact(this)) { toast("授权后，请再点一次测试"); alarmAccess(); return; }
        if (Alerts.testLater(this)) toast("现在锁屏，等 40 秒再查看");
        else toast("没能安排测试，请看测试记录");
        refreshReport();
        if (guide.visible()) refreshPage();
    }

    void lockTest() {
        if (testDialog!=null && testDialog.isShowing()) { refreshReport(); return; }
        LinearLayout body = box(false);
        AlertDialog dialog = panel("锁屏测试",body).setPositiveButton("完成",null).create();
        testDialog = dialog;
        CheckBox clockSwitch = add(body,new CheckBox(this),0);
        clockSwitch.setText("系统闹钟模式");
        clockSwitch.setTextSize(17);
        clockSwitch.setChecked(Alerts.clockMode(this));
        add(body,label("开启后，课前提醒和测试都按系统闹钟定时。手机可能显示下一次闹钟，声音仍由课铃的通知设置控制。",13,SUB,false),2);
        clockSwitch.setOnCheckedChangeListener((v,enabled)->{
            Alerts.setClockMode(this,enabled);
            reload();
            if (enabled && !Alerts.exact(this)) {
                toast("请允许准时提醒，再点 30 秒后测试");
                alarmAccess();
            } else toast((enabled?"系统闹钟模式":"普通提醒")+"，已安排 "+planned+" 次课程提醒");
        });
        CheckBox details = add(body,new CheckBox(this),5);
        details.setText("允许锁屏显示课程和教室");
        details.setChecked(Alerts.showDetails(this));
        details.setOnCheckedChangeListener((v,enabled)->Alerts.setShowDetails(this,enabled));
        add(body,button("30 秒后测试",PINE,WHITE,this::startTest),8);
        testReport = add(body,label("",14,INK,false),10);
        testReport.setBackground(rounded(MINT,14));
        testReport.setPadding(dp(13),dp(12),dp(13),dp(12));
        testReport.setLineSpacing(dp(4),1);
        add(body,label("只点一次，等 40 秒再手动点亮屏幕。解锁后回这里查看记录，立即发送不会覆盖测试结果。",13,SUB,false),9);
        add(body,button("立即发送",PAPER,FOREST,()->{
            if (Alerts.test(this,schedule.next(System.currentTimeMillis()))) toast("已提交，请查看通知栏");
            else notifications();
        }),10);
        add(body,button("打开课铃的系统设置   ›",PAPER,FOREST,this::appInfo),8);
        add(body,label("若迟迟未触发，可检查课铃的后台自启动和省电策略。若已提交但屏幕没亮，可在手机设置里搜索「通知亮屏」。",13,SUB,false),10);
        add(body,button("把下一堂课添加到手机日历   ›",PAPER,FOREST,this::calendarBackup),10);
        dialog.setOnDismissListener(d->{
            if (testDialog == dialog) {
                clock.removeCallbacks(updateReport);
                testDialog=null;
                testReport=null;
                if (guide.visible() && !isFinishing() && !isDestroyed()) render();
            }
        });
        dialog.show();
        refreshReport();
    }

    void exportCalendar() {
        if (SetupProgress.upcoming(schedule,System.currentTimeMillis())==null) {
            toast("没有可导出的后续提醒，请检查日期和静音设置");
            return;
        }
        new AlertDialog.Builder(this).setTitle("导出后续课程到日历？")
            .setMessage("文件含课程、时间和教室，不含单堂静音或已过提醒时间的课。即使课铃暂停，也会按提前量写入日历提醒。请保存在自己的设备上。导入云日历可能同步到账号，也可能与课铃重复提醒。")
            .setNegativeButton("取消",null).setPositiveButton("选择保存位置",(d,i)->{
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("text/calendar")
                        .putExtra(Intent.EXTRA_TITLE,"课铃-"+LocalDate.now(Schedule.ZONE)+".ics"),SAVE_ICS);
                } catch (RuntimeException e) { toast("手机没有可用的文件保存器"); }
            }).show();
    }

    private void writeCalendar(Uri dest) {
        if (dest==null || !"content".equals(dest.getScheme())) {toast("无法写入这个位置");return;}
        Schedule snapshot=Schedule.load(this);
        new Thread(()->{
            boolean success=false;
            try {
                byte[] bytes=CalendarFile.reminders(snapshot,System.currentTimeMillis());
                if (bytes!=null) {
                    try (java.io.OutputStream out=getContentResolver().openOutputStream(dest,"wt")) {
                        if (out==null) throw new java.io.IOException();
                        out.write(bytes);
                    }
                    success=true;
                }
            } catch (java.io.IOException | RuntimeException ignored) { }
            final boolean ok=success;
            runOnUiThread(()->{
                if (isFinishing() || isDestroyed()) return;
                if (!ok) { toast("未导出，请检查课程和保存位置");return; }
                new AlertDialog.Builder(this).setTitle("已保存 .ics 文件")
                        .setMessage("用支持导入的日历打开文件，确认导入后，检查一堂课的提醒时间。部分日历会忽略提醒。调课后需手动更新。")
                        .setPositiveButton("知道了",null).show();
            });
        },"CalendarExport").start();
    }

    private void calendarBackup() {
        for (Lesson c : schedule.courses) {
            if (c.start <= System.currentTimeMillis() || c.muted) continue;
            Intent event = new Intent(Intent.ACTION_INSERT,CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,c.start)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME,c.end)
                    .putExtra(CalendarContract.Events.TITLE,c.room+" · "+c.name)
                    .putExtra(CalendarContract.Events.EVENT_LOCATION,c.room)
                    .putExtra(CalendarContract.Events.DESCRIPTION,c.timeLabel()+"  "+c.periodLabel()+"\n"+c.note);
            try {
                startActivity(event);
                toast("请在日历里选择提醒时间并保存");
            } catch (RuntimeException unavailable) {
                toast("没有找到可添加日程的日历应用");
            }
            return;
        }
        toast("没有待提醒的课程");
    }

    void pin() {
        android.appwidget.AppWidgetManager manager = android.appwidget.AppWidgetManager.getInstance(this);
        try {
            if (manager.isRequestPinAppWidgetSupported() &&
                manager.requestPinAppWidget(new android.content.ComponentName(this,BellWidget.class),null,null)) return;
        } catch (RuntimeException ignored) { }
        new AlertDialog.Builder(this).setTitle("添加到桌面").setMessage("长按手机桌面空白处，进入添加小组件，在安卓小组件中选择「课铃」。")
            .setPositiveButton("知道了",null).show();
    }

    void channelSettings() {
        Alerts.ensureChannel(this);
        openSettings(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID,Alerts.channel(this)));
    }

    void deviceSound() { openSettings(new Intent(Settings.ACTION_SOUND_SETTINGS)); }
    void appInfo() {
        openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
    }

    void audition() {
        if (Alerts.test(this,null)) toast("已发送一条试听通知，请听手机有没有响");
        else notifications();
    }

    void changeSound() {
        boolean useChime=!Alerts.chime(this);
        Alerts.chooseChime(this,useChime);
        if (Alerts.chime(this)!=useChime) {
            toast("手机未接受内置双音，请在通知类别里选一段铃声");
            reload();
            channelSettings();
            return;
        }
        reload();
        refreshPage();
        if (!Alerts.allowed(this)) {
            toast("当前类别不允许通知，请在系统中开启");
            notifications();
        } else audition();
    }

    void clockAndRetry() {
        if (!Alerts.allowed(this)) { notifications(); return; }
        if (!Alerts.exact(this)) { alarmAccess(); return; }
        Alerts.setClockMode(this,true);
        reload();
        startTest();
    }

    void notifications() {
        if (Build.VERSION.SDK_INT>=33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
            (!getPreferences(0).getBoolean("asked",false) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            getPreferences(0).edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},12);
            return;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        boolean channelBlocked = nm.areNotificationsEnabled() &&
                nm.getNotificationChannel(Alerts.channel(this))!=null &&
                nm.getNotificationChannel(Alerts.channel(this)).getImportance()==NotificationManager.IMPORTANCE_NONE;
        Intent intent = new Intent(channelBlocked?Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS:Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID,Alerts.channel(this));
        openSettings(intent);
    }

    void alarmAccess() {
        if (Build.VERSION.SDK_INT<31) return;
        openSettings(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:"+getPackageName())));
    }

    private void openSettings(Intent intent) {
        try { startActivity(intent); }
        catch (RuntimeException error) {
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))); }
            catch (RuntimeException unavailable) { toast("请在系统设置里搜索「课铃」"); }
        }
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {
        super.onRequestPermissionsResult(code,permissions,grants);
        if (code==12) reload();
    }
}
