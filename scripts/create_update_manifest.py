#!/usr/bin/env python3
"""Generate Danub update.json release metadata offline without APK execution or signature checks."""
from __future__ import annotations
import argparse, hashlib, json, os, re, stat, sys, tempfile
from pathlib import Path

GITHUB_OWNER, GITHUB_REPO = "jaimedrodriguezf-netizen", "Danub"
MAX_APK_BYTES, MAX_METADATA_BYTES, MAX_LONG = 150 * 1024 * 1024, 64 * 1024, (1 << 63) - 1
STRICT_INT_RE = re.compile(r"^(?:0|[1-9][0-9]*)$")
REQUIRED_PROPS = ("MAJOR", "MINOR", "PATCH", "VERSION_CODE")
_TAG_RE = re.compile(r"^[A-Za-z0-9._-]+$")
_ASSET_RE = re.compile(r"^[A-Za-z0-9._-]+\.apk$")


class ManifestError(Exception):
    pass


def _require_regular_file(path: Path, label: str) -> os.stat_result:
    try:
        st = path.stat()
    except OSError as exc:
        raise ManifestError(f"{label} not accessible ({path}): {exc.strerror or exc}") from exc
    if not stat.S_ISREG(st.st_mode):
        raise ManifestError(f"{label} is not a regular file: {path}")
    return st


def parse_version_properties(path: Path) -> tuple[int, int, int, int]:
    _require_regular_file(path, "version.properties")
    try:
        text = path.read_bytes().decode("utf-8")
    except UnicodeDecodeError as exc:
        raise ManifestError(f"version.properties is not valid UTF-8: {exc}") from exc

    raw: dict[str, str] = {}
    for lineno, line in enumerate(text.splitlines(), 1):
        stripped = line.strip()
        if not stripped or stripped.startswith(("#", "!")):
            continue
        if "=" not in line:
            raise ManifestError(f"Malformed version.properties line {lineno}: missing '='")
        key, val = line.split("=", 1)
        if not key or key != key.strip() or any(ch.isspace() for ch in key):
            raise ManifestError(f"Malformed property key at line {lineno} in {path}")
        if key in raw:
            raise ManifestError(f"Duplicate property {key!r} at line {lineno} in {path}")
        raw[key] = val

    parsed: dict[str, int] = {}
    for key in REQUIRED_PROPS:
        if key not in raw:
            raise ManifestError(f"Missing required property {key} in {path}")
        val = raw[key]
        if not STRICT_INT_RE.fullmatch(val):
            raise ManifestError(f"Property {key} must be an exact base-10 integer without leading zeros: {val!r}")
        num = int(val)
        if num > MAX_LONG:
            raise ManifestError(f"Property {key} exceeds 64-bit signed integer limit ({MAX_LONG})")
        if key == "VERSION_CODE" and num <= 0:
            raise ManifestError("VERSION_CODE must be a positive integer")
        parsed[key] = num
    return parsed["MAJOR"], parsed["MINOR"], parsed["PATCH"], parsed["VERSION_CODE"]


def hash_apk(path: Path) -> tuple[str, int]:
    st = _require_regular_file(path, "APK file")
    if st.st_size <= 0:
        raise ManifestError(f"APK file must be non-empty: {path}")
    if st.st_size > MAX_APK_BYTES:
        raise ManifestError(f"APK file exceeds {MAX_APK_BYTES} bytes (150 MiB): {path}")
    digest, total = hashlib.sha256(), 0
    with path.open("rb") as fh:
        while chunk := fh.read(65536):
            total += len(chunk)
            if total > MAX_APK_BYTES:
                raise ManifestError(f"APK file exceeds {MAX_APK_BYTES} bytes (150 MiB): {path}")
            digest.update(chunk)
    if total <= 0:
        raise ManifestError(f"APK file must be non-empty: {path}")
    return digest.hexdigest(), total


def read_release_notes(path: Path) -> str:
    st = _require_regular_file(path, "Notes file")
    if st.st_size > MAX_METADATA_BYTES:
        raise ManifestError(f"Notes file exceeds {MAX_METADATA_BYTES} bytes (64 KiB) manifest budget")
    try:
        text = path.read_bytes().decode("utf-8")
    except UnicodeDecodeError as exc:
        raise ManifestError(f"Notes file is not valid UTF-8: {exc}") from exc
    for ch in text:
        code = ord(ch)
        if (code < 0x20 and ch not in ("\n", "\r", "\t")) or code == 0x7F:
            raise ManifestError(f"Notes file contains unsafe control character U+{code:04X}")
    return text


