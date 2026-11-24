"""Delete expired policy rows with `python -m app.commands.cleanup_policy`."""

import sys

from app.policy.dependencies import get_reservation_service
from app.policy.errors import PolicyError


def main() -> None:
    try:
        result = get_reservation_service().cleanup_expired()
    except PolicyError as exc:
        print(exc.message, file=sys.stderr)
        raise SystemExit(1) from None
    print(
        "Policy cleanup completed: "
        f"requests={result.deleted_requests}, counters={result.deleted_counters}"
    )


if __name__ == "__main__":
    main()
