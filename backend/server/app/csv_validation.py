import re


EMAIL = re.compile(r"^[^\s@]+@[^\s@]+\.[^\s@]+$")
PHONE = re.compile(r"^0\d{9}$")
TIME_SLOT = re.compile(
    r"^(?:(?:thứ\s*[2-7]|chủ nhật)(?:\s*,\s*(?:thứ\s*[2-7]|chủ nhật))*)\s*-\s*(\d{1,2}):(\d{2})\s+đến\s+(\d{1,2}):(\d{2})$",
    re.IGNORECASE,
)


def required_csv_columns(import_type, headers):
    names = {name.strip().lower() for name in headers if name}
    if import_type in ("student", "students"):
        required = {"student_id", "full_name"}
    elif import_type in ("subject", "subjects"):
        required = {"subject_name"}
        if "subject_id" not in names and "subject_code" not in names:
            required.add("subject_id")
    elif import_type in ("admin", "admins", "lecturer", "lecturers"):
        required = {"email", "full_name"}
    else:
        raise ValueError(f"Unsupported CSV import type: {import_type}")
    missing = required - names
    if missing:
        raise ValueError(f"CSV is missing columns for {import_type}: {', '.join(sorted(missing))}")


def valid_contact(row):
    email = row.get("email", "")
    phone = row.get("phone", "")
    return (not email or EMAIL.fullmatch(email) is not None) and (
        not phone or PHONE.fullmatch(phone) is not None
    )


def valid_time_slot(value):
    if not value:
        return True
    match = TIME_SLOT.fullmatch(value.strip())
    if not match:
        return False
    start_hour, start_minute, end_hour, end_minute = map(int, match.groups())
    start = start_hour * 60 + start_minute
    end = end_hour * 60 + end_minute
    return (start_hour < 24 and end_hour < 24 and start_minute < 60
            and end_minute < 60 and (start < end or (start >= 18 * 60 and end <= 6 * 60)))
