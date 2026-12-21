"""Forward loopback connections to a restricted SSH Maven cache command."""

import os
import socketserver
import subprocess
import sys


class Connection(socketserver.BaseRequestHandler):
    def handle(self):
        subprocess.run(["ssh", "-F", "/dev/null", "-T", "-S", os.environ["MAVEN_PROXY_CONTROL"],
                        "-o", "BatchMode=yes", "-o", "IdentitiesOnly=yes",
                        "-o", "IdentityAgent=none", "-o", "IdentityFile=/dev/null",
                        os.environ["MAVEN_PROXY_TARGET"]],
                       stdin=self.request, stdout=self.request, check=False)


class Listener(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True
    request_queue_size = 32


with Listener(("127.0.0.1", int(sys.argv[1])), Connection) as proxy:
    proxy.serve_forever()
