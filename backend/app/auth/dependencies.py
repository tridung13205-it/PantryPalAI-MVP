from collections.abc import Mapping
from dataclasses import dataclass
from functools import lru_cache
from typing import Annotated, Any

from fastapi import Depends
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer

from app.auth.errors import email_not_verified, unauthenticated
from app.auth.verifier import FirebaseAdminTokenVerifier, TokenVerifier
from app.config import get_settings

bearer_scheme = HTTPBearer(auto_error=False)


@dataclass(frozen=True, slots=True)
class AuthenticatedUser:
    uid: str


@lru_cache
def get_token_verifier() -> TokenVerifier:
    project_id = get_settings().firebase_project_id
    if not project_id:
        raise RuntimeError("FIREBASE_PROJECT_ID is required for protected endpoints")
    return FirebaseAdminTokenVerifier(project_id)


async def require_verified_user(
    credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(bearer_scheme)],
    verifier: Annotated[TokenVerifier, Depends(get_token_verifier)],
) -> AuthenticatedUser:
    token = require_bearer_token(credentials)
    claims: Mapping[str, Any] = await verifier.verify(token)
    return authenticated_user_from_claims(claims)


def require_bearer_token(credentials: HTTPAuthorizationCredentials | None) -> str:
    if credentials is None or credentials.scheme.lower() != "bearer":
        raise unauthenticated("Authorization Bearer token is required")
    return credentials.credentials


def authenticated_user_from_claims(claims: Mapping[str, Any]) -> AuthenticatedUser:
    uid = claims.get("uid") or claims.get("sub")
    if not isinstance(uid, str) or not uid.strip():
        raise unauthenticated()
    if claims.get("email_verified") is not True:
        raise email_not_verified()
    return AuthenticatedUser(uid=uid)