def _validate_tag(tag: str) -> str:
    if not _TAG_RE.fullmatch(tag) or tag in (".", "..") or ".." in tag:
        raise ManifestError(f"Invalid tag: {tag!r}")
    return tag


def _validate_asset_name(asset_name: str) -> str:
    if not _ASSET_RE.fullmatch(asset_name) or asset_name in (".apk", "..apk") or ".." in asset_name:
        raise ManifestError(f"Invalid asset name: {asset_name!r}")
    return asset_name


def build_manifest_bytes(
    apk: Path,
    version_props: Path,
    notes_file: Path,
    tag: str | None = None,
    asset_name: str | None = None,
) -> tuple[bytes, str, int]:
    major, minor, patch, version_code = parse_version_properties(version_props)
    version_name = f"{major}.{minor}.{patch}"
    resolved_tag = _validate_tag(tag) if tag is not None else f"v{version_name}"
    resolved_asset = _validate_asset_name(asset_name) if asset_name is not None else f"danub-{resolved_tag}.apk"
    sha256, size_bytes = hash_apk(apk)
    payload = {
        "versionCode": version_code,
        "versionName": version_name,
        "apkUrl": f"https://github.com/{GITHUB_OWNER}/{GITHUB_REPO}/releases/download/{resolved_tag}/{resolved_asset}",
        "sha256": sha256,
        "sizeBytes": size_bytes,
        "releaseNotes": read_release_notes(notes_file),
    }
    encoded = (json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    if len(encoded) > MAX_METADATA_BYTES:
        raise ManifestError(f"Generated JSON ({len(encoded)} bytes) exceeds {MAX_METADATA_BYTES} bytes (64 KiB)")
    return encoded, version_name, version_code


def write_new_file_atomic(output: Path, data: bytes) -> None:
    if os.path.lexists(output):
        raise ManifestError(f"Output file already exists (refusing to overwrite): {output}")
    parent = output.parent if str(output.parent) else Path(".")
    if not parent.is_dir():
        raise ManifestError(f"Output directory does not exist: {parent}")
    tmp_path: str | None = None
    try:
        with tempfile.NamedTemporaryFile(mode="wb", dir=parent, prefix=f".{output.name}.", suffix=".tmp", delete=False) as tmp:
            tmp_path = tmp.name
            tmp.write(data)
            tmp.flush()
            os.fsync(tmp.fileno())
        try:
            os.link(tmp_path, output)
        except FileExistsError as exc:
            raise ManifestError(f"Output file already exists (refusing to overwrite): {output}") from exc
    finally:
        if tmp_path is not None and os.path.exists(tmp_path):
            os.unlink(tmp_path)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Generate deterministic update.json for a Danub GitHub release (offline; no APK manifest/signature check).")
    parser.add_argument("--apk", required=True, type=Path, help="Path to built release APK file (<= 150 MiB).")
    parser.add_argument("--version-properties", required=True, type=Path, help="Path to post-build version.properties.")
    parser.add_argument("--notes-file", required=True, type=Path, help="Path to UTF-8 plain-text release notes file.")
    parser.add_argument("--output", required=True, type=Path, help="Destination path for update.json (must not exist).")
    parser.add_argument("--tag", default=None, help="Optional GitHub release tag (default: v<MAJOR>.<MINOR>.<PATCH>); use for prerelease tags.")
    parser.add_argument("--asset-name", default=None, help="Optional APK asset filename (default: danub-<tag>.apk).")
    args = parser.parse_args(argv)
    try:
        if os.path.lexists(args.output):
            raise ManifestError(f"Output file already exists (refusing to overwrite): {args.output}")
        encoded, version_name, version_code = build_manifest_bytes(
            args.apk, args.version_properties, args.notes_file, tag=args.tag, asset_name=args.asset_name
        )
        write_new_file_atomic(args.output, encoded)
    except (ManifestError, OSError) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1
    print(f"Generated {args.output} for v{version_name} (versionCode={version_code})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
