"""Authentication boundary for protected API routes."""

from app.auth.dependencies import AuthenticatedUser, require_verified_user

__all__ = ["AuthenticatedUser", "require_verified_user"]
