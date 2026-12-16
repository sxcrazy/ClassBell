package cn.xiaomeng.bell;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 只在第一次使用时从 APK 中读取课表。以后的调整留在本机。 */
final class Schedule {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String STORE = "timetable";
    LocalDate monday;
    int weekCount;
    String term;
    int lead, nextId;
    boolean enabled;
    String[][] periods;
    final java.util.Set<Integer> grouped=new java.util.HashSet<>();
    final List<Lesson> courses = new ArrayList<>();

    static Schedule load(Context context) {
        try {
            String raw = context.getSharedPreferences(STORE, 0).getString("json", null);
            if (raw == null) {
                try (InputStream input = context.getAssets().open("courses.json");
                     ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                    int n;
                    byte[] bytes = new byte[4096];
                    while ((n = input.read(bytes)) != -1) buffer.write(bytes, 0, n);
                    raw = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
                }
            }
            return new Schedule(new JSONObject(raw));
        } catch (Exception e) {
            throw new IllegalStateException("无法载入本机课表", e);
        }
    }

    Schedule(JSONObject data) throws JSONException {
        monday = LocalDate.parse(data.optString("monday",LocalDate.now(ZONE).with(java.time.DayOfWeek.MONDAY).toString()));
        weekCount = data.optInt("weekCount",0);
        term = data.optString("term","");
        enabled = data.optBoolean("enabled", true);
        lead = data.getInt("lead");
        nextId = data.optInt("nextId", 1);
        JSONArray times = data.getJSONArray("periods");
        periods = new String[times.length()][2];
        for (int i=0; i<periods.length; ++i) {
            JSONArray pair = times.getJSONArray(i);
            periods[i][0] = pair.getString(0);
            periods[i][1] = pair.getString(1);
        }
        JSONArray rows = data.getJSONArray("courses");
        for (int i=0; i<rows.length(); ++i) {
            JSONObject row = rows.getJSONObject(i);
            int id = row.optInt("id", i + 1);
            nextId = Math.max(id + 1, nextId);
            if (row.optBoolean("grouped",false)) grouped.add(id);
            courses.add(new Lesson(id, row.getString("date"), row.getInt("first"), row.getInt("last"),
                row.getString("name"), row.getString("room"), row.optString("note", ""),
                row.optBoolean("muted", false), periods));
        }
        courses.sort(Comparator.comparingLong(c -> c.start));
    }

    JSONObject json() throws JSONException {
        JSONArray times = new JSONArray(), rows = new JSONArray();
        for (String[] p : periods) times.put(new JSONArray().put(p[0]).put(p[1]));
        for (Lesson c : courses) {
            rows.put(new JSONObject().put("id", c.id).put("date", c.date)
                .put("name", c.name).put("room", c.room).put("note", c.note)
                .put("grouped", grouped.contains(c.id)).put("first", c.first).put("last", c.last).put("muted", c.muted));
        }
        return new JSONObject().put("enabled", enabled).put("lead", lead)
                .put("monday",monday.toString()).put("weekCount",weekCount).put("term",term)
                .put("nextId", nextId).put("periods", times).put("courses", rows);
    }

    static boolean canUndo(Context context) {
        return context.getSharedPreferences(STORE,0).contains("beforeImport");
    }

    void replace(Context context, SchoolReport report, LocalDate start, String[][] times) {
        try {
            JSONObject before=json();
            Schedule updated=new Schedule(before);
            updated.monday=start;
            updated.weekCount=report.lastWeek;
            updated.term=report.term;
            updated.periods=times;
            updated.courses.clear();
            updated.grouped.clear();
            report.group(times);
            updated.courses.addAll(report.expand(start,times,nextId,courses));
            for (Lesson c:updated.courses) {
                updated.grouped.add(c.id);
                updated.nextId=Math.max(updated.nextId,c.id+1);
            }
            context.getSharedPreferences(STORE,0).edit().putString("beforeImport",before.toString())
                    .putString("json",updated.json().toString()).apply();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    void undo(Context context) {
        android.content.SharedPreferences prefs=context.getSharedPreferences(STORE,0);
        String previous=prefs.getString("beforeImport",null);
        if(previous==null) return;
        try {
            Schedule restored=new Schedule(new JSONObject(previous));
            restored.nextId=Math.max(restored.nextId,nextId);
            prefs.edit().putString("json",restored.json().toString()).remove("beforeImport").apply();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    // Only re-group unedited imports. Manual rows and per-class changes remain independent.
    void applyTimes(String[][] times) {
        List<Lesson> result=new ArrayList<>();
        for (Lesson c:courses) {
            if (!grouped.contains(c.id)) {
                result.add(new Lesson(c.id,c.date,c.first,c.last,c.name,c.room,c.note,c.muted,times));
                continue;
            }
            for (int first=c.first;first<=c.last;) {
                int end=first;
                while(end<c.last && !SchoolReport.longBreak(end,times)) end++;
                Lesson last=result.isEmpty()?null:result.get(result.size()-1);
                boolean merge=last!=null && grouped.contains(last.id) && last.date.equals(c.date)
                        && last.last+1==first && !SchoolReport.longBreak(last.last,times)
                        && c.name.equals(last.name) && c.room.equals(last.room)
                        && c.note.equals(last.note) && c.muted==last.muted;
                int id=merge?last.id:first==c.first?c.id:nextId++;
                if (merge) result.remove(result.size()-1);
                grouped.add(id);
                result.add(new Lesson(id,c.date,merge?last.first:first,end,c.name,c.room,c.note,c.muted,times));
                first=end+1;
            }
        }
        periods=times;
        courses.clear();
        courses.addAll(result);
    }

    void save(Context context) {
        try {
            context.getSharedPreferences(STORE, 0).edit().putString("json", json().toString()).apply();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    Lesson next(long now) {
        for (Lesson c : courses) if (c.end > now) return c;
        return null;
    }

    List<Lesson> on(LocalDate date) {
        List<Lesson> day = new ArrayList<>();
        for (Lesson c : courses) if (c.date.equals(date.toString())) day.add(c);
        return day;
    }
}
