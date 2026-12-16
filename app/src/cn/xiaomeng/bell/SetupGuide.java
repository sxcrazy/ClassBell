package cn.xiaomeng.bell;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static cn.xiaomeng.bell.Screen.*;
import static cn.xiaomeng.bell.SetupProgress.*;

/** 与首页共用课表、导入和权限入口，每次返回应用时重新读取实际状态。 */
final class SetupGuide {
    private static final String[] TABS={"课表","作息","提醒"};
    private static final String[] HEADINGS={"导入自己的课表","核对上课时间","开启课前提醒"};
    private static final DateTimeFormatter DATE_TIME=DateTimeFormatter.ofPattern("M月d日 HH:mm",Locale.CHINA)
            .withZone(Schedule.ZONE);
    private final MainActivity a;
    private final SetupProgress progress;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Runnable checkTest;
    private int page=-1, trouble=0;
    private boolean launching, standalone;
    private BellTimes rule;
    private int[] restored;
    void timeSettings() { open(TIMES,true); }

    SetupGuide(MainActivity host) {
        a=host;
        progress=new SetupProgress(host);
        checkTest=()->{ if (page==LOCK && !a.isFinishing() && !a.isDestroyed()) a.render(); };
    }

    void restore(Bundle state,Intent intent) {
        if (state!=null) {
            page=state.getInt("setupPage",-1);
            trouble=state.getInt("trouble",0);
            standalone=state.getInt("standalone",0)==1 || page==LOCK;
            if (page==TIMES && state.getInt("editing",0)==1) {
                restored=new int[8];
                for(int i=0;i<8;i++) restored[i]=state.getInt("rule"+i,0);
            }
        }
        else if (intent.getBooleanExtra("lockTest",false)) showTestResult();
        else launching=Intent.ACTION_MAIN.equals(intent.getAction()) && !intent.hasExtra("date");
    }

    void onScheduleLoaded() {
        if (progress.enter(launching,!a.schedule.courses.isEmpty())) page=COURSES;
        launching=false;
    }

    void save(Bundle state) {
        state.putInt("setupPage",page);
        state.putInt("trouble",trouble);
        state.putInt("standalone",standalone?1:0);
        if (page==TIMES && rule!=null && rule.changed) {
            int[] values=rule.snapshot();
            state.putInt("editing",1);
            for(int i=0;i<values.length;i++) state.putInt("rule"+i,values[i]);
        }
    }
    void showTestResult() { launching=false; standalone=true; trouble=0; page=LOCK; }
    void afterCourseChange() { rule=null; page=a.schedule.courses.isEmpty()?COURSES:TIMES; }
    void pause() { timer.removeCallbacks(checkTest); }
    void hide() { rule=null; standalone=false; launching=false; page=-1; pause(); }
    boolean visible() { return page>=COURSES && page<=LOCK; }

    void diagnostics() {
        open(LOCK,true);
    }

    void open(int step) { open(step,step==LOCK); }
    private void open(int step,boolean solo) {
        standalone=solo;
        if (page!=step) rule=null;
        trouble=0;
        page=step;
        a.refreshPage();
    }

    private void exit() {
        hide();
        a.refreshPage();
    }

    boolean back() {
        if (!visible()) return false;
        if (trouble!=0) { trouble=0; a.refreshPage(); }
        else if (standalone) exit();
        else if (page>COURSES) open(page-1);
        else exit();
        return true;
    }

    void suggestion(LinearLayout body,int planned) {
        if (!progress.suggest()) return;
        int next=progress.nextStep(a.schedule,planned);
        if (next==DONE) return;
        LinearLayout row=a.add(body,a.pad(a.box(true),3,3),10);
        row.setBackground(a.rounded(WHITE,16));
        TextView link=a.flex(row,a.button("新手教程   ·   "+HEADINGS[next]+"   ›",WHITE,FOREST,()->open(next)));
        link.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        TextView dismiss=a.add(row,a.button("×",WHITE,SUB,()->{
            progress.dismiss();
            a.render();
            a.toast("以后可从「设置」打开新手教程");
        }),0);
        dismiss.setTextSize(20);
        dismiss.setContentDescription("关闭首页教程提示");
    }

    private TextView text(LinearLayout parent,String message,int size,int color,boolean bold,int gap) {
        TextView label=a.add(parent,a.label(message,size,color,bold),gap);
        label.setLineSpacing(a.dp(4),1);
        return label;
    }

    private LinearLayout card(LinearLayout body) {
        LinearLayout card=a.add(body,a.pad(a.box(false),16,15),12);
        card.setBackground(a.rounded(WHITE,18));
        return card;
    }

