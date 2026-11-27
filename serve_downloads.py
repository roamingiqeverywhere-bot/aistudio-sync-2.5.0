#!/usr/bin/env python3
import http.server
import socketserver
import os
import sys

PORT = 3000
DIRECTORY = "/app/applet/public"

class APKDownloadHandler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=DIRECTORY, **kwargs)

    def do_GET(self):
        clean_path = self.path.split("?")[0]
        if clean_path in ("/", "/index.html"):
            self.path = "/index.html"
        elif clean_path.startswith("/public/apk_downloads/"):
            self.path = clean_path[len("/public"):]
        elif clean_path in ("/RoamingIQ-2.1-FINAL.apk", "/RoamingIQ-NEXT-DEBUG.apk", "/download-apk"):
            target = "RoamingIQ-2.1-FINAL.apk" if "FINAL" in clean_path or clean_path == "/download-apk" else "RoamingIQ-NEXT-DEBUG.apk"
            self.path = f"/apk_downloads/{target}"
        super().do_GET()

    def end_headers(self):
        clean_path = self.path.split("?")[0]
        if clean_path.endswith(".apk"):
            filename = os.path.basename(clean_path) or "RoamingIQ-2.1-FINAL.apk"
            self.send_header("Content-Disposition", f'attachment; filename="{filename}"')
            self.send_header("Content-Type", "application/vnd.android.package-archive")
            self.send_header("Cache-Control", "no-cache, no-store, must-revalidate")
            self.send_header("Access-Control-Allow-Origin", "*")
        elif clean_path.endswith(".zip"):
            filename = os.path.basename(clean_path)
            self.send_header("Content-Disposition", f'attachment; filename="{filename}"')
            self.send_header("Content-Type", "application/zip")
            self.send_header("Cache-Control", "no-cache, no-store, must-revalidate")
            self.send_header("Access-Control-Allow-Origin", "*")
        elif clean_path.endswith(".tar.gz") or clean_path.endswith(".tgz"):
            filename = os.path.basename(clean_path)
            self.send_header("Content-Disposition", f'attachment; filename="{filename}"')
            self.send_header("Content-Type", "application/gzip")
            self.send_header("Cache-Control", "no-cache, no-store, must-revalidate")
            self.send_header("Access-Control-Allow-Origin", "*")
        super().end_headers()

def run():
    socketserver.TCPServer.allow_reuse_address = True
    with socketserver.TCPServer(("", PORT), APKDownloadHandler) as httpd:
        print(f"Serving RoamingIQ APK download portal from {DIRECTORY} on port {PORT}...")
        httpd.serve_forever()

if __name__ == "__main__":
    run()
