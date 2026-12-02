#!/usr/bin/env python3
"""
Synthetic API stub for testing the framework's fault-tolerance policies
offline. Returns a configurable status code for every request so the API
suite can be pointed at it:

    $env:STUB_STATUS = "503"; python scripts/stub-server.py
    mvn test -P api -Dbase.url.api=http://127.0.0.1:8765

Environment variables:
  STUB_STATUS   HTTP status returned for all calls (default 503)
  STUB_DELAY    artificial latency per request in seconds (default 0)
  STUB_PORT     port to listen on (default 8765)

GET /stub/health always returns 200 so scripts can wait for readiness.
"""
import os
import time
from http.server import BaseHTTPRequestHandler, HTTPServer

STATUS = int(os.environ.get("STUB_STATUS", "503"))
DELAY = float(os.environ.get("STUB_DELAY", "0"))
PORT = int(os.environ.get("STUB_PORT", "8765"))

BODY = (
    '{"error": "synthetic_failure", "status": %d,'
    ' "message": "Injected by scripts/stub-server.py for resilience testing"}' % STATUS
).encode()


class StubHandler(BaseHTTPRequestHandler):
    server_version = "EnterpriseStub/1.0"

    def _respond(self):
        if DELAY:
            time.sleep(DELAY)
        status = 200 if self.path.startswith("/stub/health") else STATUS
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        if status >= 400:
            self.send_header("Retry-After", "1")
        self.send_header("Content-Length", str(len(BODY)))
        self.end_headers()
        self.wfile.write(BODY)

    def do_GET(self):
        self._respond()

    def do_POST(self):
        self._respond()

    def do_PUT(self):
        self._respond()

    def do_PATCH(self):
        self._respond()

    def do_DELETE(self):
        self._respond()

    def log_message(self, fmt, *args):
        print("[stub] %s" % (fmt % args))


if __name__ == "__main__":
    print("Stub API on http://127.0.0.1:%d -> HTTP %d (delay %.1fs)"
          % (PORT, STATUS, DELAY))
    HTTPServer(("127.0.0.1", PORT), StubHandler).serve_forever()
