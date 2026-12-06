"""Legacy sample fixtures for the dedicated isolated PostgreSQL test database only.

Never use this script to provision application accounts. The bound engine must
target iris-upgrade-test-db/iris_phase1_test; existing accounts are preserved.
The isolated regression runner invokes this helper without printing credentials.
"""
import os
import sys

sys.path.append(os.path.dirname(os.path.abspath(__file__)))

from app import create_app, db
from app.models import Admin
from app.auth import hash_password
from app.repositories.base_repository import BaseRepository

DEFAULT_ADMINS = [
    {
        "admin_id": "SADM_001",
        "uuid": "00000000-0000-4000-8000-000000000001",
        "email": "admin@hkdn.edu.vn",
        "raw_password": "admin123",
        "full_name": "Quản Trị Viên Hệ Thống (Super Admin)",
        "phone": "0901234567",
        "gender": "Nam",
        "role": "SUPER_ADMIN",
        "admin_code": "SADM001",
        "is_first_login": 0,
    },
    {
        "admin_id": "ADM_001",
        "uuid": "00000000-0000-4000-8000-000000000002",
        "email": "lecturer@hkdn.edu.vn",
        "raw_password": "lecturer123",
        "full_name": "Giảng Viên Mẫu",
        "phone": "0909876543",
        "gender": "Nam",
        "role": "ADMIN",
        "admin_code": "GV001",
        "is_first_login": 0,
    },
]


def _require_isolated_test_database():
    """Fixed sample credentials belong only in the dedicated test database."""
    target = db.engine.url
    if (target.get_backend_name() != "postgresql"
            or target.host != "iris-upgrade-test-db"
            or target.database != "iris_phase1_test"):
        raise RuntimeError("Sample seeding requires the dedicated test database")


def seed_default_admins():
    _require_isolated_test_database()
    now = BaseRepository.get_current_time()
    for item in DEFAULT_ADMINS:
        admin = Admin.query.filter(
            (Admin.admin_id == item["admin_id"]) | (Admin.email == item["email"])
        ).first()
        if admin is not None:
            # Never reset, promote, activate or revive an existing account.
            continue
        admin = Admin(
            admin_id=item["admin_id"],
            uuid=item["uuid"],
            email=item["email"],
            password=hash_password(item["raw_password"]),
            full_name=item["full_name"],
            phone=item["phone"],
            gender=item["gender"],
            role=item["role"],
            admin_code=item["admin_code"],
            is_first_login=item["is_first_login"],
            updated_at=now,
            deleted_at=None,
        )
        db.session.add(admin)
    db.session.commit()


if __name__ == "__main__":
    app = create_app()
    with app.app_context():
        seed_default_admins()


