"""Subject report delivery. Re-read permissions and selections in the worker."""
import csv
import io
import smtplib
import ssl
from datetime import datetime
from email.message import EmailMessage

from app import create_app
from app.models import Admin, CheckinHistory, EmailRecipient, Subject


def selected_addresses(subject_id):
    rows = EmailRecipient.query.filter_by(
        subject_id=subject_id, deleted_at=None, is_selected=True
    ).order_by(EmailRecipient.email_id).limit(21)
    return [row.email_address for row in rows]


def attendance_csv(subject_id, start, end):
    output = io.StringIO()
    writer = csv.writer(output, delimiter=";")
    writer.writerow(["Mã môn", "Mã sinh viên", "Ngày điểm danh", "Giờ điểm danh"])
    rows = CheckinHistory.query.filter_by(subject_id=subject_id, deleted_at=None)
    for row in rows.order_by(CheckinHistory.checkin_id).yield_per(500):
        if start or end:
            raw = row.checkin_date or ""
            fmt = "%d/%m/%Y" if "/" in raw else "%Y-%m-%d"
            day = datetime.strptime(raw, fmt).date().isoformat()
            if (start and day < start) or (end and day > end):
                continue
        fields = [subject_id, row.student_id or "", row.checkin_date or "", row.checkin_time or ""]
        writer.writerow(["'" + value if value.lstrip().startswith(("=", "+", "-", "@"))
                         else value for value in fields])
        if output.tell() > 2_000_000:
            raise ValueError("Report too large")
    data = output.getvalue().encode("utf-8-sig")
    if len(data) > 2_000_000:
        raise ValueError("Report too large")
    return data


def deliver_report(admin_id, subject_id, start, end, expected):
    from app.routes import _reset_smtp_config
    with create_app().app_context():
        actor = Admin.query.filter_by(admin_id=admin_id, role="SUPER_ADMIN", deleted_at=None).first()
        subject = Subject.query.filter_by(subject_id=subject_id, deleted_at=None).first()
        if not actor or not subject:
            raise ValueError("Report access revoked")
        recipients = selected_addresses(subject_id)
        if not 1 <= len(recipients) <= 20 or recipients != expected:
            raise ValueError("Invalid recipient count")
        login, key, sender = _reset_smtp_config()
        msg = EmailMessage()
        msg["From"] = sender
        msg["Subject"] = "Báo cáo điểm danh"
        msg.set_content("Báo cáo điểm danh được đính kèm dưới dạng CSV.")
        msg.add_attachment(attendance_csv(subject_id, start, end), maintype="text",
                           subtype="csv", filename="attendance.csv")
        with smtplib.SMTP("smtp-relay.brevo.com", 587, timeout=15) as smtp:
            smtp.starttls(context=ssl.create_default_context())
            smtp.login(login, key)
            if smtp.send_message(msg, to_addrs=recipients):
                raise RuntimeError("Some recipients were refused")
        return {"sent": True, "recipient_count": len(recipients)}
