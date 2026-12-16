package cn.xiaomeng.bell;

import cn.xiaomeng.bell.SchoolXls.Cell;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Run from the project root. Optional argument: a private workbook, read only in memory. */
public final class ReportTests {
    private static int checks;
    private static final LocalDate MONDAY=LocalDate.of(2024,12,23);
    private static final String[][] TIMES=new String[12][2];
    static {
        for(int i=0;i<TIMES.length;i++) {
            TIMES[i][0]=LocalTime.of(8+i,0).toString();
            TIMES[i][1]=LocalTime.of(8+i,45).toString();
        }
    }

    private static void check(boolean value,String message) {
        if(!value) throw new AssertionError(message);
        checks++;
    }

    private interface Attempt {void run() throws IOException;}
    private static void reject(Attempt attempt) {
        try {attempt.run();}
        catch(IOException | IllegalArgumentException expected){checks++;return;}
        throw new AssertionError("Bad input accepted at case "+(checks+1));
    }

    private static List<Cell> grid(Cell... values) {
        List<Cell> cells=new ArrayList<>();
        cells.add(new Cell(0,0,1,8,"2030—2031 学年第 二 学期"));
        cells.add(new Cell(1,0,1,1,"节 次"));
        for(int n=1;n<=7;n++) cells.add(new Cell(1,n,1,1,"星期"+"一二三四五六天".charAt(n-1)));
        for(int p=1;p<=12;p++) cells.add(new Cell(p+1,0,1,1,"第 "+p+" 节"));
        Collections.addAll(cells,values);
        return cells;
    }

    private static String block(String title,String campus,String weeks,String room) {
        return title+"\n"+campus+"\n教师【"+weeks+"周】\n"+room+"\n";
    }
    private static Cell subject(int day,int period,int span,String value){
        return new Cell(period+1,day,span,1,value);
    }
    private static void weekRules() throws IOException {
        check(SchoolReport.weeks("第1–6（单）周、 6，8,8").equals(
                new TreeSet<>(Arrays.asList(1,3,5,6,8))),"odd and duplicates");
        check(SchoolReport.weeks("1~7双；9至12（双）周").equals(
                new TreeSet<>(Arrays.asList(2,4,6,10,12))),"even and separators");
        check(SchoolReport.weeks("32周").equals(Collections.singleton(32)),"last accepted week");
        for(String invalid:new String[]{"","0","33","2-1","1,,2","1-1(双)","1-,2","每周","3(甲)"})
            reject(()->SchoolReport.weeks(invalid));
    }

    private static void campusAndDates() throws IOException {
        String odd=block("测\n试甲(一)","东校区","1-3(单)","东-2-301-综合实验中心");
        String even=block("测试乙","西校区","1-3(双)","西-3-302-操场");
        List<Cell> cells=grid(subject(7,1,3,(odd+"\n"+even).replace("\n","\r\n")),
                subject(3,5,2,"测试丙\n南校区\n教师[2周]\n"));
        cells.add(new Cell(15,1,1,7,"网络课程"));
        Collections.reverse(cells);
        SchoolReport report=SchoolReport.parse(cells);
        check(report.term.equals("2030-2031-2") && report.hasRemarks,"term and remarks");
        check(report.items.size()==4 && report.names.size()==3,"multi-course cell");
        check(report.lastWeek==3 && report.lastPeriod==6,"bounds");
        check(report.warnings.size()==1,"missing room warning");
        List<Lesson> rows=report.expand(MONDAY,TIMES,51,Collections.emptyList());
        Lesson first=rows.get(0), second=rows.get(1), third=rows.get(2);
        check(first.date.equals("2024-12-29") && first.first==1 && first.last==3,"Sunday span");
        check(first.name.equals("测试甲（一）") && first.note.equals("综合实验中心")
                && first.room.equals("东-2-301"),"room and wrapped title");
        check(second.date.equals("2025-01-01") && second.room.contains("待确认"),"New Year");
        check(third.date.equals("2025-01-05") && third.room.equals("操场（西-3-302）"),"even campus");
        check(rows.get(3).date.equals("2025-01-12"),"third week Sunday");
        reject(()->report.expand(MONDAY.plusDays(1),TIMES,1,Collections.emptyList()));
        reject(()->report.expand(MONDAY,Arrays.copyOf(TIMES,5),1,Collections.emptyList()));
    }

