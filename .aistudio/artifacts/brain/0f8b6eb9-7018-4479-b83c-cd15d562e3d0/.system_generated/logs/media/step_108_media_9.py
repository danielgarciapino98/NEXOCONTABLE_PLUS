"""Panel local de Windows (HTML). Solo accesible desde el propio PC."""
from __future__ import annotations

import html
import io
import json
import time

from .network import pairing_payload


def qr_svg(payload: str) -> str:
    try:
        import qrcode
        import qrcode.image.svg
    except ImportError:
        return "<p>Instala el paquete <code>qrcode</code> para ver el código QR.</p>"
    buffer = io.BytesIO()
    qrcode.make(payload, image_factory=qrcode.image.svg.SvgPathImage, box_size=14).save(buffer)
    return buffer.getvalue().decode().split("?>", 1)[-1]


def render(services, port: int, ip: str, csrf: str, message: str = "") -> str:
    business = services.business()
    with services.db.read() as conn:
        lic = services.licensing.status(conn)
        products = conn.execute("SELECT COUNT(*) FROM products").fetchone()[0]
    e = html.escape
    payload = json.dumps(pairing_payload(ip, port, lic["serverId"]), separators=(",", ":"))
    token = f'<input type="hidden" name="csrf" value="{e(csrf)}">'
    expires = time.strftime("%d/%m/%Y", time.localtime(lic["expiresAt"] / 1000))
    state = {"TRIAL": "Evaluación", "ACTIVE": "Activa", "EXPIRED": "VENCIDA (solo lectura)"}[lic["state"]]
    setup = "" if business["configured"] else f"""
<section><h2>Configurar negocio nuevo</h2><form method="post" action="/panel/setup">{token}
<input name="business" placeholder="Nombre del negocio" required>
<input name="username" placeholder="Usuario del dueño" required>
<input name="password" type="password" placeholder="Contraseña" minlength="4" required>
<button>Crear</button></form></section>"""
    importer = "" if products else f"""
<section><h2>Importar respaldo de Nexo Contable (.zip / .json)</h2>
<p>Reemplaza los usuarios por los del respaldo. Solo con el servidor sin datos.</p>
<form method="post" action="/panel/import" enctype="multipart/form-data">{token}
<input type="file" name="file" accept=".zip,.json" required><button>Importar</button></form></section>"""
    return f"""<!doctype html><html lang="es"><head><meta charset="utf-8"><title>Nexo Contable Pro · Servidor</title>
<style>body{{font-family:Segoe UI,sans-serif;max-width:640px;margin:24px auto;padding:0 16px;color:#111}}
section{{border:1px solid #ccc;border-radius:8px;padding:12px 16px;margin:12px 0}}
input,textarea,button{{display:block;margin:6px 0;padding:8px;width:100%;box-sizing:border-box}}
svg{{width:260px;height:260px}} .msg{{background:#fff3cd;padding:10px;border-radius:6px}}</style></head><body>
<h1>Nexo Contable Pro · Servidor</h1>
{f'<p class="msg">{e(message)}</p>' if message else ''}
<section><p>Estado: <b>En funcionamiento</b></p><p>Negocio: <b>{e(business['name'] or 'sin configurar')}</b></p>
<p>IP local: <b>{e(ip)}</b> · Puerto: <b>{port}</b></p><p>Productos: {products}</p></section>
<section><h2>Emparejar un teléfono</h2>{qr_svg(payload)}<p>Manual: <code>{e(ip)}:{port}</code></p></section>
{setup}{importer}
<section><h2>Licencia: {state}</h2><p>Vence: {expires} · {lic['daysRemaining']} días</p>
<p>ID del servidor (para pedir la licencia):<br><code>{e(lic['serverId'])}</code></p>
<form method="post" action="/panel/license">{token}<textarea name="token" placeholder="NEXO1..." required></textarea>
<button>Activar licencia</button></form></section></body></html>"""
