package com.iritech.irissample;

import java.util.*;

/** Worker-confined identity inference cache. Tracking is only a short-lived continuity hint. */
final class LiveGroupFaceTracker {
    enum State { IDENTIFYING, SPOOF, BLINK, READY }
    interface Recognizer { GroupFaceMatcher.Match recognize() throws Exception; }
    private static final class Track {
        GroupFaceMatcher.Match match; int stable; long first,last; float x,y,size;
    }
    private final Map<Integer,Track> tracks=new HashMap<>();
    final LiveGroupReadyList ready=new LiveGroupReadyList();
    private long frame=-1;
    /** Consecutive same-identity frames needed before an identity is accepted. */
    int required=3;

    void clear(){tracks.clear();ready.clearEvidence();frame=-1;}
    /** Forget short-lived continuity only; students who already passed stay listed. */
    void drop(int id){tracks.remove(id);}
    void dropTracks(){tracks.clear();frame=-1;}
    void begin(Collection<Integer> visible,long now){
        if(now<=frame||visible==null||visible.size()>5
                ||new HashSet<>(visible).size()!=visible.size()){clear();return;}
        frame=now;tracks.keySet().retainAll(visible);
    }
    GroupFaceMatcher.Match identify(int id,float x,float y,float size,boolean usable,long now,Recognizer recognizer) throws Exception {
        if(id<0||!usable||now!=frame||!finite(x)||!finite(y)||!finite(size)||size<=0){rejectTrack(id);return unknown();}
        Track t=tracks.get(id);
        if(t!=null&&(now<t.last||now-t.last>LiveGroupGate.GAP_MS||now-t.first>LiveGroupGate.WINDOW_MS
                ||Math.hypot(x-t.x,y-t.y)>Math.max(size,t.size)*.8)){drop(id);t=null;}
        if(t==null){t=new Track();t.first=now;tracks.put(id,t);}
        t.last=now;t.x=x;t.y=y;t.size=size;
        if(t.stable>=required)return t.match;
        GroupFaceMatcher.Match found=recognizer.recognize();
        if(found==null||found.studentId==null||found.ambiguous){drop(id);return found==null?unknown():found;}
        if(t.match!=null&&!found.studentId.equals(t.match.studentId))ready.reject(t.match.studentId);
        t.stable=t.match!=null&&found.studentId.equals(t.match.studentId)?t.stable+1:1;
        t.match=found;return found;
    }
    boolean locked(int id){Track t=tracks.get(id);return t!=null&&t.stable>=required;}
    State state(int id,boolean usable,boolean passive,LiveGroupGate gate,long now){
        if(!usable)return State.IDENTIFYING;
        if(!passive)return State.SPOOF;
        if(!locked(id))return State.IDENTIFYING;
        return gate.green(id,now)?State.READY:State.BLINK;
    }
    private void rejectTrack(int id){Track old=tracks.remove(id);if(old!=null&&old.match!=null)ready.reject(old.match.studentId);}
    /** Check cached and newly inferred identities together; neither duplicate may borrow evidence. */
    boolean unique(List<GroupFaceMatcher.Match> matches){
        Set<String> ids=new HashSet<>();
        for(GroupFaceMatcher.Match m:matches)if(m.studentId!=null&&!ids.add(m.studentId)){clear();return false;}
        return true;
    }
    private GroupFaceMatcher.Match unknown(){return new GroupFaceMatcher.Match(null,null,false);}
    private boolean finite(float v){return !Float.isNaN(v)&&!Float.isInfinite(v);}
}
