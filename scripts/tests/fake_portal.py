"""A fake Central Portal Publisher API on the loopback interface, for the tests of `central_upload.py` (contract C-514).

`FakePortal` runs an `http.server` thread on `127.0.0.1` and serves the two calls of the real Portal:

  POST /api/v1/publisher/upload?name=N&publishingType=T   multipart field `bundle`; answers 201 with the deployment id
  POST /api/v1/publisher/status?id=ID                     answers the JSON status document

It checks what the real Portal checks: the bearer header equals base64 of `user:pass`, the multipart field is called
`bundle`, and the query holds `name` and a valid `publishingType`. A failed check answers 400 or 401 and is logged.

Switches: `upload_status` (401, 403 or 5xx for every upload), `reset_upload` (close the socket with no answer) and
`status_errors` (status codes answered by the first status calls), and `redirect_upload_to` and `redirect_status_to`
(a URL answered with a redirect of code `redirect_code`; a client that follows it sends a GET, which is logged too).
`states` is the scripted list of `(deploymentState, errors)` pairs;
each status call takes the next one and the last one repeats. `requests` is the log.
"""
from __future__ import annotations

import base64
import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

DEPLOYMENT_ID = "dep-0001"


class FakePortal:
    def __init__(self, username: str, password: str, states: list[tuple[str, object]] | None = None) -> None:
        self.token = base64.b64encode(f"{username}:{password}".encode()).decode()
        self.states = list(states or [("PUBLISHED", None)])
        self.upload_status = 201
        self.reset_upload = False
        self.status_errors: list[int] = []
        self.redirect_upload_to: str | None = None
        self.redirect_status_to: str | None = None
        self.redirect_code = 302
        self.requests: list[dict] = []
        self._lock = threading.Lock()
        self._polls = 0
        portal = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args) -> None:
                pass

            def do_POST(self) -> None:
                portal._handle(self)

            do_GET = do_POST

        self._server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self._thread = threading.Thread(target=self._server.serve_forever, args=(0.01,), daemon=True)

    @property
    def base_url(self) -> str:
        return f"http://127.0.0.1:{self._server.server_address[1]}/api/v1/publisher"

    def __enter__(self) -> "FakePortal":
        self._thread.start()
        return self

    def __exit__(self, *exc) -> None:
        self._server.shutdown()
        self._server.server_close()
        self._thread.join()

    def posts(self, path: str) -> list[dict]:
        return [r for r in self.requests if r["path"].endswith(path)]

    def _handle(self, h: BaseHTTPRequestHandler) -> None:
        parts = urlsplit(h.path)
        query = parse_qs(parts.query)
        body = h.rfile.read(int(h.headers.get("Content-Length") or 0))
        entry = {
            "method": h.command,
            "path": parts.path,
            "query": query,
            "authorized": h.headers.get("Authorization") == f"Bearer {self.token}",
            "has_bundle_field": b'name="bundle"' in body,
        }
        with self._lock:
            self.requests.append(entry)
            if not entry["authorized"]:
                return self._send(h, 401, b"unauthorized")
            if parts.path.endswith("/upload"):
                return self._upload(h, entry)
            if parts.path.endswith("/status"):
                return self._status(h, entry)
            self._send(h, 404, b"not found")

    def _upload(self, h: BaseHTTPRequestHandler, entry: dict) -> None:
        if self.redirect_upload_to:
            return self._redirect(h, self.redirect_upload_to)
        if self.reset_upload:
            h.close_connection = True
            h.connection.close()
            return
        if self.upload_status != 201:
            return self._send(h, self.upload_status, b"refused")
        ok = (
            entry["has_bundle_field"]
            and "name" in entry["query"]
            and entry["query"].get("publishingType", [""])[0] in ("AUTOMATIC", "USER_MANAGED")
        )
        if not ok:
            return self._send(h, 400, b"bad upload request")
        self._send(h, 201, DEPLOYMENT_ID.encode())

    def _status(self, h: BaseHTTPRequestHandler, entry: dict) -> None:
        if entry["query"].get("id") != [DEPLOYMENT_ID]:
            return self._send(h, 400, b"unknown deployment")
        if self.redirect_status_to:
            return self._redirect(h, self.redirect_status_to)
        if self.status_errors:
            return self._send(h, self.status_errors.pop(0), b"server error")
        state, errors = self.states[min(self._polls, len(self.states) - 1)]
        self._polls += 1
        document = {"deploymentId": DEPLOYMENT_ID, "deploymentState": state, "purls": []}
        if errors is not None:
            document["errors"] = errors
        self._send(h, 200, json.dumps(document).encode(), "application/json")

    def _redirect(self, h: BaseHTTPRequestHandler, location: str) -> None:
        h.send_response(self.redirect_code)
        h.send_header("Location", location)
        h.send_header("Content-Length", "0")
        h.end_headers()

    @staticmethod
    def _send(h: BaseHTTPRequestHandler, code: int, body: bytes, content_type: str = "text/plain") -> None:
        h.send_response(code)
        h.send_header("Content-Type", content_type)
        h.send_header("Content-Length", str(len(body)))
        h.end_headers()
        h.wfile.write(body)