    private void action(LinearLayout parent,String title,Runnable tapped) {
        TextView button=a.add(parent,a.button(title,PINE,WHITE,tapped),14);
        button.setMinHeight(a.dp(50));
        button.setTextSize(16);
    }

    private void link(LinearLayout parent,String title,Runnable tapped) {
        a.add(parent,a.button(title,MINT,FOREST,tapped),9);
    }

    void draw(LinearLayout body,int planned) {
        pause();
        int next=progress.nextStep(a.schedule,planned);

        LinearLayout title=a.add(body,a.box(true),0);
        ImageView logo=new ImageView(a);
        logo.setImageResource(R.drawable.logo);
        logo.setBackground(a.rounded(PINE,12));
        title.addView(logo,new LinearLayout.LayoutParams(a.dp(36),a.dp(36)));
        a.flex(title,a.label(standalone?"  课铃":"  新手教程",17,INK,true));
        a.add(title,a.button("使用说明",WHITE,FOREST,a::showHelp),0);
        a.add(title,a.button(standalone?"回课表":"稍后设置",PAPER,FOREST,this::exit),0);

        if (standalone) {
            if (page==TIMES) {
                text(body,"快速设置作息",23,PINE,true,15);
                times(body);
                return;
            }
            text(body,"铃声和锁屏自检",23,PINE,true,15);
            lock(body,planned,next);
            return;
        }
        LinearLayout header=a.add(body,a.pad(a.box(false),17,16),12);
        header.setBackground(a.rounded(PINE,21));
        text(header,"第 "+(page+1)+" 步  /  共 3 步",13,GOLD,true,0);
        text(header,HEADINGS[page],23,WHITE,true,6);
        LinearLayout tabs=a.add(header,a.box(true),13);
        for(int i=0;i<TABS.length;i++) {
            final int dest=i;
            TextView tab=a.flex(tabs,a.button(TABS[i],page==i?MINT:PINE,page==i?PINE:LIGHT,()->{
                if (page==TIMES && dest!=TIMES && rule!=null && rule.changed) {
                    a.toast("作息还没保存，请先在下方确认或放弃改动");
                    return;
                }
                open(dest);
            }));
            tab.setPadding(a.dp(2),a.dp(6),a.dp(2),a.dp(6));
            tab.setSelected(i==page);
            tab.setContentDescription("第 "+(i+1)+" 步，"+HEADINGS[i]);
        }
        switch (page) {
            case COURSES: courses(body); break;
            case TIMES: times(body); break;
            case ACCESS: access(body,planned); break;
            case LOCK: lock(body,planned,next); break;
        }
        if (page>COURSES) a.add(body,a.button("‹  上一步",PAPER,FOREST,this::back),6);
    }

