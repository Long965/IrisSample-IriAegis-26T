"""Persist synchronized student avatars in PostgreSQL, alongside existing student identity."""
from alembic import op
import sqlalchemy as sa

revision = "20261125_student_photo"
down_revision = "20261114_checkin_hash"
branch_labels = None
depends_on = None


def upgrade():
    op.add_column("students", sa.Column("photo_data", sa.LargeBinary(), nullable=True))


def downgrade():
    op.drop_column("students", "photo_data")