    private static void pieces() throws IOException {
        String a=block("测试甲","东校区","1-2","甲室");
        String a1=block("测试甲","东校区","1","甲室");
        String b=block("测试乙","西校区","2","乙室");
        String moved=block("测试甲","东校区","1","丙室");
        SchoolReport plan=SchoolReport.parse(grid(
                subject(1,1,1,a),subject(1,2,1,a1+"\n"+b),subject(1,2,1,a1),
                subject(1,3,1,moved),subject(3,4,2,a1),subject(3,8,2,a1)));
        check(plan.items.size()==6,"no assumed lunch before selecting times");
        String[][] custom=TIMES.clone();
        custom[4]=new String[]{"12:20","12:45"};
        custom[8]=new String[]{"16:20","16:45"};
        plan.group(custom);
        check(plan.items.size()==8,"merge only matching weeks and rooms");
        List<Lesson> rows=plan.expand(MONDAY,TIMES,100,Collections.emptyList());
        check(rows.get(0).first==1 && rows.get(0).last==2,"join adjacent duplicates");
        check(rows.get(1).first==3 && rows.get(1).room.equals("丙室"),"room change splits");
        for(int k=2;k<=5;k++) check(rows.get(k).first==rows.get(k).last,"split around meal breaks");
        check(rows.get(6).first==1 && rows.get(6).last==1 && rows.get(7).name.equals("测试乙"),
                "partially repeated course in second week");
        Lesson old=rows.get(0);
        rows.set(0,new Lesson(old.id,old.date,old.first,old.last,old.name,"原地点","",true,TIMES));
        List<Lesson> again=plan.expand(MONDAY,TIMES,200,rows);
        for(int i=0;i<again.size();i++) {
            check(again.get(i).id==rows.get(i).id && again.get(i).muted==(i==0),"stable identity/mute");
        }
        check(again.get(0).room.equals("甲室"),"refresh room but retain mute");
        SchoolReport changed=SchoolReport.parse(grid(subject(1,1,1,a1),subject(2,2,1,b)));
        List<Lesson> mixed=changed.expand(MONDAY,TIMES,300,again);
        check(mixed.get(0).id==100 && mixed.get(0).muted && mixed.get(1).id==300 && !mixed.get(1).muted,
                "retained and new IDs");
    }

    private static void badReports() throws IOException {
        String a=block("测试甲","东校区","1","甲室");
        String b=block("测试乙","西校区","1","乙室");
        reject(()->SchoolReport.parse(Collections.emptyList()));
        reject(()->SchoolReport.parse(grid()));
        reject(()->SchoolReport.parse(grid(subject(1,1,2,a),subject(1,2,1,b))));
        reject(()->SchoolReport.parse(grid(subject(1,1,1,a+"\n"+b))));
        reject(()->SchoolReport.parse(grid(subject(1,1,1,a+b))));
        reject(()->SchoolReport.parse(grid(subject(1,1,1,"缺少周次"))));
        reject(()->SchoolReport.parse(grid(subject(1,12,2,a))));
        reject(()->SchoolReport.parse(grid(new Cell(2,1,1,2,a))));
        reject(()->SchoolReport.parse(grid(new Cell(15,0,1,1,"21"),subject(1,1,1,a))));
        List<Cell> weekdays=grid(subject(5,1,1,a),new Cell(14,0,1,1,"13"),new Cell(14,4,1,1,a));
        weekdays.removeIf(c->c.row==1 && c.col>=6);
        check(SchoolReport.parse(weekdays).lastPeriod==13,"five-day school with evening lessons");
        List<Cell> partial=grid(subject(1,1,1,a));
        partial.remove(2);
        reject(()->SchoolReport.parse(partial));
    }

