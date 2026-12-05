"""Capa HTTP/WebSocket (FastAPI). Las reglas viven en services.py."""
from __future__ import annotations

import asyncio
import ipaddress
import secrets
from contextlib import asynccontextmanager

from fastapi import Body, Depends, FastAPI, File, Form, Header, Request, UploadFile, WebSocket, WebSocketDisconnect
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse, Response

from . import __version__, backup, media, panel, security
from .db import Database, get_meta
from .events import Hub
from .licensing import PUBLIC_KEY_SPKI_B64, Licensing
from .network import Announcer, local_ip
from .services import Services
from .util import ApiError

MAX_JSON_BYTES = 1024 * 1024


def create_app(data_dir, port: int = 8787, announce: bool = False,
               public_key_b64: str = PUBLIC_KEY_SPKI_B64) -> FastAPI:
    db = Database(data_dir)
    hub = Hub()
    licensing = Licensing(db, public_key_b64)
    services = Services(db, licensing, hub.publish)
    limiter = security.LoginLimiter()
    csrf = secrets.token_urlsafe(24)
    with db.read() as conn:
        server_id = get_meta(conn, "server_id")

    @asynccontextmanager
    async def lifespan(app):
        hub.loop = asyncio.get_running_loop()
        announcer = Announcer(port, server_id) if announce else None
        if announcer:
            await run_in_threadpool(announcer.start)
        yield
        if announcer:
            await run_in_threadpool(announcer.stop)

    app = FastAPI(title="Nexo Contable Pro", version=__version__, lifespan=lifespan,
                  docs_url=None, redoc_url=None, openapi_url=None)
    app.state.services = services

    @app.exception_handler(ApiError)
    async def api_error(request, exc: ApiError):
        return JSONResponse({"error": exc.message}, status_code=exc.status)

    @app.middleware("http")
    async def limit_size(request: Request, call_next):
        path = request.url.path
        limit = MAX_JSON_BYTES
        if path.endswith("/image") or path.endswith("/qr"):
            limit = media.MAX_IMAGE_BYTES + 65536
        elif path == "/panel/import":
            limit = backup.MAX_TOTAL_BYTES
        if request.method in ("POST", "PUT"):
            length = request.headers.get("content-length", "")
            if not length.isdigit():
                return JSONResponse({"error": "Falta Content-Length."}, status_code=411)
            if int(length) > limit:
                return JSONResponse({"error": "Contenido demasiado grande."}, status_code=413)
        return await call_next(request)

    def bearer(authorization: str = Header(default="")) -> str:
        return authorization[7:].strip() if authorization.lower().startswith("bearer ") else ""

    def current(token: str = Depends(bearer)) -> security.User:
        return security.authenticate(db, token)

    # ---------- público ----------
    @app.get("/api/health")
    def health():
        with db.read() as conn:
            lic = licensing.status(conn)
        return {"app": "NEXO_PRO_SERVER", "version": __version__, "serverId": server_id,
                "business": services.business(), "licenseState": lic["state"]}

    @app.post("/api/auth/login")
    def do_login(request: Request, data: dict = Body(...)):
        key = f"{request.client.host if request.client else ''}|{str(data.get('username', '')).lower()}"
        limiter.check(key)
        try:
            result = security.login(db, data.get("username", ""), data.get("password", ""))
        except ApiError:
            limiter.fail(key)
            raise
        limiter.ok(key)
        return result

    # ---------- sesión ----------
    @app.post("/api/auth/logout")
    def do_logout(token: str = Depends(bearer), user=Depends(current)):
        security.logout(db, token)
        return {"ok": True}

    @app.get("/api/auth/me")
    def me(user=Depends(current)):
        return user.public()

    @app.get("/api/license")
    def license_status(user=Depends(current)):
        with db.read() as conn:
            return licensing.status(conn)

    @app.post("/api/license")
    def license_activate(data: dict = Body(...), user=Depends(current)):
        user.require(security.OWNER)
        return licensing.activate(str(data.get("token", "")))

    @app.get("/api/users")
    def users(user=Depends(current)):
        return services.list_users(user)

    @app.post("/api/users")
    def users_create(data: dict = Body(...), user=Depends(current)):
        return services.create_user(user, data)

    @app.put("/api/users/{user_id}")
    def users_update(user_id: int, data: dict = Body(...), user=Depends(current)):
        return services.update_user(user, user_id, data)

    @app.get("/api/products")
    def products(since: int = 0, limit: int = 500, afterId: int = 0, user=Depends(current)):
        return services.list_products(user, since, limit, afterId)

    @app.post("/api/products")
    def products_create(data: dict = Body(...), user=Depends(current)):
        return services.save_product(user, data)

    @app.put("/api/products/{product_id}")
    def products_update(product_id: int, data: dict = Body(...), user=Depends(current)):
        return services.save_product(user, data, product_id)

    @app.post("/api/products/{product_id}/image")
    def product_image(product_id: int, file: UploadFile = File(...), user=Depends(current)):
        return media.attach(services, user, "prod", product_id, file.file.read(media.MAX_IMAGE_BYTES + 1))

    @app.get("/api/payment-accounts")
    def accounts(user=Depends(current)):
        return services.list_accounts(user)

    @app.post("/api/payment-accounts")
    def accounts_create(data: dict = Body(...), user=Depends(current)):
        return services.create_account(user, data)

    @app.delete("/api/payment-accounts/{account_id}")
    def accounts_delete(account_id: int, user=Depends(current)):
        return services.delete_account(user, account_id)

    @app.post("/api/payment-accounts/{account_id}/qr")
    def account_qr(account_id: int, file: UploadFile = File(...), user=Depends(current)):
        return media.attach(services, user, "qr", account_id, file.file.read(media.MAX_IMAGE_BYTES + 1))

    @app.get("/api/media/{name}")
    def get_media(name: str, user=Depends(current)):
        return FileResponse(media.path_for(db, name))

    @app.get("/api/shift")
    def shift(user=Depends(current)):
        return services.shift_status(user)

    @app.post("/api/shift/open")
    def shift_open(data: dict = Body(...), user=Depends(current)):
        return services.open_shift(user, data)

    @app.post("/api/shift/close")
    def shift_close(data: dict = Body(...), user=Depends(current)):
        return services.close_shift(user, data)

    @app.post("/api/shift/boxes/open")
    def box_open(data: dict = Body(...), user=Depends(current)):
        return services.open_box(user, data)

    @app.post("/api/shift/boxes/{box_id}/close")
    def box_close(box_id: int, data: dict = Body(...), user=Depends(current)):
        return services.close_box(user, box_id, data)

    @app.get("/api/sales")
    def sales(limit: int = 100, beforeId: int | None = None, user=Depends(current)):
        return services.list_sales(user, limit, beforeId)

    @app.post("/api/sales")
    def sales_create(data: dict = Body(...), user=Depends(current)):
        return services.create_sale(user, data)

    @app.post("/api/sales/{sale_id}/returns")
    def sales_return(sale_id: int, data: dict = Body(...), user=Depends(current)):
        return services.return_sale(user, sale_id, data)

    @app.post("/api/inventory/movements")
    def movements(data: dict = Body(...), user=Depends(current)):
        return services.stock_movement(user, data)

    @app.post("/api/purchases")
    def purchases(data: dict = Body(...), user=Depends(current)):
        return services.create_purchase(user, data)

    @app.post("/api/expenses")
    def expenses(data: dict = Body(...), user=Depends(current)):
        return services.create_expense(user, data)

    @app.get("/api/export")
    def export(user=Depends(current)):
        user.require(security.OWNER)
        return Response(backup.export_zip(db), media_type="application/zip",
                        headers={"Content-Disposition": 'attachment; filename="nexo-pro-respaldo.zip"'})

    # ---------- tiempo real ----------
    @app.websocket("/ws")
    async def websocket(ws: WebSocket):
        await ws.accept()
        queue = None
        receiver = None
        try:
            # El token va en el primer mensaje, no en la URL (evita que quede en registros).
            first = await asyncio.wait_for(ws.receive_json(), timeout=10)
            token = str(first.get("token", ""))
            await run_in_threadpool(security.authenticate, db, token)
            queue = hub.subscribe(token)
            with db.read() as conn:
                revision = int(get_meta(conn, "revision", "0"))
            await ws.send_json({"type": "hello", "revision": revision})
            receiver = asyncio.create_task(ws.receive_text())
            while True:
                getter = asyncio.create_task(queue.get())
                done, _ = await asyncio.wait({getter, receiver}, timeout=30, return_when=asyncio.FIRST_COMPLETED)
                if receiver in done:
                    receiver.result()  # lanza WebSocketDisconnect si se cerró
                    receiver = asyncio.create_task(ws.receive_text())
                event = getter.result() if getter in done else None
                if event is None:
                    getter.cancel()
                    if done:
                        continue
                    event = {"type": "ping"}
                await run_in_threadpool(security.authenticate, db, token)  # sesión revocada: se corta
                await ws.send_json(event)
        except (WebSocketDisconnect, RuntimeError):
            pass
        except (ApiError, asyncio.TimeoutError, ValueError, KeyError, AttributeError):
            try:
                await ws.close(code=4401)
            except RuntimeError:
                pass
        finally:
            if receiver:
                receiver.cancel()
            if queue is not None:
                hub.unsubscribe(queue)

    # ---------- panel local ----------
    def local_only(request: Request) -> None:
        # Solo este PC, y con Host local (evita ataques de DNS rebinding).
        try:
            loopback = ipaddress.ip_address(request.client.host).is_loopback
        except (ValueError, AttributeError):
            loopback = False
        if not loopback or request.url.hostname not in ("127.0.0.1", "localhost"):
            raise ApiError("El panel solo está disponible en el PC del servidor.", 403)

    def page(message: str = "") -> HTMLResponse:
        return HTMLResponse(panel.render(services, port, local_ip(), csrf, message))

    def panel_action(token: str, action) -> HTMLResponse:
        if not secrets.compare_digest(token.encode(), csrf.encode()):
            return page("La página caducó. Vuelve a intentarlo.")
        try:
            return page(action())
        except ApiError as exc:
            return page(exc.message)

    @app.get("/", dependencies=[Depends(local_only)])
    def home():
        return page()

    @app.post("/panel/setup", dependencies=[Depends(local_only)])
    def panel_setup(csrf_token: str = Form("", alias="csrf"), business: str = Form(""),
                    username: str = Form(""), password: str = Form("")):
        def action():
            services.setup(business, username, password)
            return "Negocio creado. Ya puedes iniciar sesión desde el teléfono."
        return panel_action(csrf_token, action)

    @app.post("/panel/license", dependencies=[Depends(local_only)])
    def panel_license(csrf_token: str = Form("", alias="csrf"), token: str = Form("")):
        def action():
            licensing.activate(token)
            return "Licencia activada."
        return panel_action(csrf_token, action)

    @app.post("/panel/import", dependencies=[Depends(local_only)])
    def panel_import(csrf_token: str = Form("", alias="csrf"), file: UploadFile = File(...)):
        def action():
            s = backup.import_backup(services, file.file.read(backup.MAX_TOTAL_BYTES + 1))
            return (f"Importado: {s['businessName']} · {s['products']} productos, {s['sales']} ventas, "
                    f"{s['users']} usuarios, {s['images']} imágenes.")
        return panel_action(csrf_token, action)

    return app
