"""Download page for the APK (python3 -I site/serve.py). Serves site/ with the right APK mime type."""
import http.server
import os
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent


class Handler(http.server.SimpleHTTPRequestHandler):
    extensions_map = {**http.server.SimpleHTTPRequestHandler.extensions_map,
                      ".apk": "application/vnd.android.package-archive"}

    def __init__(self, *a, **kw):
        super().__init__(*a, directory=str(ROOT / "public"), **kw)


if __name__ == "__main__":
    port = int(os.environ.get("PORT", "8740"))
    srv = http.server.ThreadingHTTPServer((os.environ.get("HOST", "0.0.0.0"), port), Handler)
    print(f"listening on {port}", flush=True)
    srv.serve_forever()
