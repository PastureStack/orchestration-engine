#!/usr/bin/env python3
"""Negative controls for the exact pip-vendor VEX boundary."""
from copy import deepcopy
import ast
import hashlib
import importlib.util
import json
import re
import ssl
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile
from vendor_source_inventory import inventory, matching_sbom, pip_seed_inventory, SEED_DIRECTORIES, WHEEL_NAME

spec = importlib.util.spec_from_file_location("pip_vex", Path(__file__).with_name("filter-pip-vendor-findings.py"))
vex = importlib.util.module_from_spec(spec)
spec.loader.exec_module(vex)


class VexBoundary(unittest.TestCase):
    def setUp(self):
        self.proof = {"verifiedWheelSha256": vex.WHEEL_SHA, "verifiedWheelPath": "/usr/share/python-wheels/" + vex.WHEEL_NAME,
                      "pip": "26.2.2+pasturestack.1",
                      "certifi": "2026.10.19", "certifiBundleSha256": vex.CERTIFI_BUNDLE_SHA,
                      "compromisedEmSignG3Absent": True, "pipRuntimeFilesByteCompared": 600,
                      "urllib3": "2.8.0", "msgpackImplementation": "pip._vendor.msgpack.fallback",
                      "setuptoolsPackageAbsent": True, "vendorFilesByteCompared": 299,
                      "vulnerableModulesAbsent": ["msgpack._cmsgpack", "setuptools.wheel"],
                      "vendorSourceInventory": {
                          "complete": True, "noForeignMatchingDistribution": True, "expectedBomSha256": vex.BOM_SHA,
                          "sources": [{"kind": "wheel", "path": "/usr/share/python-wheels/" + vex.WHEEL_NAME, "sha256": vex.WHEEL_SHA},
                                      {"kind": "sbom", "path": "/licenses/pip-security/pip-vendor.cdx.json", "sha256": vex.BOM_SHA}]},
                      "notAffected": [{"id": key, "package": value[0], "version": value[1],
                                       "detail": "Test fixture only"} for key, value in vex.RULES.items()]}
        self.raw = {"Results": [{"Type": "python-pkg", "Packages": [
            {"Name": name, "Version": version, "AnalyzedBy": "sbom"}
            for name, version in set(vex.RULES.values())], "Vulnerabilities": [
            {"VulnerabilityID": key, "PkgName": value[0], "InstalledVersion": value[1]}
            for key, value in vex.RULES.items()]}]}

    def test_exact_slice_only(self):
        original = deepcopy(self.raw)
        result, document = vex.apply(self.raw, self.proof, "urn:test:exact-image")
        self.assertEqual(result["Results"][0]["Vulnerabilities"], [])
        self.assertEqual(len(document["statements"]), len(vex.RULES))
        self.assertEqual(self.raw, original, "raw evidence must not be mutated")

    def distro_fixture(self):
        self.proof["pipSeedInventory"] = {"complete": True, "directories": list(SEED_DIRECTORIES),
            "wheels": [{"path": SEED_DIRECTORIES[0] + "/" + WHEEL_NAME, "sha256": vex.WHEEL_SHA}]}
        raw = {"Results": [{"Type": "ubuntu", "Packages": [{"Identifier": {"PURL": vex.DISTRO_SEED_PURL}}],
            "Vulnerabilities": [{"VulnerabilityID": cve, "PkgName": "python3-pip-whl",
                "InstalledVersion": "25.1.1+dfsg-1ubuntu2", "PkgIdentifier": {"PURL": vex.DISTRO_SEED_PURL}}
                for cve in sorted(vex.DISTRO_SEED_FIXES)]}]}
        return raw

    def test_fixed_distro_seed_is_reported_as_fixed_not_unfixed_or_code_absent(self):
        raw = self.distro_fixture();original = deepcopy(raw)
        result, document = vex.apply(raw, self.proof, "urn:test:image")
        self.assertEqual(result["Results"][0]["Vulnerabilities"], [])
        self.assertEqual({s["vulnerability"]["name"] for s in document["statements"]}, {
            "CVE-2025-66418", "CVE-2025-66471", "CVE-2026-21441", "CVE-2026-44431", "CVE-2026-44432",
            "CVE-2026-97689", "CVE-2026-133949", "CVE-2026-8643", "CVE-2026-1703"})
        self.assertTrue(all(s["status"] == "fixed" for s in document["statements"]))
        self.assertTrue(all("justification" not in s for s in document["statements"]))
        self.assertEqual(raw, original)

    def test_certifi_and_core_seed_fixes_require_their_actual_byte_proof(self):
        for key, field, wrong in [("CVE-2026-133949", "certifi", "2026.8.13"),
                ("CVE-2026-133949", "certifiBundleSha256", "0" * 64),
                ("CVE-2026-133949", "compromisedEmSignG3Absent", False),
                ("CVE-2026-8643", "pipRuntimeFilesByteCompared", 299),
                ("CVE-2026-1703", "pipRuntimeFilesByteCompared", 0)]:
            raw = self.distro_fixture(); row = raw["Results"][0]
            row["Vulnerabilities"] = [v for v in row["Vulnerabilities"] if v["VulnerabilityID"] == key]
            for missing in (False, True):
                proof = deepcopy(self.proof)
                if missing: proof.pop(field)
                else: proof[field] = wrong
                with self.subTest(key=key, field=field, missing=missing):
                    result, document = vex.apply(raw, proof, "urn:test:image")
                    self.assertEqual(result, raw); self.assertEqual(document["statements"], [])

    def test_actual_prover_rejects_core_tampering_even_with_unchanged_vendor_files(self):
        from types import SimpleNamespace
        tree = ast.parse(Path(__file__).with_name("check-pip-vendor-slice.py").read_text())
        functions = [n for n in tree.body if isinstance(n, ast.FunctionDef)
                     and n.name in ("verify", "require_absent_vulnerable_modules")]
        for mutation in ("changed", "extra"):
            with tempfile.TemporaryDirectory() as directory:
                root = Path(directory); live = root / "pip"
                (live / "_vendor").mkdir(parents=True); (live / "_internal").mkdir()
                (live / "_vendor/a.py").write_bytes(b"vendor")
                (live / "_internal/core.py").write_bytes(b"core")
                wheel = root / "wheel.whl"
                with zipfile.ZipFile(wheel, "w") as archive:
                    archive.writestr("pip/_vendor/a.py", b"vendor")
                    archive.writestr("pip/_internal/core.py", b"core")
                if mutation == "changed": (live / "_internal/core.py").write_bytes(b"tampered")
                else: (live / "extra.py").write_bytes(b"unrecognized")
                namespace = {"hashlib": hashlib, "zipfile": zipfile, "Path": Path,
                    "EXPECTED_SHA": hashlib.sha256(wheel.read_bytes()).hexdigest(),
                    "pip": SimpleNamespace(__version__="26.2.2+pasturestack.1"),
                    "urllib3": SimpleNamespace(__version__="2.8.0"),
                    "msgpack": SimpleNamespace(Unpacker=SimpleNamespace(__module__="pip._vendor.msgpack.fallback")),
                    "importlib": SimpleNamespace(resources=SimpleNamespace(files=lambda name: live))}
                exec(compile(ast.Module(body=functions, type_ignores=[]), "<actual-live-byte-prover>", "exec"), namespace)
                expected = "pip/_internal/core.py" if mutation == "changed" else "Unexpected live pip files"
                with self.subTest(mutation=mutation), self.assertRaisesRegex(AssertionError, expected):
                    namespace["verify"](wheel)

    def test_actual_certifi_prover_rejects_the_compromised_root_and_empty_bundle(self):
        source = Path(__file__).with_name("check-pip-vendor-slice.py").read_text()
        tree = ast.parse(source); namespace = {"hashlib": hashlib, "re": re, "ssl": ssl}
        for node in tree.body:
            if isinstance(node, ast.Assign) and any(isinstance(t, ast.Name) and t.id == "BLOCKED_EMSIGN_SHA" for t in node.targets):
                exec(compile(ast.Module(body=[node], type_ignores=[]), "<actual-root-constant>", "exec"), namespace)
            if isinstance(node, ast.FunctionDef) and node.name == "verify_certifi_bundle":
                exec(compile(ast.Module(body=[node], type_ignores=[]), "<actual-root-prover>", "exec"), namespace)
        self.assertEqual(namespace["BLOCKED_EMSIGN_SHA"], "86a1ecba089c4a8d3bbe2734c612ba341d813e043cf9e8a862cd5c57a36bbe6b")
        bad = Path(__file__).with_name("fixtures").joinpath("compromised-emsign-g3.pem").read_bytes()
        for pem in (bad, b""):
            with self.assertRaises(AssertionError): namespace["verify_certifi_bundle"](pem)

    def test_seed_proof_cannot_hide_old_foreign_missing_or_duplicate_wheels(self):
        raw = self.distro_fixture()
        for kind in ("missing", "old", "foreign", "hash", "duplicate", "loader"):
            proof = deepcopy(self.proof);seed = proof["pipSeedInventory"]
            if kind == "missing":proof.pop("pipSeedInventory")
            elif kind == "old":seed["wheels"][0]["path"] = "/usr/share/python-wheels/pip-25.1.1-py3-none-any.whl"
            elif kind == "foreign":seed["wheels"][0]["path"] = "/tmp/" + WHEEL_NAME
            elif kind == "hash":seed["wheels"][0]["sha256"] = "0" * 64
            elif kind == "duplicate":seed["wheels"] *= 2
            else:seed["directories"] = []
            with self.subTest(kind=kind):
                result, document = vex.apply(raw, proof, "urn:test:image")
                self.assertEqual(result, raw);self.assertEqual(document["statements"], [])

    def test_seed_fix_cannot_hide_other_package_version_id_or_absent_analysis(self):
        original = self.distro_fixture()
        for kind in ("version", "purl", "id", "package", "analysis", "type"):
            raw = deepcopy(original);row = raw["Results"][0];v = row["Vulnerabilities"][0]
            row["Vulnerabilities"] = [v]
            if kind == "version":v["InstalledVersion"] = "25.0"
            elif kind == "purl":v["PkgIdentifier"]["PURL"] = vex.DISTRO_SEED_PURL + "-other"
            elif kind == "id":v["VulnerabilityID"] = "CVE-TEST-UNKNOWN"
            elif kind == "package":v["PkgName"] = "python3-pip"
            elif kind == "analysis":row["Packages"] = []
            else:row["Type"] = "python-pkg"
            with self.subTest(kind=kind):
                result, document = vex.apply(raw, self.proof, "urn:test:image")
                self.assertEqual(result, raw);self.assertEqual(document["statements"], [])

    def test_seed_inventory_reads_all_selectable_seeds_and_rejects_obsolete_bytes(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp);parent = root / SEED_DIRECTORIES[0].lstrip("/");parent.mkdir(parents=True)
            payload = b"fixed seed fixture";sha = hashlib.sha256(payload).hexdigest()
            with self.assertRaises(ValueError):pip_seed_inventory(root, sha)
            wheel = parent / WHEEL_NAME;wheel.write_bytes(payload)
            result = pip_seed_inventory(root, sha)
            self.assertEqual(len(result["wheels"]), 1)
            stale = parent / "pip-25.1.1-py3-none-any.whl";stale.write_bytes(payload)
            with self.assertRaises(ValueError):pip_seed_inventory(root, sha)
            stale.unlink();wheel.write_bytes(b"different")
            with self.assertRaises(ValueError):pip_seed_inventory(root, sha)

    def test_native_apt_comparison_qualifies_both_vendor_views_without_masking_unrelated_drift(self):
        repo = Path(__file__).resolve().parents[2]
        spec = importlib.util.spec_from_file_location("native_apt_comparison", repo / "scripts/check-apt-fixed-vex.py")
        apt = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(apt)
        raw = deepcopy(self.raw)
        raw.update(ArtifactName="owned-fixture", ArtifactType="container_image", Metadata={"ImageID": "urn:test:image"})
        section = raw["Results"][0]
        section.update(Class="lang-pkgs", Target="Python")
        owned = section["Vulnerabilities"][0]
        owned["PkgIdentifier"] = {"PURL": "pkg:pypi/" + owned["PkgName"] + "@" + owned["InstalledVersion"], "UID": "aaa"}
        unrelated = {"VulnerabilityID": "CVE-TEST-UNRELATED", "PkgName": "other", "InstalledVersion": "1.0", "Severity": "MEDIUM"}
        section["Vulnerabilities"] = [owned, deepcopy(unrelated), deepcopy(unrelated)]
        native = deepcopy(raw)
        native["Results"][0]["Vulnerabilities"][0]["PkgIdentifier"]["UID"] = "bbb"
        original = deepcopy(raw), deepcopy(native)
        with self.assertRaises(ValueError):
            apt.output_guard(raw, native)
        before, raw_vex = vex.apply(raw, self.proof, "urn:test:image")
        after, native_vex = vex.apply(native, self.proof, "urn:test:image")
        self.assertEqual(apt.output_guard(before, after), 0)
        self.assertEqual((len(raw_vex["statements"]), len(native_vex["statements"])), (1, 1))
        self.assertEqual((raw, native), original)
        self.assertEqual(after["Results"][0]["Vulnerabilities"], [unrelated, unrelated])
        for mutation in ("severity", "duplicate", "unknown-uid"):
            changed = deepcopy(after)
            rows = changed["Results"][0]["Vulnerabilities"]
            if mutation == "severity":
                rows[0]["Severity"] = "HIGH"
            elif mutation == "duplicate":
                rows.pop()
            else:
                rows[0]["PkgIdentifier"] = {"UID": "bbb"}
            with self.subTest(mutation=mutation), self.assertRaises(ValueError):
                apt.output_guard(before, changed)
        with self.assertRaises(ValueError):
            vex.apply(native, dict(self.proof, vendorFilesByteCompared=300), "urn:test:image")
        workflow = (repo / ".github/workflows/security-release-gate.yml").read_text(encoding="utf-8")
        raw_filter = workflow.index("--output evidence/dapper-image-vulnerabilities.raw-pip-qualified.json")
        native_filter = workflow.index("--output evidence/dapper-image-vulnerabilities.apt-fixed-pip-qualified.json")
        comparison = workflow.index("--raw evidence/dapper-image-vulnerabilities.raw-pip-qualified.json")
        rust_inputs = workflow.index("python3 scripts/check-rust-coreutils-fixed-vex.py", comparison)
        rust_filter = workflow.index("--output evidence/dapper-image-vulnerabilities.apt-rust-fixed-pip-qualified.json")
        rust_comparison = workflow.index("--native evidence/dapper-image-vulnerabilities.apt-rust-fixed-pip-qualified.json")
        final = workflow.index("cp evidence/dapper-image-vulnerabilities.apt-rust-fixed-pip-qualified.json")
        self.assertLess(raw_filter, native_filter)
        self.assertLess(native_filter, comparison)
        self.assertLess(comparison, rust_inputs)
        self.assertLess(rust_inputs, rust_filter)
        self.assertLess(rust_filter, rust_comparison)
        self.assertLess(rust_comparison, final)

    def test_invalid_proof_fails_closed(self):
        for key, value in [("verifiedWheelSha256", "0" * 64), ("urllib3", "2.7.0"),
                           ("vendorFilesByteCompared", 300), ("setuptoolsPackageAbsent", False),
                           ("verifiedWheelPath", "/tmp/unverified/" + vex.WHEEL_NAME),
                           ("pip", "26.2.2"), ("vulnerableModulesAbsent", [])]:
            proof = dict(self.proof, **{key: value})
            with self.subTest(key=key), self.assertRaises(ValueError):
                vex.apply(self.raw, proof, "urn:test:image")

    def test_full_distribution_is_not_excluded(self):
        for package in self.raw["Results"][0]["Packages"]:
            package["AnalyzedBy"] = "python-pkg"
        result, document = vex.apply(self.raw, self.proof, "urn:test:image")
        self.assertEqual(len(result["Results"][0]["Vulnerabilities"]), len(vex.RULES))
        self.assertEqual(document["statements"], [])

    def test_missing_packages_is_not_excluded(self):
        self.raw["Results"][0]["Packages"] = []
        result, _ = vex.apply(self.raw, self.proof, "urn:test:image")
        self.assertEqual(len(result["Results"][0]["Vulnerabilities"]), len(vex.RULES))

    def test_wrong_version_is_not_excluded(self):
        for finding in self.raw["Results"][0]["Vulnerabilities"]:
            finding["InstalledVersion"] = "999.0"
        result, document = vex.apply(self.raw, self.proof, "urn:test:image")
        self.assertEqual(len(result["Results"][0]["Vulnerabilities"]), len(vex.RULES))
        self.assertEqual(document["statements"], [])

    def test_unknown_advisory_and_urllib3_are_retained(self):
        unknown = {"VulnerabilityID": "CVE-TEST-UNKNOWN", "PkgName": "setuptools", "InstalledVersion": "70.3.0"}
        urllib = {"VulnerabilityID": "CVE-2026-97689", "PkgName": "urllib3", "InstalledVersion": "2.7.0"}
        self.raw["Results"][0]["Vulnerabilities"] += [unknown, urllib]
        result, _ = vex.apply(self.raw, self.proof, "urn:test:image")
        self.assertEqual(result["Results"][0]["Vulnerabilities"], [unknown, urllib])

    def test_explicit_distribution_path_cannot_inherit_vendor_proof(self):
        for item in self.raw["Results"][0]["Vulnerabilities"]:
            item["PkgPath"] = "/unrelated/site-packages/" + item["PkgName"]
        result, document = vex.apply(self.raw, self.proof, "urn:test:image")
        self.assertEqual(len(result["Results"][0]["Vulnerabilities"]), len(vex.RULES))
        self.assertEqual(document["statements"], [])

    def test_missing_or_unrecognized_source_inventory_fails_closed(self):
        for change in [None, {"complete": False}, {"sources": []}]:
            proof = deepcopy(self.proof)
            proof["vendorSourceInventory"] = {} if change is None else dict(proof["vendorSourceInventory"], **change)
            with self.subTest(change=change), self.assertRaises(ValueError):
                vex.apply(self.raw, proof, "urn:test:image")
        proof = deepcopy(self.proof)
        proof["vendorSourceInventory"]["sources"][0]["path"] = "/unrelated/" + vex.WHEEL_NAME
        with self.assertRaises(ValueError):
            vex.apply(self.raw, proof, "urn:test:image")

    def test_vulnerable_module_presence_fails_actual_proof_check(self):
        source = Path(__file__).with_name("check-pip-vendor-slice.py").read_text()
        tree = ast.parse(source)
        function = next(node for node in tree.body if isinstance(node, ast.FunctionDef)
                        and node.name == "require_absent_vulnerable_modules")
        namespace = {}
        exec(compile(ast.Module(body=[function], type_ignores=[]), "<actual-vendor-proof>", "exec"), namespace)
        check = namespace["require_absent_vulnerable_modules"]
        check(["pip/_vendor/msgpack/fallback.py", "pip/_vendor/pkg_resources/__init__.py"])
        for path in ["pip/_vendor/msgpack/_cmsgpack.so", "pip/_vendor/msgpack/_cmsgpack.pyd",
                     "pip/_vendor/setuptools/wheel.py"]:
            with self.subTest(path=path), self.assertRaises(AssertionError):
                check(name for name in [path])

    def test_actual_source_inventory_rejects_foreign_sbom_distribution_and_wheel(self):
        bom = json.dumps({"bomFormat": "CycloneDX", "components": [
            {"name": "msgpack", "version": "1.1.2"}, {"name": "setuptools", "version": "70.3.0"}]}).encode()
        with tempfile.TemporaryDirectory(prefix="pip-source-inventory-") as directory:
            root = Path(directory)
            known = root / "licenses/pip-security/pip-vendor.cdx.json"
            known.parent.mkdir(parents=True); known.write_bytes(bom)
            wheel = root / ("usr/share/python-wheels/" + vex.WHEEL_NAME)
            wheel.parent.mkdir(parents=True)
            with zipfile.ZipFile(wheel, "w") as archive:
                archive.writestr("pip/_vendor/bom.cdx.json", bom)
            wheel_sha = hashlib.sha256(wheel.read_bytes()).hexdigest()
            bom_sha = hashlib.sha256(bom).hexdigest()
            self.assertEqual(len(inventory(root, wheel_sha, bom_sha)["sources"]), 2)
            bad_inputs = {
                "foreign/bom.cdx.json": bom,
                "foreign/sbom.spdx.json": json.dumps({"spdxVersion": "SPDX-2.3", "packages": [
                    {"name": "setuptools", "versionInfo": "70.3.0"}]}).encode(),
                "outside-sys-path/msgpack.dist-info/METADATA": b"Name: msgpack\nVersion: 1.1.2\n",
                "foreign/copy.whl": wheel.read_bytes(),
            }
            for name, content in bad_inputs.items():
                path = root / name; path.parent.mkdir(parents=True, exist_ok=True); path.write_bytes(content)
                with self.subTest(path=name), self.assertRaises(ValueError):
                    inventory(root, wheel_sha, bom_sha)
                path.unlink()
            known.write_bytes(bom + b" ")
            with self.assertRaises(ValueError):
                inventory(root, wheel_sha, bom_sha)

    def test_unrelated_or_versionless_sbom_components_do_not_match(self):
        unrelated = {"spdxVersion": "SPDX-2.3", "packages": [
            {"name": "other", "externalRefs": [{"referenceLocator": "pkg:pypi/other@1.0"}]}]}
        self.assertFalse(matching_sbom(json.dumps(unrelated).encode()))
        versionless = {"bomFormat": "CycloneDX", "components": [{"name": "other"}, {}, {"name": "msgpack"}]}
        self.assertFalse(matching_sbom(json.dumps(versionless).encode()))
        primary = {"bomFormat": "CycloneDX", "metadata": {"component": {"name": "msgpack", "version": "1.1.2"}}}
        self.assertTrue(matching_sbom(json.dumps(primary).encode()))

    def test_source_walk_error_cannot_produce_complete_inventory(self):
        def unreadable(*args, **kwargs):
            kwargs["onerror"](PermissionError("unreadable source path"))
        with patch("vendor_source_inventory.os.walk", unreadable), self.assertRaises(PermissionError):
            inventory(Path("/"), vex.WHEEL_SHA, vex.BOM_SHA)


if __name__ == "__main__":
    unittest.main()
