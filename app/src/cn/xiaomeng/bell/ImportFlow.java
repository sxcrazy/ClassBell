package cn.xiaomeng.bell;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.Context;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.net.Uri;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import static cn.xiaomeng.bell.Screen.*;

/** Import is a preview until the user explicitly replaces the local schedule. */
final class ImportFlow {
    static final int CHOOSE=201;
    private final MainActivity a;
    private Thread worker;
    private int generation;
    private AlertDialog active;

    ImportFlow(MainActivity host) {a=host;}

    void close() {
        generation++;
        if (worker!=null) worker.interrupt();
        if (active!=null) active.dismiss();
    }

    void open() {
        LinearLayout body=a.box(false);
        AlertDialog d=a.panel("导入个人课表",body).setNegativeButton("取消",null).create();
        a.add(body,a.label("学习通 → 我的课表 → 右上角「下载」→ 复制链接",15,INK,false),3);
        a.add(body,a.button("粘贴个人课表链接",PINE,WHITE,()->{d.dismiss();paste();}),15);
        a.add(body,a.label("粘贴自己的完整链接，读取后先预览。链接不会保存，请勿转发。",13,SUB,false),8);
        a.add(body,a.button("选择 Excel 文件（.xls）",MINT,FOREST,()->{d.dismiss();choose();}),16);
        a.add(body,a.label("如下载页提供 Excel，请选原始 .xls 文件。文件只在本机读取。",13,SUB,false),8);
        if (Schedule.canUndo(a)) {
            a.add(body,a.button("撤销上次导入",WARM,BROWN,()->{
                d.dismiss();
                active=new AlertDialog.Builder(a).setTitle("恢复导入前的课表？")
                    .setMessage("会恢复上一次导入前的课程、作息和提前量。导入后所做的修改也会撤销。")
                    .setNegativeButton("取消",null).setPositiveButton("恢复",(x,i)->{
                        a.schedule.undo(a); a.imported();
                    }).show();
            }),20);
        }
        active=d; d.show();
    }

    // Read only after an explicit tap. Ignore non-URL clipboard text.
    void paste() {
        String value="";
        try {
            ClipData data=a.getSystemService(ClipboardManager.class).getPrimaryClip();
            if (data!=null && data.getItemCount()>0) {
                CharSequence text=data.getItemAt(0).getText();
                if (text!=null) value=text.toString().trim();
            }
        } catch (RuntimeException unavailable) { /* Allow manual paste. */ }
        if (value.length()<=16384 && value.regionMatches(true,0,"https://",0,8)) {
            read(value,null);
        } else link();
    }

