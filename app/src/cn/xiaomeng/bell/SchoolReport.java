package cn.xiaomeng.bell;

import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import cn.xiaomeng.bell.SchoolXls.Cell;

/** Both report sources feed the same, date-independent weekly plan. */
final class SchoolReport {
    private static final Pattern TERM = Pattern.compile("(20\\d\\d)[-—–至](20\\d\\d)学年第?([一二三123])学期");
    private static final Pattern MARK = Pattern.compile("[【\\[]([^】\\]]{1,220})[】\\]]");
    private static final Pattern WEEKS = Pattern.compile("(\\d{1,2})(?:-(\\d{1,2}))?(?:\\(([单双])\\)|([单双]))?");
    private static final Pattern ROOM = Pattern.compile("^([\\p{L}]{1,6}-\\d{1,3}-[0-9A-Za-z]+)-(.+)$");
    private static final String[] DAYS = {"星期一","星期二","星期三","星期四","星期五","星期六","星期日"};
    private static final int LIMIT = 32;

    static final class Item {
        final int week, day, first;
        int last;
        final String name, room, note;
        Item(int week, int day, int first, int last, String name, String room, String note) {
            this.week=week; this.day=day; this.first=first; this.last=last;
            this.name=name; this.room=room; this.note=note;
        }
        LocalDate date(LocalDate monday) {return monday.plusWeeks(week-1).plusDays(day-1);}
        boolean same(Item other) {
            return name.equals(other.name) && room.equals(other.room) && note.equals(other.note);
        }
    }

    String term = "";
    int lastWeek, lastPeriod;
    boolean hasRemarks;
    final List<Item> items = new ArrayList<>();
    final Set<String> names = new HashSet<>();
    final List<String> warnings = new ArrayList<>();
    private final TreeMap<Integer,Item> pieces = new TreeMap<>();

    private SchoolReport() {}

    static Set<Integer> weeks(String expression) throws IOException {
        String text = expression.replaceAll("[\\s\\u00a0\\u3000第周]","")
                .replace('（','(').replace('）',')').replaceAll("[，、;；]",",")
                .replaceAll("[～~至—–－]","-");
        Set<Integer> out = new TreeSet<>();
        for (String part : text.split(",",-1)) {
            Matcher m = WEEKS.matcher(part);
            if (!m.matches()) throw new IOException("有一组周次无法识别，请用学校导出的原始 Excel 表。");
            int a=Integer.parseInt(m.group(1)), b=m.group(2)==null?a:Integer.parseInt(m.group(2));
            if (a<1 || b<a || b>LIMIT) throw new IOException("周次超出第 1 到 32 周，已停止导入。");
            String parity=m.group(3)==null ? m.group(4) : m.group(3);
            for (int n=a; n<=b; n++) {
                if (parity==null || ("单".equals(parity) ? n%2==1 : n%2==0)) out.add(n);
            }
        }
        if (out.isEmpty()) throw new IOException("单双周规则没有可用周次。");
        return out;
    }

    static SchoolReport parse(List<Cell> cells) throws IOException {
        SchoolReport plan = new SchoolReport();
        int header=-1, axis=-1;
        for (Cell cell:cells) {
            String s = compact(cell.text);
            if (s.equals("节次")) { header=cell.row; axis=cell.col; break; }
        }
        if (header<0) throw new IOException("没有找到「节次」，请选择学校个人课表。");
        Map<Integer,Integer> days=new HashMap<>(), periods=new HashMap<>();
        for (Cell cell:cells) {
            String s=compact(cell.text);
            if (cell.row<header) {
                Matcher match=TERM.matcher(s);
                if (match.find()) {
                    String half=match.group(3).replace('一','1').replace('二','2').replace('三','3');
                    plan.term=match.group(1)+"-"+match.group(2)+"-"+half;
                }
            } else if (cell.row==header) {
                for(int i=0;i<DAYS.length;i++) if (s.replaceFirst("^周","星期").replace("星期天","星期日").equals(DAYS[i])) days.put(cell.col,i+1);
            } else if (cell.col==axis && s.matches("(?:第)?\\d{1,2}(?:节)?")) {
                int number=Integer.parseInt(s.replaceAll("[第节]",""));
                if(number<1 || number>20) throw new IOException("课表节次超出 1–20 节。");
                periods.put(cell.row,number);
            } else if (cell.row>header && (s.contains("实践环节") || s.contains("网络课程"))) {
                plan.hasRemarks=true;
            }
        }
        if (days.size()<5 || new HashSet<>(days.values()).size()!=days.size() || !days.values().containsAll(Arrays.asList(1,2,3,4,5)) || !periods.containsValue(1))
            throw new IOException("星期或节次表头不完整。请使用学习通「下载课表」中的完整个人课表。");
        for (Cell cell:cells) {
            Integer day=days.get(cell.col), period=periods.get(cell.row);
            if (day==null || period==null || compact(cell.text).isEmpty()) continue;
            if (cell.rowSpan<1 || cell.colSpan!=1 || cell.rowSpan+period-1>20 ||
                    !Integer.valueOf(period+cell.rowSpan-1).equals(periods.get(cell.row+cell.rowSpan-1)))
                throw new IOException("课表里有无法定位的合并单元格，请检查节次。");
            plan.addCell(day,period,period+cell.rowSpan-1,cell.text);
        }
        if (plan.pieces.isEmpty()) throw new IOException("没有读到带周次的课程，原课表未改动。");
        plan.group(null);
        return plan;
    }

