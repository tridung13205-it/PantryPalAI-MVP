from datetime import datetime
from typing import Any
from uuid import UUID

from sqlalchemy import (
    CHAR,
    JSON,
    CheckConstraint,
    DateTime,
    Index,
    Integer,
    SmallInteger,
    String,
    func,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.dialects.postgresql import UUID as PostgreSQLUUID
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


class Base(DeclarativeBase):
    pass


class AiRequest(Base):
    __tablename__ = "ai_requests"
    __table_args__ = (
        CheckConstraint("operation IN ('recognize', 'suggest')", name="ck_ai_requests_operation"),
        CheckConstraint(
            "status IN ('IN_PROGRESS', 'SUCCEEDED', 'FAILED', 'UNKNOWN')",
            name="ck_ai_requests_status",
        ),
        CheckConstraint("deadline_at > created_at", name="ck_ai_requests_deadline"),
        CheckConstraint("expires_at > deadline_at", name="ck_ai_requests_expiry"),
        Index("idx_ai_requests_expiry", "expires_at"),
    )

    uid: Mapped[str] = mapped_column(String(128), primary_key=True)
    idempotency_key: Mapped[UUID] = mapped_column(
        PostgreSQLUUID(as_uuid=True), primary_key=True
    )
    request_id: Mapped[UUID] = mapped_column(
        PostgreSQLUUID(as_uuid=True), nullable=False, unique=True
    )
    operation: Mapped[str] = mapped_column(String(20), nullable=False)
    request_hash: Mapped[str] = mapped_column(CHAR(64), nullable=False)
    status: Mapped[str] = mapped_column(String(20), nullable=False)
    http_status: Mapped[int | None] = mapped_column(SmallInteger)
    response_json: Mapped[dict[str, Any] | None] = mapped_column(
        JSON().with_variant(JSONB, "postgresql")
    )
    error_code: Mapped[str | None] = mapped_column(String(60))
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    deadline_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)


class UsageCounter(Base):
    __tablename__ = "usage_counters"
    __table_args__ = (
        CheckConstraint("window_seconds IN (60, 86400)", name="ck_usage_window_seconds"),
        CheckConstraint("used_units >= 0", name="ck_usage_non_negative"),
        CheckConstraint("limit_units > 0", name="ck_usage_positive_limit"),
        CheckConstraint("used_units <= limit_units", name="ck_usage_within_limit"),
    )

    scope_key: Mapped[str] = mapped_column(String(160), primary_key=True)
    window_start: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), primary_key=True
    )
    window_seconds: Mapped[int] = mapped_column(Integer, primary_key=True)
    used_units: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    limit_units: Mapped[int] = mapped_column(Integer, nullable=False)
