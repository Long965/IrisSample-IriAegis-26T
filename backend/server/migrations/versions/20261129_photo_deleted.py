"""Distinguish an explicitly removed avatar from legacy data missing its image."""
from alembic import op
import sqlalchemy as sa

revision = "20261129_photo_deleted"
down_revision = "20261125_student_photo"
branch_labels = None
depends_on = None


def upgrade():
    op.add_column("students", sa.Column("photo_deleted", sa.Boolean(),
                                      nullable=False, server_default=sa.false()))


def downgrade():
    op.drop_column("students", "photo_deleted")