    // Report cells are kept intact so changing the preview cannot mutate the source.
    void group(String[][] times) {
        items.clear();
        Item previous=null;
        for (Item part:pieces.values()) {
            // Merge after expanding each week. A lunch or dinner break starts a fresh reminder.
            if (previous!=null && previous.week==part.week && previous.day==part.day &&
                    previous.last+1==part.first && !longBreak(previous.last,times) && previous.same(part)) {
                previous.last=part.last;
            } else {
                previous=new Item(part.week,part.day,part.first,part.last,part.name,part.room,part.note);
                items.add(previous);
            }
        }
    }

    static boolean longBreak(int previous,String[][] times) {
        if (times==null || times.length<=previous) return false;
        return java.time.temporal.ChronoUnit.MINUTES.between(java.time.LocalTime.parse(times[previous-1][1]),
                java.time.LocalTime.parse(times[previous][0]))>=30;
    }

    private static String compact(String s) {
        return s.replaceAll("[\\s\\u00a0\\u2000-\\u200b\\u3000\\ufeff]+","");
    }

    private void addCell(int day,int first,int last,String raw) throws IOException {
        if (raw.length()>16000) throw new IOException("单元格过长，已停止导入。");
        String cleaned = raw.replace("\r\n","\n").replace('\r','\n')
            .replaceAll("[\\t\\u00a0\\u2000-\\u200b\\u3000 ]+"," ").replaceAll(" *\\n *","\n").trim();
        String where = DAYS[day-1]+"第 "+first+" 节";
        for (String block:cleaned.split("\\n{2,}")) {
            if (block.trim().isEmpty()) continue;
            Matcher m=MARK.matcher(block);
            if (!m.find()) throw new IOException(where+" 缺少可识别的周次，请检查原表。");
            String[] lines=block.substring(0,m.start()).trim().split("\\n");
            String rawRoom=compact(block.substring(m.end()));
            Set<Integer> active=weeks(m.group(1));
            if (m.find()) throw new IOException(where+" 有多门课程没有分隔，请改用原始 .xls 文件。");
            int split=lines.length>=3?lines.length-2:1;
            for (int i=1;i<lines.length;i++) {
                String line=compact(lines[i]);
                if (line.matches("[\\p{L}]{1,8}校区")) { split=i; break; }
            }
            StringBuilder title=new StringBuilder();
            for (int i=0;i<split;i++) title.append(lines[i].trim());
            String name=title.toString().replace('(','（').replace(')','）');
            String room=rawRoom, note="";
            Matcher code=ROOM.matcher(room);
            if (code.matches()) {
                room=code.group(1);
                if (code.group(2).length()<=3) room=code.group(2)+"（"+room+"）";
                else note=code.group(2);
            }
            if (name.isEmpty() || name.length()>100 || room.length()>100 || note.length()>180)
                throw new IOException(where+" 课程名称或地点格式异常，请检查原表。");
            if (room.isEmpty()) {
                room="地点待确认";
                warnings.add(where+" "+name+" 未提供地点");
            }
            names.add(name);
            for (int week:active) {
                lastWeek=Math.max(lastWeek,week);
                lastPeriod=Math.max(lastPeriod,last);
                for (int slot=first;slot<=last;slot++) {
                    int key=week*1000+day*100+slot;
                    Item item=new Item(week,day,slot,slot,name,room,note);
                    Item old=pieces.put(key,item);
                    if (old!=null && !old.same(item)) {
                        throw new IOException("第 "+week+" 周"+DAYS[day-1]+"第 "+slot+" 节有两门课冲突，未覆盖原课表。");
                    }
                }
            }
        }
    }

    List<Lesson> expand(LocalDate monday, String[][] periods, int nextId, List<Lesson> existing) {
        if (monday.getDayOfWeek()!=DayOfWeek.MONDAY || periods.length<lastPeriod)
            throw new IllegalArgumentException("请核对第一周周一和作息时间");
        Map<String,Lesson> bySlot=new HashMap<>();
        for (Lesson c:existing) bySlot.put(c.date+"/"+c.first,c);
        List<Lesson> rows=new ArrayList<>();
        for (Item item:items) {
            String date=item.date(monday).toString();
            Lesson before=bySlot.get(date+"/"+item.first);
            if (before!=null) {
                String oldName=compact(before.name), newName=compact(item.name);
                boolean prefix=oldName.endsWith("…") && oldName.length()>2 &&
                    newName.startsWith(oldName.substring(0,oldName.length()-1));
                if (!oldName.equals(newName) && !prefix) before=null;
            }
            int id=before==null ? nextId++ : before.id;
            rows.add(new Lesson(id,date,item.first,item.last,item.name,item.room,item.note,
                    before!=null && before.muted,periods));
        }
        return rows;
    }
}