    // The original four weeks live outside the test. Read only flat course objects with known fields.
    private static String field(String row,String name) {
        Matcher m=Pattern.compile("\""+name+"\"\\s*:\\s*(?:\"([^\"]*)\"|(\\d+))").matcher(row);
        if(!m.find()) throw new AssertionError("Baseline structure changed");
        return m.group(1)==null ? m.group(2):m.group(1);
    }

    private static String normalizedName(String s) {
        return s.replace('(','（').replace(')','）').replaceAll("\\s+","");
    }

    private static void compare(SchoolReport plan,Path path) throws IOException {
        String json=new String(Files.readAllBytes(path),StandardCharsets.UTF_8);
        Matcher m=Pattern.compile("\\{[^{}]*\"date\"[^{}]*}").matcher(json);
        Map<String,String> expected=new TreeMap<>();
        while(m.find()){
            String row=m.group();
            String slot=field(row,"date")+"/"+field(row,"first")+"/"+field(row,"last");
            check(expected.put(slot,row)==null,"baseline duplicate");
        }
        check(!expected.isEmpty(),"empty baseline");
        LocalDate start=LocalDate.parse(expected.keySet().iterator().next().substring(0,10))
                .with(DayOfWeek.MONDAY).minusWeeks(15);
        List<Lesson> all=plan.expand(start,TIMES,1,Collections.emptyList());
        int compared=0, unknown=0, resolved=0, unexpected=0, mismatchedRooms=0, mismatchedNames=0;
        for(int i=0;i<plan.items.size();i++){
            SchoolReport.Item item=plan.items.get(i);
            if(item.week<16 || item.week>19) continue;
            Lesson row=all.get(i);
            String source=expected.remove(row.date+"/"+row.first+"/"+row.last);
            if(source==null) {unexpected++; continue;}
            String prev=field(source,"room");
            String title=normalizedName(field(source,"name"));
            String name=normalizedName(row.name);
            if(title.endsWith("…") ? !name.startsWith(title.substring(0,title.length()-1)) : !title.equals(name))
                mismatchedNames++;
            compared++;
            if(prev.contains("待确认")){
                unknown++;
                if(!row.room.contains("待确认") && !row.room.isEmpty() && !row.room.contains("…")
                    && (!prev.contains("…") || row.room.startsWith(prev.split("…")[0]))) resolved++;
            } else if(!prev.equals(row.room)) mismatchedRooms++;
        }
        System.out.println("Weeks 16-19: matched="+compared+" missing="+expected.size()
                +" unexpected="+unexpected+" changed rooms="+mismatchedRooms+" changed names="+mismatchedNames+
                " resolved="+resolved+"/"+unknown);
        check(expected.isEmpty() && unexpected==0 && compared>0,"slot mismatch");
        check(mismatchedRooms==0 && resolved==unknown,"room mismatch");
        check(mismatchedNames==0,"name mismatch");
    }

    private static void inspect(Path file) throws IOException {
        SchoolReport report=SchoolReport.parse(SchoolXls.read(Files.readAllBytes(file)));
        int[] counts=new int[report.lastWeek];
        for(SchoolReport.Item item:report.items) counts[item.week-1]++;
        System.out.println("term="+report.term+" lastPeriod="+report.lastPeriod+" lastWeek="+report.lastWeek+
                " total="+report.items.size()+" weekly="+Arrays.toString(counts)+" warnings="+report.warnings.size());
        Path baseline=Paths.get("courses.json");
        if(!Files.isRegularFile(baseline))baseline=Paths.get("上课提醒","courses.json");
        if(Files.isRegularFile(baseline))compare(report,baseline);
    }

    public static void main(String[] args) throws IOException {
        weekRules();
        campusAndDates();
        pieces();
        badReports();
        if(args.length==1)inspect(Paths.get(args[0]));
        System.out.println("PASS "+checks+" report checks");
    }
}
