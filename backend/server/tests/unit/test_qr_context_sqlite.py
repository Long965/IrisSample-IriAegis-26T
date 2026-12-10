"""Synthetic HTTP/SQLite + mocked verifier, never real PAD/Face512/PG lock acceptance."""
import io
import json
import time
from uuid import uuid4
import pytest
from PIL import Image
from test_session_http_sqlite import actors
from test_student_sessions_sqlite import student_headers
from test_attendance_sessions import create, state


def policy(mode="BOTH"):
    return dict(contract="IRIAEGIS_CONTEXT_V1", mode=mode, lat=10., lon=106., radius_m=100.,
                bssids=["12:34:56:78:9a:bc", "12:34:56:78:9a:bd"], min_rssi=-70)


def signals():
    return dict(lat=10., lon=106., accuracy=5., age_ms=0, mock=False,
                bssid="12:34:56:78:9a:bd", rssi=-60, wifi_age_ms=0)


@pytest.fixture
def qr(actors, monkeypatch):
    from app import db
    from app.models import StudentFace512
    from app import qr_verification as verification
    class Model:
        sha256 = "a"*64
        def extract(self, image):
            return [1.]+[0.]*511, image.copy()
    class Verifier:
        capture_contract = verification.CAPTURE
        verification_contract = verification.VERIFICATION
        def is_available(self):
            return True
        def verify(self, **kwargs):
            return verification.BoundLiveness(**kwargs, verified_at_ms=int(time.time()*1000))
    monkeypatch.setattr(verification, "get_model", lambda _: Model())
    monkeypatch.setenv("FACE_MATCH_THRESHOLD_512", "0.75")
    actors["client"].application.extensions["qr_liveness_verifier"] = Verifier()
    class Limiter:
        def available(self): return True
        def allow(self, key, maximum, seconds): return True
    actors["client"].application.extensions["qr_rate_limiter"] = Limiter()
    db.session.add(StudentFace512(student_id="S1", embedding=[1.]+[0.]*511, model_sha256="a"*64, photo_sha256="b"*64))
    db.session.commit()
    actors["student"] = student_headers()
    return actors


def setup_exchange(a, mode="BOTH"):
    c = a["client"]
    sid = create(a).json["session"]["session_id"]
    assert state(a, sid, "OPEN", 0).status_code == 200
    r = c.put("/api/v1/subjects/OWN/context-policy", headers=a["teacher"], json={"expected_version": 0, "policy": policy(mode)})
    assert r.status_code == 200, r.json
    ticket = c.post(f"/api/v1/subjects/OWN/sessions/{sid}/qr/tickets", headers=a["teacher"], json={"expected_session_version": 1})
    assert ticket.status_code == 200, ticket.json
    event = str(uuid4())
    prepared = c.post("/api/v1/student/me/qr-check-ins/prepare", headers=a["student"], json={"ticket": ticket.json["ticket"], "client_event_id": event})
    assert prepared.status_code == 200, prepared.json
    return sid, ticket.json, prepared.json


def photo():
    buffer = io.BytesIO(); Image.new("RGB", (64, 64), "white").save(buffer, "JPEG")
    return buffer.getvalue()


def commit(a, exchange, evidence=None, image=None, headers=None):
    data = dict(exchange_id=exchange["exchange_id"], client_event_id=exchange["client_event_id"],
                evidence_kind="LOCAL_ACTIVE_PASSIVE_PHOTO_V1", context=json.dumps({"policy_version": 1, "signals": evidence if evidence is not None else signals()}))
    data["photo"] = (io.BytesIO(photo() if image is None else image), "capture.jpg")
    return a["client"].post("/api/v1/student/me/qr-check-ins", headers=headers or a["student"], data=data)


def test_default_capability_disabled_without_trusted_adapter_and_auth_required(actors):
    c=actors["client"]
    assert c.get("/api/v1/attendance/qr/capabilities").status_code == 401
    r=c.get("/api/v1/attendance/qr/capabilities", headers=actors["teacher"])
    assert r.status_code == 200 and r.json["enabled"] is False
    assert r.json["context_contract"] == "IRIAEGIS_CONTEXT_V1"
    sid=create(actors).json["session"]["session_id"];state(actors,sid,"OPEN",0)
    assert c.post(f"/api/v1/subjects/OWN/sessions/{sid}/qr/tickets",headers=actors["teacher"],json={"expected_session_version":1}).status_code==503


def test_policy_scope_optimistic_version_and_no_raw_audit(qr):
    from app.models import AuditEvent
    c=qr["client"];path="/api/v1/subjects/OWN/context-policy"
    assert c.put(path,headers=qr["other"],json={"expected_version":0,"policy":policy()}).status_code==403
    assert c.put(path,headers=qr["student"],json={"expected_version":0,"policy":policy()}).status_code in (401,403)
    assert c.put(path,headers=qr["teacher"],json={"expected_version":0,"policy":policy()}).status_code==200
    assert c.put(path,headers=qr["teacher"],json={"expected_version":0,"policy":policy()}).status_code==409
    bad=policy();bad["bssids"]*=2
    assert c.put(path,headers=qr["teacher"],json={"expected_version":1,"policy":bad}).status_code==422
    audit=AuditEvent.query.filter_by(action="CLASSROOM_CONTEXT_UPDATE").one()
    assert "12:34" not in str(audit.__dict__) and "106" not in str(audit.__dict__)


