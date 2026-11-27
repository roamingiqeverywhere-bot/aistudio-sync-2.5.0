from contextlib import asynccontextmanager
try:
    from fastapi import FastAPI, Response
    from fastapi.middleware.cors import CORSMiddleware
    from fastapi.responses import FileResponse, HTMLResponse
    from fastapi.staticfiles import StaticFiles
except ImportError:
    class FastAPI:
        def __init__(self, *args, **kwargs):
            self.included_routers = []
            self.middleware_calls = []
            self.routes = {}
        def add_middleware(self, middleware_cls, **kwargs):
            self.middleware_calls.append((middleware_cls, kwargs))
        def mount(self, path, app=None, name=None): pass
        def include_router(self, router, prefix=""):
            self.included_routers.append((router, prefix))
        def get(self, path, **kwargs):
            def decorator(fn):
                self.routes[("GET", path)] = fn
                return fn
            return decorator
    class Response:
        def __init__(self):
            self.status_code = 200
    class CORSMiddleware: pass
    class FileResponse:
        def __init__(self, path: str, filename: str = "", media_type: str = "", status_code: int = 200):
            self.path = path
            self.filename = filename
            self.media_type = media_type
            self.status_code = status_code
    class HTMLResponse:
        def __init__(self, content: str, status_code: int = 200):
            self.content = content
            self.status_code = status_code
    class StaticFiles:
        def __init__(self, *args, **kwargs): pass

try:
    from fastapi.responses import JSONResponse
except ImportError:
    class JSONResponse(dict):
        def __init__(self, content=None, status_code: int = 200, **kwargs):
            super().__init__(content or {})
            self.status_code = status_code
            self.content = content

import hashlib
import json
import os
from .core.config import settings
from .core.db import (
    init_db,
    get_database_status,
    validate_database_engine,
    is_database_ready,
    is_production_environment,
)
from .services.storage_service import storage_service
from .services.firestore_sync import firestore_sync
from .api.endpoints import (
    chat, planner, destinations, admin, research, knowledge, trips,
    bus_routes, auth, bookings, operators, payments, expenses,
    packages, activities, community, chat_community, support, media, notifications,
    itineraries, excel, private_storage, google_pay_upi
)

@asynccontextmanager
async def lifespan(app_instance: FastAPI):
    validate_database_engine()
    if not is_production_environment() or settings.should_auto_migrate_on_startup():
        init_db()
        try:
            from .services.bus_route_service import bus_route_service
            bus_route_service.ensure_tables()
        except Exception:
            pass
    yield

