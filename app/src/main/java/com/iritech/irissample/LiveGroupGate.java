package com.iritech.irissample;

import java.util.*;

/** Per-frame ephemeral evidence, not a persisted liveness certificate. Worker-thread confined. */
final class LiveGroupGate {
    static final long FRESH_MS=1200, GAP_MS=1500, WINDOW_MS=8000;
    static final class Observation {
        final int track;final String student;final boolean real;final Float left,right;
        final float x,y,size;
        Observation(int track,String student,boolean real,Float left,Float right,float x,float y,float size){
            this.track=track;this.student=student;this.real=real;this.left=left;this.right=right;this.x=x;this.y=y;this.size=size;
        }
    }
    private static final class Track {
        String student;long start,last,closedAt;int stable,open,closed,phase;boolean blink;float x,y,size;
    }
    private final Map<Integer,Track> tracks=new HashMap<>();
    private final float openThreshold,closedThreshold;private final boolean strict;
    LiveGroupGate(){this(LivenessLogic.EYE_OPEN_THRESHOLD,LivenessLogic.EYE_CLOSED_THRESHOLD,false);}
    LiveGroupGate(float open,float closed){this(open,closed,true);}
    private LiveGroupGate(float open,float closed,boolean strict){
        if(!(open>closed&&open<=1&&closed>=0))throw new IllegalArgumentException();
        openThreshold=open;closedThreshold=closed;this.strict=strict;
    }
    private long last=-1;private int visible;
    void clear(){tracks.clear();last=-1;visible=0;}
    void frame(List<Observation> rows,long now){
        if(now<=last){clear();return;}last=now;
        if(rows==null||rows.isEmpty()||rows.size()>5){clear();return;}
        visible=rows.size();Set<Integer> seen=new HashSet<>();Set<String> identities=new HashSet<>();
        for(Observation row:rows)if(!seen.add(row.track)||row.student!=null&&!identities.add(row.student)){clear();return;}
        tracks.keySet().retainAll(seen);
        for(Observation row:rows){
            if(row.track<0||row.student==null||!row.real||!eye(row.left)||!eye(row.right)||!finite(row.x)||!finite(row.y)||!finite(row.size)||row.size<=0){tracks.remove(row.track);continue;}
            Track t=tracks.get(row.track);
            if(t==null||!row.student.equals(t.student)||now-t.last>GAP_MS||now-t.start>WINDOW_MS
                    ||Math.hypot(row.x-t.x,row.y-t.y)>Math.max(row.size,t.size)*.8){
                t=new Track();t.student=row.student;t.start=now;tracks.put(row.track,t);
            }
            t.last=now;t.x=row.x;t.y=row.y;t.size=row.size;t.stable++;
            boolean opened=strict?row.left>openThreshold&&row.right>openThreshold:row.left>=openThreshold&&row.right>=openThreshold;
            boolean closed=strict?row.left<closedThreshold&&row.right<closedThreshold:row.left<=closedThreshold&&row.right<=closedThreshold;
            if(!t.blink){
                if(t.phase==0){t.open=opened?t.open+1:0;if(t.open>=2){t.phase=1;t.open=0;}}
                else if(t.phase==1){if(closed){t.closedAt=now;t.phase=2;}}
                else if(now-t.closedAt>2000){t.phase=0;t.open=0;t.closed=0;}
                else {t.open=opened?t.open+1:0;if(t.open>=2&&now-t.closedAt>=60)t.blink=true;}
            }
        }
    }
    private boolean eye(Float value){return value!=null&&!Float.isNaN(value)&&!Float.isInfinite(value)&&value>=0&&value<=1;}
    private boolean finite(float value){return !Float.isNaN(value)&&!Float.isInfinite(value);}
    boolean green(int track,long now){Track t=tracks.get(track);return t!=null&&t.stable>=3&&t.blink&&now>=t.last&&now-t.last<=FRESH_MS&&now-t.start<=WINDOW_MS;}
    List<String> ready(long now){
        List<String> ids=new ArrayList<>();if(visible<1||tracks.size()!=visible)return ids;
        for(var entry:tracks.entrySet()){if(!green(entry.getKey(),now))return Collections.emptyList();ids.add(entry.getValue().student);}
        Collections.sort(ids);return ids;
    }
}
