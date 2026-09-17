import os
import sys
from http.server import HTTPServer, SimpleHTTPRequestHandler
import email
from email.policy import default

UPLOAD_DIR = os.path.join(os.path.abspath("dist"), "uploads")
os.makedirs(UPLOAD_DIR, exist_ok=True)

class UploadHandler(SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory="dist", **kwargs)

    def do_POST(self):
        if self.path == "/upload":
            content_type = self.headers.get("Content-Type", "")
            if not content_type.startswith("multipart/form-data"):
                self.send_response(400)
                self.end_headers()
                self.wfile.write(b"Expected multipart/form-data")
                return

            content_length = int(self.headers.get("Content-Length", 0))
            body = self.rfile.read(content_length)

            header_bytes = f"Content-Type: {content_type}\r\n\r\n".encode("latin1")
            msg = email.message_from_bytes(header_bytes + body, policy=default)

            saved_files = []
            for part in msg.iter_parts():
                filename = part.get_filename()
                if filename:
                    file_data = part.get_payload(decode=True)
                    base_name = os.path.basename(filename)
                    if not base_name:
                        base_name = "screenshot.png"
                    dest_path = os.path.join(UPLOAD_DIR, base_name)
                    with open(dest_path, "wb") as f:
                        f.write(file_data)
                    saved_files.append(base_name)
                    print(f"Saved upload: {dest_path} ({len(file_data)} bytes)")

            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.end_headers()
            files_str = ", ".join(saved_files) if saved_files else "captura recibida"
            response_html = f"""<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>Captura Recibida</title>
<style>
body {{ background: #0f172a; color: #f8fafc; font-family: -apple-system, BlinkMacSystemFont, sans-serif; display: flex; justify-content: center; align-items: center; min-height: 100vh; margin: 0; padding: 20px; box-sizing: border-box; }}
.card {{ background: #1e293b; border-radius: 20px; padding: 32px 24px; max-width: 440px; width: 100%; text-align: center; border: 2px solid #10b981; box-shadow: 0 20px 25px -5px rgba(0,0,0,0.5); }}
h1 {{ color: #10b981; font-size: 22px; margin-bottom: 12px; }}
p {{ color: #cbd5e1; font-size: 15px; line-height: 1.5; }}
a {{ display: inline-block; margin-top: 20px; background: #2563eb; color: #fff; text-decoration: none; font-weight: bold; padding: 12px 20px; border-radius: 10px; }}
</style>
</head>
<body>
<div class="card">
<h1>¡Captura subida con éxito! ✅</h1>
<p>Guardamos el archivo: <b>{files_str}</b></p>
<p>Avisame en el chat para que analice la imagen y calibre el reconocedor OCR.</p>
<a href="/">⬅️ Volver a la página principal</a>
</div>
</body>
</html>"""
            self.wfile.write(response_html.encode("utf-8"))
        else:
            self.send_error(404, "Endpoint no encontrado")

if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8080
    server = HTTPServer(("0.0.0.0", port), UploadHandler)
    print(f"Serving HTTP on 0.0.0.0 port {port} with upload support...")
    server.serve_forever()
