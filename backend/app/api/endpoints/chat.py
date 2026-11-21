try:
    from fastapi import APIRouter, HTTPException, Request
except ImportError:
    class APIRouter:
        def __init__(self, *args, **kwargs): pass
        def post(self, *args, **kwargs): return lambda f: f
        def get(self, *args, **kwargs): return lambda f: f
    class Request: pass
    class HTTPException(Exception):
        def __init__(self, status_code: int, detail: str = ""):
            self.status_code = status_code
            self.detail = detail
from ...models.schemas import ChatRequestSchema, ChatResponseSchema
from ...services.ai_service import ai_service
from ...core.rate_limiter import rate_limiter

router = APIRouter(prefix="/chat", tags=["Chat"])

@router.post("", response_model=ChatResponseSchema)
async def chat_endpoint(request: ChatRequestSchema, req: Request):
    client_ip = req.client.host if req.client else "unknown"
    key = f"{client_ip}:{request.user_id}"

    if not rate_limiter.is_allowed(key):
        raise HTTPException(
            status_code=429,
            detail="Rate limit exceeded. Please wait a moment before sending another message."
        )

    current_prefs = request.current_preferences.dict() if request.current_preferences else None
    response_data = ai_service.generate_chat_response(
        message=request.message,
        current_prefs=current_prefs,
        user_id=request.user_id
    )
    return response_data
