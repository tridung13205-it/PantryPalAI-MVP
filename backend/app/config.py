from functools import lru_cache
from typing import Literal

from pydantic import Field, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    app_name: str = "PantryPal AI API"
    app_env: Literal["development", "test", "staging", "production"] = "development"
    api_version: str = "0.1.0"
    firebase_project_id: str | None = None
    database_url: str | None = None
    daily_user_units: int = Field(default=20, gt=0)
    daily_global_units: int = Field(default=1000, gt=0)
    requests_per_minute: int = Field(default=6, gt=0)
    recognition_cost_units: int = Field(default=2, gt=0)
    suggestion_cost_units: int = Field(default=1, gt=0)
    idempotency_ttl_seconds: int = Field(default=86400, gt=60)
    request_deadline_seconds: int = Field(default=60, gt=0)

    @model_validator(mode="after")
    def validate_policy_windows(self) -> "Settings":
        if self.idempotency_ttl_seconds <= self.request_deadline_seconds:
            raise ValueError("idempotency TTL must be longer than request deadline")
        return self

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )


@lru_cache
def get_settings() -> Settings:
    return Settings()
