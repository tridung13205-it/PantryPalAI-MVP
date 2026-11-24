from collections.abc import Generator
from functools import lru_cache

from sqlalchemy import Engine, create_engine, text
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session, sessionmaker

from app.config import get_settings
from app.policy.errors import database_service_unavailable


@lru_cache
def get_engine() -> Engine:
    database_url = get_settings().database_url
    if not database_url:
        raise RuntimeError("DATABASE_URL is required for database-backed endpoints")
    return create_engine(database_url, pool_pre_ping=True)


@lru_cache
def get_session_factory() -> sessionmaker[Session]:
    return sessionmaker(get_engine(), expire_on_commit=False)


def get_db_session() -> Generator[Session, None, None]:
    with get_session_factory()() as session:
        yield session


def check_database_readiness(engine: Engine | None = None) -> None:
    try:
        selected_engine = engine or get_engine()
        with selected_engine.connect() as connection:
            connection.execute(text("SELECT 1")).scalar_one()
    except (RuntimeError, SQLAlchemyError):
        raise database_service_unavailable() from None
