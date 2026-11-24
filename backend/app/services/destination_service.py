import json
import re
import time
import uuid
from typing import Any, Dict, List, Optional, Tuple

from ..core.cache import cache
from ..core.db import connect, seed_fresh_start_destinations


def _slugify(value: str) -> str:
    slug = re.sub(r"[^a-z0-9]+", "-", (value or "").strip().lower()).strip("-")
    return slug or f"dest-{uuid.uuid4().hex[:8]}"


def _safe_json_list(raw: Any) -> List[Any]:
    if isinstance(raw, list):
        return raw
    if not raw:
        return []
    try:
        parsed = json.loads(raw)
        return parsed if isinstance(parsed, list) else []
    except Exception:
        return []


def _row_to_destination(row: Any) -> Dict[str, Any]:
    d = dict(row)
    return {
        "id": d["id"],
        "slug": d.get("slug") or _slugify(d.get("name", "")),
        "name": d["name"],
        "state": d.get("state") or "",
        "country": d.get("country") or "India",
        "latitude": d.get("latitude"),
        "longitude": d.get("longitude"),
        "overview": d.get("overview") or "",
        "description": d.get("description") or d.get("overview") or "",
        "history_culture": d.get("history_culture") or "",
        "highlights": _safe_json_list(d.get("highlights_json")),
        "categories": _safe_json_list(d.get("categories_json")),
        "tags": _safe_json_list(d.get("tags_json")),
        "cover_image_url": d.get("cover_image_url") or "",
        "gallery": _safe_json_list(d.get("gallery_json")),
        "top_attractions": _safe_json_list(d.get("top_attractions_json")),
        "famous_foods": _safe_json_list(d.get("famous_foods_json")),
        "popular_stay_areas": _safe_json_list(d.get("popular_stay_areas_json")),
        "best_seasons": d.get("best_seasons") or "",
        "weather_notes": d.get("weather_notes") or "",
        "local_experiences": _safe_json_list(d.get("local_experiences_json")),
        "transport_access": d.get("transport_access") or "",
        "safety_tips": _safe_json_list(d.get("safety_tips_json")),
        "source_url": d.get("source_url") or "",
        "license_attribution": d.get("license_attribution") or "RoamingIQ Editorial",
        "verified_date": d.get("verified_date") or "",
        "status": (d.get("status") or ("PUBLISHED" if d.get("is_published") else "DRAFT")).upper(),
        "review_status": (d.get("review_status") or "VERIFIED").upper(),
        "is_published": bool(d.get("is_published", 0)) and (d.get("status") or "PUBLISHED").upper() == "PUBLISHED",
        "created_at": d.get("created_at"),
        "updated_at": d.get("updated_at"),
    }


