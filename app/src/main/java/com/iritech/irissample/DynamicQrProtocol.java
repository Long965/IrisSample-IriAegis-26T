package com.iritech.irissample;

import java.util.UUID;

/** Proposed wire contract. Parsing a QR is never attendance authorization. */
final class DynamicQrProtocol {
    static final String PROTOCOL="IRIAEGIS_QR_V1", VERIFICATION="SERVER_FACE512_LIVENESS_V1";
    static final String CAPTURE="LOCAL_ACTIVE_PASSIVE_PHOTO_V1", PREFIX="IRIAEGIS-CHECKIN:1:";
    private DynamicQrProtocol() { }
    static final class Capabilities { String protocol,capture_contract,verification_contract,context_contract; boolean enabled; }
    static final class ContextEnvelope {
        final int policy_version;final AttendanceContextPolicy.Evidence signals;
        ContextEnvelope(int version,AttendanceContextPolicy.Evidence signals){policy_version=version;this.signals=signals;}
    }
    static final class ContextResponse { boolean configured;int version;AttendanceContextPolicy.RemotePolicy policy; }
    static final class ContextUpdate {
        final int expected_version;final java.util.Map<String,Object> policy;
        ContextUpdate(int version,AttendanceContextPolicy.Policy p){
            expected_version=version;policy=new java.util.LinkedHashMap<>();policy.put("contract",p.contract);policy.put("mode",p.mode.name());
            policy.put("lat",p.lat);policy.put("lon",p.lon);policy.put("radius_m",p.radius_m);policy.put("bssids",p.bssids);policy.put("min_rssi",p.min_rssi);
        }
    }
    static final class TicketRequest {
        final int expected_session_version;
        TicketRequest(int version){if(version<1)throw new IllegalArgumentException();expected_session_version=version;}
    }
    static final class Ticket {
        String protocol,subject_id,session_id,ticket; int session_version;
        long server_time_ms,expires_at_ms;
    }
    static final class PrepareRequest {
        final String ticket,client_event_id;
        PrepareRequest(String token,String event){ticket=token(token);client_event_id=uuid(event);}
    }
    static final class Exchange {
        AttendanceContextPolicy.RemotePolicy context_policy;
        String protocol,verification_contract,subject_id,session_id,student_id,exchange_id,client_event_id;
        long server_time_ms,expires_at_ms;
    }
    static final class Receipt {
        String protocol,verification_contract,subject_id,session_id,student_id,exchange_id,client_event_id,method,status;
        boolean recorded;
    }
    static boolean supported(Capabilities c){return c!=null&&c.enabled&&PROTOCOL.equals(c.protocol)
            &&CAPTURE.equals(c.capture_contract)&&VERIFICATION.equals(c.verification_contract)&&AttendanceContextPolicy.CONTRACT.equals(c.context_contract);}
    static String token(String value){
        if(value==null||!value.matches("[A-Za-z0-9_.-]{32,768}"))throw new IllegalArgumentException("Unsupported QR ticket");
        return value;
    }
    static String parse(String value){
        if(value==null||!value.startsWith(PREFIX)||value.length()>PREFIX.length()+768)throw new IllegalArgumentException("Unsupported QR");
        return token(value.substring(PREFIX.length()));
    }
    static String uuid(String value){
        if(value==null||!value.matches("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}"))throw new IllegalArgumentException("Invalid event");
        return UUID.fromString(value).toString();
    }
    static String id(String value){
        if(value==null||value.trim().isEmpty()||value.length()>255||value.matches("(?s).*[\\p{Cntrl}].*"))throw new IllegalArgumentException("Invalid binding");
        return value;
    }
    /** The measured full round trip is subtracted conservatively. No reliance on the phone wall clock. */
    static long deadline(long server,long expires,long sent,long received,long minimumTtl,long maximumTtl){
        if(server<1||expires<=server||sent<0||received<sent)throw new IllegalArgumentException("Invalid clock");
        long ttl=expires-server,rtt=received-sent;
        if(ttl<minimumTtl||ttl>maximumTtl||rtt>=ttl||received>Long.MAX_VALUE-(ttl-rtt))throw new IllegalArgumentException("Expired ticket");
        return received+ttl-rtt;
    }
    static long validateTicket(Ticket t,String subject,String session,int version,long sent,long received){
        if(t==null||!PROTOCOL.equals(t.protocol)||!subject.equals(t.subject_id)||!session.equals(t.session_id)
                ||version!=t.session_version)throw new IllegalArgumentException("Wrong ticket binding");
        token(t.ticket);return deadline(t.server_time_ms,t.expires_at_ms,sent,received,15000,30000);
    }
    static long validateExchange(Exchange e,String student,String event,long sent,long received){
        if(e==null||!PROTOCOL.equals(e.protocol)||!VERIFICATION.equals(e.verification_contract)
                ||!student.equals(e.student_id)||!event.equals(e.client_event_id))throw new IllegalArgumentException("Wrong exchange binding");
        uuid(e.exchange_id);id(e.subject_id);id(e.session_id);
        if(e.context_policy==null||!e.context_policy.valid())throw new IllegalArgumentException("Missing server classroom policy");
        return deadline(e.server_time_ms,e.expires_at_ms,sent,received,1,120000);
    }
    static void validateReceipt(Receipt r,Exchange e){
        if(r==null||e==null||!PROTOCOL.equals(r.protocol)||!VERIFICATION.equals(r.verification_contract)||!r.recorded
                ||!"QR_FACE".equals(r.method)||!("ON_TIME".equals(r.status)||"LATE".equals(r.status))
                ||!e.student_id.equals(r.student_id)||!e.subject_id.equals(r.subject_id)||!e.session_id.equals(r.session_id)
                ||!e.exchange_id.equals(r.exchange_id)||!e.client_event_id.equals(r.client_event_id))
            throw new IllegalArgumentException("Unverified receipt");
    }
}
