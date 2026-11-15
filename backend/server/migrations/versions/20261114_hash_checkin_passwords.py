"""Hash existing plaintext student checkin passwords.

Revision ID: 20261114_checkin_hash
Revises: 20261114_admin_code
"""

from alembic import op
import sqlalchemy as sa

from app.auth import hash_password

revision = "20261114_checkin_hash"
down_revision = "20261114_admin_code"
branch_labels = None
depends_on = None


def upgrade():
    connection = op.get_bind()
    rows = connection.execute(sa.text(
        "SELECT student_id, checkin_password FROM students "
        "WHERE checkin_password IS NOT NULL AND checkin_password <> '' "
        "AND checkin_password NOT LIKE 'pbkdf2_sha256$%'"
    )).all()
    for student_id, password in rows:
        connection.execute(sa.text(
            "UPDATE students SET checkin_password=:hashed "
            "WHERE student_id=:student_id AND checkin_password=:old"
        ), {"hashed": hash_password(password), "student_id": student_id, "old": password})


def downgrade():
    # Password hashes are intentionally irreversible.
    pass
