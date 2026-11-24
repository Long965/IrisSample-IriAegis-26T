"""Bounded JPEG avatar transport. Storage remains inside PostgreSQL backups/volumes."""
import base64
import binascii
import hashlib

MAX_PHOTO_BYTES = 256 * 1024


def _check_jpeg_bounds(data):
    offset = 2
    while offset + 4 <= len(data):
        if data[offset] != 255:
            break
        while offset < len(data) and data[offset] == 255:
            offset += 1
        if offset >= len(data):
            break
        marker = data[offset]
        offset += 1
        if marker in (0, 0xD8, 0xD9, 0xDA):
            break
        size = int.from_bytes(data[offset:offset + 2], "big")
        if size < 2 or offset + size > len(data):
            break
        if marker in (0xC0, 0xC1, 0xC2):
            if size >= 8:
                height = int.from_bytes(data[offset + 3:offset + 5], "big")
                width = int.from_bytes(data[offset + 5:offset + 7], "big")
                if 0 < width <= 1024 and 0 < height <= 1024:
                    return
            break
        offset += size
    raise ValueError("Ảnh JPEG phải có kích thước hợp lệ, tối đa 1024 x 1024.")


def decode_photo(encoded, expected_hash):
    if not isinstance(encoded, str) or len(encoded) > 4 * ((MAX_PHOTO_BYTES + 2) // 3):
        raise ValueError("Ảnh sinh viên vượt quá giới hạn 256 KB hoặc không hợp lệ.")
    try:
        data = base64.b64decode(encoded, validate=True)
    except (ValueError, binascii.Error) as exc:
        raise ValueError("Dữ liệu ảnh sinh viên không hợp lệ.") from exc
    if not 4 <= len(data) <= MAX_PHOTO_BYTES or not data.startswith(b"\xff\xd8\xff") or not data.endswith(b"\xff\xd9"):
        raise ValueError("Ảnh sinh viên phải là JPEG hợp lệ, tối đa 256 KB.")
    if not isinstance(expected_hash, str) or hashlib.sha256(data).hexdigest() != expected_hash:
        raise ValueError("Mã kiểm tra ảnh sinh viên không khớp.")
    _check_jpeg_bounds(data)
    return data


def encode_photo(data):
    if data is None:
        return {"photo_base64": None, "photo_sha256": None}
    data = bytes(data)
    return {"photo_base64": base64.b64encode(data).decode("ascii"),
            "photo_sha256": hashlib.sha256(data).hexdigest()}
