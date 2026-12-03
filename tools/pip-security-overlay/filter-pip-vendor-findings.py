#!/usr/bin/env python3
"""Apply narrowly proven pip-vendor VEX, retaining the original Trivy report."""
import argparse
from copy import deepcopy
from datetime import datetime, timezone
import json
from pathlib import Path
from vendor_source_inventory import SBOM_PATHS, WHEEL_PATHS, SEED_DIRECTORIES

WHEEL_SHA = "be5f63d537bbe611dc422fabb6740a44b5997888b592888df5091727f023802a"
WHEEL_NAME = "pip-26.2.2+pasturestack.1-py3-none-any.whl"
BOM_SHA = "3581cb8f0a6128c19ccec4e9aeab0d3ac8212fd19bd19d485b2e24fd4dc10f2a"
RULES = {
    "GHSA-6v7p-g79w-8964": ("msgpack", "1.1.2"),
    "CVE-2026-57585": ("msgpack", "1.1.2"),
    "CVE-2026-114613": ("msgpack", "1.1.2"),
    "GHSA-j586-36cw-2gc2": ("msgpack", "1.1.2"),
    "CVE-2025-47273": ("setuptools", "70.3.0"),
    "CVE-2026-59890": ("setuptools", "70.3.0"),
    "GHSA-xmj3-9gf7-h52w": ("setuptools", "70.3.0"),
}
DISTRO_SEED_PURL = "pkg:deb/ubuntu/python3-pip-whl@25.1.1%2Bdfsg-1ubuntu2?arch=all&distro=ubuntu-26.04"
# These fixes are supplied by the byte-verified wheel, not by old distro metadata.
DISTRO_SEED_FIXES = {
    "CVE-2025-66418": "urllib3 2.8.0 includes the upstream 2.6.0 fix",
    "CVE-2025-66471": "urllib3 2.8.0 includes the upstream 2.6.0 fix",
    "CVE-2026-21441": "urllib3 2.8.0 includes the upstream 2.6.3 redirect drain fix",
    "CVE-2026-44431": "urllib3 2.8.0 includes the upstream 2.7.0 cross-origin header fix",
    "CVE-2026-44432": "urllib3 2.8.0 includes the upstream 2.7.0 partial-read drain fix",
    "CVE-2026-97689": "urllib3 2.8.0 includes the upstream 2.8.0 bounded chunk parser fix",
    "CVE-2026-133949": "certifi 2026.10.19 has the compromised emSign ECC Root CA - G3 removed",
    "CVE-2026-8643": "pip 26.2.2 includes the upstream 26.1.2 entry-point path fix",
    "CVE-2026-1703": "pip 26.2.2 includes the upstream 26.0 wheel-extraction path fix",
}
CERTIFI_BUNDLE_SHA = "50f79f98dac192b20dbf73f35c56f0b0c557ab267ff5199d1117cc1180b70785"
CORE_SEED_FIXES = {"CVE-2026-8643", "CVE-2026-1703"}


def seed_fix_proven(key, proof):
    if key == "CVE-2026-133949":
        return (proof.get("certifi") == "2026.10.19"
                and proof.get("certifiBundleSha256") == CERTIFI_BUNDLE_SHA
                and proof.get("compromisedEmSignG3Absent") is True)
    if key in CORE_SEED_FIXES:
        return proof.get("pipRuntimeFilesByteCompared", 0) > proof["vendorFilesByteCompared"]
    return True


def fixed_distro_seed(proof):
    seed = proof.get("pipSeedInventory", {})
    wheels = seed.get("wheels", [])
    expected = "/usr/share/python-wheels/" + WHEEL_NAME
    return (seed.get("complete") is True and seed.get("directories") == list(SEED_DIRECTORIES)
            and isinstance(wheels, list) and wheels
            and len({row.get("path") for row in wheels}) == len(wheels)
            and any(row.get("path") == expected for row in wheels)
            and all(row.get("path") in {directory + "/" + WHEEL_NAME for directory in SEED_DIRECTORIES}
                    and row.get("sha256") == WHEEL_SHA for row in wheels))