    private void instruction(LinearLayout parent,int number,String message) {
        LinearLayout row=a.add(parent,a.box(true),number==1?0:13);
        TextView badge=a.label(""+number,14,FOREST,true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(a.rounded(MINT,14));
        row.addView(badge,new LinearLayout.LayoutParams(a.dp(28),a.dp(28)));
        TextView copy=a.flex(row,a.label(message,15,INK,false));
        copy.setPadding(a.dp(11),0,0,0);
        copy.setLineSpacing(a.dp(4),1);
    }

    private void courses(LinearLayout body) {
        if (!a.schedule.courses.isEmpty()) {
            LinearLayout saved=card(body);
            text(saved,"本机已有 "+a.schedule.courses.size()+" 堂课",17,INK,true,0);
            action(saved,"沿用当前课表，核对时间",()->open(TIMES));
        }
        LinearLayout steps=card(body);
        instruction(steps,1,"打开学习通 → 我的课表");
        instruction(steps,2,"点右上角「下载」，再复制链接");
        instruction(steps,3,"回到课铃，粘贴链接并核对课表");
        action(steps,"粘贴链接并读取课表",a.importer::paste);
        text(steps,"点按钮时读取剪贴板中的课表链接。请勿转发个人链接。",13,SUB,false,10);
        link(body,"从 Excel 文件导入",a.importer::choose);
        link(body,"手动添加课程",()->a.edit(null,LocalDate.now(Schedule.ZONE)));
    }

    private void times(LinearLayout body) {
        Schedule s=a.schedule;
        if (rule==null) {
            rule=new BellTimes(s.periods);
            android.content.SharedPreferences settings=a.getSharedPreferences("timeRule",0);
            if (java.util.Arrays.deepToString(s.periods).equals(settings.getString("times",""))) {
                int[] stored=rule.snapshot();
                for (int i=0;i<stored.length;i++) stored[i]=settings.getInt("value"+i,stored[i]);
                rule.restore(stored);
                rule.changed=false;
            }
            if (restored!=null) {rule.restore(restored); restored=null;}
        }
        LinearLayout form=card(body);
        text(form,"每段只填第一节时间和节数",17,INK,true,0);
        text(form,"点下方数字修改，课间自动留好。节数选 0 可关闭该时段。",14,SUB,false,6);
        a.timeInputs(form,rule,a::render);
        String[][] preview;
        try { preview=rule.result(BellTimes.required(s)); }
        catch (IllegalArgumentException bad) {
            text(form,bad.getMessage(),15,BROWN,true,12);
            link(body,"恢复已保存的时间",()->{rule=null; a.render();});
            return;
        }
        LinearLayout sample=card(body);
        text(sample,"全天 "+preview.length+" 节  ·  北京时间",16,INK,true,0);
        int offset=0;
        for (int g=0;g<3;g++) {
            int count=rule.count[g];
            if (count==0) continue;
            text(sample,BellTimes.NAMES[g]+"   "+preview[offset][0]+" – "+preview[offset+count-1][1]+
                    "     第 "+(offset+1)+(count>1?"–"+(offset+count):"")+" 节",15,FOREST,true,7);
            offset+=count;
        }
        if (rule.changed) text(sample,"已重新生成全部节次，保存后会替换原来的微调。",13,BROWN,false,9);
        else text(sample,"有大课间或某节课时长不同？可以逐节微调。",13,SUB,false,9);
        link(sample,"查看每一节并微调",()->a.editPeriods(preview,()->{rule=null;}));
        boolean blank=s.courses.isEmpty();
        action(body,standalone?"保存作息":blank?"保存作息，去添加课程":"时间没问题，下一步",()->{
            boolean changed=rule.changed;
            if (changed) {
                s.applyTimes(preview);
                int[] values=rule.snapshot();
                android.content.SharedPreferences.Editor memory=a.getSharedPreferences("timeRule",0).edit()
                        .putString("times",java.util.Arrays.deepToString(preview));
                for(int i=0;i<values.length;i++) memory.putInt("value"+i,values[i]);
                memory.apply();
            }
            progress.confirmTimes(s);
            rule=null;
            if (changed) a.commit(null);
            if (standalone) {exit();a.toast("已保存作息");}
            else open(blank?COURSES:ACCESS);
        });
        if (rule!=null && rule.changed) link(body,"放弃改动，恢复原时间",()->{rule=null;a.render();});
    }

    private void access(LinearLayout body,int planned) {
        Schedule s=a.schedule;
        LinearLayout box=card(body);
        if (s.courses.isEmpty()) {
            text(box,"先加一堂课，课铃才能提醒你。",15,INK,true,0);
            action(box,"先添加课表",()->open(COURSES));
            return;
        }
        if (progress.nextStep(s,planned)==TIMES) {
            text(box,"先确认上课时间，避免提醒错点。",15,INK,true,0);
            action(box,"核对上课时间",()->open(TIMES));
            return;
        }
        boolean allowed=Alerts.allowed(a), exact=Alerts.exact(a);
        Lesson lesson=upcoming(s,System.currentTimeMillis());
        if (lesson!=null) {
            String date=DATE_TIME.format(Instant.ofEpochMilli(lesson.start-s.lead*60_000L));
            text(box,"提醒预览    "+date,14,FOREST,true,0);
            text(box,lesson.room+"  ·  "+lesson.name,18,INK,true,8);
            text(box,lesson.timeLabel()+"   ·   "+lesson.periodLabel(),14,SUB,false,5);
        } else text(box,"暂时没有待提醒的课，请核对日期和单堂静音设置。",14,BROWN,false,0);
        link(box,"提醒时间   "+a.leadText()+"   ›",()->a.chooseLead(false));
        if (!s.enabled || !allowed) {
            text(body,"允许课铃发送通知，就能收到课名、教室和时间。",15,INK,false,14);
            action(body,"开启课前提醒",()->{
                if (!s.enabled) { s.enabled=true; a.commit(null); }
                if (!Alerts.allowed(a)) a.notifications();
            });
        } else if (!exact) {
            text(body,"通知已开启。下一页请允许「闹钟和提醒」，避免提醒延迟。",15,INK,false,14);
            action(body,"允许准时提醒",a::alarmAccess);
        } else if (lesson!=null && planned==0) {
            text(body,"还没能安排提醒，请重试。",15,BROWN,true,14);
            action(body,"重试安排提醒",a::reload);
        } else {
            text(body,"✓  提醒已开启  ·  已安排 "+planned+" 次提醒",16,FOREST,true,15);
            PhoneCheck phone=new PhoneCheck(a);
            String warning=!phone.sound.isEmpty()?phone.sound:!phone.channel.isEmpty()?phone.channel:
                    !phone.display.isEmpty()?phone.display:phone.background;
            if (!warning.isEmpty()) text(body,warning+"。可以点下方自检。",14,BROWN,false,10);
            action(body,"完成，查看课表",()->{progress.dismiss();exit();});
            link(body,"可选  ·  试听和测试锁屏",this::diagnostics);
        }
    }

    private void answer(long sent,boolean heard) {
        if (!progress.confirmLock(sent,heard)) a.toast("测试已变化，请重新锁屏测试");
        trouble=0;
        a.refreshPage();
    }

    private void retry() {
        trouble=0;
        a.startTest();
    }

    private void lock(LinearLayout body,int planned,int next) {
        PhoneCheck phone=new PhoneCheck(a);
        boolean allowed=Alerts.allowed(a), exact=Alerts.exact(a);
        long sent=Alerts.lockEvidence(a);
        long due=Alerts.testDue(a);
        long now=System.currentTimeMillis();
        boolean waiting=Alerts.testPending(a);
        boolean missed=Alerts.missedTest(a);
        boolean confirmed=progress.lockConfirmed();
        LinearLayout box=card(body);
        text(box,phone.brand+"  ·  "+(Alerts.clockMode(a)?"系统闹钟模式":"普通提醒"),16,INK,true,0);
        text(box,Alerts.channelName(a)+"  ·  "+phone.volume,14,SUB,false,5);
        if (!a.schedule.enabled) {
            text(box,"课前提醒已暂停，测试只会发送测试通知。",14,BROWN,true,9);
            link(box,"开启课前提醒",()->{a.schedule.enabled=true; a.commit(null);});
        }
        if (!allowed) {
            text(box,"需要先允许课铃和「"+Alerts.channelName(a)+"」发送通知。",14,BROWN,true,9);
            action(box,"允许通知",a::notifications);
        } else if (!exact) {
            text(box,"当前可能延迟。请先允许课铃设置「闹钟和提醒」。",14,BROWN,true,9);
            action(box,"允许准时提醒",a::alarmAccess);
        }
        if (!phone.sound.isEmpty()) {
            text(box,phone.sound+"。想听铃声，请先检查系统声音设置。",14,BROWN,true,10);
            link(box,"调整声音和通知音量",a::deviceSound);
        }
        if (allowed && !phone.channel.isEmpty()) {
            text(box,phone.channel+"。请选一个有声铃声。",14,BROWN,true,10);
            link(box,"选择通知铃声",a::channelSettings);
        }
        if (!phone.display.isEmpty()) text(box,phone.display,14,BROWN,true,9);
        if (!phone.background.isEmpty()) text(box,phone.background,14,BROWN,true,9);
        if (waiting) {
            text(box,"请现在锁屏，等 40 秒再点亮。先看锁屏通知，再解锁。",16,FOREST,true,12);
            text(box,Alerts.testStatus(a,false),14,INK,false,8);
            timer.postDelayed(checkTest,now<due ? due-now+300L : 1000L);
            return;
        }
        if (allowed && exact && trouble==0) {
            if (confirmed) {
                text(box,progress.heard()?"✓  你已确认锁屏显示和铃声":"✓  已确认锁屏显示，声音未验证",16,FOREST,true,12);
                if (next==DONE) {
                    text(box,a.leadText()+"提醒  ·  已安排 "+planned+" 次",15,INK,true,10);
                    if (planned==0) text(box,"暂无待提醒的课程，请核对课程日期和静音设置。",14,BROWN,false,7);
                    action(box,"完成，查看课表",()->{progress.dismiss(); exit();});
                    link(box,"添加桌面小组件",a::pin);
                } else action(box,"继续配置   ·   "+HEADINGS[next],()->open(next));
                link(box,"30 秒后重新测试",this::retry);
            } else if (sent>0) {
                text(box,DATE_TIME.format(Instant.ofEpochMilli(sent))+" 已提交通知。锁屏时收到了吗？",15,INK,true,11);
                action(box,"看到了，也听到了",()->answer(sent,true));
                link(box,"看到了，但没声音",()->{trouble=1; a.refreshPage();});
                link(box,"锁屏上没看到",()->{trouble=2; a.refreshPage();});
                link(box,"30 秒后重新测试",this::retry);
            } else {
                if (missed) text(box,"已过预定时间，课铃还没收到系统触发。先检查后台限制。",15,BROWN,true,10);
                else if (due>0 && Alerts.testSent(a)==0) text(box,Alerts.testStatus(a,false),14,BROWN,true,10);
                else if (due>0) text(box,"上次测试未确认当前设置，请再锁屏测试。",14,BROWN,true,10);
                text(box,"点一次测试，马上按电源键锁屏。等 40 秒点亮屏幕，先看通知，再解锁。",15,INK,false,10);
                action(box,"30 秒后测试",this::retry);
            }
        }
        boolean needBackground=missed || !phone.background.isEmpty() ||
                (Alerts.testSent(a)>0 && sent==0);
        if (needBackground && trouble==0) background(body,phone,allowed && exact);
        if (trouble==0 && phone.display.isEmpty() && phone.channel.isEmpty() && phone.sound.isEmpty()) {
            if (allowed) link(body,"立即试听通知铃声",a::audition);
            link(body,"没声音？换铃声或检查音量",()->{trouble=1; a.refreshPage();});
            link(body,"锁屏没显示？查看 "+phone.brand+" 设置",()->{trouble=2; a.refreshPage();});
            if (!needBackground) link(body,"解锁才收到？检查后台和定时",()->{trouble=3; a.refreshPage();});
            extras(body);
            return;
        }
        if (trouble==3) {
            background(body,phone,allowed && exact);
            if (allowed && exact) link(body,"30 秒后重新测试",this::retry);
            extras(body);
            return;
        }
        if (trouble==2) {
            display(body,phone);
            extras(body);
            return;
        }
        LinearLayout sound=card(body);
        text(sound,"没有铃声？",16,INK,true,0);
        text(sound,"试听会发一条真实通知。请调高通知音量，检查静音、勿扰和耳机，连续试听请间隔几秒。",14,SUB,false,7);
        if (allowed) link(sound,"立即试听通知铃声",a::audition);
        link(sound,"设置「"+Alerts.channelName(a)+"」的铃声",a::channelSettings);
        if (phone.sound.isEmpty()) link(sound,"打开系统声音设置",a::deviceSound);
        text(sound,"切换后，正式提醒也使用所选通知类别。声音仍受系统静音和勿扰控制。",13,SUB,false,10);
        link(sound,Alerts.chime(a)?"换回原通知类别并试听":"换用课铃双音并试听",()->{trouble=0; a.changeSound();});
        if (trouble!=0 && allowed && exact) {
            action(sound,"30 秒后重新测试",this::retry);
            if (trouble==1 && sent>0 && !confirmed) link(sound,"只确认看到了，跳过声音验证",()->answer(sent,false));
        }
        if (trouble==0) link(body,"锁屏没显示？查看 "+phone.brand+" 设置",()->{trouble=2; a.refreshPage();});
        if (!needBackground || trouble!=0) link(body,"解锁才收到？检查后台和定时",()->{trouble=3; a.refreshPage();});
        extras(body);
    }

    private void extras(LinearLayout body) {
        if (trouble!=0) link(body,"返回自检",()->{trouble=0; a.refreshPage();});
        link(body,"测试记录、锁屏详情与备用日历   ›",a::lockTest);
        link(body,"仍收不到？导出后续课程到日历",a::exportCalendar);
    }

    private void display(LinearLayout body,PhoneCheck phone) {
        LinearLayout screen=card(body);
        text(screen,"锁屏上看不到？",16,INK,true,0);
        text(screen,phone.displayHelp(),14,SUB,false,7);
        link(screen,"查看课铃的锁屏通知设置",a::notifications);
        text(screen,"需要显示教室时，在下方「锁屏详情」里允许显示课程和教室。旁人也可能看到。",13,SUB,false,8);
        if (trouble==2 && Alerts.allowed(a) && Alerts.exact(a)) action(screen,"30 秒后重新测试",this::retry);
    }

    private void background(LinearLayout body,PhoneCheck phone,boolean ready) {
        LinearLayout bg=card(body);
        text(bg,phone.brand+"  ·  只有解锁才收到？",16,INK,true,0);
        text(bg,phone.batteryHelp+" 菜单名称可能因版本而异。",14,SUB,false,7);
        link(bg,"打开课铃的应用信息",a::appInfo);
        if (ready && !Alerts.clockMode(a)) {
            text(bg,"仍未触发时，试用系统闹钟定时。正式提醒也会切换，手机可能显示闹钟图标。声音仍按通知设置播放。",13,SUB,false,10);
            link(bg,"改用系统闹钟模式并在 30 秒后测试",()->{trouble=0; a.clockAndRetry();});
        }
    }
}