    void link() {
        LinearLayout body=a.box(false);
        a.add(body,a.label("学习通 → 我的课表 → 右上角「下载」→ 复制链接。只粘贴你自己的课表，读取后先预览。",14,SUB,false),4);
        EditText box=a.add(body,new EditText(a),12);
        box.setSingleLine(true);
        box.setHint("长按粘贴课表链接");
        box.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD
                |InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16385)});
        box.setSaveEnabled(false);
        box.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        box.setTextSize(15);
        AlertDialog dialog=a.panel("粘贴链接",body).setNegativeButton("返回",(d,i)->open())
                .setPositiveButton("读取课表",null).create();
        active=dialog;
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String raw=box.getText().toString().trim();
            if (raw.isEmpty()) { box.setError("请粘贴完整链接");return; }
            box.setText("");
            dialog.dismiss();
            read(raw,null);
        });
    }

    void choose() {
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        try {a.startActivityForResult(intent,CHOOSE);}
        catch (RuntimeException e) {error("系统没有可用的文件选择器，请改用课表链接。");}
    }

    void loadFile(Uri uri) {
        if (uri==null || !"content".equals(uri.getScheme())) {error("请选择手机上的 .xls 课表文件。");return;}
        read(null,uri);
    }

    private static byte[] file(Context context,Uri uri) throws IOException {
        try(InputStream in=context.getContentResolver().openInputStream(uri);
            ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            if(in==null) throw new IOException();
            byte[] chunk=new byte[8192];
            int n;
            while ((n=in.read(chunk))!=-1) {
                if(Thread.currentThread().isInterrupted() || out.size()+n>4*1024*1024) throw new IOException();
                out.write(chunk,0,n);
            }
            return out.toByteArray();
        } catch (IOException | RuntimeException ex) {
            throw new IOException("文件读取失败。请在手机上保存原始 .xls 文件，大小不超过 4 MB。");
        }
    }

    private void read(String link,Uri uri) {
        int token=++generation;
        AlertDialog loading=new AlertDialog.Builder(a).setTitle("正在读取课表")
                .setMessage(link==null?"正在本机解析 Excel…":"正在从学校教务网站读取课表…")
                .setNegativeButton("取消",(d,i)->close()).create();
        loading.setOnCancelListener(d->close());
        active=loading;
        loading.show();
        worker=new Thread(()->{
            try {
                SchoolReport plan=SchoolReport.parse(link!=null ? SchoolWeb.fetch(link)
                        : SchoolXls.read(file(a.getApplicationContext(),uri)));
                finish(token,loading,()->preview(plan));
            } catch (IOException e) {
                String message=e.getMessage();
                if (message==null || message.contains("://") || message.length()>160)
                    message="无法读取这份课表，请重新下载原始 .xls 文件。";
                final String safe=message;
                finish(token,loading,()->error(safe));
            } catch (RuntimeException ex) {
                finish(token,loading,()->error("这份课表格式无法识别。请换用学校导出的 .xls 文件。"));
            }
        },"SchoolImport");
        worker.start();
    }

    private void finish(int token,AlertDialog loading,Runnable next) {
        a.runOnUiThread(()->{
            if (token!=generation || a.isFinishing() || a.isDestroyed()) return;
            worker=null;
            loading.dismiss();
            next.run();
        });
    }

    private void error(String message) {
        active=new AlertDialog.Builder(a).setTitle("导入未完成").setMessage(message+"\n\n原课表和提醒未改动。")
                .setPositiveButton("手动粘贴",(d,i)->link()).setNeutralButton("选 Excel",(d,i)->choose()).setNegativeButton("关闭",null).show();
    }

    private void preview(SchoolReport report) {
        LocalDate monday=null;
        if (!report.term.isEmpty() && report.term.equals(a.schedule.term)) monday=a.schedule.monday;
        preview(report,monday,BellTimes.extend(a.schedule.periods,report.lastPeriod),-1);
    }

    private void preview(SchoolReport plan, LocalDate monday, String[][] times, int week) {
        plan.group(times);
        String term=plan.term.isEmpty()?"未识别学期":plan.term+" 学期";
        LinearLayout body=a.box(false);
        AlertDialog dialog=a.panel("核对课表",body).setNegativeButton("取消",null)
                .setPositiveButton(a.schedule.courses.isEmpty()?"确认导入":"替换课表",null).create();
        a.add(body,a.label(term+"   ·   "+plan.names.size()+" 门课",16,INK,true),2);
        a.add(body,a.label("共 "+plan.items.size()+" 堂，最晚至第 "+plan.lastWeek+" 周。请对照学习通核对周次和节次。",14,SUB,false),5);
        a.add(body,a.button(monday==null?"选择第 1 周周一":"第 1 周周一   "+monday+"   ›",
                monday==null?WARM:MINT,monday==null?BROWN:FOREST,()->{
            LocalDate base=monday==null?LocalDate.now(Schedule.ZONE):monday;
            new DatePickerDialog(a,(v,y,m,d)->{
                LocalDate selected=LocalDate.of(y,m+1,d).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                dialog.dismiss();
                preview(plan,selected,times,-1);
            },base.getYear(),base.getMonthValue()-1,base.getDayOfMonth()).show();
        }),11);
        if (monday==null) a.add(body,a.label("不知道开学日期？看学习通显示第几周，点下方选择即可。",13,SUB,false),5);
        a.add(body,a.button("用本周周次自动算开学日期",PAPER,FOREST,()->{
            String[] choices=new String[32];
            for(int n=0;n<choices.length;n++) choices[n]="本周是第 "+(n+1)+" 周";
            new AlertDialog.Builder(a).setTitle("学习通显示本周是第几周？").setItems(choices,(x,n)->{
                dialog.dismiss();
                preview(plan,LocalDate.now(Schedule.ZONE).with(DayOfWeek.MONDAY).minusWeeks(n),times,-1);
            }).show();
        }),7);
        if (times.length<plan.lastPeriod) {
            a.add(body,a.label("课表用到了第 "+plan.lastPeriod+" 节，请先设置足够的节次。",14,BROWN,true),8);
        }
        a.add(body,a.button("调整作息  ·  当前 "+times.length+" 节",PAPER,FOREST,()->
                a.quickDialog(times,plan.lastPeriod,updated->{
                    dialog.dismiss();
                    preview(plan,monday,updated,week);
                })),7);
        if (monday!=null) {
            int now=(int)ChronoUnit.WEEKS.between(monday,LocalDate.now(Schedule.ZONE)
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))+1;
            int show=week>0 ? week : (now>=1 && now<=plan.lastWeek ? now : plan.items.get(0).week);
            LinearLayout row=a.add(body,a.box(true),12);
            TextView prev=a.add(row,a.button("‹",PAPER,FOREST,()->{
                dialog.dismiss(); preview(plan,monday,times,show-1);
            }),0);
            prev.setEnabled(show>1);
            prev.setAlpha(show>1?1f:0.35f);
            String[] choices=new String[plan.lastWeek];
            for(int i=0;i<choices.length;i++) choices[i]="第 "+(i+1)+" 周   "+monday.plusWeeks(i);
            a.flex(row,a.button("第 "+show+" 周  ▾",WHITE,INK,()->new AlertDialog.Builder(a)
                    .setTitle("选择预览周次").setItems(choices,(d,i)->{
                        dialog.dismiss(); preview(plan,monday,times,i+1);
                    }).show()));
            TextView next=a.add(row,a.button("›",PAPER,FOREST,()->{
                dialog.dismiss(); preview(plan,monday,times,show+1);
            }),0);
            next.setEnabled(show<plan.lastWeek);
            next.setAlpha(show<plan.lastWeek?1f:0.35f);
            int current=0;
            for (SchoolReport.Item c : plan.items) {
                if(c.week!=show) continue;
                String span=c.first==c.last?""+c.first:c.first+"–"+c.last;
                TextView cell=a.add(body,a.label(c.date(monday).format(DAY)+"   第 "+span+" 节\n"
                        +c.name+"   "+c.room,14,INK,false),6);
                cell.setBackground(a.rounded(PAPER,10));
                cell.setPadding(a.dp(9),a.dp(7),a.dp(9),a.dp(7));
                cell.setLineSpacing(a.dp(2),1);
                current++;
            }
            if (current==0) a.add(body,a.label("这一周没有排课",14,SUB,false),6);
            if (now>plan.lastWeek) a.add(body,a.label("按这个日期算，课表已结束。请确认学期。",14,BROWN,true),10);
        }
        if (!plan.warnings.isEmpty()) a.add(body,a.label("有 "+plan.warnings.size()+" 个地点待确认，导入后可补全。",13,BROWN,false),12);
        if (plan.hasRemarks) a.add(body,a.label("备注中的实践和网课没有固定节次，不安排提醒。",13,SUB,false),8);
        a.add(body,a.label("相邻同课同地点会合并，间隔满 30 分钟分开提醒。请核对节次和作息。",13,SUB,false),10);
        active=dialog;
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(monday!=null && times.length>=plan.lastPeriod);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            Runnable save=()->{
                dialog.dismiss();
                try { a.schedule.replace(a,plan,monday,times); }
                catch (RuntimeException ex) {error("无法保存课表，请检查节次和作息。");return;}
                a.imported();
            };
            if (a.schedule.courses.isEmpty()) save.run();
            else new AlertDialog.Builder(a).setTitle("替换本机课表？")
                .setMessage("将用 "+plan.items.size()+" 堂课替换目前的 "+a.schedule.courses.size()
                        +" 堂，包括手动修改的课程。保留作息和提醒设置，导入菜单可撤销一次。")
                .setPositiveButton("确认替换",(d,i)->save.run()).setNegativeButton("返回",null).show();
        });
    }

}
