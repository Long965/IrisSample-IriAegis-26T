"""Synthetic HTTP/SQLite only. No production writes, hardware or PG lock proof."""
import io
from datetime import datetime, timedelta
from uuid import uuid4
from PIL import Image
import pytest
from test_session_http_sqlite import actors
from test_student_sessions_sqlite import student_headers as create_student_headers
from test_attendance_sessions import create, state

def student_headers(student_id):
    from app.models import StudentAccount
    from app.auth import create_student_token
    account=StudentAccount.query.filter_by(student_id=student_id).first()
    return {"Authorization":"Bearer "+create_student_token(account)} if account else create_student_headers(student_id)


def opened(actors):
    sid=create(actors).json["session"]["session_id"]
    assert state(actors,sid,"OPEN",0).status_code==200
    return sid


def photo():
    out=io.BytesIO();Image.new("RGB",(64,64),"gray").save(out,"JPEG");return out.getvalue()


def submit(actors,sid,ident=None,kind="ATTENDANCE",headers=None):
    return actors["client"].post("/api/v1/student/me/exceptions",headers=headers or student_headers("S1"),data={
        "request_id":ident or str(uuid4()),"subject_id":"OWN","session_id":sid,"kind":kind,
        "reason":"Synthetic exception reason","photo":(io.BytesIO(photo()),"evidence.jpg")})


def decision(actors,ident,sid,**overrides):
    body=dict(event_id=str(uuid4()),decision="APPROVED",note="Reviewed synthetic evidence",status="ON_TIME",expected_result_version=0,expected_session_version=1)
    body.update(overrides)
    return actors["client"].post(f"/api/v1/subjects/OWN/exceptions/{ident}/decision",headers=actors["teacher"],json=body),body


def test_cross_device_exception_manual_atomic_history_and_retry(actors):
    from app.models import SessionResult,SessionResultEvent,AuditEvent
    from app.collaboration_models import RemoteExceptionDecision
    c=actors["client"];sid=opened(actors);ident=str(uuid4())
    first=submit(actors,sid,ident);assert first.status_code==201
    assert submit(actors,sid,ident).status_code==200
    assert SessionResult.query.count()==0
    assert c.get("/api/v1/student/me/exceptions",headers=student_headers("S1")).json["items"][0]["status"]=="PENDING"
    assert c.get("/api/v1/subjects/OWN/exceptions",headers=actors["teacher"]).json["items"][0]["request_id"]==ident
    assert c.get(f"/api/v1/subjects/OWN/exceptions/{ident}/evidence",headers=actors["other"]).status_code==403
    evidence=c.get(f"/api/v1/subjects/OWN/exceptions/{ident}/evidence",headers=actors["teacher"])
    assert evidence.status_code==200 and evidence.headers["Cache-Control"]=="no-store"
    result,body=decision(actors,ident,sid);assert result.status_code==201
    assert SessionResult.query.one().method=="MANUAL"
    assert SessionResultEvent.query.one().after_method=="MANUAL"
    assert RemoteExceptionDecision.query.count()==1
    assert c.post(f"/api/v1/subjects/OWN/exceptions/{ident}/decision",headers=actors["teacher"],json=body).status_code==200
    assert decision(actors,ident,sid)[0].status_code==409
    assert RemoteExceptionDecision.query.count()==1 and AuditEvent.query.filter_by(action="EXCEPTION_APPROVED").count()==1


def test_exception_ownership_roster_pending_bounds_closed_and_face_no_template(actors):
    from app.models import SessionResult,StudentFace512
    c=actors["client"];sid=opened(actors)
    assert submit(actors,sid,headers=student_headers("S2")).status_code==409
    ident=submit(actors,sid,kind="FACE_UPDATE").json["request_id"]
    assert decision(actors,ident,sid,status=None)[0].status_code==201
    assert SessionResult.query.count()==StudentFace512.query.count()==0
    for _ in range(3):assert submit(actors,sid).status_code==201
    assert submit(actors,sid).status_code==429
    assert c.get("/api/v1/student/me/exceptions",headers=student_headers("S2")).json["items"]==[]
    state(actors,sid,"CLOSED",1)
    assert submit(actors,sid).status_code==409


def test_exception_result_version_failure_rolls_back_and_rejection(actors):
    from app.collaboration_models import RemoteExceptionDecision
    from app.models import SessionResult
    sid=opened(actors);ident=submit(actors,sid).json["request_id"]
    assert decision(actors,ident,sid,expected_result_version=8)[0].status_code==409
    assert RemoteExceptionDecision.query.count()==SessionResult.query.count()==0
    assert decision(actors,ident,sid,decision="REJECTED",status=None)[0].status_code==201
    assert SessionResult.query.count()==0


