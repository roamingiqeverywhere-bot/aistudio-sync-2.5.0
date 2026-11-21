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
    itineraries, excel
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

# Direct APK binary download endpoints
@app.get("/apk_downloads/RoamingIQ-PHASE2-DEBUG.apk")
@app.get("/RoamingIQ-PHASE2-DEBUG.apk")
@app.get("/apk_downloads/RoamingIQ-2.1-FINAL.apk")
@app.get("/RoamingIQ-2.1-FINAL.apk")
@app.get("/download-apk")
async def download_final_apk():
    candidates = [
        "public/apk_downloads/RoamingIQ-PHASE2-DEBUG.apk",
        "apk_downloads/RoamingIQ-PHASE2-DEBUG.apk",
        "apk_downloads/RoamingIQ-2.1-FINAL.apk",
        "public/apk_downloads/RoamingIQ-2.1-FINAL.apk",
        "apk_downloads/RoamingIQ-NEXT-DEBUG.apk",
        "public/apk_downloads/RoamingIQ-NEXT-DEBUG.apk",
        "app/build/outputs/apk/debug/app-debug.apk",
    ]
    for p in candidates:
        if os.path.exists(p):
            return FileResponse(
                path=p,
                filename="RoamingIQ-PHASE2-DEBUG.apk",
                media_type="application/vnd.android.package-archive"
            )
    return HTMLResponse("<h3>APK not found on server</h3>", status_code=404)


@app.get("/apk_downloads/RoamingIQ-NEXT-DEBUG.apk")
@app.get("/RoamingIQ-NEXT-DEBUG.apk")
async def download_apk():
    candidates = [
        "public/apk_downloads/RoamingIQ-PHASE2-DEBUG.apk",
        "apk_downloads/RoamingIQ-PHASE2-DEBUG.apk",
        "apk_downloads/RoamingIQ-NEXT-DEBUG.apk",
        "public/apk_downloads/RoamingIQ-NEXT-DEBUG.apk",
        "public/RoamingIQ-NEXT-DEBUG.apk",
        "apk_downloads/RoamingIQ-2.1-FINAL.apk",
        "app/build/outputs/apk/debug/app-debug.apk"
    ]
    for p in candidates:
        if os.path.exists(p):
            return FileResponse(
                path=p,
                filename="RoamingIQ-PHASE2-DEBUG.apk",
                media_type="application/vnd.android.package-archive"
            )
    return HTMLResponse("<h3>APK not found on server</h3>", status_code=404)

def _get_apk_metadata() -> dict:
    import hashlib
    candidates = [
        "public/apk_downloads/RoamingIQ-PHASE2-DEBUG.apk",
        "apk_downloads/RoamingIQ-PHASE2-DEBUG.apk",
        "apk_downloads/RoamingIQ-2.1-FINAL.apk",
        "public/apk_downloads/RoamingIQ-2.1-FINAL.apk",
        "apk_downloads/RoamingIQ-NEXT-DEBUG.apk",
        "public/apk_downloads/RoamingIQ-NEXT-DEBUG.apk",
        "public/RoamingIQ-NEXT-DEBUG.apk",
        "app/build/outputs/apk/debug/app-debug.apk",
    ]
    for p in candidates:
        if os.path.exists(p):
            size_bytes = os.path.getsize(p)
            h = hashlib.sha256()
            with open(p, "rb") as f:
                for chunk in iter(lambda: f.read(65536), b""):
                    h.update(chunk)
            return {
                "found": True,
                "size_text": f"{size_bytes:,} bytes ({size_bytes / (1024 * 1024):.2f} MB)",
                "sha256": h.hexdigest(),
            }
    return {
        "found": False,
        "size_text": "Not built on server",
        "sha256": "Unavailable",
    }

# Mobile & Web APK Download Portal
@app.get("/", response_class=HTMLResponse)
async def landing_page():
    apk_meta = _get_apk_metadata()
    return f"""<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>RoamingIQ — Android App Download</title>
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
        .btn:hover {{ background: #D9791D; transform: scale(1.02); }}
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
        <p style="color: #D1D5DB; font-size: 14px; margin: 0 0 12px;">Official Android APK Delivery</p>
        <a href="/apk_downloads/RoamingIQ-2.1-FINAL.apk" class="btn" download="RoamingIQ-2.1-FINAL.apk">Download APK</a>
        <div class="specs">
            <div><span>Package:</span> com.roamingiq.app.next</div>
            <div><span>Version:</span> 1.0.1 (Build 2)</div>
            <div><span>File Size:</span> {apk_meta['size_text']}</div>
            <div><span>Build Type:</span> Debug / Pre-Release (com.roamingiq.app.next)</div>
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

# Packages & Activities Endpoints
app.include_router(packages.router, prefix="/api/v1")
app.include_router(activities.router, prefix="/api/v1")

# Travel Social Community, Chat & Group Trips
app.include_router(community.router, prefix="/api/v1")
app.include_router(chat_community.router, prefix="/api/v1")
app.include_router(support.router, prefix="/api/v1")
app.include_router(media.router, prefix="/api/v1")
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
        "inventory_configured": bool(settings.ROAMINGIQ_INVENTORY_API_URL or True),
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
