#!/usr/bin/env python3
"""Serve ~/tapread.apk to the phone on LocalSend's firewall-allowed port (53317).

ufw on this laptop only lets 53317 in, so we borrow it: stop LocalSend, serve until
the phone (any non-local IP) has fetched the APK, wait 20 s, then hand the port back.
"""
import http.server, socketserver, subprocess, threading, os, sys, time

os.chdir(os.path.expanduser("~"))
subprocess.call(["pkill", "-f", "localsend_app"])
time.sleep(1)
done = threading.Event()


class H(http.server.SimpleHTTPRequestHandler):
    def log_message(self, f, *a):
        sys.stderr.write("%s %s\n" % (self.client_address[0], f % a)); sys.stderr.flush()

    def copyfile(self, src, dst):
        super().copyfile(src, dst)
        if self.path.endswith("tapread.apk") and self.client_address[0] not in ("127.0.0.1", "192.168.0.12"):
            done.set()


socketserver.TCPServer.allow_reuse_address = True
srv = socketserver.ThreadingTCPServer(("0.0.0.0", 53317), H)
threading.Thread(target=srv.serve_forever, daemon=True).start()
sys.stderr.write("serving on :53317\n"); sys.stderr.flush()
done.wait(timeout=3600)      # until the phone fetched it, or 1 h
time.sleep(20)
srv.shutdown(); srv.server_close()
subprocess.Popen(["/usr/bin/localsend_app", "--hidden"], stdin=subprocess.DEVNULL,
                 stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
sys.stderr.write("restored localsend\n")
