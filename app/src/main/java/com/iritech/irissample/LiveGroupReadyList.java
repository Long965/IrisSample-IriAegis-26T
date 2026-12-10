package com.iritech.irissample;

import java.util.*;

/**
 * Bounded supervised review list; holds IDs/names/times only, never biometric templates.
 * A passed student stays until saved, removed, rejected or the check is reset.
 */
final class LiveGroupReadyList {
    static final class Entry {
        final String id,name;final long passed,seen;
        Entry(String id,String name,long passed,long seen){this.id=id;this.name=name;this.passed=passed;this.seen=seen;}
        boolean visible(long now){return now>=seen&&now-seen<=LiveGroupGate.FRESH_MS;}
    }
    private final Map<String,Entry> entries=new HashMap<>();
    private final Set<String> dismissed=new HashSet<>();
    void clear(){entries.clear();dismissed.clear();}
    void clearEvidence(){entries.clear();}
    void reject(String id){if(id!=null)entries.remove(id);}
    void remove(String id){entries.remove(id);dismissed.add(id);}
    void observe(String id,String name,boolean passed,long now){
        if(id==null||dismissed.contains(id))return;
        Entry old=entries.get(id);
        if(passed&&(old!=null||entries.size()<5))entries.put(id,new Entry(id,name,now,now));
        else if(old!=null)entries.put(id,new Entry(id,old.name,old.passed,now));
    }
    List<Entry> snapshot(long now){
        Iterator<Entry> it=entries.values().iterator();
        while(it.hasNext()){Entry e=it.next();if(now<e.passed)it.remove();}
        List<Entry> result=new ArrayList<>(entries.values());Collections.sort(result,(a,b)->a.id.compareTo(b.id));return result;
    }
    List<String> ids(long now){List<String> ids=new ArrayList<>();for(Entry e:snapshot(now))ids.add(e.id);return ids;}
}