def apply(raw, proof, subject):
    inventory = proof.get("vendorSourceInventory", {})
    sources = inventory.get("sources", [])
    valid_sources = (sources and len({item.get("path") for item in sources}) == len(sources) and
                     any(item.get("kind") == "sbom" for item in sources) and
                     any(item.get("kind") == "wheel" and item.get("path") == proof.get("verifiedWheelPath") for item in sources) and
                     all((item.get("kind") == "wheel" and item.get("path") in WHEEL_PATHS and item.get("sha256") == WHEEL_SHA) or
                         (item.get("kind") == "sbom" and item.get("path") in SBOM_PATHS and item.get("sha256") == BOM_SHA)
                         for item in sources))
    valid = (proof["verifiedWheelSha256"] == WHEEL_SHA and
             proof.get("verifiedWheelPath") in WHEEL_PATHS and
             proof["pip"] == "26.2.2+pasturestack.1" and proof["urllib3"] == "2.8.0" and
             proof["msgpackImplementation"] == "pip._vendor.msgpack.fallback" and
             proof["setuptoolsPackageAbsent"] is True and proof["vendorFilesByteCompared"] == 299 and
             proof.get("vulnerableModulesAbsent") == ["msgpack._cmsgpack", "setuptools.wheel"] and
             inventory.get("complete") is True and inventory.get("noForeignMatchingDistribution") is True and
             inventory.get("expectedBomSha256") == BOM_SHA and valid_sources)
    if not valid:
        raise ValueError("Exact installed pip vendor proof is required")
    reasons = {item["id"]: item for item in proof["notAffected"]}
    result = deepcopy(raw)
    statements = []
    for section in result.get("Results", []):
        retained = []
        for item in section.get("Vulnerabilities", []):
            key = item.get("VulnerabilityID")
            purl = item.get("PkgIdentifier", {}).get("PURL")
            # The distro metadata version is retained, but both actual seed
            # loaders now use the fixed, byte-verified urllib3 2.8.0 wheel.
            if (key in DISTRO_SEED_FIXES and section.get("Type") == "ubuntu"
                    and item.get("PkgName") == "python3-pip-whl"
                    and item.get("InstalledVersion") == "25.1.1+dfsg-1ubuntu2"
                    and purl == DISTRO_SEED_PURL and fixed_distro_seed(proof) and seed_fix_proven(key, proof)
                    and any(pkg.get("Identifier", {}).get("PURL") == purl for pkg in section.get("Packages", []))):
                statements.append({"vulnerability": {"name": key},
                    "products": [{"@id": subject, "subcomponents": [{"@id": purl}]}],
                    "status": "fixed",
                    "action_statement": "Both selectable distro pip seed locations were inventoried; all pip wheels match SHA-256 " + WHEEL_SHA + "; " + DISTRO_SEED_FIXES[key] + ". No unfixed exception is used."})
                continue
            expected = RULES.get(key)
            actual = (item.get("PkgName"), item.get("InstalledVersion"))
            packages = [pkg for pkg in section.get("Packages", []) if
                        (pkg.get("Name"), pkg.get("Version")) == actual]
            reason = reasons.get(key, {})
            eligible = (expected == actual and key in reasons and
                        (reason.get("package"), reason.get("version")) == actual and
                        section.get("Type") == "python-pkg" and packages and
                        all(pkg.get("AnalyzedBy") == "sbom" for pkg in packages) and
                        all(not pkg.get("FilePath") and not pkg.get("PkgPath") for pkg in packages) and
                        not item.get("PkgPath"))
            if not eligible:
                retained.append(item)
                continue
            purl = "pkg:pypi/" + actual[0] + "@" + actual[1]
            statements.append({
                "vulnerability": {"name": key},
                "products": [{"@id": subject, "subcomponents": [{"@id": purl}]}],
                "status": "not_affected", "justification": "vulnerable_code_not_present",
                "impact_statement": reasons[key]["detail"] + "; exact pip wheel SHA-256 " + WHEEL_SHA,
            })
        section["Vulnerabilities"] = retained
    vex = {"@context": "https://openvex.dev/ns/v0.2.0", "@id": subject + "/pip-vendor-vex",
           "author": "PastureStack", "timestamp": datetime.now(timezone.utc).isoformat(),
           "version": 1, "statements": statements}
    return result, vex


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--raw", type=Path, required=True)
    parser.add_argument("--proof", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--vex", type=Path, required=True)
    parser.add_argument("--subject", required=True)
    args = parser.parse_args()
    report, vex = apply(json.loads(args.raw.read_text()), json.loads(args.proof.read_text()), args.subject)
    args.output.write_text(json.dumps(report, indent=2) + "\n")
    args.vex.write_text(json.dumps(vex, indent=2) + "\n")
    print(f"PROVEN_PIP_VENDOR_VEX statements={len(vex['statements'])}")
