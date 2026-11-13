import os
import pytest
import requests

try:
    from dotenv import load_dotenv
    load_dotenv()
except ImportError:
    pass

BASE_URL = os.getenv("TEST_BASE_URL", "http://localhost:5000").rstrip("/")
TEST_DB_URL = os.getenv("TEST_DATABASE_URL")
# Kế hoạch ghi API có phiên bản /api/v1 (openapi.yml hiện chưa có tiền tố; xác nhận với Người 2)
API_PREFIX = os.getenv("TEST_API_PREFIX", "/api/v1").rstrip("/")


@pytest.fixture(scope="session")
def base_url():
    return BASE_URL


@pytest.fixture(scope="session")
def v1(base_url):
    """Địa chỉ gốc của API có phiên bản, ví dụ http://localhost:5000/api/v1"""
    return f"{base_url}{API_PREFIX}"


@pytest.fixture(scope="session")
def api(base_url):
    """Session HTTP; bỏ qua toàn bộ test API nếu server chưa chạy."""
    s = requests.Session()
    try:
        s.get(f"{base_url}/health", timeout=3)
    except requests.RequestException:
        pytest.skip(f"Server không phản hồi tại {base_url} (chạy docker compose up trước)")
    return s


@pytest.fixture(scope="session")
def sync_api(api, v1):
    """HTTP session authorized for sync API integration tests."""
    from sync_helpers import login

    response = login(api, v1)
    assert response.status_code == 200, "Run seed_admin.py before sync tests"
    session = requests.Session()
    session.headers.update({"Authorization": f"Bearer {response.json()['access_token']}"})
    return session


@pytest.fixture
def db():
    """Kết nối DB; mọi thay đổi được rollback sau mỗi test."""
    if not TEST_DB_URL:
        pytest.skip("Chưa đặt TEST_DATABASE_URL")
    psycopg2 = pytest.importorskip("psycopg2")
    conn = psycopg2.connect(TEST_DB_URL)
    conn.autocommit = False
    try:
        yield conn
    finally:
        conn.rollback()
        conn.close()


def _login_headers(api, v1):
    email = os.getenv("TEST_ADMIN_EMAIL", "admin@hkdn.edu.vn")
    pw = os.getenv("TEST_ADMIN_PASSWORD", "admin123")
    r = api.post(f"{v1}/auth/login", json={"email": email, "password": pw}, timeout=10)
    assert r.status_code == 200, f"Đăng nhập thất bại: HTTP {r.status_code}"
    return {"Authorization": f"Bearer {r.json()['access_token']}"}


@pytest.fixture(scope="session")
def auth(api, v1):
    """Header JWT; skip nếu chưa cấu hình tài khoản admin để test."""
    h = _login_headers(api, v1)
    if h is None:
        pytest.skip("Chưa đặt TEST_ADMIN_EMAIL / TEST_ADMIN_PASSWORD")
    return h


@pytest.fixture(scope="session")
def maybe_auth(api, v1):
    """Header JWT nếu có tài khoản test, ngược lại {} (cho API chưa rõ có cần token)."""
    return _login_headers(api, v1) or {}
