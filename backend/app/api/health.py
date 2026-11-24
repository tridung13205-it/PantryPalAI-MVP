from fastapi import APIRouter

from app.db.session import check_database_readiness

router = APIRouter(tags=["health"])


@router.get("/healthz")
async def health() -> dict[str, str]:
    return {"status": "ok"}


@router.get("/readyz")
def readiness() -> dict[str, str]:
    check_database_readiness()
    return {"status": "ready"}
