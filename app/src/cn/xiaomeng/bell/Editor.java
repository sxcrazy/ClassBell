package cn.xiaomeng.bell;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.text.InputFilter;
import android.view.View;
import android.widget.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Locale;

abstract class Editor extends Screen {
    Schedule schedule;
    abstract void commit(LocalDate goTo);

    void pending() {
        LinearLayout list = box(false);
        AlertDialog dialog = panel("补全教室",list).setPositiveButton("完成",null).create();
        for (Lesson c : schedule.courses) {
            if (!c.room.contains("待确认")) continue;
            LocalDate date = LocalDate.parse(c.date);
            add(list,button(date.format(DAY)+"   "+c.from+"    "+c.room+"\n"+c.name,
                    PAPER,FOREST,()->{dialog.dismiss();edit(c,date);}),9);
        }
        dialog.show();
    }

    private EditText field(LinearLayout parent,String hint,String value,int limit) {
        add(parent,label(hint,13,SUB,true),12);
        EditText input = add(parent,new EditText(this),3);
        input.setSingleLine(limit<=60);
        input.setMaxLines(limit<=60?1:3);
        input.setTextSize(16);
        input.setTextColor(INK);
        input.setText(value);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(limit)});
        input.setBackground(rounded(PAPER,12));
        input.setMinHeight(dp(46));
        input.setPadding(dp(10),dp(8),dp(10),dp(8));
        return input;
    }

    private Spinner choice(LinearLayout parent,int initial,boolean start) {
        int n = schedule.periods.length;
        String[] options = new String[n];
        for (int i=0; i<n; i++) options[i] = (i+1)+"节 "+schedule.periods[i][start?0:1];
        Spinner spinner = flex(parent,new Spinner(this));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(Math.min(n,initial)-1);
        spinner.setMinimumHeight(dp(46));
        spinner.setContentDescription(start?"开始节次":"结束节次");
        return spinner;
    }

    void edit(Lesson old, LocalDate selected) {
        LinearLayout body = box(false);
        boolean creating = old==null;
        LocalDate[] date = {selected};
        EditText name = field(body,"课程",creating?"":old.name,60);
        EditText room = field(body,"上课地点",creating?"":old.room,60);
        add(body,label("日期",13,SUB,true),12);
        TextView day = add(body,button(date[0].getYear()+"年"+date[0].format(DAY),PAPER,FOREST,()->{}),4);
        day.setOnClickListener(v->new DatePickerDialog(this,(picker,y,m,d)->{
            date[0] = LocalDate.of(y,m+1,d);
            day.setText(y+"年"+date[0].format(DAY));
        },date[0].getYear(),date[0].getMonthValue()-1,date[0].getDayOfMonth()).show());
        add(body,label("开始节次  /  结束节次",13,SUB,true),14);
        LinearLayout range = add(body,box(true),3);
        Spinner first = choice(range,creating?1:old.first,true);
        Spinner last = choice(range,creating?2:old.last,false);
        Spinner repeat=new Spinner(this);
        LocalDate[] throughDate={null};
        if (creating) {
            ArrayAdapter<String> modes=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,
                    new String[]{"仅这一次","每周重复","每两周重复（单周或双周）"});
            modes.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            repeat.setAdapter(modes);
            repeat.setMinimumHeight(dp(48));
            repeat.setContentDescription("重复方式");
            add(body,repeat,8);
            TextView until=add(body,button("选择重复截止日期",MINT,FOREST,()->{}),2);
            until.setVisibility(View.GONE);
            until.setOnClickListener(v->{
                LocalDate base=throughDate[0]!=null?throughDate[0]:date[0].plusWeeks(15);
                new DatePickerDialog(this,(picker,y,m,d)->{
                    throughDate[0]=LocalDate.of(y,m+1,d);
                    until.setText("重复至  "+throughDate[0]+"（含当天）");
                },base.getYear(),base.getMonthValue()-1,base.getDayOfMonth()).show();
            });
            repeat.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> parent,View view,int i,long id){
                    until.setVisibility(i>0?View.VISIBLE:View.GONE);
                }
                public void onNothingSelected(AdapterView<?> parent){}
            });
        }
        EditText note = field(body,"备注",creating?"":old.note,180);
        CheckBox quiet = add(body,new CheckBox(this),9);
        quiet.setText(creating?"本次添加的课程都不提醒":"这堂课不提醒");
        quiet.setChecked(!creating && old.muted);
        AlertDialog.Builder builder = panel(creating?"添加课程":"修改这堂课",body)
                .setNegativeButton("取消",null).setPositiveButton("保存",null);
        if (!creating) builder.setNeutralButton("删除",null);
        AlertDialog dialog = builder.create();
        dialog.show();
        if (!creating) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->
            new AlertDialog.Builder(this).setTitle("删除这堂课？")
                .setMessage(old.date+"  "+old.timeLabel()+"\n"+old.name+"\n这次提醒也会取消。")
                .setNegativeButton("取消",null).setPositiveButton("删除",(d,i)->{
                    schedule.courses.removeIf(c->c.id==old.id);
                    dialog.dismiss();
                    commit(LocalDate.parse(old.date));
                }).show());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String title = name.getText().toString().trim();
            if (title.isEmpty()) { name.setError("请填课程名称"); return; }
            String place = room.getText().toString().trim();
            if (place.isEmpty()) place="地点待确认";
            int from=first.getSelectedItemPosition()+1, through=last.getSelectedItemPosition()+1;
            if (from>through) { toast("结束节次不能早于开始节次"); return; }
            String memo = note.getText().toString().trim();
            if (!creating && memo.equals(old.note) && !place.equals(old.room)) {
                if (old.room.contains("待确认") && !place.contains("待确认")) {
                    memo = memo.replace("截图未显示完整教室号，请提前核对。","")
                               .replace("截图未显示完整活动名称和地点，请提前核对。","");
                } else if (memo.contains(old.room)) memo="";
            }
            Lesson updated = new Lesson(creating?schedule.nextId:old.id,date[0].toString(),
                    from,through,title,place,memo,quiet.isChecked(),schedule.periods);
            java.util.List<Lesson> rows;
            try { rows=Repeat.build(schedule,updated,creating?repeat.getSelectedItemPosition():0,throughDate[0]); }
            catch (IllegalArgumentException error) { toast(error.getMessage()); return; }
            Runnable save=()->{
                if (creating) schedule.nextId+=rows.size();
                else {schedule.grouped.remove(old.id);schedule.courses.removeIf(c->c.id==old.id);}
                schedule.courses.addAll(rows);
                dialog.dismiss();
                commit(LocalDate.parse(updated.date));
                if (rows.size()>1) toast("已添加 "+rows.size()+" 堂课");
                else if (updated.start>System.currentTimeMillis() &&
                        updated.start-schedule.lead*60_000L<=System.currentTimeMillis() && !updated.muted)
                    toast("已保存。这堂课的提醒时间已过，请留意上课时间。");
                else toast("已保存");
            };
            if (rows.size()==1) save.run();
            else new AlertDialog.Builder(this).setTitle("添加 "+rows.size()+" 堂课？")
                    .setMessage(title+"  ·  "+updated.room+"\n"+updated.date+" 至 "+rows.get(rows.size()-1).date+
                            "  ·  "+updated.periodLabel()+"\n保存后可逐堂修改或删除。")
                    .setNegativeButton("返回",null).setPositiveButton("确认添加",(d,i)->save.run()).show();
        });
    }

    private void clock(LinearLayout row,String[] values,int index) {
        TextView field = flex(row,button(values[index],PAPER,FOREST,()->{}));
        field.setOnClickListener(v->{
            LocalTime t = LocalTime.parse(values[index]);
            new TimePickerDialog(this,(picker,h,m)->{
                values[index] = String.format(Locale.ROOT,"%02d:%02d",h,m);
                field.setText(values[index]);
            },t.getHour(),t.getMinute(),true).show();
        });
    }

    private void number(String name,int value,int min,int max,java.util.function.IntConsumer save) {
        NumberPicker field=new NumberPicker(this);
        field.setMinValue(min);
        field.setMaxValue(max);
        field.setWrapSelectorWheel(false);
        field.setValue(value);
        field.setContentDescription(name);
        new AlertDialog.Builder(this).setTitle(name).setView(field)
                .setNegativeButton("取消",null).setPositiveButton("确定",(d,i)->{
                    field.clearFocus();
                    if (field.getValue()!=value) save.accept(field.getValue());
                }).show();
    }

    void timeInputs(LinearLayout body,BellTimes rule,Runnable redraw) {
        Runnable refresh=()->{ rule.changed=true; redraw.run(); };
        LinearLayout lengths=add(body,box(true),9);
        flex(lengths,button("每节 "+rule.duration+" 分钟",MINT,FOREST,()->
                number("每节课几分钟？",rule.duration,1,180,v->{rule.duration=v;refresh.run();})));
        flex(lengths,button("课间 "+rule.rest+" 分钟",MINT,FOREST,()->
                number("课间休息几分钟？",rule.rest,0,60,v->{rule.rest=v;refresh.run();})));
        for(int k=0;k<3;k++) {
            final int g=k;
            String name=BellTimes.NAMES[g];
            if (rule.count[g]==0) {
                add(body,button(g==2?"＋ 添加晚课或晚自习":"＋ 添加"+name+"课程",PAPER,FOREST,()->{
                    rule.count[g]=g==2?2:4;
                    refresh.run();
                }),8);
                continue;
            }
            LinearLayout row=add(body,box(true),8);
            add(row,label(name+"    ",15,INK,true),0);
            TextView time=flex(row,button(BellTimes.time(rule.start[g]),PAPER,FOREST,()->{
                TimePickerDialog picker=new TimePickerDialog(this,(view,h,m)->{
                    if (rule.start[g]==h*60+m) return;
                    rule.start[g]=h*60+m;
                    refresh.run();
                },rule.start[g]/60,rule.start[g]%60,true);
                picker.setTitle(name+"第一节几点开始？");
                picker.show();
            }));
            time.setContentDescription(name+"开始时间 "+time.getText());
            TextView count=flex(row,button(rule.count[g]+" 节  ▾",PAPER,FOREST,()->
                    number(name+"几节课？没有就选 0",rule.count[g],0,20,v->{rule.count[g]=v; refresh.run();})));
            count.setContentDescription(name+"共 "+rule.count[g]+" 节");
        }
    }

    void quickDialog(String[][] times,int min,java.util.function.Consumer<String[][]> save) {
        BellTimes rule=new BellTimes(times);
        LinearLayout panelBody=box(false);
        AlertDialog dialog=panel("快速设置作息",panelBody).setNegativeButton("取消",null)
                .setPositiveButton("用于预览",null).create();
        Runnable update=new Runnable() {
            public void run() {
                panelBody.removeAllViews();
                add(panelBody,label("每段设置第一节时间和节数，至少需要 "+min+" 节。",14,SUB,false),3);
                timeInputs(panelBody,rule,this);
            }
        };
        update.run();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try {
                String[][] result=rule.result(min);
                dialog.dismiss();
                save.accept(result);
            } catch (IllegalArgumentException bad) { toast(bad.getMessage()); }
        });
    }

    void editPeriods(String[][] source,Runnable saved) {
        LinearLayout body = box(false);
        String[][] changed = new String[source.length][];
        add(body,label("点时间修改上课和下课时间。保存后，所有课程的时间和提醒会一起更新。",14,SUB,false),4);
        for (int i=0;i<changed.length;i++) {
            changed[i]=source[i].clone();
            LinearLayout row = add(body,box(true),8);
            TextView title = add(row,label("第 "+(i+1)+" 节",14,INK,true),0);
            title.setMinWidth(dp(62));
            clock(row,changed[i],0);
            add(row,label("  –  ",14,SUB,false),0);
            clock(row,changed[i],1);
        }
        AlertDialog dialog = panel("作息时间",body).setNegativeButton("取消",null)
                .setPositiveButton("保存",null).show();
        if (changed.length<20) add(body,button("＋ 添加第 "+(changed.length+1)+" 节",MINT,FOREST,()->{
            LocalTime end=LocalTime.parse(changed[changed.length-1][1]);
            if (end.isAfter(LocalTime.of(23,4))) { toast("今天剩余时间不足，请先调整上一节"); return; }
            String[][] extended=java.util.Arrays.copyOf(changed,changed.length+1);
            extended[changed.length]=new String[]{end.plusMinutes(10).toString(),end.plusMinutes(55).toString()};
            dialog.dismiss();
            editPeriods(extended,saved);
        }),10);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            for (int i = 0; i < changed.length; i++) {
                if (changed[i][0].compareTo(changed[i][1])>=0 ||
                        i>0 && changed[i-1][1].compareTo(changed[i][0])>0) {
                    toast("请检查第 "+(i+1)+" 节的起止时间，节次不能重叠");
                    return;
                }
            }
            schedule.applyTimes(changed);
            saved.run();
            dialog.dismiss();
            commit(null);
            toast("已更新上课时间");
        });
    }
}
