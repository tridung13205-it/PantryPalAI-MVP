from functools import lru_cache

from sqlalchemy.exc import SQLAlchemyError

from app.config import get_settings
from app.db.session import get_session_factory
from app.policy.errors import database_service_unavailable
from app.policy.reservation import RequestReservationService


@lru_cache
def get_reservation_service() -> RequestReservationService:
    try:
        return RequestReservationService(get_session_factory(), get_settings())
    except (RuntimeError, SQLAlchemyError):
        raise database_service_unavailable() from None
