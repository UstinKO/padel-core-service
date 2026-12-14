"""Доставляет запросы к Maven Central по ограниченному SSH-каналу."""

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
import shutil
import socketserver
import ssl
import subprocess
import sys
import threading
import urllib.error
import urllib.request


class SshConnection(socketserver.BaseRequestHandler):
    def handle(self):
        subprocess.run(["ssh", "-F", "/dev/null", "-T", "-S", os.environ["MAVEN_PROXY_CONTROL"],
                        "-o", "BatchMode=yes", "-o", "IdentitiesOnly=yes",
                        "-o", "IdentityAgent=none", "-o", "IdentityFile=/dev/null",
                        os.environ["MAVEN_PROXY_TARGET"]],
                       stdin=self.request, stdout=self.request, check=False)


class SshListener(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True
    request_queue_size = 32


class CentralRequest(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    upstream = "http://127.0.0.1:18882"
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

    def do_GET(self):
        self.forward()

    def do_HEAD(self):
        self.forward()

    def forward(self):
        if self.path != "/health" and not self.path.startswith("/maven2/"):
            self.send_error(404)
            return
        headers = {key: self.headers[key] for key in ("Range", "If-Modified-Since", "If-None-Match")
                   if key in self.headers}
        request = urllib.request.Request(self.upstream + self.path, method=self.command, headers=headers)
        try:
            response = self.opener.open(request, timeout=30)
        except urllib.error.HTTPError as error:
            response = error
        except OSError:
            self.send_error(502)
            return
        with response:
            self.send_response(response.status)
            for key, value in response.headers.items():
                if key.lower() in {"content-type", "content-length", "content-range", "etag",
                                    "last-modified", "retry-after", "x-maven-cache"} or key.lower().startswith("x-checksum-"):
                    self.send_header(key, value)
            if "Content-Length" not in response.headers:
                self.send_header("Connection", "close")
                self.close_connection = True
            self.end_headers()
            if self.command == "GET":
                shutil.copyfileobj(response, self.wfile)

    def log_message(self, *_):
        pass


def serve(uid, gid, cert, key, port=443):
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(cert, key)
    with ThreadingHTTPServer(("127.0.0.1", port), CentralRequest) as listener:
        listener.socket = context.wrap_socket(listener.socket, server_side=True)
        if os.getuid() == 0:
            os.setgroups([])
            os.setgid(gid)
            os.setuid(uid)
        with SshListener(("127.0.0.1", 18882), SshConnection) as tunnel:
            threading.Thread(target=tunnel.serve_forever, daemon=True).start()
            listener.serve_forever()


if __name__ == "__main__":
    uid, gid, cert, key = sys.argv[1:]
    serve(int(uid), int(gid), cert, key)
