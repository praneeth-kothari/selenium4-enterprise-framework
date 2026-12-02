#!/usr/bin/env python3
"""
Synthetic API + OAuth2 stub for testing the framework's fault-tolerance and
token-management policies offline.

  Normal paths      -> HTTP STUB_STATUS (default 503) for failure injection
  POST /oauth/token -> issues a unique Bearer token (client-credentials flow)
                       and counts requests PER client_id so tests can prove
                       single-flight behavior (no thundering herd)
  GET /stub/stats   -> {"token_requests": {...}, "last_issued_at_epoch_ms": {...},
                        "total": N, "token_ttl": S}
  GET /stub/reset   -> clears the counters
  GET /stub/health  -> always 200

Environment variables:
  STUB_STATUS      status code injected on normal paths (default 503)
  STUB_DELAY       artificial latency per request in seconds (default 0)
  STUB_PORT        port to listen on (default 8765)
  STUB_TOKEN_TTL   expires_in for issued tokens (default 300; use 2-3 to
                   exercise the clock-skew refresh path in TokenManager)
"""
import json
import os
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

STATUS = int(os.environ.get("STUB_STATUS", "503"))
DELAY = float(os.environ.get("STUB_DELAY", "0"))
PORT = int(os.environ.get("STUB_PORT", "8765"))
TOKEN_TTL = int(os.environ.get("STUB_TOKEN_TTL", "300"))

LOCK = threading.Lock()
TOKEN_REQUESTS = {}          # client_id -> request count
LAST_ISSUED = {}             # client_id -> epoch millis of last issuance
LAST_TOKEN = {}              # client_id -> newest valid access token


class StubHandler(BaseHTTPRequestHandler):
    server_version = "EnterpriseStub/2.0"

    def _json(self, code, payload):
        body = json.dumps(payload).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        if code >= 400:
            self.send_header("Retry-After", "1")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _respond_injected(self):
        if DELAY:
            time.sleep(DELAY)
        self._json(STATUS, {
            "error": "synthetic_failure",
            "status": STATUS,
            "message": "Injected by scripts/stub-server.py for resilience testing",
        })

    def _issue_token(self):
        length = int(self.headers.get("Content-Length", 0))
        raw = self.rfile.read(length).decode() if length else ""
        client_id = "unknown"
        for pair in raw.split("&"):
            if pair.startswith("client_id="):
                client_id = pair.split("=", 1)[1]
        token = self._mint_token(client_id, count=True)
        self._json(200, {
            "access_token": token,
            "token_type": "Bearer",
            "expires_in": TOKEN_TTL,
            "scope": "stub",
        })

    def _mint_token(self, client_id, count):
        """Issues a token that becomes the ONLY one valid for this client."""
        token = "stub-token-%s-%s" % (client_id, uuid.uuid4().hex[:8])
        with LOCK:
            if count:
                TOKEN_REQUESTS[client_id] = TOKEN_REQUESTS.get(client_id, 0) + 1
                print("[stub] token issued for client_id=%s (request #%d)"
                      % (client_id, TOKEN_REQUESTS[client_id]))
            LAST_ISSUED[client_id] = int(time.time() * 1000)
            LAST_TOKEN[client_id] = token
        return token

    def do_GET(self):
        if self.path.startswith("/stub/stats"):
            with LOCK:
                self._json(200, {
                    "token_requests": TOKEN_REQUESTS,
                    "last_issued_at_epoch_ms": LAST_ISSUED,
                    "total": sum(TOKEN_REQUESTS.values()),
                    "token_ttl": TOKEN_TTL,
                })
            return
        if self.path.startswith("/stub/reset"):
            with LOCK:
                TOKEN_REQUESTS.clear()
                LAST_ISSUED.clear()
                LAST_TOKEN.clear()
            self._json(200, {"reset": True})
            return
        if self.path.startswith("/stub/rotate"):
            # Server-side token eviction: mints a new token WITHOUT the client
            # knowing - the client's cached token stops being valid immediately
            client_id = self._query_param("client_id")
            self._mint_token(client_id, count=False)
            self._json(200, {"rotated": True, "client_id": client_id})
            return
        if self.path.startswith("/stub/secure"):
            # Protected resource: only the NEWEST token of a client is accepted
            authorization = self.headers.get("Authorization", "")
            presented = authorization[7:] if authorization.startswith("Bearer ") else None
            with LOCK:
                valid = presented is not None and presented in LAST_TOKEN.values()
            if valid:
                self._json(200, {"ok": True, "principal": "verified"})
            else:
                self._json(401, {"error": "invalid_token",
                                 "message": "token was evicted server-side"})
            return
        if self.path.startswith("/stub/health"):
            self._json(200, {"status": "up", "token_ttl": TOKEN_TTL})
            return
        self._respond_injected()

    def _query_param(self, name):
        if "?" in self.path:
            for pair in self.path.split("?", 1)[1].split("&"):
                if pair.startswith(name + "="):
                    return pair.split("=", 1)[1]
        return "unknown"

    def do_POST(self):
        if self.path.startswith("/oauth/token"):
            self._issue_token()
            return
        self._respond_injected()

    def do_PUT(self):
        self._respond_injected()

    def do_PATCH(self):
        self._respond_injected()

    def do_DELETE(self):
        self._respond_injected()

    def log_message(self, fmt, *args):
        print("[stub] %s" % (fmt % args))


if __name__ == "__main__":
    print("Stub API on http://127.0.0.1:%d -> normal paths HTTP %d, OAuth tokens TTL %ds"
          % (PORT, STATUS, TOKEN_TTL))
    ThreadingHTTPServer.request_queue_size = 128
ThreadingHTTPServer(("127.0.0.1", PORT), StubHandler).serve_forever()