def local_record():
    return dict(source_event_id=str(uuid4()),student_id="S1",source_actor="teacher@example.invalid",source_kind="GROUP_FACE",captured_at=datetime.utcnow().isoformat()+"Z")


def test_local_import_review_binding_retry_no_duplicate_or_overwrite(actors):
    from app.models import SessionResult,SessionResultEvent
    from app.collaboration_models import LocalAttendanceImport
    c=actors["client"];sid=opened(actors);body=dict(event_id=str(uuid4()),expected_session_version=1,records=[local_record()])
    path=f"/api/v1/subjects/OWN/sessions/{sid}/local-imports"
    first=c.post(path,headers=actors["teacher"],json=body)
    assert first.status_code==201,first.json
    assert c.post(path,headers=actors["teacher"],json=body).status_code==200
    assert SessionResult.query.count()==SessionResultEvent.query.count()==LocalAttendanceImport.query.count()==1
    assert SessionResult.query.one().method=="FACE"
    body["event_id"]=str(uuid4());body["records"]=[local_record()]
    assert c.post(path,headers=actors["teacher"],json=body).status_code==409
    assert SessionResult.query.count()==1


def test_local_import_rejects_wrong_teacher_time_roster_and_atomic_batch(actors):
    from app.models import SessionResult
    sid=opened(actors);c=actors["client"];path=f"/api/v1/subjects/OWN/sessions/{sid}/local-imports"
    record=local_record()
    def send(records):return c.post(path,headers=actors["teacher"],json=dict(event_id=str(uuid4()),expected_session_version=1,records=records))
    assert c.post(path,headers=actors["other"],json=dict(event_id=str(uuid4()),expected_session_version=1,records=[record])).status_code==403
    assert send([record,{**record,"source_event_id":str(uuid4()),"student_id":"S2"}]).status_code==409
    assert SessionResult.query.count()==0
    assert send([{**record,"source_actor":"other@example.invalid"}]).status_code==403
    assert send([{**record,"source_event_id":"AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA"}]).status_code==422
    assert send([{**record,"captured_at":(datetime.utcnow()+timedelta(days=1)).isoformat()+"Z"}]).status_code==422


def test_student_merge_sequence_conflict_replay_scope_and_no_biometrics(actors):
    from app.models import Student
    c=actors["client"];path="/api/v1/subjects/OWN/students/S1/revision"
    base=c.get(path,headers=actors["teacher"]);assert base.status_code==200
    assert set(base.json["fields"])=={"full_name","email","phone"}
    body=dict(event_id=str(uuid4()),expected_seq=base.json["seq"],fields={"full_name":"Synthetic merged name"})
    assert c.put(path,headers=actors["other"],json=body).status_code==403
    first=c.put(path,headers=actors["teacher"],json=body);assert first.status_code==200
    assert first.json["seq"]!=base.json["seq"]
    assert c.put(path,headers=actors["teacher"],json=body).status_code==200
    body["event_id"]=str(uuid4());body["fields"]={"full_name":"Stale writer"}
    assert c.put(path,headers=actors["teacher"],json=body).status_code==409
    assert Student.query.filter_by(student_id="S1").one().full_name=="Synthetic merged name"
    body["fields"]={"has_iris":1}
    assert c.put(path,headers=actors["teacher"],json=body).status_code==422


def test_sync_expected_sequence_failure_preserves_whole_batch(actors):
    from app.models import Student
    c=actors["client"];row=Student.query.filter_by(student_id="S1").one()
    body={"changes":[dict(change_id="1",uuid=row.uuid,table_name="students",operation="UPDATE",expected_seq=row.seq-1,updated_at=9999999999999,payload={"student_id":"S1","full_name":"Must not overwrite"})]}
    r=c.post("/api/v1/sync/push",headers=actors["teacher"],json=body)
    assert r.status_code==200 and not r.json["success"] and r.json["synced_change_ids"]==[]
    assert r.json["conflicts"] and Student.query.filter_by(student_id="S1").one().full_name=="Existing student"


def test_revision_matched_push_advances_seq_and_rejects_second_device_stale_write(actors):
    from app.models import Student
    row=Student.query.filter_by(student_id="S1").one();before=row.seq
    def change(expected,name):return {"changes":[dict(change_id=str(uuid4()),uuid=row.uuid,table_name="students",operation="UPDATE",expected_seq=expected,updated_at=1,payload={"student_id":"S1","full_name":name})]}
    first=actors["client"].post("/api/v1/sync/push",headers=actors["teacher"],json=change(before,"First device"))
    assert first.status_code==200 and first.json["success"]
    assert first.json["student_versions"][row.uuid]>before
    assert actors["client"].post("/api/v1/sync/push",headers=actors["teacher"],json=change(before,"Second stale device")).json["conflicts"]
    assert Student.query.filter_by(student_id="S1").one().full_name=="First device"
    capability=actors["client"].get("/api/v1/sync/revision-capabilities",headers=actors["teacher"])
    assert capability.json["contract"]=="IRIAEGIS_SYNC_REVISION_V1"