app = FastAPI(
    title="RoamingIQ Backend API",
    version="2.5.0",
    description="RoamingIQ Travel Packages, Activities, Destinations, Itineraries, Excel CMS & AI Engine",
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=settings.ALLOWED_ORIGINS,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Known Android debug signing certificate SHA-256 digests — NEVER accepted as an official release signer
KNOWN_DEBUG_SIGNER_SHA256 = (
    "61:EC:DB:15:3C:18:17:E7:2B:E7:D7:5F:EE:05:13:94:"
    "57:C1:84:88:1F:68:3E:A4:FA:AD:29:B8:95:CD:47:8A"
)
ACTUAL_WORKSPACE_DEBUG_SIGNER_SHA256 = (
    "61:EC:DB:15:0B:27:86:E0:23:9D:26:D6:0D:84:C4:9E:"
    "2E:52:49:47:27:63:71:56:29:8A:FE:65:33:75:2F:FA"
)
_BLOCKED_DEBUG_SIGNER_HEX = {
    KNOWN_DEBUG_SIGNER_SHA256.replace(":", "").upper(),
    ACTUAL_WORKSPACE_DEBUG_SIGNER_SHA256.replace(":", "").upper(),
}
APP_PACKAGE_NAME = "com.roamingiq.app.next"
APP_VERSION_NAME = "2.5.0"
APP_VERSION_CODE = 4

_DEBUG_APK_CANDIDATES = [
    "public/apk_downloads/RoamingIQ-PHASE2-DEBUG.apk",
    "apk_downloads/RoamingIQ-PHASE2-DEBUG.apk",
    "apk_downloads/RoamingIQ-2.1-FINAL.apk",
    "public/apk_downloads/RoamingIQ-2.1-FINAL.apk",
    "apk_downloads/RoamingIQ-NEXT-DEBUG.apk",
    "public/apk_downloads/RoamingIQ-NEXT-DEBUG.apk",
    "public/RoamingIQ-NEXT-DEBUG.apk",
    "app/build/outputs/apk/debug/app-debug.apk",
]


def _sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def _resolve_verified_release_apk() -> dict:
    """
    Evaluates whether a release-signed, manifest-verified production APK exists.
    Never treats a debug APK or an unverified binary as an official production release.
    """
    apk_path = os.getenv("VERIFIED_RELEASE_APK_PATH", settings.VERIFIED_RELEASE_APK_PATH).strip()
    manifest_path = os.getenv("VERIFIED_RELEASE_APK_MANIFEST", settings.VERIFIED_RELEASE_APK_MANIFEST).strip()

    base = {
        "release_ready": False,
        "found": False,
        "package_name": APP_PACKAGE_NAME,
        "version_name": APP_VERSION_NAME,
        "version_code": APP_VERSION_CODE,
        "build_type": "RELEASE_PENDING",
        "signing_status": "PENDING_RELEASE_SIGNING",
        "signer_sha256": None,
        "size_bytes": 0,
        "size_text": "Not published (signing verification pending)",
        "sha256": None,
        "download_url": None,
        "path": None,
        "reason": "Verified release APK and signing manifest not present.",
    }
    if not apk_path or not manifest_path:
        return base
    if not os.path.isfile(apk_path) or not os.path.isfile(manifest_path):
        return base

    try:
        with open(manifest_path, "r", encoding="utf-8") as mf:
            manifest = json.load(mf)
    except Exception:
        base["signing_status"] = "INVALID_MANIFEST"
        base["reason"] = "Release APK verification manifest could not be parsed."
        return base

    actual_sha256 = _sha256_file(apk_path)
    expected_sha256 = str(manifest.get("sha256") or "").strip().lower()
    signer_sha256 = str(manifest.get("signer_sha256") or "").strip().upper()
    manifest_signing_status = str(manifest.get("signing_status") or "").strip().upper()
    manifest_build_type = str(manifest.get("build_type") or "").strip().upper()
    manifest_pkg = str(manifest.get("package_name") or "").strip()
    manifest_ver = str(manifest.get("version_name") or "").strip()
    manifest_code = manifest.get("version_code")

    if manifest_signing_status != "RELEASE_SIGNED_VERIFIED" or manifest_build_type != "RELEASE":
        base["signing_status"] = "UNVERIFIED_RELEASE_ARTIFACT"
        base["reason"] = "Release manifest is not marked RELEASE_SIGNED_VERIFIED."
        return base
    normalized_signer_hex = signer_sha256.replace(":", "").upper()
    if not normalized_signer_hex or normalized_signer_hex in _BLOCKED_DEBUG_SIGNER_HEX:
        base["signing_status"] = "REJECTED_DEBUG_CERTIFICATE"
        base["reason"] = "Debug-signed APK cannot be served as an official production release."
        return base
    if bool(manifest.get("debuggable", False)):
        base["signing_status"] = "REJECTED_DEBUGGABLE_APK"
        base["reason"] = "Debuggable APK (application-debuggable=true) cannot be served as an official production release."
        return base
    if not expected_sha256 or actual_sha256.lower() != expected_sha256:
        base["signing_status"] = "CHECKSUM_MISMATCH"
        base["reason"] = "Release APK SHA-256 does not match verification manifest."
        return base
    if manifest_pkg != APP_PACKAGE_NAME or manifest_ver != APP_VERSION_NAME or int(manifest_code or 0) != APP_VERSION_CODE:
        base["signing_status"] = "METADATA_MISMATCH"
        base["reason"] = "Release APK package/version metadata does not match RoamingIQ 2.5.0 (versionCode 4)."
        return base

    size_bytes = os.path.getsize(apk_path)
    return {
        "release_ready": True,
        "found": True,
        "package_name": APP_PACKAGE_NAME,
        "version_name": APP_VERSION_NAME,
        "version_code": APP_VERSION_CODE,
        "build_type": "RELEASE",
        "signing_status": "RELEASE_SIGNED_VERIFIED",
        "signer_sha256": signer_sha256,
        "size_bytes": size_bytes,
        "size_text": f"{size_bytes:,} bytes ({size_bytes / (1024 * 1024):.2f} MB)",
        "sha256": actual_sha256,
        "download_url": "/apk_downloads/RoamingIQ-2.5.0-release.apk",
        "path": apk_path,
        "reason": "Verified release-signed APK ready for direct distribution.",
    }


def _resolve_debug_apk() -> dict:
    for p in _DEBUG_APK_CANDIDATES:
        if os.path.isfile(p):
            size_bytes = os.path.getsize(p)
            return {
                "found": True,
                "path": p,
                "package_name": APP_PACKAGE_NAME,
                "version_name": APP_VERSION_NAME,
                "version_code": APP_VERSION_CODE,
                "build_type": "DEBUG_PRE_RELEASE_ONLY",
                "signing_status": "DEBUG_SIGNED_NOT_FOR_PRODUCTION",
                "size_bytes": size_bytes,
                "size_text": f"{size_bytes:,} bytes ({size_bytes / (1024 * 1024):.2f} MB)",
                "sha256": _sha256_file(p),
                "download_url": "/apk_downloads/RoamingIQ-PHASE2-DEBUG.apk",
            }
    return {
        "found": False,
        "path": None,
        "package_name": APP_PACKAGE_NAME,
        "version_name": APP_VERSION_NAME,
        "version_code": APP_VERSION_CODE,
        "build_type": "DEBUG_PRE_RELEASE_ONLY",
        "signing_status": "UNAVAILABLE",
        "size_bytes": 0,
        "size_text": "Not built on server",
        "sha256": "Unavailable",
        "download_url": None,
    }


def _get_apk_metadata() -> dict:
    release_info = _resolve_verified_release_apk()
    debug_info = _resolve_debug_apk()
    active = release_info if release_info["release_ready"] else debug_info
    return {
        "package_name": APP_PACKAGE_NAME,
        "version_name": APP_VERSION_NAME,
        "version_code": APP_VERSION_CODE,
        "release_ready": release_info["release_ready"],
        "signing_status": release_info["signing_status"],
        "build_type": release_info["build_type"] if release_info["release_ready"] else "DEBUG_PRE_RELEASE_ONLY",
        "found": active["found"],
        "size_bytes": active["size_bytes"],
        "size_text": active["size_text"],
        "sha256": active["sha256"] or "Unavailable",
        "download_url": release_info["download_url"] if release_info["release_ready"] else None,
        "debug_download_url": debug_info["download_url"],
        "release_artifact": {k: v for k, v in release_info.items() if k != "path"},
        "debug_artifact": {k: v for k, v in debug_info.items() if k != "path"},
    }


@app.get("/api/v1/app/apk-metadata")
async def get_apk_distribution_metadata():
    """Returns accurate, signing-verified APK distribution metadata (never mislabels debug as release)."""
    return _get_apk_metadata()


# Controlled Official Release APK download endpoint (strictly gated by release signing verification)
@app.get("/apk_downloads/RoamingIQ-2.5.0-release.apk")
@app.get("/apk_downloads/RoamingIQ-2.5.0.apk")
@app.get("/download-release-apk")
@app.get("/download-apk")
async def download_verified_release_apk():
    release_info = _resolve_verified_release_apk()
    if not release_info["release_ready"] or not release_info["path"]:
        return JSONResponse(
            status_code=404,
            content={
                "status": "RELEASE_APK_PENDING_SIGNING_VERIFICATION",
                "detail": release_info["reason"],
                "package_name": APP_PACKAGE_NAME,
                "version_name": APP_VERSION_NAME,
                "version_code": APP_VERSION_CODE,
                "signing_status": release_info["signing_status"],
                "release_ready": False,
            },
        )
    resp = FileResponse(
        path=release_info["path"],
        filename=f"RoamingIQ-{APP_VERSION_NAME}-release.apk",
        media_type="application/vnd.android.package-archive",
    )
    if hasattr(resp, "headers") and resp.headers is not None:
        resp.headers["X-RoamingIQ-Build-Type"] = "RELEASE"
        resp.headers["X-RoamingIQ-Signing-Status"] = "RELEASE_SIGNED_VERIFIED"
        resp.headers["X-RoamingIQ-SHA256"] = str(release_info["sha256"])
    return resp


# Pre-release Debug APK binary download endpoints (explicitly labeled DEBUG_PRE_RELEASE_ONLY)
@app.get("/apk_downloads/RoamingIQ-PHASE2-DEBUG.apk")
@app.get("/RoamingIQ-PHASE2-DEBUG.apk")
@app.get("/apk_downloads/RoamingIQ-2.1-FINAL.apk")
@app.get("/RoamingIQ-2.1-FINAL.apk")
async def download_final_apk():
    debug_info = _resolve_debug_apk()
    if debug_info["found"] and debug_info["path"]:
        resp = FileResponse(
            path=debug_info["path"],
            filename="RoamingIQ-PHASE2-DEBUG.apk",
            media_type="application/vnd.android.package-archive",
        )
        if hasattr(resp, "headers") and resp.headers is not None:
            resp.headers["X-RoamingIQ-Build-Type"] = "DEBUG_PRE_RELEASE_ONLY"
            resp.headers["X-RoamingIQ-Signing-Status"] = "DEBUG_SIGNED_NOT_FOR_PRODUCTION"
        return resp
    return HTMLResponse("<h3>Pre-release Debug APK not found on server</h3>", status_code=404)


@app.get("/apk_downloads/RoamingIQ-NEXT-DEBUG.apk")
@app.get("/RoamingIQ-NEXT-DEBUG.apk")
async def download_apk():
    return await download_final_apk()


# Mobile & Web APK Download Portal
@app.get("/", response_class=HTMLResponse)
async def landing_page():
    apk_meta = _get_apk_metadata()
    if apk_meta["release_ready"]:
        status_banner = "Official Release APK (Release-Signed & Verified)"
        primary_action = (
            f'<a href="{apk_meta["download_url"]}" class="btn" '
            f'download="RoamingIQ-{APP_VERSION_NAME}-release.apk">Download Official Release APK</a>'
        )
        build_label = f"Release ({APP_PACKAGE_NAME})"
    else:
        status_banner = "Official Production Release APK: Pending Release Signing Verification"
        if apk_meta["debug_download_url"]:
            primary_action = (
                '<div class="notice">Official release download is locked until release signing is verified.</div>'
                f'<a href="{apk_meta["debug_download_url"]}" class="btn btn-secondary" '
                'download="RoamingIQ-PHASE2-DEBUG.apk">Download Pre-Release Debug Build (QA Only)</a>'
            )
        else:
            primary_action = '<div class="notice">Official release download is locked until release signing is verified.</div>'
        build_label = f"Debug / Pre-Release QA Only — NOT Official Production ({APP_PACKAGE_NAME})"

    return f"""<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>RoamingIQ — Android App Distribution</title>
    <style>
        body {{
            margin: 0;
            padding: 0;
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
            background-color: #172B3A;
            color: #F8FAFC;
            display: flex;
            justify-content: center;
            align-items: center;
            min-height: 100vh;
        }}
        .container {{
            max-width: 480px;
            width: 90%;
            background: #1E3547;
            border: 1px solid #2A485E;
            border-radius: 16px;
            padding: 32px 24px;
            text-align: center;
            box-shadow: 0 8px 32px rgba(0,0,0,0.5);
        }}
        .logo {{
            width: 72px;
            height: 72px;
            background: #F28C28;
            border-radius: 18px;
            margin: 0 auto 16px;
            display: flex;
            align-items: center;
            justify-content: center;
            font-size: 36px;
            font-weight: 900;
            color: white;
        }}
        h1 {{ margin: 0 0 6px; font-size: 24px; color: #FFFFFF; }}
        .tagline {{ color: #2DD4BF; font-weight: 600; font-size: 14px; margin-bottom: 20px; }}
        .btn {{
            display: inline-block;
            background: #F28C28;
            color: #FFFFFF;
            text-decoration: none;
            padding: 16px 28px;
            border-radius: 12px;
            font-weight: 700;
            font-size: 16px;
            margin: 16px 0;
            width: 80%;
            box-shadow: 0 4px 14px rgba(242,140,40,0.4);
            transition: transform 0.1s ease;
        }}
        .btn-secondary {{
            background: #334155;
            box-shadow: none;
            font-size: 14px;
        }}
        .btn:hover {{ background: #D9791D; transform: scale(1.02); }}
        .notice {{
            background: #3B2818;
            border: 1px solid #F59E0B;
            color: #FDE68A;
            border-radius: 10px;
            padding: 12px;
            font-size: 13px;
            margin: 12px 0;
        }}
        .specs {{
            background: #132330;
            border: 1px solid #2A485E;
            border-radius: 10px;
            padding: 14px;
            text-align: left;
            font-size: 12px;
            color: #94A3B8;
            margin-top: 20px;
            line-height: 1.6;
        }}
        .specs span {{ color: #F8FAFC; font-weight: 600; }}
        .hash {{ word-break: break-all; font-family: monospace; color: #2DD4BF; font-size: 11px; }}
    </style>
</head>
<body>
    <div class="container">
        <div class="logo">R</div>
        <h1>RoamingIQ</h1>
        <div class="tagline">Travel Smarter. Explore More.</div>
        <p style="color: #D1D5DB; font-size: 14px; margin: 0 0 12px;">{status_banner}</p>
        {primary_action}
        <div class="specs">
            <div><span>Package:</span> {APP_PACKAGE_NAME}</div>
            <div><span>Version:</span> {APP_VERSION_NAME} (Build {APP_VERSION_CODE})</div>
            <div><span>Signing Status:</span> {apk_meta['signing_status']}</div>
            <div><span>File Size:</span> {apk_meta['size_text']}</div>
            <div><span>Build Type:</span> {build_label}</div>
            <div><span>SHA-256:</span></div>
            <div class="hash">{apk_meta['sha256']}</div>
        </div>
    </div>
</body>
</html>"""

if os.path.exists("public/apk_downloads"):
    app.mount("/apk_downloads", StaticFiles(directory="public/apk_downloads"), name="apk_downloads")
elif os.path.exists("apk_downloads"):
    app.mount("/apk_downloads", StaticFiles(directory="apk_downloads"), name="apk_downloads")

# Static file mounts
if os.path.exists("public/uploads"):
    app.mount("/uploads", StaticFiles(directory="public/uploads"), name="uploads")
elif os.path.exists("uploads"):
    app.mount("/uploads", StaticFiles(directory="uploads"), name="uploads")

# Authentication & Role Separation Endpoints
app.include_router(auth.router, prefix="/api/v1")
app.include_router(bookings.router, prefix="/api/v1")
app.include_router(operators.router, prefix="/api/v1")
app.include_router(payments.router, prefix="/api/v1")
app.include_router(google_pay_upi.router, prefix="/api")

# Packages & Activities Endpoints
app.include_router(packages.router, prefix="/api/v1")
app.include_router(activities.router, prefix="/api/v1")

# Travel Social Community, Chat & Group Trips
app.include_router(community.router, prefix="/api/v1")
app.include_router(chat_community.router, prefix="/api/v1")
app.include_router(support.router, prefix="/api/v1")
app.include_router(media.router, prefix="/api/v1")
app.include_router(private_storage.router, prefix="/api/v1")
app.include_router(notifications.router, prefix="/api/v1")

# Core RoamingIQ Travel Assistant Endpoints
app.include_router(chat.router, prefix="/api/v1")
app.include_router(planner.router, prefix="/api/v1")
app.include_router(destinations.router, prefix="/api/v1")
app.include_router(bus_routes.router, prefix="/api/v1")

# Research AI & Knowledge Base Endpoints (from Research AI Module)
app.include_router(research.router, prefix="/api/v1")
app.include_router(knowledge.router, prefix="/api/v1")
app.include_router(trips.router, prefix="/api/v1")
app.include_router(expenses.router, prefix="/api/v1")
app.include_router(admin.router, prefix="/api/v1")
app.include_router(itineraries.router, prefix="/api/v1")
app.include_router(excel.router, prefix="/api/v1")

@app.get("/api/v1/health")
@app.get("/health")
async def health():
    cld_set = storage_service.get_cloudinary_credentials() is not None
    db_status = get_database_status()
    is_prod = is_production_environment()
    ready_state = is_database_ready()
    return {
        "status": "ok" if ready_state else "degraded",
        "service": "roamingiq-backend",
        "version": "2.5.0",
        "environment": "production" if is_prod else "development",
        "ready": ready_state,
        "database": db_status,
        "cloudinary_configured": cld_set,
        "gemini_configured": bool(settings.GEMINI_API_KEY),
        "web_research_enabled": bool(settings.GEMINI_API_KEY),
        "inventory_configured": bool((settings.ROAMINGIQ_INVENTORY_API_URL or "").strip()),
        "internal_catalog_enabled": True,
        "firestore_mirror": firestore_sync.get_status(),
    }


@app.get("/api/v1/ready")
@app.get("/ready")
async def ready():
    """
    Readiness probe for container orchestrators (e.g. Koyeb).
    Returns HTTP 200 when ready to accept user traffic.
    Returns HTTP 503 if:
      - In production and PostgreSQL connection is unavailable or SQLite is active.
      - In development and database is disconnected.
    """
    db_status = get_database_status()
    is_prod = is_production_environment()
    ready_state = is_database_ready()

    if not ready_state:
        detail_msg = (
            "CRITICAL: Production database is not ready or SQLite is active. "
            "A working PostgreSQL DATABASE_URL is strictly required in production."
            if is_prod
            else "Database is not connected."
        )
        return JSONResponse(
            status_code=503,
            content={
                "ready": False,
                "status": "UNAVAILABLE",
                "environment": "production" if is_prod else "development",
                "detail": detail_msg,
                "database": db_status,
            }
        )

    return {
        "ready": True,
        "status": "READY",
        "environment": "production" if is_prod else "development",
        "active_engine": db_status.get("active_engine"),
        "connected": True,
    }

if __name__ == "__main__":
    import uvicorn
    uvicorn.run(
        "app.main:app",
        host=settings.HOST,
        port=settings.PORT,
        reload=(settings.ENVIRONMENT != "production"),
    )
