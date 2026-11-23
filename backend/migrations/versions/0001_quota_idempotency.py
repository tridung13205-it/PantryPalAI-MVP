"""Create quota and idempotency tables.

Revision ID: 0001
Revises:
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import postgresql

revision: str = "0001"
down_revision: str | None = None
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.create_table(
        "ai_requests",
        sa.Column("uid", sa.String(128), nullable=False),
        sa.Column("idempotency_key", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("request_id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("operation", sa.String(20), nullable=False),
        sa.Column("request_hash", sa.CHAR(64), nullable=False),
        sa.Column("status", sa.String(20), nullable=False),
        sa.Column("http_status", sa.SmallInteger(), nullable=True),
        sa.Column("response_json", postgresql.JSONB(astext_type=sa.Text()), nullable=True),
        sa.Column("error_code", sa.String(60), nullable=True),
        sa.Column(
            "created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False
        ),
        sa.Column("deadline_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.CheckConstraint(
            "operation IN ('recognize', 'suggest')", name="ck_ai_requests_operation"
        ),
        sa.CheckConstraint(
            "status IN ('IN_PROGRESS', 'SUCCEEDED', 'FAILED', 'UNKNOWN')",
            name="ck_ai_requests_status",
        ),
        sa.CheckConstraint("deadline_at > created_at", name="ck_ai_requests_deadline"),
        sa.CheckConstraint("expires_at > deadline_at", name="ck_ai_requests_expiry"),
        sa.PrimaryKeyConstraint("uid", "idempotency_key"),
        sa.UniqueConstraint("request_id"),
    )
    op.create_index("idx_ai_requests_expiry", "ai_requests", ["expires_at"])
    op.create_table(
        "usage_counters",
        sa.Column("scope_key", sa.String(160), nullable=False),
        sa.Column("window_start", sa.DateTime(timezone=True), nullable=False),
        sa.Column("window_seconds", sa.Integer(), nullable=False),
        sa.Column("used_units", sa.Integer(), server_default="0", nullable=False),
        sa.Column("limit_units", sa.Integer(), nullable=False),
        sa.CheckConstraint(
            "window_seconds IN (60, 86400)", name="ck_usage_window_seconds"
        ),
        sa.CheckConstraint("used_units >= 0", name="ck_usage_non_negative"),
        sa.CheckConstraint("limit_units > 0", name="ck_usage_positive_limit"),
        sa.CheckConstraint("used_units <= limit_units", name="ck_usage_within_limit"),
        sa.PrimaryKeyConstraint("scope_key", "window_start", "window_seconds"),
    )


def downgrade() -> None:
    op.drop_table("usage_counters")
    op.drop_index("idx_ai_requests_expiry", table_name="ai_requests")
    op.drop_table("ai_requests")
