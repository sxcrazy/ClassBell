package cn.xiaomeng.bell;

import java.time.LocalTime;
import java.util.Arrays;

/** Minute arithmetic is deliberately bounded to one day, without midnight wraparound. */
final class BellTimes {
    static final int MAX=20;
    static final String[] NAMES={"上午","下午","晚上"};
    int duration=45, rest=10;
    final int[] start={480,840,1140};
    final int[] count={4,4,0};
    boolean changed;
    private final String[][] original;

    static int minutes(String time) { return LocalTime.parse(time).toSecondOfDay()/60; }
    static String time(int value) { return LocalTime.of(value/60,value%60).toString(); }

    BellTimes(String[][] current) {
        original=current;
        if (current.length==0) return;
        int length=minutes(current[0][1])-minutes(current[0][0]);
        if (length>0 && length<=180) duration=length;
        Arrays.fill(count,0);
        boolean foundRest=false;
        int group=0;
        for (int i=0;i<current.length;i++) {
            int at=minutes(current[i][0]);
            int gap=i==0?0:at-minutes(current[i-1][1]);
            if (at>=17*60+45 && (i==0 || gap>=30)) group=2;
            else if (group==0 && (i==0 && at>=12*60 || gap>=30 && at>=11*60+30)) group=1;
            else if (i>0 && !foundRest && gap>=0 && gap<=60) {rest=gap;foundRest=true;}
            if (count[group]++==0) start[group]=at;
        }
    }

    int[] snapshot() {
        return new int[]{duration,rest,start[0],start[1],start[2],count[0],count[1],count[2]};
    }

    void restore(int[] data) {
        if (data==null || data.length!=8) return;
        duration=data[0]; rest=data[1];
        java.lang.System.arraycopy(data,2,start,0,3);
        java.lang.System.arraycopy(data,5,count,0,3);
        changed=true;
    }

    static int required(Schedule s) {
        int min=1;
        for (Lesson lesson:s.courses) min=Math.max(min,lesson.last);
        return min;
    }

    String[][] result(int min) {
        if (!changed && original.length>=min) return original;
        int n=count[0]+count[1]+count[2];
        if (n<min) throw new IllegalArgumentException("课表用到了第 "+min+" 节，请增加节数。");
        if (n>MAX) throw new IllegalArgumentException("一天最多排 "+MAX+" 节，请减少节数。");
        if (duration<1 || duration>180 || rest<0 || rest>60)
            throw new IllegalArgumentException("每节 1 到 180 分钟，课间 0 到 60 分钟。");
        int index=0, end=0;
        String[][] times=new String[n][2];
        for (int group=0;group<3;group++) {
            if (count[group]<0) throw new IllegalArgumentException("节数不能为负数");
            if (count[group]==0) continue;
            int at=start[group];
            if (at<end) throw new IllegalArgumentException(NAMES[group]+"第一节太早，上一段到 "+time(end)+" 才结束。");
            for(int j=0;j<count[group];j++) {
                end=at+duration;
                if (end>=1440) throw new IllegalArgumentException(NAMES[group]+"排到了第二天，请减少节数或提前开始。");
                times[index++]=new String[]{time(at),time(end)};
                at=end+rest;
            }
        }
        return times;
    }

    // For a new import, suggest missing periods without changing any saved row.
    static String[][] extend(String[][] times,int min) {
        if (times.length>=min) return times;
        BellTimes rule=new BellTimes(times);
        String[][] more=Arrays.copyOf(times,min);
        for (int i=times.length;i<min;i++) {
            int prev=minutes(more[i-1][1]);
            int at=prev+rule.rest;
            if (prev<13*60 && at+rule.duration>13*60) at=14*60;
            if (prev<18*60 && at+rule.duration>18*60) at=19*60;
            if (at+rule.duration>=1440) return times;
            more[i]=new String[]{time(at),time(at+rule.duration)};
        }
        return more;
    }
}
