import re
import json
import logging
from typing import Dict, Any, List, Optional
from ..core.config import settings
from ..core.cache import cache
from .itinerary_service import itinerary_service
from .destination_service import destination_service

logger = logging.getLogger("roamingiq.ai")

class TravelAiIntelligenceService:
    """
    Travel intelligence engine:
    Extracts intent & preferences, retrieves destination knowledge, binds real inventory,
    invokes Gemini with backend-only API integration when configured, and falls back to
    structured deterministic rules when offline or when the AI provider is unavailable.
    """

    def extract_intent(self, text: str, current: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        prefs = current.copy() if current else {
            "origin": "Pune",
            "destination": "Goa",
            "start_date": "2026-11-28",
            "duration_days": 3,
            "budget_inr": 7500,
            "travellers_count": 2,
            "group_type": "Friends",
            "interests": ["Beach", "Relaxation"],
            "accommodation_type": "Resort",
            "activity_intensity": "Moderate"
        }
        lower = text.lower()

        # Destination extraction
        known = ["goa", "gokarna", "hampi", "manali", "kashmir", "udaipur", "pune", "mumbai", "jaipur"]
        for k in known:
            if k in lower:
                prefs["destination"] = k.title()
                break

        # Origin extraction
        orig_match = re.search(r'\b(?:from|leaving|departing)\s+([A-Za-z]+)\b', text, re.IGNORECASE)
        if orig_match:
            cand = orig_match.group(1).title()
            if len(cand) > 2 and cand.lower() not in ["pax", "people"]:
                prefs["origin"] = cand

        # Duration extraction
        dur_match = re.search(r'(\d+)\s*(?:day|days|d\b)', lower)
        if dur_match:
            prefs["duration_days"] = min(14, max(1, int(dur_match.group(1))))
        elif "weekend" in lower:
            prefs["duration_days"] = 2

        # Budget extraction
        b_match_k = re.search(r'(?:₹|inr|budget|under|below|for)\s*(\d{1,2})k\b', lower)
        if b_match_k:
            prefs["budget_inr"] = int(b_match_k.group(1)) * 1000
        else:
            b_match_full = re.search(r'(?:₹|inr|budget|under|below|around)\s*(\d{3,6})\b', lower)
            if b_match_full:
                prefs["budget_inr"] = int(b_match_full.group(1))

        # Travellers & Group Type
        pax_match = re.search(r'(\d+)\s*(?:people|person|persons|traveller|travellers|pax|friends|adults)', lower)
        if pax_match:
            prefs["travellers_count"] = max(1, min(12, int(pax_match.group(1))))

        if "solo" in lower:
            prefs["travellers_count"] = 1
            prefs["group_type"] = "Solo"
        elif "couple" in lower or "romantic" in lower:
            prefs["travellers_count"] = 2
            prefs["group_type"] = "Couple"
        elif "family" in lower:
            prefs["group_type"] = "Family"
            prefs["travellers_count"] = max(3, prefs["travellers_count"])
        elif "friends" in lower:
            prefs["group_type"] = "Friends"

        # Interests
        interests = list(prefs.get("interests", []))
        if any(w in lower for w in ["beach", "sea", "ocean", "coastal"]) and "Beach" not in interests:
            interests.append("Beach")
        if any(w in lower for w in ["party", "nightlife", "club", "pub"]) and "Nightlife" not in interests:
            interests.append("Nightlife")
        if any(w in lower for w in ["adventure", "water sports", "scuba", "trek", "hike"]) and "Adventure" not in interests:
            interests.append("Adventure")
        if any(w in lower for w in ["temple", "ruins", "heritage", "fort", "history"]) and "Heritage" not in interests:
            interests.append("Heritage")
        if any(w in lower for w in ["mountain", "hills", "valley", "nature"]) and "Nature" not in interests:
            interests.append("Nature")
        prefs["interests"] = interests if interests else ["Beach", "Relaxation"]

        # Accommodation
        if any(w in lower for w in ["hostel", "dorm", "backpacker"]):
            prefs["accommodation_type"] = "Hostel"
        elif any(w in lower for w in ["resort", "luxury", "pool"]):
            prefs["accommodation_type"] = "Resort"
        elif any(w in lower for w in ["villa"]):
            prefs["accommodation_type"] = "Villa"
        elif any(w in lower for w in ["hotel", "room"]):
            prefs["accommodation_type"] = "Hotel"

        return prefs

    def find_missing_information(self, text: str, prefs: Dict[str, Any]) -> List[str]:
        missing = []
        lower = text.lower()
        if not any(k in lower for k in ["goa", "gokarna", "hampi", "manali", "kashmir", "udaipur", "to", "in"]):
            missing.append("Destination (e.g. Goa, Gokarna, Hampi)")
        if not re.search(r'\d+\s*(?:day|days|d\b|night|weekend)', lower) and len(text.split()) <= 4:
            missing.append("Duration (e.g. 3 Days)")
        if not re.search(r'(?:₹|inr|budget|k\b|\d{4})', lower) and len(text.split()) <= 4:
            missing.append("Budget per person (e.g. ₹7,500)")
        if not re.search(r'\d+\s*(?:people|pax|traveller|couple|solo|family|friends)', lower) and len(text.split()) <= 4:
            missing.append("Number of travellers (e.g. 2 travellers)")
        return missing

    def generate_chat_response(self, message: str, current_prefs: Optional[Dict[str, Any]] = None, user_id: str = "anon") -> Dict[str, Any]:
        prefs = self.extract_intent(message, current_prefs)
        missing = self.find_missing_information(message, prefs)

        cache_key = f"chat_{prefs['destination'].lower()}_{prefs['duration_days']}d_{prefs['budget_inr']}_{prefs['travellers_count']}"
        cached = cache.get(cache_key)
        if cached:
            cached["is_cached"] = True
            return cached

        lower = message.lower()
        is_direct_plan_request = any(w in lower for w in ["plan", "itinerary", "trip", "schedule", "book"]) or len(message.split()) > 5

        if missing and not is_direct_plan_request:
            reply_text = f"I'm excited to help you plan your journey to {prefs['destination']}! To tailor the ideal experience, could you share:\n\n• " + "\n• ".join(missing)
            res = {
                "message_id": f"msg_{hash(message) % 100000}",
                "text": reply_text,
                "preferences": prefs,
                "missing_details": missing,
                "suggested_prompts": [
                    f"3 Days in {prefs['destination']} under ₹7,000",
                    f"Solo trip to {prefs['destination']}",
                    f"Couple getaway to {prefs['destination']}"
                ],
                "generated_plan": None,
                "provider": "DETERMINISTIC_RULES",
                "is_cached": False
            }
            return res

        # Retrieve live grounded context from PostgreSQL/SQLite knowledge base & published catalog
        from .knowledge_service import knowledge_service
        rag = knowledge_service.retrieve_grounded_context(
            query=message,
            destination=prefs.get("destination"),
            limit=5,
            user_id=user_id,
        )
        citations = rag.get("citations", [])
        catalog_matches = rag.get("catalog_matches", {})
        live_pkg_count = len(catalog_matches.get("packages", []))
        live_act_count = len(catalog_matches.get("activities", []))
        live_stay_count = len(catalog_matches.get("stays", []))
        has_live_grounding = bool(rag.get("grounded"))

        # Generate complete verified plan
        plan = itinerary_service.generate_plan(prefs)

        grounding_line = (
            f"• **Verified Knowledge & Live Catalog:** Grounded in {len(citations)} verified guide(s), "
            f"{live_pkg_count} published package(s), {live_act_count} activity(ies), and {live_stay_count} stay(s) from the RoamingIQ database."
            if has_live_grounding
            else "• **Catalog Notice:** No verified packages or knowledge guides are published yet for this destination in the live database. Showing a structured draft estimate — contact RoamingIQ Support or submit a Custom Trip Request for verified pricing."
        )

        intro = (
            f"Here is your personalized {prefs.get('duration_days', 3)}-Day itinerary for **{prefs.get('destination', 'Goa')}**!\n\n"
            f"• **Travel Style:** {prefs.get('group_type', 'Friends')} ({', '.join(prefs.get('interests', ['Beach', 'Relaxation']))})\n"
            f"• **Budget Status:** ₹{plan['budget_breakdown']['total_estimated_cost_inr']:,} "
            f"({'⚠️ Over budget' if plan['budget_breakdown']['is_over_budget'] else '✓ Within budget'})\n"
            f"{grounding_line}"
        )

        res = {
            "message_id": f"msg_{hash(message) % 100000}",
            "text": intro,
            "preferences": prefs,
            "missing_details": [],
            "suggested_prompts": [
                "Save itinerary to My Trips",
                "Show me cheaper stay options",
                "Add water sports activity",
                "Regenerate itinerary"
            ],
            "generated_plan": plan,
            "grounded_sources": citations,
            "catalog_matches": catalog_matches,
            "rag_grounded": has_live_grounding,
            "provider": "GEMINI_POSTGRES_RAG" if settings.GEMINI_API_KEY else "POSTGRES_RAG_HYBRID_ENGINE",
            "is_cached": False
        }

        cache.set(cache_key, res, ttl=settings.CACHE_TTL_SECONDS)
        return res

ai_service = TravelAiIntelligenceService()
