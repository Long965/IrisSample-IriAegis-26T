"""Android INSERT after unenrollment must revive the existing natural-key row."""
import time
import uuid


def test_android_reenrollment_clears_old_tombstone(sync_api, v1):
    suffix = uuid.uuid4().hex[:10]
    student_id, subject_id = f"QA_S_{suffix}", f"QA_C_{suffix}"
    old_uuid, new_uuid = str(uuid.uuid4()), str(uuid.uuid4())
    now = int(time.time() * 1000)

    def push(table, row_uuid, operation, payload, timestamp):
        response = sync_api.post(f"{v1}/sync/push", json={"changes": [{
            "change_id": str(uuid.uuid4()), "uuid": row_uuid, "table_name": table,
            "operation": operation, "payload": payload, "updated_at": timestamp,
        }]}, timeout=10)
        assert response.status_code == 200
        assert response.json()["applied"][table] == 1

    push("students", str(uuid.uuid4()), "INSERT",
         {"student_id": student_id, "full_name": "QA Rejoin"}, now)
    push("subjects", str(uuid.uuid4()), "INSERT",
         {"subject_id": subject_id, "subject_name": "QA Rejoin"}, now)
    key = {"student_id": student_id, "subject_id": subject_id}
    push("enrollments", old_uuid, "INSERT", key, now)
    push("enrollments", old_uuid, "DELETE", {}, now + 1)
    before = sync_api.get(f"{v1}/sync/status", timeout=10).json()["latest_seq"]
    push("enrollments", new_uuid, "INSERT", key, now + 2)
    pulled = sync_api.get(f"{v1}/sync/pull?since_seq={before}&limit=100", timeout=10)
    assert pulled.status_code == 200
    changes = [change for change in pulled.json()["changes"]
               if change["table_name"] == "enrollments" and change["uuid"] == old_uuid]
    assert changes
    assert all(change["operation"] == "INSERT" for change in changes)
    assert all(change["payload"].get("deleted_at") is None for change in changes)
