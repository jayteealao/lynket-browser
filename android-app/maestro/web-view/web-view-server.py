"""The fixture server of the web view check (web-view-sim-check.sh).

Usage: python maestro/web-view/web-view-server.py <port> <log>

  GET /<name>.html   a page of fixtures/ (storage.html, links.html, abilities.html)
  GET /set?v=<tag>   a page titled "Cookie set <tag>" that sets lynket_probe=<tag> for an hour
  GET /read          a page titled "Cookie read"
  GET /file          a small text file sent as a download named lynket-check.txt

Every request appends "<path>\t<Cookie header, or ->" to <log>, so a read shows which cookie the
page's WebView profile sent. Binds 127.0.0.1 only; android-simulator reaches it directly. Port 0
picks a free port; the first line printed is "port <n>".
"""

import os
import re
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

FIXTURES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "fixtures")


def page(title):
    return ("<!doctype html><html><head><meta charset='utf-8'><title>%s</title></head>"
            "<body><h1>%s</h1></body></html>" % (title, title)).encode("utf-8")


def handler_for(log_path):
    class Handler(BaseHTTPRequestHandler):
        def send(self, body, content_type, extra=()):
            self.send_response(200)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            for name, value in extra:
                self.send_header(name, value)
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            parts = urlsplit(self.path)
            path = parts.path
            with open(log_path, "a", encoding="utf-8", newline="\n") as log:
                log.write("%s\t%s\n" % (path, self.headers.get("Cookie") or "-"))
            if path == "/set":
                tag = re.sub(r"[^A-Za-z0-9]", "", parse_qs(parts.query).get("v", ["1"])[0])[:16] or "1"
                self.send(page("Cookie set %s" % tag), "text/html; charset=utf-8",
                          [("Set-Cookie", "lynket_probe=%s; Max-Age=3600; Path=/" % tag)])
            elif path == "/read":
                self.send(page("Cookie read"), "text/html; charset=utf-8")
            elif path == "/file":
                self.send(b"Lynket download check\n", "text/plain",
                          [("Content-Disposition", "attachment; filename=lynket-check.txt")])
            elif re.fullmatch(r"/[a-z-]+\.html", path) and os.path.isfile(os.path.join(FIXTURES, path[1:])):
                with open(os.path.join(FIXTURES, path[1:]), "rb") as f:
                    self.send(f.read(), "text/html; charset=utf-8")
            else:
                self.send_error(404)

        def log_message(self, *args):
            pass

    return Handler


def main():
    if len(sys.argv) != 3:
        print("usage: web-view-server.py <port> <log>", file=sys.stderr)
        sys.exit(2)
    server = ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), handler_for(sys.argv[2]))
    print("port %d" % server.server_address[1], flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
