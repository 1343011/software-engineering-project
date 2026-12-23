"""校園失物招領 API：只處理 HTTP 與路由。規則在 rules.py，資料存取在 database.py。正式部署須置於 HTTPS 之後。"""
import argparse, getpass, json, re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit
import database, rules
from shared import ApiError, fail

MAX_BODY = 8 * 1024 * 1024

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass  # 不記錄個人資料。

    def do_GET(self):
        self.handle_api()

    def do_POST(self):
        self.handle_api()

    def send_json(self, status, value):
        self.send_data(status, "application/json; charset=utf-8", json.dumps(value, ensure_ascii=False).encode())

    def send_data(self, status, content_type, data):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        self.wfile.write(data)

    def read_body(self):
        try:
            size = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            fail("格式錯誤")
        if size < 0 or size > MAX_BODY:
            fail("檔案太大", 413)
        try:
            body = json.loads(self.rfile.read(size))
        except Exception:
            fail("無效 JSON")
        if not isinstance(body, dict):
            fail("無效 JSON")
        return body

    def handle_api(self):
        c = database.connect()
        try:
            path = urlsplit(self.path).path
            body = {}
            if self.command == "POST":
                body = self.read_body()
                database.begin(c)
            authorization = self.headers.get("Authorization", "")
            token = authorization[7:] if authorization.startswith("Bearer ") else ""
            device = self.headers.get("X-Guest-Key", "")
            image = re.fullmatch(r"/photo/(\d+)|/admin/items/(\d+)/photo", path)
            if self.command == "GET" and image:
                private = image[2] is not None
                data = rules.photo(c, int(image[2] or image[1]), rules.session_user(c, token), private)
                self.send_data(200, "image/jpeg", data)
                return
            result = route(c, self.command, path, body, token, device)
            c.commit()
            self.send_json(200, result)
        except ApiError as e:
            c.rollback()
            self.send_json(e.status, {"error": e.message})
        except (ValueError, TypeError, KeyError):
            c.rollback()
            self.send_json(400, {"error": "資料格式錯誤"})
        except Exception:
            c.rollback()
            self.send_json(500, {"error": "伺服器暫時無法處理"})
        finally:
            c.close()

def route(c, method, path, body, token="", device=""):
    """將請求對應到業務規則；管理功能一律先確認管理者身分。"""
    if path.startswith("/admin/"):
        user = rules.session_user(c, token)
        rules.require_admin(user)
        return admin_route(c, method, path, body, user)
    get, post = method == "GET", method == "POST"
    if get and path == "/health":
        return {"ok": True}
    if post and path == "/login":
        return rules.login(c, body, device)
    if post and path == "/logout":
        return rules.logout(c, token)
    if get and path == "/items":
        return rules.public_items(c)
    if post and path == "/items":
        return rules.publish(c, rules.guest(c, device), body)
    if post and path == "/claims":
        return rules.submit_claim(c, rules.guest(c, device), body)
    if get and path == "/my/items":
        return rules.my_items(c, rules.guest(c, device, create=False))
    if get and path == "/my/claims":
        return rules.my_claims(c, rules.guest(c, device, create=False))
    match = re.fullmatch(r"/my/items/(\d+)/(edit|close|withdraw)", path)
    if post and match:
        return rules.manage_own_item(c, rules.guest(c, device, create=False), int(match[1]), match[2], body)
    match = re.fullmatch(r"/my/claims/(\d+)/cancel", path)
    if post and match:
        return rules.cancel_claim(c, rules.guest(c, device, create=False), int(match[1]))
    fail("找不到功能", 404)

def admin_route(c, method, path, body, user):
    get, post = method == "GET", method == "POST"
    if get and path == "/admin/items":
        return rules.admin_items(c)
    if get and path == "/admin/claims":
        return rules.admin_claims(c)
    match = re.fullmatch(r"/admin/items/(\d+)/(claims|history|edit|return|reopen|withdraw)", path)
    if match:
        item_id, action = int(match[1]), match[2]
        if get and action == "claims":
            return rules.admin_item_claims(c, item_id)
        if get and action == "history":
            return rules.admin_item_history(c, item_id)
        if post and action == "edit":
            return rules.reject_admin_edit(c, item_id)
        if post and action == "withdraw":
            return rules.withdraw_item(c, user, item_id, body)
        if post and action == "return":
            return rules.return_item(c, user, item_id, body)
        if post and action == "reopen":
            return rules.reopen_item(c, user, item_id, body)
    match = re.fullmatch(r"/admin/claims/(\d+)/decide", path)
    if post and match:
        return rules.decide_claim(c, user, int(match[1]), body)
    fail("找不到功能", 404)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--create-admin")
    args = parser.parse_args()
    database.init()
    if args.create_admin:
        password = getpass.getpass("管理者密碼（至少 8 字元）：")
        if password != getpass.getpass("再次輸入："):
            raise SystemExit("密碼不一致")
        with database.connect() as c:
            rules.add_user(c, rules.username(args.create_admin), password, "admin")
        print("管理者建立成功")
    else:
        print(f"CampusLostFound API: http://{args.host}:{args.port}", flush=True)
        ThreadingHTTPServer((args.host, args.port), Handler).serve_forever()

if __name__ == "__main__":
    main()
