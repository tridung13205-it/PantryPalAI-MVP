from functools import lru_cache
from typing import Literal

from pydantic import Field, SecretStr, model_validator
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
    ai_provider: Literal["fake", "gemini"] = "fake"
    gemini_api_key: SecretStr | None = None
    gemini_model: str | None = None
    app_check_required: bool = False
    ai_connect_timeout_seconds: float = Field(default=5.0, gt=0)
    ai_timeout_seconds: float = Field(default=40.0, gt=0)
    ai_max_output_tokens: int = Field(default=4096, gt=0)
    ai_max_response_bytes: int = Field(default=131072, gt=0)
    ai_max_concurrency: int = Field(default=4, gt=0)

    @model_validator(mode="after")
    def validate_policy_windows(self) -> "Settings":
        if self.idempotency_ttl_seconds <= self.request_deadline_seconds:
            raise ValueError("idempotency TTL must be longer than request deadline")
        if self.ai_connect_timeout_seconds >= self.ai_timeout_seconds:
            raise ValueError("AI connect timeout must be shorter than total timeout")
        if self.ai_timeout_seconds >= self.request_deadline_seconds:
            raise ValueError("AI timeout must be shorter than the request deadline")
        if self.ai_provider == "gemini" and (
            self.gemini_api_key is None
            or not self.gemini_api_key.get_secret_value().strip()
            or not self.gemini_model
            or not self.gemini_model.strip()
        ):
            raise ValueError("Gemini provider requires GEMINI_API_KEY and GEMINI_MODEL")
        if self.app_env in {"staging", "production"}:
            if self.ai_provider != "gemini":
                raise ValueError("staging and production must use the Gemini provider")
            if not self.app_check_required:
                raise ValueError("staging and production must require Firebase App Check")
        return self

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )


@lru_cache
def get_settings() -> Settings:
    return Settings()
