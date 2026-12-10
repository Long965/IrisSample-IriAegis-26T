"""Trusted server adapter boundary. A JPEG/local boolean never proves liveness."""
from dataclasses import dataclass
import hashlib
import io
import time
from flask import current_app
from werkzeug.datastructures import FileStorage
from app import db
from app.face_recognition import FaceUnavailable, InvalidFace, decode_image, get_model, matches
from app.models import StudentFace512

CAPTURE = "LOCAL_ACTIVE_PASSIVE_PHOTO_V1"
VERIFICATION = "SERVER_FACE512_LIVENESS_V1"


@dataclass(frozen=True)
class BoundLiveness:
    account_id: str
    exchange_id: str
    client_event_id: str
    photo_sha256: str
    verified_at_ms: int


def available():
    adapter = current_app.extensions.get("qr_liveness_verifier")
    if (adapter is None or getattr(adapter, "capture_contract", None) != CAPTURE
            or getattr(adapter, "verification_contract", None) != VERIFICATION
            or not callable(getattr(adapter, "verify", None))):
        return False
    try:
        return adapter.is_available() is True and get_model(512) is not None
    except Exception:
        return False


def verify(exchange, photo):
    if not available():
        raise FaceUnavailable("Trusted server liveness verifier is not installed")
    digest = hashlib.sha256(photo).hexdigest()
    # Must look up trusted, fresh exchange-bound evidence independently. No client claims accepted.
    try:
        proof = current_app.extensions["qr_liveness_verifier"].verify(
            account_id=exchange.account_id, exchange_id=exchange.exchange_id,
            client_event_id=exchange.client_event_id, photo_sha256=digest)
    except Exception as exc:
        raise FaceUnavailable("Trusted liveness verification unavailable") from exc
    now = int(time.time()*1000)
    if (not isinstance(proof, BoundLiveness) or type(proof.verified_at_ms) is not int
            or not 0 <= now-proof.verified_at_ms <= 30000
            or (proof.account_id, proof.exchange_id, proof.client_event_id, proof.photo_sha256)
            != (exchange.account_id, exchange.exchange_id, exchange.client_event_id, digest)):
        raise InvalidFace("Fresh server-bound liveness evidence required")
    reference = db.session.get(StudentFace512, exchange.student_id)
    model = get_model(512)
    if reference is None or reference.model_sha256 != model.sha256:
        raise FaceUnavailable("Compatible server Face512 enrollment required")
    image = decode_image(FileStorage(stream=io.BytesIO(photo), filename="capture.jpg"))
    try:
        probe, crop = model.extract(image)
        try:
            if not matches(probe, reference.embedding, 512):
                raise InvalidFace("Face does not match authenticated Student")
            if not 0 <= int(time.time()*1000)-proof.verified_at_ms <= 30000:
                raise InvalidFace("Liveness evidence expired during inference")
        finally:
            crop.close()
    finally:
        image.close()