def test_success_retry_photo_context_binding_and_atomic_student_audit(qr):
    from app import db
    from app.models import SessionResult, AuditEvent
    from app.qr_models import StudentQrCommit
    sid,_,e=setup_exchange(qr)
    for status in (201,200):
        r=commit(qr,e);assert r.status_code==status,r.json;assert r.json["recorded"] and r.json["method"]=="QR_FACE"
    assert StudentQrCommit.query.count()==1 and SessionResult.query.count()==1
    assert db.session.get(SessionResult,(sid,"S1")).method=="FACE"
    assert AuditEvent.query.filter_by(action="STUDENT_QR_FACE_COMMIT",actor_type="STUDENT").count()==1
    assert commit(qr,e,image=photo()+b"changed").status_code==409
    changed=signals();changed["rssi"]=-61
    assert commit(qr,e,changed).status_code==409


@pytest.mark.parametrize("change,code",[(dict(mock=True),"MOCK_LOCATION"),(dict(lat=11.),"OUTSIDE_RADIUS"),
    (dict(age_ms=30001),"LOCATION_STALE"),(dict(accuracy=101.),"LOCATION_INACCURATE"),
    (dict(bssid="22:34:56:78:9a:bc"),"WIFI_MISMATCH"),(dict(rssi=-90),"WIFI_WEAK"),(dict(wifi_age_ms=30001),"WIFI_STALE")])
def test_context_rejected_before_any_result_or_success_audit(qr,change,code):
    from app.models import SessionResult, AuditEvent
    _,_,e=setup_exchange(qr)
    r=commit(qr,e,{**signals(),**change});assert r.status_code==422,r.json;assert r.json["error"]["code"]==code
    assert SessionResult.query.count()==0 and AuditEvent.query.filter_by(action="STUDENT_QR_FACE_COMMIT").count()==0


def test_any_wifi_fallback_never_bypasses_mock_gps(qr):
    _,_,e=setup_exchange(qr,"ANY")
    assert commit(qr,e,{**signals(),"lat":11.,"mock":True}).json["error"]["code"]=="MOCK_LOCATION"
    assert commit(qr,e,{**signals(),"lat":11.}).status_code==201


def test_tamper_close_policy_change_reassignment_and_student_binding(qr):
    from app import db
    from app.models import Subject
    c=qr["client"];sid,t,e=setup_exchange(qr)
    assert c.post("/api/v1/student/me/qr-check-ins/prepare",headers=qr["student"],json={"ticket":t["ticket"]+"x","client_event_id":str(uuid4())}).status_code==422
    other=student_headers("S2");assert commit(qr,e,headers=other).status_code==404
    db.session.get(Subject,"OWN").instructor_id="other";db.session.commit()
    assert commit(qr,e).status_code==409
    db.session.get(Subject,"OWN").instructor_id="teacher";db.session.commit()
    c.put("/api/v1/subjects/OWN/context-policy",headers=qr["teacher"],json={"expected_version":1,"policy":policy()})
    assert commit(qr,e).status_code==409
    assert state(qr,sid,"CLOSED",1).status_code==200
    assert commit(qr,e).status_code==409


def test_no_client_boolean_can_replace_trusted_liveness(qr,monkeypatch):
    from app.models import SessionResult
    _,_,e=setup_exchange(qr)
    adapter=qr["client"].application.extensions["qr_liveness_verifier"]
    monkeypatch.setattr(adapter,"verify",lambda **_:True)
    assert commit(qr,e).status_code==422
    assert SessionResult.query.count()==0


def test_expired_ticket_and_exchange_do_not_write(qr,monkeypatch):
    from app import qr_routes
    from app.models import SessionResult
    _,t,e=setup_exchange(qr)
    monkeypatch.setattr(qr_routes,"now_ms",lambda:t["expires_at_ms"]+1)
    r=qr["client"].post("/api/v1/student/me/qr-check-ins/prepare",headers=qr["student"],json={"ticket":t["ticket"],"client_event_id":str(uuid4())})
    assert r.status_code==422
    monkeypatch.setattr(qr_routes,"now_ms",lambda:e["expires_at_ms"]+1)
    assert commit(qr,e).status_code==409 and SessionResult.query.count()==0


def test_server_face_mismatch_rolls_back(qr,monkeypatch):
    from app import qr_verification
    from app.models import SessionResult, AuditEvent
    _,_,e=setup_exchange(qr)
    monkeypatch.setattr(qr_verification,"matches",lambda *args:False)
    assert commit(qr,e).status_code==422
    assert SessionResult.query.count()==0 and AuditEvent.query.filter_by(action="STUDENT_QR_FACE_COMMIT").count()==0


def test_shared_rate_limit_failure_blocks_before_biometric_verification(qr,monkeypatch):
    from app.models import SessionResult
    _,_,e=setup_exchange(qr)
    limiter=qr["client"].application.extensions["qr_rate_limiter"]
    monkeypatch.setattr(limiter,"allow",lambda *args:False)
    r=commit(qr,e);assert r.status_code==429 and SessionResult.query.count()==0


def test_session_override_invalidates_prior_inherited_policy(qr):
    _,_,e=setup_exchange(qr)
    r=qr["client"].put(f'/api/v1/subjects/OWN/sessions/{e["session_id"]}/context-policy',headers=qr["teacher"],json={"expected_version":0,"policy":policy("GPS")})
    assert r.status_code==200
    assert commit(qr,e).status_code==409
