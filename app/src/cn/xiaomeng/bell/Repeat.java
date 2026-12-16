package cn.xiaomeng.bell;

import java.time.LocalDate;
import java.util.List;
import java.util.ArrayList;

final class Repeat {
    // Validate the whole series before changing the user's schedule.
    static List<Lesson> build(Schedule s,Lesson first,int interval,LocalDate through) {
        LocalDate start=LocalDate.parse(first.date);
        if (interval<0 || interval>2) throw new IllegalArgumentException("请选择重复方式");
        if (interval!=0 && (through==null || through.isBefore(start.plusWeeks(interval))))
            throw new IllegalArgumentException("请选择结束日期，至少包含第二次上课");
        if (interval!=0 && through.isAfter(start.plusYears(1)))
            throw new IllegalArgumentException("请按学期添加，每次最多一年");
        List<Lesson> rows=new ArrayList<>();
        Lesson item=first;
        while (true) {
            for (Lesson existing:s.courses) {
                if (item.conflicts(existing)) throw new IllegalArgumentException(
                        item.date+" 与「"+existing.name+"」冲突，未保存");
            }
            rows.add(item);
            if (interval==0) break;
            LocalDate next=start.plusWeeks((long)interval*rows.size());
            if (next.isAfter(through)) break;
            item=new Lesson(first.id+rows.size(),next.toString(),first.first,first.last,first.name,
                    first.room,first.note,first.muted,s.periods);
        }
        return rows;
    }
}
