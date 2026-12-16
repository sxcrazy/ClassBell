package cn.xiaomeng.bell;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

/** Portable, user-initiated export. No calendar permission or account access. */
final class CalendarFile {
    private static final DateTimeFormatter UTC=DateTimeFormatter
            .ofPattern("yyyyMMdd'T'HHmmss'Z'",Locale.ROOT).withZone(ZoneOffset.UTC);
    private final StringBuilder out=new StringBuilder();
    private int count;

    private void line(String value) {
        int bytes=0;
        for (int i=0;i<value.length();) {
            int cp=value.codePointAt(i);
            i+=Character.charCount(cp);
            int n=cp<128?1:cp<2048?2:cp<65536?3:4;
            if (bytes+n>75) {out.append("\r\n ");bytes=1;}
            out.appendCodePoint(cp);
            bytes+=n;
        }
        out.append("\r\n");
    }

    private static String clean(String text) {
        return text.replace("\\","\\\\").replace("\r\n","\n").replace("\r","\n")
                .replace("\n","\\n").replace(",","\\,").replace(";","\\;")
                .replaceAll("[\\p{Cntrl}]","");
    }

    static byte[] reminders(Schedule s,long now) {
        CalendarFile file=new CalendarFile();
        file.line("BEGIN:VCALENDAR");
        file.line("VERSION:2.0");
        file.line("PRODID:-//ClassBell//Timetable//ZH");
        String stamp=UTC.format(Instant.ofEpochMilli(now));
        for (Lesson lesson:s.courses) {
            if (lesson.muted || lesson.start-s.lead*60000L<=now) continue;
            String title=clean(lesson.room+" · "+lesson.name);
            String key=lesson.date+"|"+lesson.first+"|"+lesson.name;
            file.line("BEGIN:VEVENT");
            file.line("UID:"+UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8))+"@classbell.local");
            file.line("DTSTAMP:"+stamp);
            file.line("DTSTART:"+UTC.format(Instant.ofEpochMilli(lesson.start)));
            file.line("DTEND:"+UTC.format(Instant.ofEpochMilli(lesson.end)));
            file.line("SUMMARY:"+title);
            file.line("LOCATION:"+clean(lesson.room));
            file.line("DESCRIPTION:"+clean(lesson.periodLabel()+" · "+lesson.timeLabel()));
            file.line("BEGIN:VALARM");
            file.line("ACTION:DISPLAY");
            file.line("TRIGGER:"+(s.lead==0?"PT0S":"-PT"+s.lead+"M"));
            file.line("DESCRIPTION:"+title);
            file.line("END:VALARM");
            file.line("END:VEVENT");
            file.count++;
        }
        file.line("END:VCALENDAR");
        return file.count==0?null:file.out.toString().getBytes(StandardCharsets.UTF_8);
    }
}
