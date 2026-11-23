from functools import lru_cache

from app.config import get_settings
from app.db.session import get_session_factory
from app.policy.reservation import RequestReservationService


@lru_cache
def get_reservation_service() -> RequestReservationService:
    return RequestReservationService(get_session_factory(), get_settings())