class DestinationKnowledgeService:
    """
    PostgreSQL/SQLite-backed destination catalog and travel guide service.
    Single source of truth — zero in-memory-only business records.
    """

    def _ensure_table(self, c) -> None:
        if getattr(c, "dialect", "sqlite") == "postgresql":
            # Production/PostgreSQL schema is managed exclusively by explicit SQL migrations (001-005).
            return
        c.execute("""
        CREATE TABLE IF NOT EXISTS destinations (
            id TEXT PRIMARY KEY,
            slug TEXT NOT NULL UNIQUE,
            name TEXT NOT NULL,
            state TEXT NOT NULL DEFAULT '',
            country TEXT NOT NULL DEFAULT 'India',
            latitude REAL,
            longitude REAL,
            overview TEXT NOT NULL DEFAULT '',
            description TEXT NOT NULL DEFAULT '',
            history_culture TEXT NOT NULL DEFAULT '',
            highlights_json TEXT NOT NULL DEFAULT '[]',
            categories_json TEXT NOT NULL DEFAULT '[]',
            tags_json TEXT NOT NULL DEFAULT '[]',
            cover_image_url TEXT NOT NULL DEFAULT '',
            gallery_json TEXT NOT NULL DEFAULT '[]',
            top_attractions_json TEXT NOT NULL DEFAULT '[]',
            famous_foods_json TEXT NOT NULL DEFAULT '[]',
            popular_stay_areas_json TEXT NOT NULL DEFAULT '[]',
            best_seasons TEXT NOT NULL DEFAULT '',
            weather_notes TEXT NOT NULL DEFAULT '',
            local_experiences_json TEXT NOT NULL DEFAULT '[]',
            transport_access TEXT NOT NULL DEFAULT '',
            safety_tips_json TEXT NOT NULL DEFAULT '[]',
            source_url TEXT NOT NULL DEFAULT '',
            license_attribution TEXT NOT NULL DEFAULT 'RoamingIQ Editorial',
            verified_date TEXT NOT NULL DEFAULT '',
            status TEXT NOT NULL DEFAULT 'DRAFT',
            review_status TEXT NOT NULL DEFAULT 'VERIFIED',
            is_published INTEGER NOT NULL DEFAULT 0,
            created_at REAL NOT NULL,
            updated_at REAL NOT NULL
        )
        """)
        seed_fresh_start_destinations(c)

    def list_destinations(
        self,
        *,
        include_drafts: bool = False,
        status: Optional[str] = None,
        category: Optional[str] = None,
        search: Optional[str] = None,
        limit: int = 50,
        offset: int = 0,
    ) -> Tuple[List[Dict[str, Any]], int]:
        safe_limit = max(1, min(int(limit or 50), 200))
        safe_offset = max(0, int(offset or 0))

        with connect() as c:
            self._ensure_table(c)
            where = ["status != 'ARCHIVED'"]
            params: List[Any] = []

            if status and status.strip() and status.strip().upper() != "ALL":
                where.append("UPPER(status) = ?")
                params.append(status.strip().upper())
            elif not include_drafts:
                where.append("UPPER(status) = 'PUBLISHED' AND is_published = 1")

            if search and search.strip():
                q = f"%{search.strip().lower()}%"
                where.append(
                    "(LOWER(name) LIKE ? OR LOWER(state) LIKE ? OR LOWER(overview) LIKE ? OR LOWER(tags_json) LIKE ?)"
                )
                params.extend([q, q, q, q])

            if category and category.strip() and category.strip().lower() != "all":
                where.append("LOWER(categories_json) LIKE ?")
                params.append(f"%{category.strip().lower()}%")

            where_sql = " AND ".join(where)
            total = c.execute(f"SELECT COUNT(*) FROM destinations WHERE {where_sql}", tuple(params)).fetchone()[0]
            rows = c.execute(
                f"SELECT * FROM destinations WHERE {where_sql} ORDER BY is_published DESC, updated_at DESC LIMIT ? OFFSET ?",
                tuple(params + [safe_limit, safe_offset]),
            ).fetchall()

        return [_row_to_destination(r) for r in rows], int(total)

    def list_all(self, include_drafts: bool = False) -> List[Dict[str, Any]]:
        items, _ = self.list_destinations(include_drafts=include_drafts, limit=200, offset=0)
        return items

    def get_by_id_or_slug(self, identifier: str, include_drafts: bool = False) -> Optional[Dict[str, Any]]:
        key = (identifier or "").strip()
        if not key:
            return None
        key_lower = key.lower()
        slug_key = _slugify(key)
        with connect() as c:
            self._ensure_table(c)
            row = c.execute(
                """
                SELECT * FROM destinations
                WHERE LOWER(id) = ? OR LOWER(slug) = ? OR LOWER(name) = ?
                LIMIT 1
                """,
                (key_lower, slug_key, key_lower),
            ).fetchone()
            if not row:
                row = c.execute(
                    "SELECT * FROM destinations WHERE LOWER(name) LIKE ? OR LOWER(slug) LIKE ? LIMIT 1",
                    (f"%{key_lower}%", f"%{slug_key}%"),
                ).fetchone()
        if not row:
            return None
        dest = _row_to_destination(row)
        if not include_drafts and (dest["status"] != "PUBLISHED" or not dest["is_published"]):
            return None
        return dest

    def get_destination(self, name: str) -> Dict[str, Any]:
        found = self.get_by_id_or_slug(name, include_drafts=True)
        if found:
            return found
        # Honest unseeded metadata fallback (does NOT persist or fabricate ratings/prices)
        clean_name = (name or "").strip().title()
        return {
            "id": f"unlisted_{_slugify(clean_name)}",
            "slug": _slugify(clean_name),
            "name": clean_name,
            "state": "",
            "country": "India",
            "latitude": None,
            "longitude": None,
            "overview": f"No published destination guide exists yet for {clean_name}. Add and publish it from Admin CMS.",
            "description": "",
            "history_culture": "",
            "highlights": [],
            "categories": [],
            "tags": [],
            "cover_image_url": "",
            "gallery": [],
            "top_attractions": [],
            "famous_foods": [],
            "popular_stay_areas": [],
            "best_seasons": "",
            "weather_notes": "",
            "local_experiences": [],
            "transport_access": "",
            "safety_tips": [],
            "source_url": "",
            "license_attribution": "RoamingIQ Editorial",
            "verified_date": "",
            "status": "UNPUBLISHED",
            "review_status": "UNVERIFIED",
            "is_published": False,
        }

    def upsert_destination(self, payload: Dict[str, Any], dest_id_override: Optional[str] = None) -> Dict[str, Any]:
        name = str(payload.get("name") or "").strip()
        if not name:
            raise ValueError("Destination name is required")

        raw_id = (dest_id_override or payload.get("id") or "").strip()
        dest_id = raw_id or f"dest_{_slugify(name)[:24]}_{uuid.uuid4().hex[:6]}"
        slug = _slugify(str(payload.get("slug") or name))

        status = str(payload.get("status") or ("PUBLISHED" if payload.get("is_published", False) else "DRAFT")).strip().upper()
        if status not in ("DRAFT", "PUBLISHED", "ARCHIVED"):
            raise ValueError("status must be DRAFT, PUBLISHED, or ARCHIVED")
        is_published = 1 if (status == "PUBLISHED" and bool(payload.get("is_published", True))) else 0
        if status == "DRAFT":
            is_published = 0

        review_status = str(payload.get("review_status") or "VERIFIED").strip().upper()
        if review_status not in ("VERIFIED", "UNDER_REVIEW", "FLAGGED"):
            review_status = "VERIFIED"

        lat = payload.get("latitude")
        lon = payload.get("longitude")
        latitude = float(lat) if lat not in (None, "") else None
        longitude = float(lon) if lon not in (None, "") else None

        now = time.time()
        with connect() as c:
            self._ensure_table(c)
            existing = c.execute("SELECT * FROM destinations WHERE id = ?", (dest_id,)).fetchone()
            if existing:
                ex = dict(existing)
                created_at = ex["created_at"]
                if not payload.get("slug"):
                    slug = ex.get("slug") or slug
            else:
                created_at = now
                slug_conflict = c.execute("SELECT id FROM destinations WHERE slug = ?", (slug,)).fetchone()
                if slug_conflict and slug_conflict["id"] != dest_id:
                    slug = f"{slug}-{uuid.uuid4().hex[:4]}"

            c.execute(
                """
                INSERT OR REPLACE INTO destinations (
                    id, slug, name, state, country, latitude, longitude, overview, description,
                    history_culture, highlights_json, categories_json, tags_json, cover_image_url,
                    gallery_json, top_attractions_json, famous_foods_json, popular_stay_areas_json,
                    best_seasons, weather_notes, local_experiences_json, transport_access,
                    safety_tips_json, source_url, license_attribution, verified_date,
                    status, review_status, is_published, created_at, updated_at
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                (
                    dest_id,
                    slug,
                    name,
                    str(payload.get("state") or "").strip(),
                    str(payload.get("country") or "India").strip(),
                    latitude,
                    longitude,
                    str(payload.get("overview") or payload.get("description") or "").strip(),
                    str(payload.get("description") or payload.get("overview") or "").strip(),
                    str(payload.get("history_culture") or "").strip(),
                    json.dumps(payload.get("highlights") or [], ensure_ascii=False),
                    json.dumps(payload.get("categories") or [], ensure_ascii=False),
                    json.dumps(payload.get("tags") or [], ensure_ascii=False),
                    str(payload.get("cover_image_url") or payload.get("image_url") or "").strip(),
                    json.dumps(payload.get("gallery") or [], ensure_ascii=False),
                    json.dumps(payload.get("top_attractions") or [], ensure_ascii=False),
                    json.dumps(payload.get("famous_foods") or [], ensure_ascii=False),
                    json.dumps(payload.get("popular_stay_areas") or [], ensure_ascii=False),
                    str(payload.get("best_seasons") or "").strip(),
                    str(payload.get("weather_notes") or "").strip(),
                    json.dumps(payload.get("local_experiences") or [], ensure_ascii=False),
                    str(payload.get("transport_access") or "").strip(),
                    json.dumps(payload.get("safety_tips") or [], ensure_ascii=False),
                    str(payload.get("source_url") or "").strip(),
                    str(payload.get("license_attribution") or "RoamingIQ Editorial").strip(),
                    str(payload.get("verified_date") or time.strftime("%Y-%m-%d")).strip(),
                    status,
                    review_status,
                    is_published,
                    created_at,
                    now,
                ),
            )
            saved = c.execute("SELECT * FROM destinations WHERE id = ?", (dest_id,)).fetchone()
        cache.clear()
        return _row_to_destination(saved)

    def update_destination(self, dest_id: str, updated_data: Dict[str, Any]) -> Optional[Dict[str, Any]]:
        existing = self.get_by_id_or_slug(dest_id, include_drafts=True)
        if not existing:
            return None
        merged = {**existing, **updated_data}
        return self.upsert_destination(merged, dest_id_override=existing["id"])

    def set_status(self, dest_id: str, new_status: str) -> Optional[Dict[str, Any]]:
        st = (new_status or "").strip().upper()
        if st not in ("DRAFT", "PUBLISHED", "ARCHIVED"):
            raise ValueError("status must be DRAFT, PUBLISHED, or ARCHIVED")
        is_pub = 1 if st == "PUBLISHED" else 0
        with connect() as c:
            self._ensure_table(c)
            row = c.execute("SELECT id FROM destinations WHERE id = ? OR slug = ?", (dest_id, dest_id)).fetchone()
            if not row:
                return None
            real_id = row["id"]
            c.execute(
                "UPDATE destinations SET status = ?, is_published = ?, updated_at = ? WHERE id = ?",
                (st, is_pub, time.time(), real_id),
            )
            updated = c.execute("SELECT * FROM destinations WHERE id = ?", (real_id,)).fetchone()
        cache.clear()
        return _row_to_destination(updated)

    def check_dependencies(self, dest_id: str) -> Dict[str, int]:
        with connect() as c:
            self._ensure_table(c)
            row = c.execute("SELECT id, name FROM destinations WHERE id = ? OR slug = ?", (dest_id, dest_id)).fetchone()
            if not row:
                return {}
            real_id = row["id"]
            name_lower = row["name"].strip().lower()
            deps: Dict[str, int] = {}
            for tbl, sql, params in (
                ("packages", "SELECT COUNT(*) FROM packages WHERE status != 'ARCHIVED' AND LOWER(destination) = ?", (name_lower,)),
                ("activities", "SELECT COUNT(*) FROM activities WHERE status != 'ARCHIVED' AND LOWER(destination) = ?", (name_lower,)),
                ("stays", "SELECT COUNT(*) FROM stays WHERE status != 'DELETED' AND LOWER(destination) = ?", (name_lower,)),
                ("itineraries", "SELECT COUNT(*) FROM itineraries WHERE status != 'ARCHIVED' AND (destination_id = ? OR LOWER(destination_name) = ?)", (real_id, name_lower)),
            ):
                try:
                    cnt = c.execute(sql, params).fetchone()[0]
                    if cnt > 0:
                        deps[tbl] = int(cnt)
                except Exception:
                    pass
            return deps

    def delete_destination(self, dest_id: str) -> Tuple[bool, Dict[str, int]]:
        with connect() as c:
            self._ensure_table(c)
            row = c.execute("SELECT id FROM destinations WHERE id = ? OR slug = ?", (dest_id, dest_id)).fetchone()
            if not row:
                return False, {}
            real_id = row["id"]
        deps = self.check_dependencies(real_id)
        if deps:
            return False, deps
        with connect() as c:
            c.execute("DELETE FROM destinations WHERE id = ?", (real_id,))
        cache.clear()
        return True, {}


destination_service = DestinationKnowledgeService()
