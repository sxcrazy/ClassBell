package cn.xiaomeng.bell;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

final class Lesson {
    final int id, first, last;
    final String date, name, room, note;
    final boolean muted;
    final long start, end;
    final String from, until;

    Lesson(int id, String date, int first, int last, String name, String room,
           String note, boolean muted, String[][] periods) {
        if (first < 1 || first > last || last > periods.length) throw new IllegalArgumentException("节次错误");
        this.id = id;
        this.date = date;
        this.first = first;
        this.last = last;
        this.name = name;
        this.room = room;
        this.note = note;
        this.muted = muted;
        from = periods[first - 1][0];
        until = periods[last - 1][1];
        start = at(date, from);
        end = at(date, until);
        if (end <= start) throw new IllegalArgumentException("下课时间应晚于上课时间");
    }

    static long at(String day, String clock) {
        return LocalDate.parse(day).atTime(LocalTime.parse(clock))
                .atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
    }

    String timeLabel() { return from + "–" + until; }
    String periodLabel() { return "第 " + first + (first == last ? "" : "–" + last) + " 节"; }
    boolean conflicts(Lesson other) {
        return id != other.id && start < other.end && end > other.start;
    }
}
