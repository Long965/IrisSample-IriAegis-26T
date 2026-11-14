"""Prevent two lecturers from sharing a nonempty teacher code.

Revision ID: 20261114_admin_code
Revises: 041651200e8e
"""

from alembic import op
import sqlalchemy as sa

revision = "20261114_admin_code"
down_revision = "041651200e8e"
branch_labels = None
depends_on = None


def upgrade():
    duplicate = op.get_bind().execute(sa.text(
        "SELECT admin_code FROM admin WHERE admin_code IS NOT NULL AND admin_code <> '' "
        "GROUP BY admin_code HAVING COUNT(*) > 1 LIMIT 1"
    )).scalar()
    if duplicate:
        raise RuntimeError(f"Resolve existing duplicate admin_code '{duplicate}' before migration")
    op.create_index("uq_admin_admin_code_nonempty", "admin", ["admin_code"],
                    unique=True, postgresql_where=sa.text("admin_code IS NOT NULL AND admin_code <> ''"))


def downgrade():
    op.drop_index("uq_admin_admin_code_nonempty", table_name="admin")
