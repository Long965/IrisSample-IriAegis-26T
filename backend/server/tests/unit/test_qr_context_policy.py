"""Pure contract tests, independent of network/database/native biometric libraries."""
import importlib.util
from pathlib import Path
import pytest

spec=importlib.util.spec_from_file_location("context_rules",Path(__file__).resolve().parents[2]/"app/attendance_context.py")
rules=importlib.util.module_from_spec(spec);spec.loader.exec_module(rules)


def config(mode="BOTH"):
    return dict(contract=rules.CONTRACT,mode=mode,lat=10.,lon=106.,radius_m=100.,bssids=["12:34:56:78:9a:bc","12:34:56:78:9a:bd"],min_rssi=-70)


def sample():
    return dict(lat=10.,lon=106.,accuracy=5.,age_ms=0,mock=False,bssid="12:34:56:78:9A:BD",rssi=-60,wifi_age_ms=0)


@pytest.mark.parametrize("mode",["GPS","WIFI","BOTH","ANY","OFF"])
def test_all_modes_accept_valid_signals(mode):
    assert rules.assess(config(mode),sample())=="PASS"


@pytest.mark.parametrize("change",[{"mode":[]},{"mode":"unknown"},{"radius_m":float('nan')},{"min_rssi":True},
    {"bssids":["02:00:00:00:00:00"]},{"bssids":["12:34:56:78:9a:bc"]*2},{"bssids":[]}])
def test_malformed_policy_fails_closed(change):
    with pytest.raises(ValueError):rules.policy({**config(),**change})


@pytest.mark.parametrize("change",[{"lat":float('inf')},{"age_ms":True},{"mock":"false"},{"bssid":"Classroom"},{"rssi":-65.5},{"extra":True}])
def test_malformed_evidence_is_rejected(change):
    with pytest.raises(ValueError):rules.evidence({**sample(),**change})


def test_any_missing_gps_uses_wifi_but_mock_overrides_both():
    assert rules.assess(config("ANY"),{"bssid":"12:34:56:78:9a:bd","rssi":-60,"wifi_age_ms":0})=="PASS"
    assert rules.assess(config("ANY"),{**sample(),"mock":True})=="MOCK_LOCATION"
