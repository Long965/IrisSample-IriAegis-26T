"""Store server-only 512-dimensional templates alongside legacy templates."""
from alembic import op
import sqlalchemy as sa
from pgvector.sqlalchemy import Vector

revision = "20261130_student_faces_512"
down_revision = "20261129_photo_deleted"
branch_labels = None
depends_on = None


def upgrade():
    op.create_table(
        "student_faces_512",
        sa.Column("student_id", sa.String(255), sa.ForeignKey("students.student_id", ondelete="CASCADE"),
                  primary_key=True),
        sa.Column("embedding", Vector(512), nullable=False),
        sa.Column("model_sha256", sa.String(64), nullable=False),
        sa.Column("photo_sha256", sa.String(64), nullable=False),
    )


def downgrade():
    op.drop_table("student_faces_512")
