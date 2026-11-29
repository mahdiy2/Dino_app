"""Control expiry and pre-committed confirmation for disposable launcher accounts."""

import argparse
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
from pathlib import Path
import re
import sqlite3
from urllib.request import Request, urlopen


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("fixture_database", type=Path)
    args = parser.parse_args()
    database = args.fixture_database.resolve(strict=True).as_uri() + "?mode=rw"
    cases = {}
    reset_keys = {}

    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            match = re.fullmatch(r"/(expire|commit|verify|capture-key|same-key|changed-key)/((?:iosqa|andrqa)[a-f0-9]{10})", self.path)
            if not match:
                self.send_error(404)
                return
            operation, account = match.groups()
            try:
                with sqlite3.connect(database, uri=True) as connection:
                    pending = connection.execute(
                        "SELECT registration_id, public_key FROM pending_registrations WHERE username = ?",
                        (account,),
                    ).fetchone()
                    users = connection.execute(
                        "SELECT public_key FROM users WHERE username = ?", (account,)
                    ).fetchall()
                    if operation == "expire":
                        assert pending and not users, "Expected exactly one pending registration"
                        cases[account] = pending
                        past = datetime.now(timezone.utc).replace(tzinfo=None) - timedelta(days=1)
                        connection.execute(
                            "UPDATE pending_registrations SET expires_at = ? WHERE username = ?",
                            (past.isoformat(sep=" "), account),
                        )
                    elif operation == "commit":
                        assert pending and not users, "Expected a fresh pending registration"
                        expired = cases[account]
                        assert pending[0] != expired[0] and pending[1] != expired[1], (
                            "Restarted registration must have a fresh ID and key"
                        )
                        request = Request(
                            "http://127.0.0.1:5058/api/auth/register/confirm",
                            data=json.dumps({"registration_id": pending[0]}).encode(),
                            headers={"Content-Type": "application/json"},
                        )
                        with urlopen(request, timeout=5) as response:
                            assert response.status == 201, "Fixture confirmation must commit"
                        cases[account] = pending
                    elif operation == "verify":
                        assert pending is None and users == [(cases[account][1],)], (
                            "Expected one committed account with the staged public key and no pending registration"
                        )
                        del cases[account]
                    else:
                        assert pending is None and len(users) == 1 and users[0][0], "Expected a signed-up test account"
                        public_key = users[0][0]
                        if operation == "capture-key":
                            reset_keys[account] = public_key
                        elif operation == "same-key":
                            assert reset_keys[account] == public_key, "Failed reset changed the server key"
                        else:
                            assert reset_keys.pop(account) != public_key, "Successful reset did not change the server key"
            except (AssertionError, KeyError, OSError, sqlite3.Error) as error:
                self.log_error("%s fixture operation failed (%s)", operation, type(error).__name__)
                self.send_error(409)
                return
            self.send_response(204)
            self.end_headers()

    HTTPServer(("127.0.0.1", 5059), Handler).serve_forever()


if __name__ == "__main__":
    main()