def test_exception_audit_failure_rolls_back_decision_result_and_receipt(actors):
    from app import db
    from app.models import AuditEvent,SessionResult,SessionResultEvent
    from app.collaboration_models import RemoteExceptionDecision,CollaborationReceipt
    import sqlalchemy as sa
    sid=opened(actors);ident=submit(actors,sid).json["request_id"]
    def reject_audit(mapper,connection,target):
        if target.action=="EXCEPTION_APPROVED":raise ValueError("Synthetic audit failure")
    sa.event.listen(AuditEvent,"before_insert",reject_audit)
    try:assert decision(actors,ident,sid)[0].status_code==422
    finally:sa.event.remove(AuditEvent,"before_insert",reject_audit)
    assert SessionResult.query.count()==SessionResultEvent.query.count()==RemoteExceptionDecision.query.count()==CollaborationReceipt.query.count()==0


def test_bad_evidence_unknown_fields_and_short_reason_never_create_request(actors):
    from app.collaboration_models import RemoteException
    sid=opened(actors);headers=student_headers("S1");c=actors["client"]
    base=dict(request_id=str(uuid4()),subject_id="OWN",session_id=sid,kind="ATTENDANCE",reason="Valid synthetic exception reason")
    for extra,content in [({},b"x"*200),({"reason":"short"},photo()),({"student_id":"S2"},photo())]:
        response=c.post("/api/v1/student/me/exceptions",headers=headers,data={**base,**extra,"photo":(io.BytesIO(content),"evidence.jpg")})
        assert response.status_code==422
    assert RemoteException.query.count()==0


def test_reassignment_and_withdrawal_revoke_exception_decision(actors):
    from app import db
    from app.models import Subject,Enrollment
    sid=opened(actors);ident=submit(actors,sid).json["request_id"]
    db.session.get(Subject,"OWN").instructor_id="other";db.session.commit()
    assert decision(actors,ident,sid)[0].status_code==403
    db.session.get(Subject,"OWN").instructor_id="teacher";db.session.get(Enrollment,("S1","OWN")).deleted_at=datetime.utcnow();db.session.commit()
    assert decision(actors,ident,sid)[0].status_code==409


def test_collaboration_additive_migration_and_served_contract(actors,monkeypatch):
    from importlib.util import spec_from_file_location,module_from_spec
    from pathlib import Path
    import sqlalchemy as sa
    from alembic.migration import MigrationContext
    from alembic.operations import Operations
    path=Path(__file__).resolve().parents[2]/"migrations/versions/20261210_collaboration.py"
    spec=spec_from_file_location("collaboration_migration",path);m=module_from_spec(spec);spec.loader.exec_module(m)
    assert m.down_revision=="20261210_student_context_qr"
    engine=sa.create_engine("sqlite:///:memory:")
    try:
        with engine.begin() as connection:
            meta=sa.MetaData()
            for table,key in [("admin","admin_id"),("students","student_id"),("subjects","subject_id"),("student_accounts","account_id"),("attendance_sessions","session_id")]:sa.Table(table,meta,sa.Column(key,sa.String(255),primary_key=True))
            meta.create_all(connection);monkeypatch.setattr(m,"op",Operations(MigrationContext.configure(connection)));m.upgrade()
            tables=set(sa.inspect(connection).get_table_names())
            assert {"collaboration_receipts","remote_attendance_exceptions","remote_exception_decisions","local_attendance_imports"}<=tables
            with pytest.raises(RuntimeError):m.downgrade()
    finally:engine.dispose()
    spec=actors["client"].get("/api/v1/openapi.json").json
    assert "/api/v1/subjects/{subject}/sessions/{session}/local-imports" in spec["paths"]
    assert "/api/v1/student/me/exceptions" in spec["paths"]
    assert "CollaborationMerge" in spec["components"]["schemas"]
    def walk(node):
        if isinstance(node,dict):
            if "$ref" in node and node["$ref"].startswith("#/"):
                dest=spec
                for key in node["$ref"][2:].split("/"):dest=dest[key]
            for value in node.values():walk(value)
        elif isinstance(node,list):
            for value in node:walk(value)
    walk(spec)


def test_capability_is_disabled_until_additive_tables_exist(actors):
    from app import db
    from app.collaboration_models import LocalAttendanceImport
    assert db.engine.url.get_backend_name()=="sqlite" and db.engine.url.database==":memory:"
    LocalAttendanceImport.__table__.drop(db.engine)
    result=actors["client"].get("/api/v1/sync/revision-capabilities",headers=actors["teacher"])
    assert result.status_code==200 and result.json["enabled"] is False
